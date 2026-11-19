/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.mojang.blaze3d.resource.CrossFrameResourcePool;
import dev.cobalmoon.core.atmosphere.ColorGrade;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelTargetBundle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * World colours (1.21.11): this version applies only one post effect (the spectator one), so the colour
 * grade runs its own chain right after the world is drawn and before the GUI, only while some value differs
 * from neutral.
 */
@Mixin(value = GameRenderer.class, priority = 1100)
abstract class GradeMixin {
    @Shadow @Final private CrossFrameResourcePool resourcePool;

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;doEntityOutline()V", shift = At.Shift.AFTER))
    private void cobalmoon$grade(DeltaTracker delta, boolean renderLevel, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        // motion blur first, then the colour grade on the result; each runs only while it does something
        if (dev.cobalmoon.core.modules.MotionBlur.update()) {
            var blur = mc.getShaderManager().getPostChain(dev.cobalmoon.core.modules.MotionBlur.EFFECT, LevelTargetBundle.MAIN_TARGETS);
            if (blur != null) blur.process(mc.getMainRenderTarget(), resourcePool);
        }
        if (!ColorGrade.update()) return;
        var chain = mc.getShaderManager().getPostChain(ColorGrade.EFFECT, LevelTargetBundle.MAIN_TARGETS);
        if (chain != null) chain.process(mc.getMainRenderTarget(), resourcePool);
    }
}
