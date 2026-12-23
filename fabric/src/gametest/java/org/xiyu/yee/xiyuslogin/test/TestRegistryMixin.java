package org.xiyu.yee.xiyuslogin.test;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.xiyu.yee.xiyuslogin.command.LoginGameTests;

@Mixin(net.minecraft.core.registries.BuiltInRegistries.class)
abstract class TestRegistryMixin {
    @Inject(method = "bootStrap", at = @At("HEAD"))
    private static void register(CallbackInfo ci) {
        LoginGameTests.register();
    }
}
