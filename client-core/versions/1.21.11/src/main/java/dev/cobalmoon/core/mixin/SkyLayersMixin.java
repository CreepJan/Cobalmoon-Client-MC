/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.cobalmoon.core.atmosphere.Atmosphere;
import dev.cobalmoon.core.atmosphere.AtmosphereState;
import dev.cobalmoon.core.atmosphere.SkyPainter;
import dev.cobalmoon.core.compat.SkyDraw;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.world.level.MoonPhase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Atmosphere sky (1.21.11): custom layers after vanilla's sky bodies, and the vanilla sun/moon hidden on request. */
@Mixin(value = SkyRenderer.class, priority = 1100)
abstract class SkyLayersMixin {
    @Inject(method = "renderSunMoonAndStars", at = @At("TAIL"))
    private void cobalmoon$layers(PoseStack pose, float sunAngle, float moonAngle, float starAngle, MoonPhase phase,
                                  float rainBrightness, float starBrightness, CallbackInfo ci) {
        Atmosphere.observeSun(sunAngle); // the clock Custom Skies' "when" follows
        if (SkyPainter.wantsLayers(AtmosphereState.Dim.OVERWORLD)) SkyPainter.paint(SkyDraw.INSTANCE, AtmosphereState.Dim.OVERWORLD);
    }

    @Inject(method = "renderEndSky", at = @At("TAIL"))
    private void cobalmoon$endLayers(CallbackInfo ci) {
        if (SkyPainter.wantsLayers(AtmosphereState.Dim.END)) SkyPainter.paint(SkyDraw.INSTANCE, AtmosphereState.Dim.END);
    }

    @Inject(method = "renderSun", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$sun(float alpha, PoseStack pose, CallbackInfo ci) {
        if (Atmosphere.hideSun()) ci.cancel();
    }

    @Inject(method = "renderMoon", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$moon(MoonPhase phase, float alpha, PoseStack pose, CallbackInfo ci) {
        if (Atmosphere.hideVanillaMoon()) ci.cancel();
    }
}
