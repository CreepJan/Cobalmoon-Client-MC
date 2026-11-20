/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.cobalmoon.core.modules.TotemFeatures;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Totem Features: the item animation after a real activation (same method in 1.21.11 and 26.3) can be hidden, moved
 * and resized where Minecraft sizes it.
 */
@Mixin(value = ScreenEffectRenderer.class, priority = 1100)
abstract class TotemAnimationMixin {
    @Inject(method = "renderItemActivationAnimation", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$hide(CallbackInfo ci) {
        if (!TotemFeatures.showAnimation()) ci.cancel();
    }

    @WrapOperation(method = "renderItemActivationAnimation", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;scale(FFF)V", ordinal = 0))
    private void cobalmoon$place(PoseStack pose, float x, float y, float z, Operation<Void> original) {
        TotemFeatures.animationPose(pose);
        original.call(pose, x, y, z);
    }
}
