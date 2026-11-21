/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cobalmoon.core.modules.MenuBlur;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Menu Blur (26.3): the background Minecraft draws behind a menu opened from a world. Inventories and containers get
 * Minecraft's blur (once per frame, like the pause menu) and a colour layer instead of the dark gradient; other menus
 * keep the blur or not and get the colour layer instead of the dark texture. Only the calls that draw the background
 * are replaced, the rest of the menu is untouched; without a world, or with the module off, it is all vanilla.
 */
@Mixin(value = Screen.class, priority = 1100)
abstract class MenuBlurMixin {
    @Shadow @Final protected Minecraft minecraft;
    @Shadow public int width;
    @Shadow public int height;

    @Shadow protected abstract void extractBlurredBackground(GuiGraphicsExtractor g);

    @WrapOperation(method = "extractBackground", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/Screen;extractTransparentBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
    private void cobalmoon$containers(Screen self, GuiGraphicsExtractor g, Operation<Void> original) {
        if (minecraft.level == null || !MenuBlur.handles(MenuBlur.Kind.CONTAINER)) {
            original.call(self, g);
            return;
        }
        if (MenuBlur.blurs(MenuBlur.Kind.CONTAINER)) extractBlurredBackground(g);
        g.fill(0, 0, width, height, MenuBlur.color(MenuBlur.Kind.CONTAINER));
    }

    @WrapOperation(method = "extractBackground", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/Screen;extractBlurredBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
    private void cobalmoon$pauseBlur(Screen self, GuiGraphicsExtractor g, Operation<Void> original) {
        if (minecraft.level == null || !MenuBlur.handles(MenuBlur.Kind.PAUSE) || MenuBlur.blurs(MenuBlur.Kind.PAUSE)) original.call(self, g);
    }

    @WrapOperation(method = "extractBackground", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/Screen;extractMenuBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
    private void cobalmoon$pauseLayer(Screen self, GuiGraphicsExtractor g, Operation<Void> original) {
        if (minecraft.level == null || !MenuBlur.handles(MenuBlur.Kind.PAUSE)) {
            original.call(self, g);
            return;
        }
        g.fill(0, 0, width, height, MenuBlur.color(MenuBlur.Kind.PAUSE));
    }

    /** The blur radius used to decide whether to blur at all (Minecraft skips it below 1). */
    @ModifyExpressionValue(method = "extractBlurredBackground", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Options;getMenuBackgroundBlurriness()I"))
    private int cobalmoon$radiusCheck(int vanilla) {
        return MenuBlur.radius(vanilla);
    }
}
