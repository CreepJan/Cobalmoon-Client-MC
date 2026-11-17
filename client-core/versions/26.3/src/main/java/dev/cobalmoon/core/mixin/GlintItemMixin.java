/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.cobalmoon.core.glint.GlintRender;
import dev.cobalmoon.core.modules.CustomGlint;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.world.InteractionHand;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Custom Glint (26.x): here the glint is part of the item's own render type, so for an item held in first
 * person vanilla's glint is switched off when replaced (the item draws with its plain render type), and the
 * item's quads are drawn once more into Cobalmoon's glint render type. Other display contexts are left alone.
 */
@Mixin(value = ItemFeatureRenderer.class, priority = 1100)
abstract class GlintItemMixin extends RenderTypeFeatureRenderer<ItemFeatureRenderer.Submit> {
    @Shadow @Final private QuadInstance quadInstance;

    @ModifyExpressionValue(method = "prepareMainSubmit", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/feature/ItemFeatureRenderer$Submit;foilType()Lnet/minecraft/client/renderer/item/ItemStackRenderState$FoilType;"))
    private ItemStackRenderState.FoilType cobalmoon$vanillaFoil(ItemStackRenderState.FoilType foil,
                                                                @Local(argsOnly = true) ItemFeatureRenderer.Submit submit) {
        return CustomGlint.vanillaFoil(submit.displayContext(), foil, ItemStackRenderState.FoilType.NONE);
    }

    @Inject(method = "prepareMainSubmit", at = @At("TAIL"))
    private void cobalmoon$addGlint(ItemFeatureRenderer.Submit submit, CallbackInfo ci) {
        InteractionHand hand = CustomGlint.extraGlint(submit.displayContext());
        if (hand == null) return;
        VertexConsumer glint = getVertexBuilder(GlintRender.type(hand));
        for (BakedQuad quad : submit.quads()) glint.putBakedQuad(submit.pose(), quad, quadInstance);
    }
}
