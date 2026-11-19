/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.MouseTweaks;
import net.minecraft.client.gui.ItemSlotMouseAction;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Mouse Tweaks: hands mouse presses, drags, releases and scrolls over inventory slots to the module first. When a
 * tweak is off or does not apply, the event goes on to Minecraft untouched. Same code in 1.21.11 and 26.3.
 */
@Mixin(value = AbstractContainerScreen.class, priority = 1100)
abstract class MouseTweaksMixin {
    @Shadow @Final protected AbstractContainerMenu menu;
    @Shadow @Final private List<ItemSlotMouseAction> itemSlotMouseActions;

    @Shadow
    private Slot getHoveredSlot(double x, double y) { throw new AssertionError(); }

    /** 0 left, 1 right, -1 other: the event carries GLFW buttons on 1.21.11 and SDL buttons on 26.x. */
    private static int cobalmoon$button(MouseButtonEvent e) {
        if (e.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) return 0;
        if (e.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT) return 1;
        return -1;
    }

    private AbstractContainerScreen<?> cobalmoon$self() {
        return (AbstractContainerScreen<?>) (Object) this;
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$press(MouseButtonEvent e, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (MouseTweaks.press(cobalmoon$self(), menu, getHoveredSlot(e.x(), e.y()), cobalmoon$button(e), e.hasShiftDown())) cir.setReturnValue(true);
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$drag(MouseButtonEvent e, double dx, double dy, CallbackInfoReturnable<Boolean> cir) {
        if (MouseTweaks.drag(cobalmoon$self(), menu, getHoveredSlot(e.x(), e.y()))) cir.setReturnValue(true);
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$release(MouseButtonEvent e, CallbackInfoReturnable<Boolean> cir) {
        if (MouseTweaks.release(cobalmoon$button(e))) cir.setReturnValue(true);
    }

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$scroll(double x, double y, double h, double v, CallbackInfoReturnable<Boolean> cir) {
        Slot slot = getHoveredSlot(x, y);
        if (slot != null) {
            for (ItemSlotMouseAction a : itemSlotMouseActions) if (a.matches(slot)) return; // bundles keep their wheel
        }
        if (MouseTweaks.scroll(cobalmoon$self(), menu, slot, v)) cir.setReturnValue(true);
    }
}
