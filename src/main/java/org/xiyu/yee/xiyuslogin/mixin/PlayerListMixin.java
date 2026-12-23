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

@Mixin(net.minecraft.server.players.PlayerList.class)
abstract class PlayerListMixin {
    @Inject(method = "placeNewPlayer", at = @At("TAIL"))
    private void xiyuslogin$join(net.minecraft.network.Connection connection, ServerPlayer player,
            net.minecraft.server.network.CommonListenerCookie cookie, CallbackInfo ci) {
        Settings.push(player);
        AuthManager.getInstance().handlePlayerJoin(player);
    }

    @Inject(method = "remove", at = @At("HEAD"))
    private void xiyuslogin$leave(ServerPlayer player, CallbackInfo ci) {
        Settings.leave(player);
        AuthManager.getInstance().handlePlayerLeave(player);
    }
}
