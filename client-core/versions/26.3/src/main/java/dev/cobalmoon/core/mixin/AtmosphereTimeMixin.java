/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.AtmosphereModules;
import net.minecraft.client.ClientClockManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Time of day (26.x): the sky, light and celestial angles come from world clocks; the client's copy of
 * each clock reports the locked time instead (frozen, so it does not interpolate). Client-only class.
 */
@Mixin(value = ClientClockManager.ClientClockInstance.class, priority = 1100)
abstract class AtmosphereTimeMixin {
    @Inject(method = "totalTicks()J", at = @At("RETURN"), cancellable = true)
    private void cobalmoon$time(CallbackInfoReturnable<Long> cir) {
        if (AtmosphereModules.TimeOfDay.target() >= 0) cir.setReturnValue(AtmosphereModules.TimeOfDay.apply(cir.getReturnValueJ()));
    }

    @Inject(method = "partialTick()F", at = @At("RETURN"), cancellable = true)
    private void cobalmoon$partial(CallbackInfoReturnable<Float> cir) {
        if (AtmosphereModules.TimeOfDay.target() >= 0) cir.setReturnValue(0f);
    }
}
