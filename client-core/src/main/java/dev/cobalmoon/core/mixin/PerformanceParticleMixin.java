/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.Performance;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.client.particle.ParticleRenderType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.Queue;

/**
 * Performance (same on 1.21.11 and 26.x): once the chosen number of particles is on screen, new ones are not
 * added. Particles are client-side effects only; nothing in the world depends on them.
 */
@Mixin(value = ParticleEngine.class, priority = 1100)
abstract class PerformanceParticleMixin {
    @Shadow @Final private Map<ParticleRenderType, ParticleGroup<?>> particles;
    @Shadow @Final private Queue<Particle> particlesToAdd;

    @Inject(method = "add", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$cap(Particle particle, CallbackInfo ci) {
        int cap = Performance.particleCap();
        if (cap <= 0) return;
        int total = particlesToAdd.size();
        for (ParticleGroup<?> g : particles.values()) total += g.size();
        if (total >= cap) {
            Performance.particleSkipped();
            ci.cancel();
        }
    }
}
