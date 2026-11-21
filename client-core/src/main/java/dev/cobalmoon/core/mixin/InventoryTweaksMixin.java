/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.InventoryTweaks;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Inventory Tweaks (same on 1.21.11 and 26.x): your own clicks and keys on a locked slot are ignored, the lock key
 * locks the slot under the cursor, and while the search field has focus it gets the keys (so typing "e" does not
 * close the inventory). Nothing is clicked or moved for you.
 */
@Mixin(value = AbstractContainerScreen.class, priority = 1050)
abstract class InventoryTweaksMixin {
    @Shadow protected Slot hoveredSlot;

    @Shadow
    private Slot getHoveredSlot(double x, double y) { throw new AssertionError(); }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$lockedClick(MouseButtonEvent e, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (InventoryTweaks.isLocked(getHoveredSlot(e.x(), e.y()))) cir.setReturnValue(true);
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$keys(KeyEvent e, CallbackInfoReturnable<Boolean> cir) {
        var field = InventoryTweaks.field();
        if (field != null && e.key() != com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE) {
            field.keyPressed(e);
            cir.setReturnValue(true);
            return;
        }
        if (InventoryTweaks.isLockKey(e) && hoveredSlot != null) {
            InventoryTweaks.toggleLock(hoveredSlot);
            cir.setReturnValue(true);
            return;
        }
        if (InventoryTweaks.isLocked(hoveredSlot) && InventoryTweaks.movesSlot(e)) cir.setReturnValue(true);
    }
}
