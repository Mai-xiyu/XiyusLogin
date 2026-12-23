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

@Mixin(net.minecraft.server.level.ServerPlayer.class)
abstract class ServerPlayerMixin {
    @Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
    private void xiyuslogin$protect(CallbackInfoReturnable<Boolean> ci) {
        ServerPlayer player = (ServerPlayer)(Object)this;
        if (XiyusLoginConfig.PROTECT_UNAUTHENTICATED_PLAYERS.get() && FreezeManager.isFrozen(player.getUUID()))
            ci.setReturnValue(false);
    }
}
