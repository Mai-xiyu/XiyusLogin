package org.xiyu.yee.xiyuslogin.config;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.toml.TomlParser;
import com.electronwill.nightconfig.toml.TomlWriter;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class XiyusLoginConfig {
    public enum AuthViewMode { INVENTORY_ONLY, FAKE_POSITION, FLAT_CHUNK, VOID_UNLOADED }
    public enum Mode { ASK, SERVER, PACK }
    public enum Mirror { GITHUB, GITEE }
    public enum Storage { SQLITE, JSON, MYSQL }

    private static final Path FILE = Path.of("config/xiyuslogin-common.toml");
    private static final List<Option<?>> OPTIONS = new ArrayList<>();
    private static CommentedConfig current;

    public record Option<T>(String key, T initial, double min, double max) {
        public T get() {
            if (current == null) reload();
            return parse(current.get(key));
        }

        @SuppressWarnings("unchecked")
        private T parse(Object raw) {
            if (initial instanceof Enum<?> e) return (T) Enum.valueOf(e.getDeclaringClass(), raw.toString());
            if (initial instanceof Number && raw instanceof Number n && Double.isFinite(n.doubleValue())
                    && n.doubleValue() >= min && n.doubleValue() <= max) {
                if (initial instanceof Double) return (T) Double.valueOf(n.doubleValue());
                if (n.intValue() == n.doubleValue()) return (T) Integer.valueOf(n.intValue());
            } else if (initial instanceof List && raw instanceof List<?> list && list.stream().allMatch(AuthCommandConfig::isValidAlias)) {
                return (T) list;
            } else if (!(initial instanceof Number || initial instanceof List) && initial.getClass().isInstance(raw)) {
                return (T) raw;
            }
            throw new IllegalArgumentException("Invalid config option " + key);
        }
    }

    private static <T> Option<T> option(String key, T value, double... range) {
        Option<T> o = new Option<>(key, value, range.length == 0 ? 0 : range[0], range.length == 0 ? 0 : range[1]);
        OPTIONS.add(o);
        return o;
    }

    public static final Option<Integer> FREEZE_DURATION = option("freezeDuration", 60, 10, 300);
    public static final Option<Integer> PASSWORDERROR = option("passwordError", 3, 0, 10);
    public static final Option<Integer> MAX_PASSWORD_LENGTH = option("maxPasswordLength", 32, 4, 64);
    public static final Option<Integer> MIN_PASSWORD_LENGTH = option("minPasswordLength", 4, 1, 32);
    public static final Option<List<String>> LOGIN_ALIASES = option("loginAliases", List.<String>of());
    public static final Option<List<String>> REGISTER_ALIASES = option("registerAliases", List.<String>of());
    public static final Option<AuthViewMode> AUTH_VIEW_MODE = option("authViewMode", AuthViewMode.INVENTORY_ONLY);
    public static final Option<Double> FAKE_POSITION_X = option("fakePositionX", 0.5D, -3.0E7D, 3.0E7D);
    public static final Option<Double> FAKE_POSITION_Y = option("fakePositionY", 80.0D, -2048.0D, 4096.0D);
    public static final Option<Double> FAKE_POSITION_Z = option("fakePositionZ", 0.5D, -3.0E7D, 3.0E7D);
    public static final Option<Integer> FAKE_CHUNK_UNLOAD_RADIUS = option("fakeChunkUnloadRadius", 3, 0, 10);
    public static final Option<Integer> FAKE_FLAT_CHUNK_RADIUS = option("fakeFlatChunkRadius", 1, 0, 4);
    public static final Option<Integer> FAKE_FLAT_PLATFORM_Y = option("fakeFlatPlatformY", 79, -2048, 4096);
    public static final Option<String> FAKE_FLAT_BLOCK = option("fakeFlatBlock", "minecraft:bedrock");
    public static final Option<Boolean> PROTECT_UNAUTHENTICATED_PLAYERS = option("protectUnauthenticatedPlayers", true);
    public static final Option<Boolean> LEGALIZE_UNAUTHENTICATED_FLOATING = option("legalizeUnauthenticatedFloating", true);
    public static final Option<Boolean> ENABLE_IP_SESSION = option("enableIpSession", false);
    public static final Option<Integer> IP_SESSION_DURATION_SECONDS = option("ipSessionDurationSeconds", 300, 0, 86400);
    public static final Option<Mode> MODE = option("mode", Mode.ASK);
    public static final Option<String> LANGUAGE = option("language", "zh_cn");
    public static final Option<Mirror> MIRROR = option("mirror", Mirror.GITHUB);
    public static final Option<Storage> STORAGE = option("storage", Storage.SQLITE);
    public static final Option<String> MYSQL_URL = option("mysqlUrl", "jdbc:mysql://localhost:3306/xiyuslogin?sslMode=VERIFY_IDENTITY");
    public static final Option<String> MYSQL_USER = option("mysqlUser", "xiyuslogin");

    public static void reload() {
        try {
            Files.createDirectories(FILE.getParent());
            CommentedConfig next = Files.exists(FILE) ? new TomlParser().parse(Files.readString(FILE)) : CommentedConfig.inMemory();
            boolean changed = false;
            for (var option : OPTIONS) {
                if (!next.contains(option.key)) {
                    next.set(option.key, option.initial instanceof Enum<?> e ? e.name() : option.initial);
                    changed = true;
                }
                option.parse(next.get(option.key));
            }
            if (!List.of("en_us", "zh_cn").contains(next.get("language")))
                throw new IllegalArgumentException("language: en_us / zh_cn");
            if (next.getInt("minPasswordLength") > next.getInt("maxPasswordLength"))
                throw new IllegalArgumentException("minPasswordLength > maxPasswordLength");
            next.setComment("mirror", " GITHUB (非中国大陆平台) / GITEE (中国大陆平台)");
            next.setComment("mode", " ASK = 首位已认证 OP 设置 / SERVER = 服务端语言 / PACK = 客户端语言包");
            next.setComment("language", " SERVER: zh_cn / en_us");
            next.setComment("storage", " SQLITE / JSON / MYSQL (重启迁移, MySQL password: XIYUSLOGIN_MYSQL_PASSWORD)");
            if (changed) save(next);
            current = next;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    public static void update(Map<String, ?> changes) {
        CommentedConfig next = new TomlParser().parse(new TomlWriter().writeToString(current));
        changes.forEach(next::set);
        for (var option : OPTIONS) option.parse(next.get(option.key));
        save(next);
        current = next;
    }

    private static void save(CommentedConfig next) {
        try {
            Path tmp = Files.createTempFile(FILE.getParent(), "xiyuslogin", ".tmp");
            Files.writeString(tmp, new TomlWriter().writeToString(next));
            Files.move(tmp, FILE, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
