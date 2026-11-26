/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.cobalmoon.core.modules.NameTags;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Name Tags (26.3): your own tag (and score line) submitted with your size and height, in your font and colour (or the
 * LARP text), never through walls. Every other tag goes through unchanged.
 */
@Mixin(value = EntityRenderer.class, priority = 1100)
abstract class NameTagsSubmitMixin {
    @WrapOperation(method = "submitNameDisplay(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitNameTag(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/phys/Vec3;ILnet/minecraft/network/chat/Component;ZILnet/minecraft/client/renderer/state/level/CameraRenderState;)V"))
    private void cobalmoon$ownTag(SubmitNodeCollector collector, PoseStack pose, Vec3 at, int offset, Component text, boolean seeThrough,
                                  int light, CameraRenderState camera, Operation<Void> original, @Local(argsOnly = true) EntityRenderState state) {
        if (at == null || !NameTags.isOwn(state)) { // no attachment point (e.g. the player drawn in a menu): vanilla skips it
            original.call(collector, pose, at, offset, text, seeThrough, light, camera);
            return;
        }
        boolean name = text == state.nameTag;
        float s = NameTags.get().scale();
        Vec3 a = at.add(0, NameTags.heightOffset(), 0);
        pose.pushPose();
        if (name && state.scoreText != null) pose.translate(0, NameTags.SCORE_GAP * (s - 1), 0);
        pose.translate(a.x, a.y, a.z);
        pose.scale(s, s, s);
        pose.translate(-a.x, -a.y, -a.z);
        NameTags.beginOwn();
        try {
            original.call(collector, pose, a, offset, name ? NameTags.get().style(text) : text, false, NameTags.FULL_BRIGHT, camera);
        } finally {
            NameTags.endOwn();
            pose.popPose();
        }
    }
}
