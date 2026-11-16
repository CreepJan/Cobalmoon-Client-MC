/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.compat.VersionCanvas;
import dev.cobalmoon.core.modules.TitleScreenModule;
import dev.cobalmoon.core.title.CobaltStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Menus outside a world get Cobalmoon's space background instead of the panorama and dark texture. */
@Mixin(value = Screen.class, priority = 1100)
abstract class ScreenBackgroundMixin {
    @Shadow @Final protected Minecraft minecraft;
    @Shadow public int width;
    @Shadow public int height;

    @Shadow public abstract boolean isInGameUi();

    @Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$spaceBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        // Inside a world (pause menu, options from a game) the vanilla look stays so the game shows behind.
        if (minecraft.level != null || isInGameUi() || !TitleScreenModule.menuBackground()) return;
        CobaltStyle.menuBackdrop(new VersionCanvas(g), width, height, mouseX, mouseY);
        ci.cancel();
    }
}
