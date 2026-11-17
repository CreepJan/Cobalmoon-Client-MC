/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.atmosphere.Atmosphere;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Atmosphere (26.x): the camera's attribute probe answers with the chosen sky colour, cloud colour, star
 * brightness and sunrise glow. Colours here are vectors of 0..1 floats.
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
        if (attribute == EnvironmentAttributes.SKY_COLOR && value instanceof Vector3fc v) {
            int in = rgb(v.x(), v.y(), v.z()), out = Atmosphere.skyColor(in);
            return out == in ? null : new Vector3f((out >> 16 & 0xFF) / 255f, (out >> 8 & 0xFF) / 255f, (out & 0xFF) / 255f);
        }
        if (attribute == EnvironmentAttributes.CLOUD_COLOR && value instanceof Vector4fc v) {
            int in = argb(v), out = Atmosphere.cloudColor(in);
            return out == in ? null : vec4(out);
        }
        if (attribute == EnvironmentAttributes.SUNRISE_SUNSET_COLOR && value instanceof Vector4fc v) {
            int in = argb(v), out = Atmosphere.sunriseColor(in);
            return out == in ? null : vec4(out);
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

    private static int c255(float f) { return Math.round(Math.max(0, Math.min(1, f)) * 255); }

    private static int rgb(float r, float g, float b) { return (c255(r) << 16) | (c255(g) << 8) | c255(b); }

    private static int argb(Vector4fc v) { return (c255(v.w()) << 24) | rgb(v.x(), v.y(), v.z()); }

    private static Vector4f vec4(int argb) {
        return new Vector4f((argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f, (argb >>> 24) / 255f);
    }
}
