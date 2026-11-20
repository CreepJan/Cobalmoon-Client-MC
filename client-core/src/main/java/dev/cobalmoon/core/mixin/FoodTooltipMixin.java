/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cobalmoon.core.modules.FoodSaturation;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;

/** Food Saturation: a food's values as its tooltip picture, only when it has none of its own. Reads only. */
@Mixin(value = ItemStack.class, priority = 1100)
abstract class FoodTooltipMixin {
    @ModifyReturnValue(method = "getTooltipImage", at = @At("RETURN"))
    private Optional<TooltipComponent> cobalmoon$foodValues(Optional<TooltipComponent> original) {
        if (original.isPresent()) return original;
        return FoodSaturation.preview((ItemStack) (Object) this);
    }
}
