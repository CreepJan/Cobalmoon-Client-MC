/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.compat.Platform;
import dev.cobalmoon.core.modules.InventoryTweaks;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Inventory Tweaks (same on 1.21.11 and 26.x): the cursor reappears where it was when a screen opens again. */
@Mixin(value = MouseHandler.class, priority = 1100)
abstract class InventoryCursorMixin {
    @Shadow private double xpos;
    @Shadow private double ypos;

    @Inject(method = "grabMouse", at = @At("HEAD"))
    private void cobalmoon$remember(CallbackInfo ci) {
        InventoryTweaks.cursorLeft(xpos, ypos);
    }

    @Inject(method = "releaseMouse", at = @At("TAIL"))
    private void cobalmoon$restore(CallbackInfo ci) {
        double[] p = InventoryTweaks.cursorFor();
        if (p == null) return;
        xpos = p[0];
        ypos = p[1];
        Platform.moveCursor(p[0], p[1]);
    }
}
