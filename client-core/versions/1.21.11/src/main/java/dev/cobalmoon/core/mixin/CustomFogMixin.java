/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.cobalmoon.core.modules.CustomFog;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Custom Fog (1.21.11): distances before the fog buffer is written, colour after Minecraft (and Atmosphere) chose it. */
@Mixin(value = FogRenderer.class, priority = 1500)
abstract class CustomFogMixin {
    @Inject(method = "setupFog", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/fog/FogRenderer;updateBuffer(Ljava/nio/ByteBuffer;ILorg/joml/Vector4f;FFFFFF)V"))
    private void cobalmoon$customFog(CallbackInfoReturnable<?> cir, @Local FogData fog) {
        CustomFog.applyFog(fog);
    }

    @Inject(method = "computeFogColor", at = @At("RETURN"))
    private void cobalmoon$customFogColor(net.minecraft.client.Camera camera, float partialTick, net.minecraft.client.multiplayer.ClientLevel level,
                                          int renderDistance, float darken, CallbackInfoReturnable<org.joml.Vector4f> cir) {
        CustomFog.applyColor(cir.getReturnValue());
    }
}
