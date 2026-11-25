/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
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

/** Atmosphere sky (26.x): custom layers in vanilla's sky pass, and the vanilla sun/moon hidden on request. */
@Mixin(value = SkyRenderer.class, priority = 1100)
abstract class SkyLayersMixin {
    /** Textures and buffers are made before the sky pass opens (no uploads are allowed inside it). */
    @Inject(method = "render", at = @At("HEAD"))
    private void cobalmoon$prepare(com.mojang.renderpearl.api.buffers.GpuBufferSlice fog,
                                   net.minecraft.client.renderer.state.level.SkyRenderState state, CallbackInfo ci) {
        if (SkyPainter.wantsLayers(AtmosphereState.current())) SkyDraw.prepare();
    }

    @Inject(method = "renderSunMoonAndStars", at = @At("TAIL"))
    private void cobalmoon$layers(RenderPass pass, PoseStack pose, float sunAngle, float moonAngle, float starAngle,
                                  MoonPhase phase, float rainBrightness, float starBrightness, CallbackInfo ci) {
        Atmosphere.observeSun(sunAngle); // the clock Custom Skies' "when" follows
        if (SkyPainter.wantsLayers(AtmosphereState.Dim.OVERWORLD)) SkyPainter.paint(new SkyDraw(pass), AtmosphereState.Dim.OVERWORLD);
    }

    @Inject(method = "renderEndSky", at = @At("TAIL"))
    private void cobalmoon$endLayers(RenderPass pass, CallbackInfo ci) {
        if (SkyPainter.wantsLayers(AtmosphereState.Dim.END)) SkyPainter.paint(new SkyDraw(pass), AtmosphereState.Dim.END);
    }

    @Inject(method = "renderSun", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$sun(RenderPass pass, float alpha, PoseStack pose, CallbackInfo ci) {
        if (Atmosphere.hideSun()) ci.cancel();
    }

    @Inject(method = "renderMoon", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$moon(RenderPass pass, MoonPhase phase, float alpha, PoseStack pose, CallbackInfo ci) {
        if (Atmosphere.hideVanillaMoon()) ci.cancel();
    }
}
