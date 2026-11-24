/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.HitRegistration;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hit Registration (same on 1.21.11 and 26.x): the moment the server's damage event for an entity arrives on the
 * client, so the time from your attack to its registration can be measured. Observes only.
 */
@Mixin(value = LivingEntity.class, priority = 1100)
abstract class HitRegistrationMixin {
    @Inject(method = "handleDamageEvent", at = @At("HEAD"))
    private void cobalmoon$damaged(DamageSource source, CallbackInfo ci) {
        HitRegistration.damaged((LivingEntity) (Object) this, System.nanoTime());
    }
}
