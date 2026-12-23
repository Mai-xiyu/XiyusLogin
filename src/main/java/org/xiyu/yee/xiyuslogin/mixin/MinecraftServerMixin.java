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

@Mixin(net.minecraft.server.MinecraftServer.class)
abstract class MinecraftServerMixin {
    @Inject(method = "stopServer", at = @At("HEAD"))
    private void xiyuslogin$stop(CallbackInfo ci) {
        var data = AuthManager.getInstance().getPlayerDataManager();
        if (data != null) {
            FreezeManager.getInstance().shutdown();
            data.close();
        }
    }
}
