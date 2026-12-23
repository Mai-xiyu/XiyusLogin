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
        Path folder = Path.of("worlds/test/datapacks/xiyuslogin");
        String test = "data/xiyuslogin/test_instance/auth.json";
        Files.createDirectories(folder.resolve(test).getParent());
        try (var metadata = LoginGameTests.class.getResourceAsStream("/test-pack.mcmeta");
             var definition = LoginGameTests.class.getResourceAsStream("/" + test)) {
            Files.copy(metadata, folder.resolve("pack.mcmeta"));
            Files.copy(definition, folder.resolve(test));
        }
        var packs = ServerPacksSource.createPackRepository(access);
        GameTestTicker.SINGLETON.startTicking();
        MinecraftServer.spin(thread -> GameTestServer.create(thread, access, packs,
                Optional.of("xiyuslogin:auth"), false));
    }

    public static void register() {
        net.minecraft.core.Registry.register(net.minecraft.core.registries.BuiltInRegistries.TEST_FUNCTION,
                "xiyuslogin:auth", (java.util.function.Consumer<GameTestHelper>) LoginGameTests::verify);
    }

    private static void check(GameTestHelper h, boolean ok, String message) {
        h.assertTrue(ok, net.minecraft.network.chat.Component.literal(message));
    }

    private static void verify(GameTestHelper h) {
        var chunk = new net.minecraft.world.level.ChunkPos(0, 0);
        var level = h.getLevel();
        // Keep the mock spawn ticking independently of the randomized GameTest location.
        level.getChunkSource().addTicketWithRadius(net.minecraft.server.level.TicketType.FORCED, chunk, 4);
        net.minecraft.world.level.ChunkPos.rangeClosed(chunk, 1).forEach(pos -> {
            level.getChunk(pos.x, pos.z);
        });
        waitForSpawn(h, chunk);
    }

    private static void waitForSpawn(GameTestHelper h, net.minecraft.world.level.ChunkPos chunk) {
        // PlayerList waits for the surrounding 3x3 entity sections during player placement.
        if (net.minecraft.world.level.ChunkPos.rangeClosed(chunk, 1).allMatch(h.getLevel()::areEntitiesActuallyLoadedAndTicking)) {
            runChecks(h);
        } else {
            h.runAfterDelay(2, () -> waitForSpawn(h, chunk));
        }
    }

    private static void runChecks(GameTestHelper h) {
        try {
            var server = h.getLevel().getServer();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                    "xiyuslogin config protectUnauthenticatedPlayers false");
            check(h, !PROTECT_UNAUTHENTICATED_PLAYERS.get(), "Commands mixin");
            reload();
            LoginText.load();
            check(h, STORAGE.get() == Storage.SQLITE && MODE.get() == Mode.ASK, "defaults");
            check(h, Settings.panel().getSiblings().stream().anyMatch(part ->
                    part.getStyle().getClickEvent() != null), "missing chat actions");
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "xiyuslogin config mirror GITEE");
            check(h, MODE.get() == Mode.PACK && MIRROR.get() == Mirror.GITEE, "pack selection");
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "xiyuslogin config language zh_cn");
            check(h, MODE.get() == Mode.SERVER && LANGUAGE.get().equals("zh_cn"), "exclusive server mode");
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
            check(h, imported.loginPlayer("old", "legacy") &&
                    imported.getPlayerData("old").getPasswordHash().startsWith("pbkdf2:"), "legacy login upgrade");
            check(h, imported.approvePasswordReset("old") && imported.loginPlayer("old", "replacement"), "legacy reset");
            imported.close();
            Path dir = Files.createDirectory(Path.of("accounts"));
            var data = new PlayerDataManager(dir);
            UUID id = UUID.randomUUID();
            check(h, data.registerPlayer("Test", "password", id), "registration");
            check(h, !data.registerPlayer("TEST", "other", id), "duplicate");
            check(h, !data.loginPlayer("test", "wrong"), "wrong password");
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
                check(h, data.getPasswordResetRequests().size() == 1, "duplicate or lost reset");
                check(h, data.loginPlayer("TEST", "password"), "lost account");
                data.close();
                String file = Files.readString(dir.resolve("xiyuslogin-accounts.json"));
                check(h, !file.contains("new-secret") && file.contains("\"revision\":3"), "migration rewrote records");
            }
            data = new PlayerDataManager(dir);
            check(h, data.approvePasswordReset("Test") && !data.approvePasswordReset("Test"), "approval replay");
            data.close();
            update(Map.of("storage", "SQLITE", "mode", "SERVER", "language", "en_us"));
            reload();
            data = new PlayerDataManager(dir);
            check(h, data.loginPlayer("test", "new-secret") && !data.loginPlayer("test", "password"), "stale password");
            check(h, data.getPasswordResetRequests().isEmpty(), "resurrected request");
            data.close();
            check(h, LoginText.text("passwordTooShort", "min", 6).contains("6 characters"), "language");
            update(Map.of("mode", "PACK"));
            check(h, LoginText.component("loginSuccess").getContents() instanceof
                    net.minecraft.network.chat.contents.TranslatableContents, "pack mode");
            var dispatcher = new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
            AdminCommands.register(dispatcher);
            AuthCommands.register(dispatcher);
            check(h, dispatcher.findNode(List.of("xiyuslogin", "config", "mirror", "GITEE")) != null, "command");
            var player = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
            var menu = new Settings.Menu(1, player.getInventory());
            check(h, menu.getRowCount() == 6 && !menu.getSlot(10).getItem().isEmpty(), "menu");
            check(h, menu.quickMoveStack(player, 10).isEmpty(), "shift-click");
            menu.clicked(10, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
            check(h, MODE.get() == Mode.PACK && !menu.getSlot(10).getItem().isEmpty(), "unauthorized click");
            Path other = Files.createDirectory(Path.of("conflict"));
            update(Map.of("storage", "JSON"));
            new PlayerDataManager(other).close();
            Files.copy(dir.resolve("xiyuslogin.db"), other.resolve("xiyuslogin.db"));
            update(Map.of("storage", "SQLITE"));
            try {
                new PlayerDataManager(other).close();
                h.fail(net.minecraft.network.chat.Component.literal("Foreign database overwritten"));
            } catch (IllegalStateException expected) {
                check(h, expected.getCause().getMessage().contains("Conflicting"), "wrong failure");
            }
            update(Map.of("mode", "ASK", "storage", "SQLITE"));
            var auth = org.xiyu.yee.xiyuslogin.manager.AuthManager.getInstance();
            auth.initialize(server);
            // Place both mock players in the prepared spawn chunk.
            h.getLevel().setDefaultSpawnPos(new net.minecraft.world.level.ChunkPos(0, 0).getMiddleBlockPosition(65), 0);
            h.getLevel().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_SPAWN_RADIUS).set(0, server);
            var guest = h.makeMockServerPlayerInLevel();
            check(h, org.xiyu.yee.xiyuslogin.manager.FreezeManager.isFrozen(guest.getUUID()), "join freeze");
            var profile = new com.mojang.authlib.GameProfile(UUID.randomUUID(), "LoginTarget");
            var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false);
            var target = new net.minecraft.server.level.ServerPlayer(server, h.getLevel(), profile, cookie.clientInformation());
            var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
            var channel = new io.netty.channel.embedded.EmbeddedChannel(connection);
            server.getPlayerList().placeNewPlayer(connection, target, cookie);
            String force = "xiyuslogin forceauth LoginTarget";
            auth.setPlayerAuthenticated(guest.getUUID(), true);
            auth.getFreezeManager().unfreezePlayer(guest.getUUID());
            server.getCommands().performPrefixedCommand(guest.createCommandSourceStack(), force);
            check(h, !auth.isAuthenticated(target.getUUID()), "non-operator forceauth");
            auth.setPlayerAuthenticated(guest.getUUID(), false);
            auth.getFreezeManager().freezePlayer(guest.getUUID());
            server.getPlayerList().getOps().add(new net.minecraft.server.players.ServerOpListEntry(
                    guest.getGameProfile(), 4, false));
            server.getCommands().performPrefixedCommand(guest.createCommandSourceStack(), "xiyuslogin config language en_us");
            check(h, MODE.get() == Mode.ASK, "frozen OP changed language");
            server.getCommands().performPrefixedCommand(guest.createCommandSourceStack(), "xiyuslogin forceauth @s");
            server.getCommands().performPrefixedCommand(guest.createCommandSourceStack(), force);
            check(h, !auth.isAuthenticated(guest.getUUID()) && !auth.isAuthenticated(target.getUUID()),
                    "unauthenticated OP forceauth");
            auth.getFreezeManager().unfreezePlayer(guest.getUUID());
            dispatcher.execute("xiyuslogin forceauth @s", guest.createCommandSourceStack());
            server.getCommands().performPrefixedCommand(guest.createCommandSourceStack(), "xiyuslogin forceauth @s");
            check(h, !auth.isAuthenticated(guest.getUUID()), "forceauth must require authentication even outside freeze");
            auth.getFreezeManager().freezePlayer(guest.getUUID());
            server.getCommands().performPrefixedCommand(guest.createCommandSourceStack(), "register sample12 sample12");
            check(h, auth.isAuthenticated(guest.getUUID()) &&
                    !org.xiyu.yee.xiyuslogin.manager.FreezeManager.isFrozen(guest.getUUID()), "registration unfreeze");
            server.getCommands().performPrefixedCommand(guest.createCommandSourceStack(), force);
            check(h, auth.isAuthenticated(target.getUUID()) &&
                    !org.xiyu.yee.xiyuslogin.manager.FreezeManager.isFrozen(target.getUUID()), "authenticated OP forceauth");
            auth.setPlayerAuthenticated(target.getUUID(), false);
            auth.getFreezeManager().freezePlayer(target.getUUID());
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), force);
            check(h, auth.isAuthenticated(target.getUUID()), "console forceauth");
            server.getPlayerList().remove(target);
            channel.finishAndReleaseAll();
            Settings.prompt(guest);
            server.getCommands().performPrefixedCommand(guest.createCommandSourceStack(), "xiyuslogin config gui");
            check(h, guest.containerMenu instanceof Settings.Menu, "OP menu");
            guest.containerMenu.clicked(12, 0, net.minecraft.world.inventory.ClickType.PICKUP, guest);
            reload();
            check(h, MODE.get() == Mode.SERVER && LANGUAGE.get().equals("en_us"), "OP menu click");
            server.getCommands().performPrefixedCommand(guest.createCommandSourceStack(), "xiyuslogin config mirror GITHUB");
            check(h, MODE.get() == Mode.PACK && MIRROR.get() == Mirror.GITHUB, "push pack to connected player");
            server.getCommands().performPrefixedCommand(guest.createCommandSourceStack(), "xiyuslogin config language zh_cn");
            check(h, MODE.get() == Mode.SERVER, "remove pack from connected player");
            auth.setPlayerAuthenticated(guest.getUUID(), false);
            auth.getFreezeManager().freezePlayer(guest.getUUID());
            check(h, !auth.loginPlayer(guest, "incorrect") && !auth.isAuthenticated(guest.getUUID()), "bad login");
            check(h, auth.loginPlayer(guest, "sample12") && auth.isAuthenticated(guest.getUUID()), "valid login");
            server.getPlayerList().remove(guest);
            check(h, !auth.isAuthenticated(guest.getUUID()), "leave clears session");
            System.out.println("XiyusLogin GameTest completed");
            h.succeed();
        } catch (Exception ex) {
            ex.printStackTrace();
            h.fail(net.minecraft.network.chat.Component.literal(ex.toString()));
        }
    }
}
