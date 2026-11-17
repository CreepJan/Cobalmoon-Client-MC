/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.AtmosphereModules;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sky colour (1.21.11): the camera's attribute probe returns the tinted colour (packed RGB integer). */
@Mixin(value = EnvironmentAttributeProbe.class, priority = 1100)
abstract class SkyColorMixin {
    @Inject(method = "getValue(Lnet/minecraft/world/attribute/EnvironmentAttribute;F)Ljava/lang/Object;", at = @At("RETURN"), cancellable = true)
    private void cobalmoon$sky(EnvironmentAttribute<?> attribute, float partialTick, CallbackInfoReturnable<Object> cir) {
        if (attribute != EnvironmentAttributes.SKY_COLOR || !AtmosphereModules.SkyColor.active()) return;
        if (!(cir.getReturnValue() instanceof Integer argb)) return;
        cir.setReturnValue((argb & 0xFF000000) | AtmosphereModules.SkyColor.sky(argb & 0xFFFFFF));
    }
}
