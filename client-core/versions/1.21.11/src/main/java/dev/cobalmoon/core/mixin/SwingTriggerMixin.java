/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.SwingAnimations;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Swing animations (1.21.11): notices when the local player swings or starts using an item. Only observes:
 * the swing and the use run exactly as before.
 */
@Mixin(value = LivingEntity.class, priority = 1100)
abstract class SwingTriggerMixin {
    @Inject(method = "swing(Lnet/minecraft/world/InteractionHand;Z)V", at = @At("HEAD"))
    private void cobalmoon$swing(InteractionHand hand, boolean sendToServer, CallbackInfo ci) {
        if ((Object) this == Minecraft.getInstance().player) SwingAnimations.onSwing(hand);
    }

    @Inject(method = "startUsingItem", at = @At("HEAD"))
    private void cobalmoon$startUsing(InteractionHand hand, CallbackInfo ci) {
        if ((Object) this == Minecraft.getInstance().player) SwingAnimations.onStartUsing(hand);
    }
}
