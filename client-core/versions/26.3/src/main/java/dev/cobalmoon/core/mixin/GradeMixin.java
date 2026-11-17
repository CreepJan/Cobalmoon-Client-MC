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
 * World colours (26.x): the game keeps a list of post effects to apply each frame; the colour grade is in it
 * only while some value differs from neutral, so it costs nothing otherwise.
 */
@Mixin(value = GameRenderer.class, priority = 1100)
abstract class GradeMixin {
    @Inject(method = "extract", at = @At("HEAD"))
    private void cobalmoon$grade(DeltaTracker delta, boolean renderLevel, CallbackInfo ci) {
        var requested = ((GameRenderer) (Object) this).getRequestedPostEffects();
        boolean want = ColorGrade.update();
        boolean has = requested.contains(ColorGrade.EFFECT);
        if (want && !has) requested.add(ColorGrade.EFFECT);
        else if (!want && has) requested.remove(ColorGrade.EFFECT);
    }
}
