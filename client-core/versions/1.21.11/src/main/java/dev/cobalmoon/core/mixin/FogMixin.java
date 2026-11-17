/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.cobalmoon.core.modules.VisualModules;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No fog: adjusts the computed fog right before it is uploaded (1.21.11). */
@Mixin(value = FogRenderer.class, priority = 1100)
abstract class FogMixin {
    @Inject(method = "setupFog", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/fog/FogRenderer;updateBuffer(Ljava/nio/ByteBuffer;ILorg/joml/Vector4f;FFFFFF)V"))
    private void cobalmoon$noFog(CallbackInfoReturnable<?> cir, @Local FogData fog) {
        VisualModules.NoFog.apply(fog);
        dev.cobalmoon.core.atmosphere.Atmosphere.applyFog(fog);
    }

    /** Atmosphere: the horizon (fog) colour of the chosen sky in open air; water, lava and powder snow keep theirs. */
    @Inject(method = "computeFogColor", at = @At("RETURN"))
    private void cobalmoon$fogTint(net.minecraft.client.Camera camera, float partialTick, net.minecraft.client.multiplayer.ClientLevel level,
                                   int renderDistance, float darken, CallbackInfoReturnable<org.joml.Vector4f> cir) {
        org.joml.Vector4f out = cir.getReturnValue();
        if (out == null || dev.cobalmoon.core.atmosphere.Atmosphere.active() == null
                || camera.getFluidInCamera() != net.minecraft.world.level.material.FogType.NONE) return;
        int rgb = dev.cobalmoon.core.atmosphere.Atmosphere.fogColor(
                (Math.round(Math.max(0, Math.min(1, out.x)) * 255) << 16) | (Math.round(Math.max(0, Math.min(1, out.y)) * 255) << 8)
                        | Math.round(Math.max(0, Math.min(1, out.z)) * 255));
        out.set((rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f, out.w);
    }
}
