/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.VisualRatio;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Visual Ratio (1.21.11): the world's projection matrix is built here (also used for culling and for projecting
 * points to the screen); its aspect becomes the chosen ratio.
 */
@Mixin(value = GameRenderer.class, priority = 1100)
abstract class VisualRatioMixin {
    @ModifyArg(method = "getProjectionMatrix", at = @At(value = "INVOKE",
            target = "Lorg/joml/Matrix4f;perspective(FFFF)Lorg/joml/Matrix4f;"), index = 1)
    private float cobalmoon$worldAspect(float aspect) {
        return VisualRatio.aspect(aspect);
    }
}
