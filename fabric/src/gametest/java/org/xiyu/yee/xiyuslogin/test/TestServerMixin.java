package org.xiyu.yee.xiyuslogin.test;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.xiyu.yee.xiyuslogin.command.LoginGameTests;

@Mixin(net.minecraft.server.Main.class)
abstract class TestServerMixin {
    @Inject(method = "main", at = @At("HEAD"), cancellable = true)
    private static void startTests(String[] args, CallbackInfo ci) throws Exception {
        ci.cancel();
        LoginGameTests.main(args);
    }
}
