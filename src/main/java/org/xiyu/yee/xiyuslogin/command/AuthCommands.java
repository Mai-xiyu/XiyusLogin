package org.xiyu.yee.xiyuslogin.command;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.arguments.StringArgument;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import org.xiyu.yee.xiyuslogin.config.AuthCommandConfig;
import org.xiyu.yee.xiyuslogin.manager.AuthManager;

public class AuthCommands {

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        for (String command : AuthCommandConfig.getLoginCommands()) {
            dispatcher.register(loginCommand(command));
        }

        for (String command : AuthCommandConfig.getRegisterCommands()) {
            dispatcher.register(registerCommand(command));
        }

        dispatcher.register(Commands.literal("psforget")
                .then(Commands.argument("reason", StringArgument.string())
                        .then(Commands.argument("newPassword", StringArgument.string())
                                .executes(AuthCommands::passwordForget))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> loginCommand(String command) {
        return Commands.literal(command)
                .then(Commands.argument("password", StringArgument.string())
                        .executes(AuthCommands::login));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> registerCommand(String command) {
        return Commands.literal(command)
                .then(Commands.argument("password", StringArgument.string())
                        .then(Commands.argument("confirmPassword", StringArgument.string())
                                .executes(AuthCommands::register)));
    }

    private static int login(CommandContext<CommandSourceStack> context) {
        if (!(context.getSource().getEntity() instanceof ServerPlayer player)
                || !AuthManager.getInstance().acceptAttempt(player)) {
            return 0;
        }

        String password = StringArgument.getString(context, "password");
        AuthManager.getInstance().loginPlayer(player, password);
        return 1;
    }

    private static int register(CommandContext<CommandSourceStack> context) {
        if (!(context.getSource().getEntity() instanceof ServerPlayer player)
                || !AuthManager.getInstance().acceptAttempt(player)) {
            return 0;
        }

        String password = StringArgument.getString(context, "password");
        String confirmPassword = StringArgument.getString(context, "confirmPassword");

        AuthManager.getInstance().registerPlayer(player, password, confirmPassword);
        return 1;
    }

    private static int passwordForget(CommandContext<CommandSourceStack> context) {
        if (!(context.getSource().getEntity() instanceof ServerPlayer player)
                || !AuthManager.getInstance().acceptAttempt(player)) {
            return 0;
        }

        String reason = StringArgument.getString(context, "reason");
        String newPassword = StringArgument.getString(context, "newPassword");

        AuthManager.getInstance().submitPasswordResetRequest(player, reason, newPassword);
        return 1;
    }
}
