/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.TotemFeatures;
import net.minecraft.client.particle.SimpleAnimatedParticle;
import net.minecraft.client.particle.TotemParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Totem Features: size, duration and colours of each totem particle, right after Minecraft set them up. */
@Mixin(value = TotemParticle.class, priority = 1100)
abstract class TotemParticleMixin {
    @Inject(method = "<init>", at = @At("TAIL"))
    private void cobalmoon$style(CallbackInfo ci) {
        TotemFeatures.styleParticle((SimpleAnimatedParticle) (Object) this);
    }
}
