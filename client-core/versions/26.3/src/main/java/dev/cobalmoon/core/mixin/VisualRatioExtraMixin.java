/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.VisualRatio;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Visual Ratio (26.x): the camera's separate culling projection uses the same ratio as the picture. */
@Mixin(value = Camera.class, priority = 1100)
abstract class VisualRatioExtraMixin {
    @ModifyArg(method = "createProjectionMatrixForCulling", at = @At(value = "INVOKE",
            target = "Lorg/joml/Matrix4f;perspective(FFFFZ)Lorg/joml/Matrix4f;"), index = 1)
    private float cobalmoon$cullAspect(float aspect) {
        return VisualRatio.aspect(aspect);
    }
}
