/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Totem Features (26.3): the totem in your hand drawn bigger or smaller, just before the item is drawn. */
@Mixin(value = FirstPersonHandsAndItemsRenderer.class, priority = 1100)
abstract class TotemHandMixin {
    @Inject(method = "submitArmWithItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"))
    private void cobalmoon$totemScale(PlayerRenderState player, FirstPersonHandsAndItemsRenderState state, float partialTick, float pitch,
                                   InteractionHand hand, float swingProgress, ItemStack stack, float equipProgress, PoseStack pose,
                                   SubmitNodeCollector collector, int light, CallbackInfo ci) {
        dev.cobalmoon.core.modules.TotemFeatures.handScale(pose, stack);
    }
}
