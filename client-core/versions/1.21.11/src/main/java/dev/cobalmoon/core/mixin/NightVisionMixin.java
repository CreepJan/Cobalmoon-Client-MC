/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.CustomBrightness;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Custom Brightness (1.21.11): visual night vision = the lightmap's NightVisionFactor (its 4th uniform) only; no
 * effect is given to the player.
 */
@Mixin(value = LightTexture.class, priority = 1100)
abstract class NightVisionMixin {
    @ModifyArg(method = "updateLightTexture", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/buffers/Std140Builder;putFloat(F)Lcom/mojang/blaze3d/buffers/Std140Builder;", ordinal = 3))
    private float cobalmoon$nightVision(float factor) {
        return CustomBrightness.nightVision(factor);
    }
}
