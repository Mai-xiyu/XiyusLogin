package org.xiyu.yee.xiyuslogin.command;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.*;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.xiyu.yee.xiyuslogin.config.*;
import org.xiyu.yee.xiyuslogin.data.*;
import java.nio.file.*;
import java.util.*;
import static org.xiyu.yee.xiyuslogin.config.XiyusLoginConfig.*;

public class LoginGameTests {
    public static void main(String[] args) throws Exception {
        SharedConstants.IS_RUNNING_IN_IDE = true;
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var access = LevelStorageSource.createDefault(Path.of("worlds")).createAccess("test");
        var packs = ServerPacksSource.createPackRepository(access);
        var tests = List.of(new TestFunction("auth", "xiyuslogin", "minecraft:bastion/blocks/air",
                200, 0, true, LoginGameTests::verify));
        MinecraftServer.spin(thread -> GameTestServer.create(thread, access, packs, tests, new BlockPos(0, 64, 0)));
    }

    private static void verify(GameTestHelper h) {
        try {
            var server = h.getLevel().getServer();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                    "xiyuslogin config protectUnauthenticatedPlayers false");
            h.assertTrue(!PROTECT_UNAUTHENTICATED_PLAYERS.get(), "Commands mixin");
            reload();
            LoginText.load();
            h.assertTrue(STORAGE.get() == Storage.SQLITE && MODE.get() == Mode.ASK, "defaults");
            h.assertTrue(Settings.panel().getSiblings().stream().anyMatch(part ->
                    part.getStyle().getClickEvent() != null), "missing chat actions");
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "xiyuslogin config mirror GITEE");
            h.assertTrue(MODE.get() == Mode.PACK && MIRROR.get() == Mirror.GITEE, "pack selection");
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "xiyuslogin config language zh_cn");
            h.assertTrue(MODE.get() == Mode.SERVER && LANGUAGE.get().equals("zh_cn"), "exclusive server mode");
            Path legacy = Files.createDirectory(Path.of("legacy"));
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            digest.update(new byte[16]);
            String hash = Base64.getEncoder().encodeToString(new byte[16]) + ":" +
                    Base64.getEncoder().encodeToString(digest.digest("legacy".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            Files.writeString(legacy.resolve("xiyus_player_data.json"),
                    "{\"old\":{\"username\":\"old\",\"passwordHash\":\"" + hash + "\"}}");
            Files.writeString(legacy.resolve("xiyus_password_reset_requests.json"),
                    "{\"old\":{\"username\":\"old\",\"newPassword\":\"replacement\"}}");
            var imported = new PlayerDataManager(legacy);
            h.assertTrue(imported.loginPlayer("old", "legacy") &&
                    imported.getPlayerData("old").getPasswordHash().startsWith("pbkdf2:"), "legacy login upgrade");
            h.assertTrue(imported.approvePasswordReset("old") && imported.loginPlayer("old", "replacement"), "legacy reset");
            imported.close();
            Path dir = Files.createDirectory(Path.of("accounts"));
            var data = new PlayerDataManager(dir);
            UUID id = UUID.randomUUID();
            h.assertTrue(data.registerPlayer("Test", "password", id), "registration");
            h.assertTrue(!data.registerPlayer("TEST", "other", id), "duplicate");
            h.assertTrue(!data.loginPlayer("test", "wrong"), "wrong password");
            data.addPasswordResetRequest("Test", "reason", "new-secret", id);
            data.close();
            List<String> targets = new ArrayList<>(List.of("JSON", "JSON", "SQLITE", "JSON"));
            if (System.getenv("XIYUSLOGIN_TEST_MYSQL_URL") != null) {
                update(Map.of("mysqlUrl", System.getenv("XIYUSLOGIN_TEST_MYSQL_URL"),
                        "mysqlUser", System.getenv("XIYUSLOGIN_TEST_MYSQL_USER")));
                targets.addAll(List.of("MYSQL", "MYSQL", "SQLITE", "MYSQL"));
            }
            for (String storage : targets) {
                update(Map.of("storage", storage));
                data = new PlayerDataManager(dir);
                h.assertTrue(data.getPasswordResetRequests().size() == 1, "duplicate or lost reset");
                h.assertTrue(data.loginPlayer("TEST", "password"), "lost account");
                data.close();
                String file = Files.readString(dir.resolve("xiyuslogin-accounts.json"));
                h.assertTrue(!file.contains("new-secret") && file.contains("\"revision\":3"), "migration rewrote records");
            }
            data = new PlayerDataManager(dir);
            h.assertTrue(data.approvePasswordReset("Test") && !data.approvePasswordReset("Test"), "approval replay");
            data.close();
            update(Map.of("storage", "SQLITE", "mode", "SERVER", "language", "en_us"));
            reload();
            data = new PlayerDataManager(dir);
            h.assertTrue(data.loginPlayer("test", "new-secret") && !data.loginPlayer("test", "password"), "stale password");
            h.assertTrue(data.getPasswordResetRequests().isEmpty(), "resurrected request");
            data.close();
            h.assertTrue(LoginText.text("passwordTooShort", "min", 6).contains("6 characters"), "language");
            update(Map.of("mode", "PACK"));
            h.assertTrue(LoginText.component("loginSuccess").getContents() instanceof
                    net.minecraft.network.chat.contents.TranslatableContents, "pack mode");
            var dispatcher = new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
            AdminCommands.register(dispatcher);
            AuthCommands.register(dispatcher);
            h.assertTrue(dispatcher.findNode(List.of("xiyuslogin", "config", "mirror", "GITEE")) != null, "command");
            var player = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
            var menu = new Settings.Menu(1, player.getInventory());
            h.assertTrue(menu.getRowCount() == 6 && !menu.getSlot(10).getItem().isEmpty(), "menu");
            h.assertTrue(menu.quickMoveStack(player, 10).isEmpty(), "shift-click");
            menu.clicked(10, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
            h.assertTrue(MODE.get() == Mode.PACK && !menu.getSlot(10).getItem().isEmpty(), "unauthorized click");
            Path other = Files.createDirectory(Path.of("conflict"));
            update(Map.of("storage", "JSON"));
            new PlayerDataManager(other).close();
            Files.copy(dir.resolve("xiyuslogin.db"), other.resolve("xiyuslogin.db"));
            update(Map.of("storage", "SQLITE"));
            try {
                new PlayerDataManager(other).close();
                h.fail("Foreign database overwritten");
            } catch (IllegalStateException expected) {
                h.assertTrue(expected.getCause().getMessage().contains("Conflicting"), "wrong failure");
            }
            System.out.println("XiyusLogin GameTest completed");
            h.succeed();
        } catch (Exception ex) {
            ex.printStackTrace();
            h.fail(ex.toString());
        }
    }
}
