/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.cobalmoon.core.modules.GammaUtils;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

/**
 * Gamma Utils (26.3): the lightmap reads Minecraft's brightness option here, as max(0, gamma - darkness). Only that
 * read is replaced while the module is on; the option itself (and options.txt) is never changed.
 */
@Mixin(value = LightmapRenderStateExtractor.class, priority = 1100)
abstract class GammaMixin {
    @ModifyExpressionValue(method = "extract", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;", ordinal = 0),
            slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;gamma()Lnet/minecraft/client/OptionInstance;")))
    private Object cobalmoon$gamma(Object vanilla) {
        return dev.cobalmoon.core.modules.CustomBrightness.gamma(vanilla); // Gamma Utils first, then Custom Brightness
    }
}
