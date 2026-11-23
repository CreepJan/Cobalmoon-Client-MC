/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.cobalmoon.core.modules.Skins3D;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 3D Skins (26.3): for your own player marked by the extract hook, the 3D model is drawn instead of the player model and
 * its layers (armour, held items, cape). If drawing fails, the normal player is drawn.
 */
@Mixin(value = LivingEntityRenderer.class, priority = 1100)
abstract class Skins3dRenderMixin {
    @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At("HEAD"), cancellable = true)
    private void cobalmoon$skin3d(LivingEntityRenderState state, PoseStack pose, SubmitNodeCollector collector, net.minecraft.client.renderer.state.level.CameraRenderState camera, CallbackInfo ci) {
        if (!(state instanceof Skins3D.State s) || !s.cobalmoon$skin3d()) return;
        if (Skins3D.draw(state, pose, collector, LivingEntityRenderer.getOverlayCoords(state, 0f))) {
            // the model replaces the player, not the name tag (shown only when Name Tags shows yours)
            if (state.nameTag != null) ((NameTagsInvoker) (Object) this).cobalmoon$submitName(state, pose, collector, camera);
            ci.cancel();
        }
    }
}
