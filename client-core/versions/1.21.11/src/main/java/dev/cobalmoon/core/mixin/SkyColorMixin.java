/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.atmosphere.Atmosphere;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Atmosphere (1.21.11): the camera's attribute probe answers with the chosen sky colour, cloud colour, star
 * brightness and sunrise glow. Colours here are packed ARGB integers.
 */
@Mixin(value = EnvironmentAttributeProbe.class, priority = 1100)
abstract class SkyColorMixin {
    @Inject(method = "getValue(Lnet/minecraft/world/attribute/EnvironmentAttribute;F)Ljava/lang/Object;", at = @At("RETURN"), cancellable = true)
    private void cobalmoon$value(EnvironmentAttribute<?> attribute, float partialTick, CallbackInfoReturnable<Object> cir) {
        Object v = override(attribute, cir.getReturnValue());
        if (v != null) cir.setReturnValue(v);
    }

    /** The replacement value, or null to keep the original. */
    private static Object override(EnvironmentAttribute<?> attribute, Object value) {
        if (attribute == EnvironmentAttributes.SKY_COLOR && value instanceof Integer argb) {
            int out = (argb & 0xFF000000) | Atmosphere.skyColor(argb & 0xFFFFFF);
            return out == argb ? null : out;
        }
        if (attribute == EnvironmentAttributes.CLOUD_COLOR && value instanceof Integer argb) {
            int out = Atmosphere.cloudColor(argb);
            return out == argb ? null : out;
        }
        if (attribute == EnvironmentAttributes.SUNRISE_SUNSET_COLOR && value instanceof Integer argb) {
            int out = Atmosphere.sunriseColor(argb);
            return out == argb ? null : out;
        }
        if (attribute == EnvironmentAttributes.SKY_LIGHT_FACTOR && value instanceof Float f) {
            float out = Atmosphere.skyLightFactor(f);
            return out == f ? null : out;
        }
        if (attribute == EnvironmentAttributes.STAR_BRIGHTNESS && value instanceof Float f) {
            float out = Atmosphere.starBrightness(f);
            return out == f ? null : out;
        }
        return null;
    }
}
