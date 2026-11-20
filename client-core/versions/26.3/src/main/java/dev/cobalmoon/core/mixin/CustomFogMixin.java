/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.CustomFog;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Custom Fog (26.x): distances before the fog buffer is written, colour after Minecraft (and Atmosphere) chose it. */
@Mixin(value = FogRenderer.class, priority = 1500)
abstract class CustomFogMixin {
    @Inject(method = "updateBuffer(Lnet/minecraft/client/renderer/fog/FogData;)V", at = @At("HEAD"))
    private void cobalmoon$customFog(FogData fog, CallbackInfo ci) {
        CustomFog.applyFog(fog);
    }

    @Inject(method = "computeFogColor", at = @At("RETURN"))
    private void cobalmoon$customFogColor(net.minecraft.client.Camera camera, float partialTick, net.minecraft.client.multiplayer.ClientLevel level,
                                          int renderDistance, float darken, org.joml.Vector4f out, CallbackInfo ci) {
        CustomFog.applyColor(out);
    }
}
