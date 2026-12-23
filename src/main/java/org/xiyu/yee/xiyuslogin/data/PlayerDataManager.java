package org.xiyu.yee.xiyuslogin.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import org.xiyu.yee.xiyuslogin.Xiyuslogin;

import java.io.*;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.List;

public class PlayerDataManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String DATA_FILE = "xiyus_player_data.json";
    private static final String PASSWORD_RESET_FILE = "xiyus_password_reset_requests.json";
    private static final String INVENTORY_BACKUP_DIR = "xiyus_player_inventories";

    private final AccountStore store;
    private final File inventoryBackupDir;
    private Map<String, PlayerData> playerDataMap;
    private Map<String, PasswordResetRequest> passwordResetRequests;
    private record Accounts(Map<String, PlayerData> players, Map<String, PasswordResetRequest> requests) {}

    public PlayerDataManager(MinecraftServer server) {
        this(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT));
    }

    public PlayerDataManager(java.nio.file.Path world) {
        inventoryBackupDir = world.resolve(INVENTORY_BACKUP_DIR).toFile();
        store = new AccountStore(world, org.xiyu.yee.xiyuslogin.config.XiyusLoginConfig.STORAGE.get(), () -> {
            var players = world.resolve(DATA_FILE);
            var resets = world.resolve(PASSWORD_RESET_FILE);
            if (!java.nio.file.Files.exists(players) && !java.nio.file.Files.exists(resets)) return null;
            Map<String, PlayerData> users = readLegacy(players, new TypeToken<Map<String, PlayerData>>() {}.getType());
            Map<String, PasswordResetRequest> requests = readLegacy(resets, new TypeToken<Map<String, PasswordResetRequest>>() {}.getType());
            for (var request : requests.values()) {
                request.passwordHash = hashPassword(request.newPassword);
                request.newPassword = null;
            }
            return GSON.toJson(new Accounts(users, requests));
        });
        loadData();
    }

    private static <T> Map<String, T> readLegacy(java.nio.file.Path file, Type type) {
        if (!java.nio.file.Files.exists(file)) return new HashMap<>();
        try {
            return java.util.Objects.requireNonNull(GSON.fromJson(java.nio.file.Files.readString(file), type));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    public void loadData() {
        Accounts accounts = GSON.fromJson(store.load(), Accounts.class);
        playerDataMap = accounts.players == null ? new HashMap<>() : accounts.players;
        passwordResetRequests = accounts.requests == null ? new HashMap<>() : accounts.requests;
    }

    public void saveData() {
        try {
            store.save(GSON.toJson(new Accounts(playerDataMap, passwordResetRequests)));
        } catch (RuntimeException ex) {
            loadData();
            throw ex;
        }
    }

    public void close() { store.close(); }

    public boolean registerPlayer(String username, String password, UUID uuid) {
        if (playerDataMap.containsKey(username.toLowerCase(java.util.Locale.ROOT))) {
            return false; // 用户已存在
        }

        PlayerData playerData = new PlayerData(username, uuid);
        playerData.setPasswordHash(hashPassword(password));
        playerData.setRegistrationTime(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));

        playerDataMap.put(username.toLowerCase(java.util.Locale.ROOT), playerData);
        saveData();
        return true;
    }

    public boolean loginPlayer(String username, String password) {
        PlayerData playerData = playerDataMap.get(username.toLowerCase(java.util.Locale.ROOT));
        if (playerData == null) {
            return false; // 用户不存在
        }

        if (!verifyPassword(password, playerData.getPasswordHash())) return false;
        if (!playerData.getPasswordHash().startsWith("pbkdf2:")) {
            playerData.setPasswordHash(hashPassword(password));
            saveData();
        }
        return true;
    }

    public PlayerData getPlayerData(String username) {
        return playerDataMap.get(username.toLowerCase(java.util.Locale.ROOT));
    }

    public boolean resetPassword(String username, String newPassword) {
        PlayerData playerData = playerDataMap.get(username.toLowerCase(java.util.Locale.ROOT));
        if (playerData == null) {
            return false;
        }

        passwordResetRequests.remove(username.toLowerCase(java.util.Locale.ROOT));
        playerData.setPasswordHash(hashPassword(newPassword));
        saveData();
        return true;
    }

    public boolean isPlayerRegistered(String username) {
        String lowerUsername = username.toLowerCase(java.util.Locale.ROOT);
        boolean isRegistered = playerDataMap.containsKey(lowerUsername);
        Xiyuslogin.LOGGER.debug("Checking registration for '{}' (key: '{}'): {}", username, lowerUsername, isRegistered);
        return isRegistered;
    }

    // 密码重置请求管理
    public void addPasswordResetRequest(String username, String reason, String newPassword, UUID requesterUUID) {
        PasswordResetRequest request = new PasswordResetRequest(
            username, reason, newPassword, requesterUUID,
            LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        );
        passwordResetRequests.put(username.toLowerCase(java.util.Locale.ROOT), request);
        saveData();
    }

    public Map<String, PasswordResetRequest> getPasswordResetRequests() {
        return new HashMap<>(passwordResetRequests);
    }

    public PasswordResetRequest getPasswordResetRequest(String username) {
        return passwordResetRequests.get(username.toLowerCase(java.util.Locale.ROOT));
    }

    public boolean approvePasswordReset(String username) {
        PasswordResetRequest request = passwordResetRequests.get(username.toLowerCase(java.util.Locale.ROOT));
        if (request == null) {
            return false;
        }

        PlayerData playerData = playerDataMap.get(username.toLowerCase(java.util.Locale.ROOT));
        if (playerData == null) {
            return false;
        }

        // 更新密码
        playerData.setPasswordHash(request.passwordHash);
        passwordResetRequests.remove(username.toLowerCase(java.util.Locale.ROOT));

        saveData();
        return true;
    }

    public boolean rejectPasswordReset(String username) {
        PasswordResetRequest request = passwordResetRequests.remove(username.toLowerCase(java.util.Locale.ROOT));
        if (request != null) {
            saveData();
            return true;
        }
        return false;
    }

    // 背包备份和恢复
    public boolean backupPlayerInventory(String username, List<ItemStack> inventory, List<ItemStack> armor, List<ItemStack> offhand) {
        try {
            File backupFile = new File(inventoryBackupDir, username.toLowerCase(java.util.Locale.ROOT) + ".json");

            java.nio.file.Files.createDirectories(inventoryBackupDir.toPath());
            JsonObject backupData = new JsonObject();
            backupData.add("inventory", GSON.toJsonTree(inventory));
            backupData.add("armor", GSON.toJsonTree(armor));
            backupData.add("offhand", GSON.toJsonTree(offhand));
            backupData.addProperty("timestamp", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));

            try (FileWriter writer = new FileWriter(backupFile, StandardCharsets.UTF_8)) {
                GSON.toJson(backupData, writer);
            }

            return true;
        } catch (IOException e) {
            Xiyuslogin.LOGGER.error("Failed to backup inventory for {}: {}", username, e.getMessage());
            return false;
        }
    }

    public boolean restorePlayerInventory(String username, net.minecraft.server.level.ServerPlayer player) {
        try {
            File backupFile = new File(inventoryBackupDir, username.toLowerCase(java.util.Locale.ROOT) + ".json");
            if (!backupFile.exists()) {
                return false;
            }

            JsonObject backupData;
            try (FileReader reader = new FileReader(backupFile, StandardCharsets.UTF_8)) {
                backupData = GSON.fromJson(reader, JsonObject.class);
            }

            if (backupData != null) {
                // 这里需要实现物品栈的反序列化和设置
                // 由于涉及到复杂的Minecraft物品系统，先留空实现
                Xiyuslogin.LOGGER.info("Inventory backup found for {}, restoration logic to be implemented", username);

                // 删除备份文件
                backupFile.delete();
                return true;
            }

            return false;
        } catch (IOException e) {
            Xiyuslogin.LOGGER.error("Failed to restore inventory for {}: {}", username, e.getMessage());
            return false;
        }
    }

    private static byte[] derive(String password, byte[] salt) throws java.security.GeneralSecurityException {
        var spec = new javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, 600_000, 256);
        try {
            return javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    private static String hashPassword(String password) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        try {
            return "pbkdf2:600000:" + Base64.getEncoder().encodeToString(salt) + ":" +
                    Base64.getEncoder().encodeToString(derive(password, salt));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private boolean verifyPassword(String password, String storedHash) {
        try {
            String[] parts = storedHash.split(":");
            if (parts.length == 4 && storedHash.startsWith("pbkdf2:600000:")) {
                return MessageDigest.isEqual(Base64.getDecoder().decode(parts[3]),
                        derive(password, Base64.getDecoder().decode(parts[2])));
            }
            if (parts.length != 2) {
                return false;
            }

            byte[] salt = Base64.getDecoder().decode(parts[0]);
            byte[] storedPasswordHash = Base64.getDecoder().decode(parts[1]);

            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt);
            byte[] passwordHash = md.digest(password.getBytes(StandardCharsets.UTF_8));

            return MessageDigest.isEqual(storedPasswordHash, passwordHash);
        } catch (Exception e) {
            return false;
        }
    }

    // 内部类
    public static class PlayerData {
        private String username;
        private UUID uuid;
        private String passwordHash;
        private String registrationTime;
        private String lastLoginTime;
        private int loginCount;

        public PlayerData(String username, UUID uuid) {
            this.username = username;
            this.uuid = uuid;
            this.loginCount = 0;
        }

        // Getters and Setters
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }

        public UUID getUuid() { return uuid; }
        public void setUuid(UUID uuid) { this.uuid = uuid; }

        public String getPasswordHash() { return passwordHash; }
        public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

        public String getRegistrationTime() { return registrationTime; }
        public void setRegistrationTime(String registrationTime) { this.registrationTime = registrationTime; }

        public String getLastLoginTime() { return lastLoginTime; }
        public void setLastLoginTime(String lastLoginTime) { this.lastLoginTime = lastLoginTime; }

        public int getLoginCount() { return loginCount; }
        public void setLoginCount(int loginCount) { this.loginCount = loginCount; }

        public void incrementLoginCount() { this.loginCount++; }
    }

    public static class PasswordResetRequest {
        private String username;
        private String reason;
        private String newPassword; // Legacy import only
        private String passwordHash;
        private UUID requesterUUID;
        private String requestTime;
        private String status; // "pending", "approved", "rejected"

        public PasswordResetRequest(String username, String reason, String newPassword, UUID requesterUUID, String requestTime) {
            this.username = username;
            this.reason = reason;
            this.passwordHash = hashPassword(newPassword);
            this.requesterUUID = requesterUUID;
            this.requestTime = requestTime;
            this.status = "pending";
        }

        // Getters and Setters
        public String getUsername() { return username; }
        public String getReason() { return reason; }
        public UUID getRequesterUUID() { return requesterUUID; }
        public String getRequestTime() { return requestTime; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
    }
}
