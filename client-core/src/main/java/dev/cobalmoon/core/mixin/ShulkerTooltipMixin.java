/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cobalmoon.core.modules.ShulkerTooltips;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;

/**
 * Shulkerbox Tooltips: adds the preview as the item's tooltip picture, only when the item has none of its own
 * (bundles keep theirs). Reads the item; never changes it. Same code in 1.21.11 and 26.3.
 */
@Mixin(value = ItemStack.class, priority = 1100)
abstract class ShulkerTooltipMixin {
    @ModifyReturnValue(method = "getTooltipImage", at = @At("RETURN"))
    private Optional<TooltipComponent> cobalmoon$shulkerPreview(Optional<TooltipComponent> original) {
        if (original.isPresent()) return original;
        return ShulkerTooltips.preview((ItemStack) (Object) this);
    }
}
