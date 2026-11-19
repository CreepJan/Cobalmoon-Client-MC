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
 * Visual weather: the client world reports the chosen rain and thunder levels, so rain, sky darkening and
 * rain sounds follow them. The server (and the integrated server's level) is never touched.
 */
@Mixin(value = Level.class, priority = 1100)
abstract class WeatherMixin {
    @Inject(method = "getRainLevel(F)F", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$rain(float partialTick, CallbackInfoReturnable<Float> cir) {
        if (!((Object) this instanceof ClientLevel)) return;
        if (dev.cobalmoon.core.modules.Performance.hidesWeather()) { // Performance: no rain or snow on screen
            cir.setReturnValue(0f);
            return;
        }
        float v = AtmosphereModules.Weather.rain();
        if (!Float.isNaN(v)) cir.setReturnValue(v);
    }

    @Inject(method = "getThunderLevel(F)F", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$thunder(float partialTick, CallbackInfoReturnable<Float> cir) {
        if (!((Object) this instanceof ClientLevel)) return;
        float v = AtmosphereModules.Weather.thunder();
        if (!Float.isNaN(v)) cir.setReturnValue(v);
    }
}
