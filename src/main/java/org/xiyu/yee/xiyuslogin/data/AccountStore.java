package org.xiyu.yee.xiyuslogin.data;

import com.google.gson.Gson;
import java.io.*;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.function.Supplier;

import static org.xiyu.yee.xiyuslogin.config.XiyusLoginConfig.*;

public final class AccountStore implements AutoCloseable {
    private static final Gson GSON = new Gson();
    private final Path world;
    private final Storage active;
    private final String mysqlUrl;
    private final String mysqlUser;
    private static final Map<Storage, Driver> DRIVERS = new EnumMap<>(Storage.class);
    private Connection database;
    private Snapshot state;

    // One atomic snapshot keeps a password change and removal of its request together.
    record Snapshot(UUID owner, long revision, String payload) {}
    record Marker(UUID owner, Storage source) {}

    public AccountStore(Path world, Storage target, Supplier<String> legacy) {
        this.world = world;
        this.active = target;
        mysqlUrl = MYSQL_URL.get();
        mysqlUser = MYSQL_USER.get();
        Path marker = world.resolve("xiyuslogin-store.json");
        try {
            Marker previous = Files.exists(marker) ? Objects.requireNonNull(
                    GSON.fromJson(Files.readString(marker), Marker.class)) : null;
            if (previous != null) {
                state = Objects.requireNonNull(read(previous.source), "Missing active account store");
                if (!state.owner.equals(previous.owner)) throw new IOException("Account store identity mismatch");
                if (previous.source == target) return;
                close();
            }
            Snapshot existing = read(target);
            if (state == null) {
                String seed = legacy.get();
                if (existing != null && seed != null && !existing.payload.equals(seed))
                    throw new IOException("Both legacy and target accounts exist");
                state = existing != null ? existing : new Snapshot(UUID.randomUUID(), 1, seed == null ? "{}" : seed);
            }
            if (existing != null && !state.equals(existing) &&
                    (!state.owner.equals(existing.owner) || existing.revision >= state.revision))
                throw new IOException("Conflicting account store, refusing to overwrite");
            if (!state.equals(existing)) write(existing, state);
            if (!state.equals(read(target))) throw new IOException("Migration verification failed");
            atomic(marker, GSON.toJson(new Marker(state.owner, target)));
        } catch (Exception e) {
            close();
            throw new IllegalStateException("Cannot open or migrate XiyusLogin accounts", e);
        }
    }

    public String load() { return state.payload; }

    public void save(String payload) {
        if (state.payload.equals(payload)) return;
        Snapshot next = new Snapshot(state.owner, state.revision + 1, payload);
        try {
            write(state, next);
            state = next;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to persist account changes", e);
        }
    }

    private Snapshot read(Storage source) throws Exception {
        if (source == Storage.JSON) {
            Path file = world.resolve("xiyuslogin-accounts.json");
            return Files.exists(file) ? Objects.requireNonNull(GSON.fromJson(Files.readString(file), Snapshot.class)) : null;
        }
        if (database == null) database = connect(source);
        try (Statement statement = database.createStatement()) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS xiyuslogin_accounts (" +
                    "id INTEGER PRIMARY KEY, owner_id VARCHAR(36) NOT NULL, revision BIGINT NOT NULL, payload LONGTEXT NOT NULL)");
            try (ResultSet rows = statement.executeQuery("SELECT owner_id, revision, payload FROM xiyuslogin_accounts WHERE id=1")) {
                return rows.next() ? new Snapshot(UUID.fromString(rows.getString(1)), rows.getLong(2), rows.getString(3)) : null;
            }
        }
    }

    private void write(Snapshot old, Snapshot next) throws Exception {
        if (active == Storage.JSON) {
            atomic(world.resolve("xiyuslogin-accounts.json"), GSON.toJson(next));
            return;
        }
        String query = old == null
                ? "INSERT INTO xiyuslogin_accounts (owner_id,revision,payload,id) VALUES (?,?,?,1)"
                : "UPDATE xiyuslogin_accounts SET owner_id=?, revision=?, payload=? WHERE id=1 AND revision=? AND owner_id=?";
        try (PreparedStatement statement = database.prepareStatement(query)) {
            statement.setString(1, next.owner.toString());
            statement.setLong(2, next.revision);
            statement.setString(3, next.payload);
            if (old != null) {
                statement.setLong(4, old.revision);
                statement.setString(5, old.owner.toString());
            }
            if (statement.executeUpdate() != 1) throw new SQLException("Account store changed concurrently");
        }
    }

    private static void atomic(Path file, String data) throws IOException {
        Path tmp = Files.createTempFile(file.getParent(), "accounts", ".tmp");
        try {
            Files.writeString(tmp, data);
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private Connection connect(Storage source) throws Exception {
        boolean local = source == Storage.SQLITE;
        String url = local ? "jdbc:sqlite:" + world.resolve("xiyuslogin.db").toAbsolutePath() : mysqlUrl;
        Properties props = new Properties();
        if (!local) {
            if (!url.startsWith("jdbc:mysql://")) throw new IllegalArgumentException("Expected jdbc:mysql://");
            props.setProperty("user", mysqlUser);
            props.setProperty("password", Objects.requireNonNull(System.getenv("XIYUSLOGIN_MYSQL_PASSWORD"),
                    "Set XIYUSLOGIN_MYSQL_PASSWORD"));
            props.setProperty("connectTimeout", "5000");
            props.setProperty("socketTimeout", "10000");
        }
        return Objects.requireNonNull(driver(source).connect(url, props));
    }

    private static synchronized Driver driver(Storage source) throws Exception {
        if (DRIVERS.containsKey(source)) return DRIVERS.get(source);
        boolean local = source == Storage.SQLITE;
        String jar = local ? "sqlite-jdbc-3.49.1.0.jar" : "mysql-connector-j-9.3.0.jar";
        String name = local ? "org.sqlite.JDBC" : "com.mysql.cj.jdbc.Driver";
        Path path = Files.createTempFile("xiyuslogin-", ".jar");
        path.toFile().deleteOnExit();
        try (InputStream in = AccountStore.class.getResourceAsStream("/xiyuslogin/drivers/" + jar)) {
            Files.copy(Objects.requireNonNull(in, jar), path, StandardCopyOption.REPLACE_EXISTING);
        }
        var loader = new URLClassLoader(new java.net.URL[]{path.toUri().toURL()}, AccountStore.class.getClassLoader());
        Driver driver = (Driver) Class.forName(name, true, loader).getConstructor().newInstance();
        DRIVERS.put(source, driver);
        return driver;
    }

    @Override public void close() {
        if (database != null) {
            try { database.close(); }
            catch (SQLException e) { throw new IllegalStateException(e); }
            database = null;
        }
    }
}
