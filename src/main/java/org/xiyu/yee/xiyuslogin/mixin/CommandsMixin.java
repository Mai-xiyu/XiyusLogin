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
    @Inject(method = "<init>", at = @At("RETURN"))
    private void xiyuslogin$register(CallbackInfo ci) {
        var dispatcher = ((net.minecraft.commands.Commands)(Object)this).getDispatcher();
        AuthCommands.register(dispatcher);
        AdminCommands.register(dispatcher);
    }

    @Inject(method = "performCommand", at = @At("HEAD"), cancellable = true)
    private void xiyuslogin$check(com.mojang.brigadier.ParseResults<net.minecraft.commands.CommandSourceStack> results,
            String input, CallbackInfo ci) {
        if (results.getContext().getSource().getEntity() instanceof ServerPlayer player
                && !AuthManager.getInstance().isAuthenticated(player.getUUID())
                && !AuthCommandConfig.isAllowedFrozenCommand(results.getReader().getString().trim().split("\\s+", 2)[0])) {
            ci.cancel();
            player.sendSystemMessage(LoginText.component(XiyusLoginLanguageConfig.FROZEN_COMMAND_BLOCKED));
        }
    }
}
