/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.cobalmoon.core.modules.SwingAnimations;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ViewModel + swing animations (26.x), first person only: hides vanilla's swing for a hand whose last swing a custom
 * animation took over, and turns the item right before it is submitted for drawing.
 */
@Mixin(value = FirstPersonHandsAndItemsRenderer.class, priority = 1100)
abstract class HandAnimMixin {
    @ModifyVariable(method = "submitArmWithItem", at = @At("HEAD"), argsOnly = true, ordinal = 2)
    private float cobalmoon$swingProgress(float swingProgress, @Local(argsOnly = true) InteractionHand hand) {
        return SwingAnimations.hidesVanillaSwing(hand) ? 0f : swingProgress;
    }

    @Inject(method = "submitArmWithItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"))
    private void cobalmoon$animate(PlayerRenderState player, FirstPersonHandsAndItemsRenderState state, float partialTick, float pitch,
                                   InteractionHand hand, float swingProgress, ItemStack stack, float equipProgress, PoseStack pose,
                                   SubmitNodeCollector collector, int light, CallbackInfo ci) {
        var p = Minecraft.getInstance().player;
        HumanoidArm main = p != null ? p.getMainArm() : HumanoidArm.RIGHT;
        boolean right = (hand == InteractionHand.MAIN_HAND) == (main == HumanoidArm.RIGHT);
        dev.cobalmoon.core.modules.ViewModel.apply(pose, hand, stack); // placement first, then the swing on top
        SwingAnimations.apply(pose, hand, right);
    }
}
