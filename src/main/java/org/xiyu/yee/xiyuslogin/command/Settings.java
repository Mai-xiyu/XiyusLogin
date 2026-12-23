package org.xiyu.yee.xiyuslogin.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.*;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import org.xiyu.yee.xiyuslogin.config.LoginText;
import org.xiyu.yee.xiyuslogin.config.XiyusLoginConfig;
import org.xiyu.yee.xiyuslogin.manager.AuthManager;

import java.util.*;
import static org.xiyu.yee.xiyuslogin.config.XiyusLoginConfig.*;

public final class Settings {
    private static final UUID PACK = UUID.fromString("3c587deb-5528-4937-ba46-0c214796daaa");
    private static final String HASH = "5202410f05fcb8ef6d64a23a591ca8867729af11";
    private static UUID pending;

    private record Button(int slot, Item item, String key, String value, String label) {
        String command() { return key + " " + value; }
        MutableComponent title() {
            if (key.equals("language")) return Component.literal(label);
            if (key.equals("mirror")) return LoginText.component("pack").append(" / " + value);
            return LoginText.component(label).append(" / " + value);
        }
    }

    private static List<Button> buttons() {
        return List.of(
                new Button(10, Items.BOOK, "language", "zh_cn", "简体中文"),
                new Button(12, Items.WRITABLE_BOOK, "language", "en_us", "English"),
                new Button(14, Items.MAP, "mirror", "GITHUB", "pack"),
                new Button(16, Items.COMPASS, "mirror", "GITEE", "pack"),
                new Button(20, Items.CHEST, "storage", "SQLITE", "storage"),
                new Button(22, Items.PAPER, "storage", "JSON", "storage"),
                new Button(24, Items.ENDER_CHEST, "storage", "MYSQL", "storage"),
                toggle(29, Items.SHIELD, PROTECT_UNAUTHENTICATED_PLAYERS, "protect"),
                toggle(31, Items.FEATHER, LEGALIZE_UNAUTHENTICATED_FLOATING, "floating"),
                toggle(33, Items.CLOCK, ENABLE_IP_SESSION, "session"));
    }

    private static Button toggle(int slot, Item item, Option<Boolean> option, String label) {
        return new Button(slot, item, option.key(), String.valueOf(!option.get()), label);
    }

    public static void push(ServerPlayer player) {
        if (MODE.get() != Mode.PACK) return;
        String host = MIRROR.get() == Mirror.GITHUB ? "https://github.com/Mai-xiyu/XiyusLogin"
                : "https://gitee.com/mai_xiyu/xiyuslogin-lang";
        player.connection.send(new ClientboundResourcePackPushPacket(PACK,
                host + "/releases/download/lang-v1/xiyuslogin-lang.zip", HASH, false, Optional.empty()));
    }

    public static void prompt(ServerPlayer player) {
        if (MODE.get() == Mode.ASK && pending == null && allowed(player)) {
            pending = player.getUUID();
            chat(player.createCommandSourceStack());
        }
    }

    public static void leave(ServerPlayer player) {
        if (player.getUUID().equals(pending)) pending = null;
    }

    private static boolean allowed(ServerPlayer p) {
        return p.createCommandSourceStack().permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_OWNER) && AuthManager.getInstance().isAuthenticated(p.getUUID());
    }

    public static LiteralArgumentBuilder<CommandSourceStack> commands() {
        var root = Commands.literal("config").requires(s -> !(s.getEntity() instanceof ServerPlayer p) || allowed(p))
                .executes(ctx -> chat(ctx.getSource()))
                .then(Commands.literal("gui").executes(ctx -> {
                    var p = ctx.getSource().getPlayerOrException();
                    p.openMenu(new SimpleMenuProvider((id, inventory, owner) -> new Menu(id, inventory),
                            LoginText.component("settings")));
                    return 1;
                }));
        for (Button b : buttons()) {
            var key = Commands.literal(b.key);
            for (String v : List.of("true", "false").contains(b.value) ? List.of("true", "false") : List.of(b.value)) {
                key.then(Commands.literal(v).executes(ctx -> apply(ctx.getSource(), b.key, v)));
            }
            root.then(key);
        }
        return root;
    }

    private static int apply(CommandSourceStack source, String key, String value) {
        Map<String, Object> changes = new HashMap<>();
        changes.put(key, switch (value) {
            case "true", "false" -> Boolean.valueOf(value);
            default -> value;
        });
        if (key.equals("language")) changes.put("mode", "SERVER");
        if (key.equals("mirror")) changes.put("mode", "PACK");
        XiyusLoginConfig.update(changes);
        if (changes.containsKey("mode")) {
            pending = null;
            for (ServerPlayer player : source.getServer().getPlayerList().getPlayers()) {
                if (MODE.get() == Mode.PACK) push(player);
                else player.connection.send(new net.minecraft.network.protocol.common.ClientboundResourcePackPopPacket(Optional.of(PACK)));
            }
        }
        source.sendSuccess(() -> LoginText.component("saved"), false);
        return 1;
    }

    private static MutableComponent link(Component label, String command) {
        return Component.literal(" [").append(label).append("]").withStyle(style -> style
                .withColor(0x55ffff).withClickEvent(new ClickEvent.RunCommand("/xiyuslogin config " + command)));
    }

    private static int chat(CommandSourceStack source) {
        var line = panel();
        source.sendSuccess(() -> line, false);
        return 1;
    }

    static MutableComponent panel() {
        var line = LoginText.component("settings").append(" / " + MODE.get() + " / " + STORAGE.get());
        for (Button b : buttons()) line.append("\n").append(link(b.title(), b.command()));
        line.append("\n").append(link(LoginText.component("menu"), "gui"));
        return line;
    }

    static final class Menu extends ChestMenu {
        private final List<Button> actions = buttons();

        Menu(int id, Inventory inventory) {
            super(MenuType.GENERIC_9x6, id, inventory, new SimpleContainer(54), 6);
            for (Button b : actions) {
                ItemStack stack = new ItemStack(b.item);
                stack.set(DataComponents.CUSTOM_NAME, b.title());
                getSlot(b.slot).set(stack);
            }
        }

        @Override public ItemStack quickMoveStack(Player p, int slot) { return ItemStack.EMPTY; }

        @Override public void clicked(int slot, int button, ContainerInput type, Player p) {
            if (p instanceof ServerPlayer player && allowed(player) && type == ContainerInput.PICKUP && button == 0) {
                for (Button b : actions) {
                    if (b.slot == slot) {
                        player.closeContainer();
                        apply(player.createCommandSourceStack(), b.key, b.value);
                        return;
                    }
                }
            }
            broadcastFullState();
        }
    }
}
