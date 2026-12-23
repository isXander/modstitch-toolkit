package dev.isxander.testmod.neoforge.mixin;

import dev.isxander.testmod.TestCommon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Screen.class)
abstract class ScreenMixin {
    @Shadow
    protected Font font;

    @Inject(method = "init(Lnet/minecraft/client/Minecraft;II)V", at = @At("TAIL"))
    private void testmod$onInit(Minecraft minecraft, int width, int height, CallbackInfo ci) {
        if (this.font == minecraft.font) TestCommon.pass("loader mixin");
    }
}
