/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.InventoryTweaks;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Inventory Tweaks (1.21.11): the drop key on a locked or protected item waits for a second press. */
@Mixin(value = LocalPlayer.class, priority = 1100)
abstract class InventoryDropMixin {
    @Inject(method = "drop", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$protect(boolean all, CallbackInfoReturnable<Boolean> cir) {
        if (!InventoryTweaks.allowDrop()) cir.setReturnValue(false);
    }
}
