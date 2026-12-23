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

@Mixin(net.minecraft.server.dedicated.DedicatedServer.class)
abstract class DedicatedServerMixin {
    @Inject(method = "initServer", at = @At("RETURN"))
    private void xiyuslogin$start(CallbackInfoReturnable<Boolean> ci) {
        if (ci.getReturnValue()) {
            LoginText.load();
            AuthManager.getInstance().initialize((MinecraftServer)(Object)this);
        }
    }
}
