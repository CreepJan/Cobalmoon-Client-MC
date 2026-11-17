/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.AtmosphereModules;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Time of day (1.21.11): the timelines behind the sky, light and celestial angles read the level's day
 * time; the client world reports the locked time instead. The server's levels are left alone.
 */
@Mixin(value = Level.class, priority = 1100)
abstract class AtmosphereTimeMixin {
    @Inject(method = "getDayTime()J", at = @At("RETURN"), cancellable = true)
    private void cobalmoon$time(CallbackInfoReturnable<Long> cir) {
        if (!((Object) this instanceof ClientLevel)) return;
        if (AtmosphereModules.TimeOfDay.target() >= 0) cir.setReturnValue(AtmosphereModules.TimeOfDay.apply(cir.getReturnValueJ()));
    }
}
