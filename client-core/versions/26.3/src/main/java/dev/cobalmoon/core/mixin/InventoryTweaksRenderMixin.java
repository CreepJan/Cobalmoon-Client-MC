/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.compat.VersionCanvas;
import dev.cobalmoon.core.modules.InventoryTweaks;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Inventory Tweaks (26.3): marks over slots (search, labels, locks) and the opening animation of containers. */
@Mixin(value = AbstractContainerScreen.class, priority = 1100)
abstract class InventoryTweaksRenderMixin {
    @Inject(method = "extractSlot", at = @At("TAIL"))
    private void cobalmoon$marks(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        InventoryTweaks.decorateSlot(new VersionCanvas(g), slot);
    }

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void cobalmoon$openStart(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        float k = InventoryTweaks.openProgress();
        g.pose().pushMatrix();
        if (k < 1f) {
            float s = 0.92f + 0.08f * (1 - (1 - k) * (1 - k));
            float cx = g.guiWidth() / 2f, cy = g.guiHeight() / 2f;
            g.pose().translate(cx, cy);
            g.pose().scale(s, s);
            g.pose().translate(-cx, -cy);
        }
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void cobalmoon$openEnd(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        g.pose().popMatrix();
    }
}
