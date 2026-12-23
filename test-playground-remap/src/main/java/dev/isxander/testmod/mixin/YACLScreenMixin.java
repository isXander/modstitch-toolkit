package dev.isxander.testmod.mixin;

import dev.isxander.testmod.TestCommon;
import dev.isxander.yacl3.gui.YACLScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** {@code init} overrides a Minecraft method, so it can only be remapped if YACL is on the remap classpath. */
@Mixin(YACLScreen.class)
abstract class YACLScreenMixin {
    @Inject(method = "init", at = @At("HEAD"))
    private void testmod$onInit(CallbackInfo ci) {
        TestCommon.pass("mixin into mod");
    }
}
