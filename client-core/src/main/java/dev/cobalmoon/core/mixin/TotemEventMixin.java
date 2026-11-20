/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cobalmoon.core.modules.TotemFeatures;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Totem Features: the totem activation the server reports (entity event 35) is counted here, and its particles may be
 * left out. Everything else in the event (sound, the item animation, the activation itself) is untouched.
 */
@Mixin(value = ClientPacketListener.class, priority = 1100)
abstract class TotemEventMixin {
    @WrapOperation(method = "handleEntityEvent", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/particle/ParticleEngine;createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;I)V"))
    private void cobalmoon$totem(ParticleEngine engine, Entity entity, ParticleOptions particle, int lifetime, Operation<Void> original) {
        if (particle == ParticleTypes.TOTEM_OF_UNDYING && !TotemFeatures.activation(entity)) return;
        original.call(engine, entity, particle, lifetime);
    }
}
