/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.VisualModules;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No fog: adjusts the fog data right before it is uploaded (26.x: public updateBuffer(FogData)). */
@Mixin(value = FogRenderer.class, priority = 1100)
abstract class FogMixin {
    @Inject(method = "updateBuffer(Lnet/minecraft/client/renderer/fog/FogData;)V", at = @At("HEAD"))
    private void cobalmoon$noFog(FogData fog, CallbackInfo ci) {
        VisualModules.NoFog.apply(fog);
        dev.cobalmoon.core.atmosphere.Atmosphere.applyFog(fog);
    }

    /** Atmosphere: the horizon (fog) colour of the chosen sky in open air; water, lava and powder snow keep theirs. */
    @Inject(method = "computeFogColor", at = @At("RETURN"))
    private void cobalmoon$fogTint(net.minecraft.client.Camera camera, float partialTick, net.minecraft.client.multiplayer.ClientLevel level,
                                   int renderDistance, float darken, org.joml.Vector4f out, CallbackInfo ci) {
        if (dev.cobalmoon.core.atmosphere.Atmosphere.active() == null
                || camera.getFluidInCamera() != net.minecraft.world.level.material.FogType.NONE) return;
        int rgb = dev.cobalmoon.core.atmosphere.Atmosphere.fogColor(
                (Math.round(Math.max(0, Math.min(1, out.x)) * 255) << 16) | (Math.round(Math.max(0, Math.min(1, out.y)) * 255) << 8)
                        | Math.round(Math.max(0, Math.min(1, out.z)) * 255));
        out.set((rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f, out.w);
    }
}
