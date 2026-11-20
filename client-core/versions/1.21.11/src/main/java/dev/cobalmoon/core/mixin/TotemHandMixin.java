/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Totem Features (1.21.11): the totem in your hand drawn bigger or smaller, just before the item is drawn. */
@Mixin(value = ItemInHandRenderer.class, priority = 1100)
abstract class TotemHandMixin {
    @Inject(method = "renderArmWithItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V"))
    private void cobalmoon$totemScale(AbstractClientPlayer player, float partialTick, float pitch, InteractionHand hand, float swingProgress,
                                   ItemStack stack, float equipProgress, PoseStack pose, SubmitNodeCollector collector, int light,
                                   CallbackInfo ci) {
        dev.cobalmoon.core.modules.TotemFeatures.handScale(pose, stack);
    }
}
