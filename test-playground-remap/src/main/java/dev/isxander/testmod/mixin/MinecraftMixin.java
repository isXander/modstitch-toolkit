package dev.isxander.testmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.isxander.testmod.TestCommon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Shadow
    private int rightClickDelay;

    @Shadow
    public abstract boolean isPaused();

    @Inject(method = "tick", at = @At("TAIL"))
    private void testmod$onTick(CallbackInfo ci) {
        if (!this.isPaused()) TestCommon.pass("main mixin");
        TestCommon.onTick((Minecraft) (Object) this, this.rightClickDelay);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;tick(Z)V"))
    private void testmod$wrapGuiTick(Gui gui, boolean paused, Operation<Void> original) {
        TestCommon.pass("main mixinextras");
        original.call(gui, paused);
    }
}
