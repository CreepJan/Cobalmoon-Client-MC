/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.AtmosphereModules;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sky colour (26.x): the camera's attribute probe returns the tinted colour (a vector of 0..1 floats). */
@Mixin(value = EnvironmentAttributeProbe.class, priority = 1100)
abstract class SkyColorMixin {
    @Inject(method = "getValue(Lnet/minecraft/world/attribute/EnvironmentAttribute;F)Ljava/lang/Object;", at = @At("RETURN"), cancellable = true)
    private void cobalmoon$sky(EnvironmentAttribute<?> attribute, float partialTick, CallbackInfoReturnable<Object> cir) {
        if (attribute != EnvironmentAttributes.SKY_COLOR || !AtmosphereModules.SkyColor.active()) return;
        if (!(cir.getReturnValue() instanceof Vector3fc v)) return;
        int rgb = AtmosphereModules.SkyColor.sky(pack(v.x(), v.y(), v.z()));
        cir.setReturnValue(new Vector3f((rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f));
    }

    private static int pack(float r, float g, float b) {
        return (Math.round(Math.max(0, Math.min(1, r)) * 255) << 16) | (Math.round(Math.max(0, Math.min(1, g)) * 255) << 8)
                | Math.round(Math.max(0, Math.min(1, b)) * 255);
    }
}
