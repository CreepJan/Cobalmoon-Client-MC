/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.cobalmoon.core.glint.GlowOutline;
import dev.cobalmoon.core.glint.GlowRender;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Glow Outline (1.21.11): the first-person arm is submitted as usual, then a few more times with the outline render
 * type (the same skin, moved by the shader; see GlowOutline). Only the hand drawn in first person goes through here.
 */
@Mixin(value = AvatarRenderer.class, priority = 1100)
abstract class GlowArmMixin {
    @WrapOperation(method = "renderHand", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModelPart(Lnet/minecraft/client/model/geom/ModelPart;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IILnet/minecraft/client/renderer/texture/TextureAtlasSprite;)V"))
    private void cobalmoon$glowArm(SubmitNodeCollector c, ModelPart part, PoseStack pose, RenderType type, int light, int overlay,
                                   net.minecraft.client.renderer.texture.TextureAtlasSprite uv, Operation<Void> original, @Local(argsOnly = true) Identifier skin) {
        original.call(c, part, pose, type, light, overlay, uv);
        if (!GlowOutline.armActive()) return;
        RenderType glow = GlowRender.type(skin);
        for (int o : GlowOutline.copies()) c.submitModelPart(part, pose, glow, light, o, uv, false, false, -1, null, 0);
    }
}
