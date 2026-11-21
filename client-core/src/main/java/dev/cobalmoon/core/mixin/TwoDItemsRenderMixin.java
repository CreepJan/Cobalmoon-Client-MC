/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.cobalmoon.core.compat.Platform;
import dev.cobalmoon.core.modules.TwoDItems;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.state.ItemClusterRenderState;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 2D Items (same on 1.21.11 and 26.x): a sprite is lifted so its lowest point sits where the vanilla item's did, does
 * not spin, faces the camera and is pressed flat right before its copies are drawn. Only the drawing pose changes.
 */
@Mixin(value = ItemEntityRenderer.class, priority = 1000)
abstract class TwoDItemsRenderMixin {
    @WrapOperation(method = "submit", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"))
    private void cobalmoon$spriteLift(PoseStack pose, float x, float y, float z, Operation<Void> original,
                                      @Local(argsOnly = true) ItemEntityRenderState state) {
        TwoDItems.State s = (TwoDItems.State) state;
        if (!s.cobalmoon$sprite()) {
            original.call(pose, x, y, z);
            return;
        }
        original.call(pose, 0f, TwoDItems.lift(y, state.item.getModelBoundingBox(), s.cobalmoon$spriteScale(), TwoDItems.bob()), 0f);
    }

    @ModifyExpressionValue(method = "submit", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/item/ItemEntity;getSpin(FF)F"))
    private float cobalmoon$noSpin(float spin, @Local(argsOnly = true) ItemEntityRenderState state) {
        return ((TwoDItems.State) state).cobalmoon$sprite() ? 0f : spin;
    }

    @WrapOperation(method = "submit", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/ItemEntityRenderer;submitMultipleFromCount(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/ItemClusterRenderState;Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/phys/AABB;)V"))
    private void cobalmoon$spriteFace(PoseStack pose, SubmitNodeCollector collector, int light, ItemClusterRenderState cluster,
                                      RandomSource random, AABB box, Operation<Void> original,
                                      @Local(argsOnly = true) ItemEntityRenderState state) {
        TwoDItems.State s = (TwoDItems.State) state;
        if (!s.cobalmoon$sprite()) {
            original.call(pose, collector, light, cluster, random, box);
            return;
        }
        AABB b = state.item.getModelBoundingBox();
        float k = s.cobalmoon$spriteScale();
        float cy = (float) (b.minY + b.maxY) / 2 * k;
        pose.translate(0f, cy, 0f); // turn about the middle of the sprite
        pose.mulPose(new org.joml.Matrix4f().rotation(TwoDItems.facing(Platform.mainCamera().rotation())));
        pose.translate(0f, -cy, 0f);
        pose.scale(k, k, k * TwoDItems.DEPTH_SCALE);
        int count = cluster.count;
        if (TwoDItems.singleCopy()) cluster.count = 1;
        try {
            original.call(pose, collector, light, cluster, random, box);
        } finally {
            cluster.count = count;
        }
    }
}
