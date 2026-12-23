package org.xiyu.yee.xiyuslogin.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.*;
import org.xiyu.yee.xiyuslogin.manager.*;
import org.xiyu.yee.xiyuslogin.command.*;
import org.xiyu.yee.xiyuslogin.config.*;

@Mixin(net.minecraft.commands.Commands.class)
abstract class CommandsMixin {
    @Inject(method = "registerVanillaCommands", at = @At("RETURN"))
    private static void xiyuslogin$register(
            com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher,
            net.minecraft.commands.Commands.CommandSelection selection,
            net.minecraft.commands.CommandBuildContext context, CallbackInfo ci) {
        AuthCommands.register(dispatcher);
        AdminCommands.register(dispatcher);
    }

    @Inject(method = "performCommand", at = @At("HEAD"), cancellable = true)
    private static void xiyuslogin$check(net.minecraft.commands.CommandSourceStack source,
            net.minecraft.commands.ParseBox.Result results, String input, CallbackInfo ci) {
        if (source.getEntity() instanceof ServerPlayer player
                && !AuthManager.getInstance().isAuthenticated(player.getUUID())
                && !AuthCommandConfig.isAllowedFrozenCommand(results.commandString().trim().split("\\s+", 2)[0])) {
            ci.cancel();
            player.sendSystemMessage(LoginText.component(XiyusLoginLanguageConfig.FROZEN_COMMAND_BLOCKED));
        }
    }
}
