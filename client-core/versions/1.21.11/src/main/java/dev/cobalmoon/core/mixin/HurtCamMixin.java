/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.cobalmoon.core.modules.HurtCam;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Quaternionfc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hurt Cam (1.21.11): the strength and side of the damage tilt, the roll while dying and whether the hand shakes. Only
 * {@code bobHurt}'s drawing pose changes; the hurt time and everything else Minecraft keeps are untouched.
 */
@Mixin(value = GameRenderer.class, priority = 1100)
abstract class HurtCamMixin {
    @ModifyExpressionValue(method = "bobHurt", at = @At(value = "INVOKE", target = "Ljava/lang/Double;doubleValue()D"))
    private double cobalmoon$tilt(double vanilla) {
        return HurtCam.tilt(vanilla);
    }

    @ModifyExpressionValue(method = "bobHurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getHurtDir()F"))
    private float cobalmoon$direction(float hurtDir) {
        return HurtCam.direction(hurtDir);
    }

    @WrapOperation(method = "bobHurt", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Quaternionfc;)V"))
    private void cobalmoon$deathRoll(PoseStack pose, Quaternionfc rotation, Operation<Void> original) {
        if (HurtCam.deathRoll()) original.call(pose, rotation);
    }

    @WrapOperation(method = "renderItemInHand", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;bobHurt(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"))
    private void cobalmoon$hand(GameRenderer self, PoseStack pose, float partialTick, Operation<Void> original) {
        if (HurtCam.shakeHand()) original.call(self, pose, partialTick);
    }
}
