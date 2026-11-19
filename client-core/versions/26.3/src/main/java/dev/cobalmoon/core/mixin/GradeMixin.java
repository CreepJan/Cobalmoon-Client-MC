/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.atmosphere.ColorGrade;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * World colours and motion blur (26.x): the game keeps a list of post effects to apply each frame; each of ours
 * is in it only while it does something, so it costs nothing otherwise.
 */
@Mixin(value = GameRenderer.class, priority = 1100)
abstract class GradeMixin {
    @Inject(method = "extract", at = @At("HEAD"))
    private void cobalmoon$grade(DeltaTracker delta, boolean renderLevel, CallbackInfo ci) {
        var requested = ((GameRenderer) (Object) this).getRequestedPostEffects();
        boolean blur = dev.cobalmoon.core.modules.MotionBlur.update();
        boolean want = ColorGrade.update();
        // ours are kept in a fixed order at the end: motion blur first, then the colour grade on the result
        requested.remove(dev.cobalmoon.core.modules.MotionBlur.EFFECT);
        requested.remove(ColorGrade.EFFECT);
        if (blur) requested.add(dev.cobalmoon.core.modules.MotionBlur.EFFECT);
        if (want) requested.add(ColorGrade.EFFECT);
    }
}
