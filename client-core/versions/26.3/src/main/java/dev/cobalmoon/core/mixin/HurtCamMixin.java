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
import com.mojang.math.Axis;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hurt Cam (26.3): the strength and side of the damage tilt, the roll while dying and whether the hand shakes. Only
 * {@code bobHurt}'s drawing pose changes; the hurt time and everything else Minecraft keeps are untouched.
 */
@Mixin(value = GameRenderer.class, priority = 1100)
abstract class HurtCamMixin {
    @ModifyExpressionValue(method = "bobHurt", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/state/OptionsRenderState;damageTiltStrength:D"))
    private double cobalmoon$tilt(double vanilla) {
        return HurtCam.tilt(vanilla);
    }

    @ModifyExpressionValue(method = "bobHurt", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/state/level/CameraEntityRenderState;hurtDir:F"))
    private float cobalmoon$direction(float hurtDir) {
        return HurtCam.direction(hurtDir);
    }

    @WrapOperation(method = "bobHurt", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;rotateDegrees(Lcom/mojang/math/Axis;F)V"))
    private void cobalmoon$deathRoll(PoseStack pose, Axis axis, float degrees, Operation<Void> original) {
        if (HurtCam.deathRoll()) original.call(pose, axis, degrees);
    }

    @WrapOperation(method = "renderItemInHand", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;bobHurt(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private void cobalmoon$hand(GameRenderer self, CameraRenderState camera, PoseStack pose, Operation<Void> original) {
        if (HurtCam.shakeHand()) original.call(self, camera, pose);
    }
}
