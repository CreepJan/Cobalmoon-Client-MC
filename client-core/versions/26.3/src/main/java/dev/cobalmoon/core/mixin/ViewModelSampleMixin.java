/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.cobalmoon.core.modules.ViewModel;
import net.minecraft.client.player.FirstPersonHandsAndItems;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ViewModel live preview (26.x): while it is open, the first-person main hand is drawn with the chosen sample
 * item. Only the render state is affected; the real held item, the inventory and the server are untouched.
 */
@Mixin(value = FirstPersonHandsAndItems.class, priority = 1100)
abstract class ViewModelSampleMixin {
    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/player/FirstPersonHandsAndItems;mainHandItem:Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack cobalmoon$sample(ItemStack real) {
        return ViewModel.drawnMainHand(real);
    }
}
