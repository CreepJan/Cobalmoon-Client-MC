/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import dev.cobalmoon.core.glint.GlintRender;
import dev.cobalmoon.core.modules.CustomGlint;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

/**
 * Custom Glint (1.21.11): for an item held in first person, vanilla's glint is switched off when replaced, and
 * Cobalmoon's glint is added as a second buffer the item's quads are copied into (the way vanilla adds its
 * own). Other display contexts (ground, inventory, armour, other players) are left alone.
 */
@Mixin(value = ItemRenderer.class, priority = 1100)
abstract class GlintItemMixin {
    @ModifyVariable(method = "renderItem", at = @At("HEAD"), argsOnly = true)
    private static ItemStackRenderState.FoilType cobalmoon$vanillaFoil(ItemStackRenderState.FoilType foil,
                                                                       @Local(argsOnly = true) ItemDisplayContext ctx) {
        return CustomGlint.vanillaFoil(ctx, foil, ItemStackRenderState.FoilType.NONE);
    }

    @WrapOperation(method = "renderItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/ItemRenderer;renderQuadList(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Ljava/util/List;[III)V"))
    private static void cobalmoon$addGlint(PoseStack pose, VertexConsumer consumer, List<?> quads, int[] tint, int light, int overlay,
                                           Operation<Void> original, @Local(argsOnly = true) ItemDisplayContext ctx,
                                           @Local(argsOnly = true) MultiBufferSource buffers) {
        InteractionHand hand = CustomGlint.extraGlint(ctx);
        if (hand != null) consumer = VertexMultiConsumer.create(buffers.getBuffer(GlintRender.type(hand)), consumer);
        original.call(pose, consumer, quads, tint, light, overlay);
        // Glow Outline: the copies of a first-person item, each moved by the shader (see GlowOutline)
        if (!quads.isEmpty() && dev.cobalmoon.core.glint.GlowOutline.itemActive(ctx)
                && quads.get(0) instanceof net.minecraft.client.renderer.block.model.BakedQuad first) {
            VertexConsumer glow = buffers.getBuffer(dev.cobalmoon.core.glint.GlowRender.type(first.sprite().atlasLocation()));
            for (int o : dev.cobalmoon.core.glint.GlowOutline.copies()) original.call(pose, glow, quads, tint, light, o);
        }
    }
}
