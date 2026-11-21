/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cobalmoon.core.modules.CustomGlint;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Shiny Pots, in Custom Glint (same on 1.21.11 and 26.x): potions answer "shiny" when asked how to be drawn, so
 * Minecraft draws its own enchantment shine on them. Their components, effects and duration are untouched.
 */
@Mixin(value = ItemStack.class, priority = 1100)
abstract class ShinyPotsMixin {
    @ModifyReturnValue(method = "hasFoil", at = @At("RETURN"))
    private boolean cobalmoon$shiny(boolean foil) {
        return foil || CustomGlint.shinyPot((ItemStack) (Object) this);
    }
}
