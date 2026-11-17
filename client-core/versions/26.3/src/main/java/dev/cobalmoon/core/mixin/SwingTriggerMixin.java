/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.SwingAnimations;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.component.SwingAnimation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Swing animations (26.x): notices when the local player really swings (26.x returns whether the swing
 * started) or starts using an item. Only observes: the swing and the use run exactly as before.
 */
@Mixin(value = LivingEntity.class, priority = 1100)
abstract class SwingTriggerMixin {
    @Inject(method = "swing(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/component/SwingAnimation;Z)Z", at = @At("RETURN"))
    private void cobalmoon$swing(InteractionHand hand, SwingAnimation anim, boolean sendToServer, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && (Object) this == Minecraft.getInstance().player) SwingAnimations.onSwing(hand);
    }

    @Inject(method = "startUsingItem", at = @At("HEAD"))
    private void cobalmoon$startUsing(InteractionHand hand, CallbackInfo ci) {
        if ((Object) this == Minecraft.getInstance().player) SwingAnimations.onStartUsing(hand);
    }
}
