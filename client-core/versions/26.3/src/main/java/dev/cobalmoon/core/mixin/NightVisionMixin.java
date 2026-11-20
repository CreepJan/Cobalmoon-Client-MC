/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.CustomBrightness;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Custom Brightness (26.x): visual night vision = the lightmap's night vision strength only; no effect is given. */
@Mixin(value = LightmapRenderStateExtractor.class, priority = 1100)
abstract class NightVisionMixin {
    @Inject(method = "extract", at = @At("TAIL"))
    private void cobalmoon$nightVision(LightmapRenderState state, float partialTick, CallbackInfo ci) {
        state.nightVisionEffectIntensity = CustomBrightness.nightVision(state.nightVisionEffectIntensity);
    }
}
