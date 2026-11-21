/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.InventoryTweaks;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Inventory Tweaks (26.3): the drop key on a locked or protected item waits for a second press. */
@Mixin(value = MultiPlayerGameMode.class, priority = 1100)
abstract class InventoryDropMixin {
    @Inject(method = "dropItem", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$protect(LocalPlayer player, boolean all, CallbackInfo ci) {
        if (!InventoryTweaks.allowDrop()) ci.cancel();
    }
}
