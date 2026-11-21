/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.cobalmoon.core.modules.ItemPhysics;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.state.ItemClusterRenderState;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Item Physics (same on 1.21.11 and 26.x): while a dropped item is drawn, the vanilla bob is replaced by a lift
 * that keeps the model on the ground, its spin by a fixed heading, and the model is turned (tumbling in the air,
 * lying flat once landed) right before its copies are drawn. Only the drawing pose changes; the entity is never
 * touched.
 */
@Mixin(value = ItemEntityRenderer.class, priority = 1100)
abstract class ItemPhysicsRenderMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;F)V",
            at = @At("TAIL"))
    private void cobalmoon$extract(ItemEntity entity, ItemEntityRenderState state, float partialTick, CallbackInfo ci) {
        if (((dev.cobalmoon.core.modules.TwoDItems.State) state).cobalmoon$sprite()) {
            ((ItemPhysics.State) state).cobalmoon$setPhysics(false, 0f, 0f); // 2D Items draws this one
            return;
        }
        ItemPhysics.extract(entity, (ItemPhysics.State) state, state.ageInTicks, state.bobOffset);
    }

    @WrapOperation(method = "submit", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"))
    private void cobalmoon$lift(PoseStack pose, float x, float y, float z, Operation<Void> original,
                                @Local(argsOnly = true) ItemEntityRenderState state) {
        ItemPhysics.State s = (ItemPhysics.State) state;
        if (!s.cobalmoon$physics()) {
            original.call(pose, x, y, z);
            return;
        }
        AABB box = state.item.getModelBoundingBox();
        original.call(pose, 0f, ItemPhysics.lift(box, s.cobalmoon$angle(), state.count), 0f);
    }

    @ModifyExpressionValue(method = "submit", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/item/ItemEntity;getSpin(FF)F"))
    private float cobalmoon$heading(float spin, @Local(argsOnly = true) ItemEntityRenderState state) {
        ItemPhysics.State s = (ItemPhysics.State) state;
        return s.cobalmoon$physics() ? s.cobalmoon$yaw() : spin;
    }

    @WrapOperation(method = "submit", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/ItemEntityRenderer;submitMultipleFromCount(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/ItemClusterRenderState;Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/phys/AABB;)V"))
    private void cobalmoon$turn(PoseStack pose, SubmitNodeCollector collector, int light, ItemClusterRenderState cluster,
                                RandomSource random, AABB box, Operation<Void> original,
                                @Local(argsOnly = true) ItemEntityRenderState state) {
        ItemPhysics.State s = (ItemPhysics.State) state;
        if (s.cobalmoon$physics() && s.cobalmoon$angle() != 0f) {
            AABB b = state.item.getModelBoundingBox();
            float cy = (float) ((b.minY + b.maxY) / 2), cz = (float) ((b.minZ + b.maxZ) / 2);
            pose.translate(0f, cy, cz); // turn about the centre of the model
            pose.mulPose(new Matrix4f().rotationX(s.cobalmoon$angle()));
            pose.translate(0f, -cy, -cz);
        }
        original.call(pose, collector, light, cluster, random, box);
    }
}
