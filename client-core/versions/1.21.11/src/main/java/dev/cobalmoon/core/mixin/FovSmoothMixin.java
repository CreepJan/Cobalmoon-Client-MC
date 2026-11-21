/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.FovChanger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** FOV Changer (1.21.11): how quickly the FOV eases to its new value each tick (Minecraft: half the way). */
@Mixin(value = net.minecraft.client.renderer.GameRenderer.class, priority = 1100)
abstract class FovSmoothMixin {
    @ModifyConstant(method = "tickFov", constant = @Constant(floatValue = 0.5f))
    private float cobalmoon$smoothing(float vanilla) {
        return FovChanger.smoothing(vanilla);
    }
}
