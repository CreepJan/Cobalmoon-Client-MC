/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.cobalmoon.core.modules.VisualRatio;
import net.minecraft.client.renderer.Projection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Visual Ratio (26.x): every perspective projection (the camera's world view and the first-person hand) is set up
 * here from a width and height. The width is replaced so that width / height is the chosen ratio; a different value
 * marks the matrix for rebuilding, and the camera's cull frustum is built from the same matrix.
 */
@Mixin(value = Projection.class, priority = 1100)
abstract class VisualRatioMixin {
    @ModifyVariable(method = "setupPerspective", at = @At("HEAD"), argsOnly = true, ordinal = 3)
    private float cobalmoon$ratioWidth(float width, @Local(argsOnly = true, ordinal = 4) float height) {
        return VisualRatio.width(width, height);
    }
}
