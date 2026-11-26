/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.compat.VersionCanvas;
import dev.cobalmoon.core.modules.TitleScreenModule;
import dev.cobalmoon.core.title.CobaltStyle;
import dev.cobalmoon.core.ui.LoadingScreenStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.FocusableTextWidget;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The message screens shown while a world opens or closes ("Preparing resources", "Reading world data", "Saving
 * world"…) in Cobalmoon's style: the same card as the loading screen, with the screen's own message. They report no
 * percentage, so the bar glides. Only the drawing changes; the text widget stays (hidden) for narration and focus.
 */
@Mixin(value = GenericMessageScreen.class, priority = 1100)
abstract class MessageScreenMixin {
    @Shadow private FocusableTextWidget textWidget;

    @Inject(method = "init", at = @At("TAIL"))
    private void cobalmoon$hideText(CallbackInfo ci) {
        if (textWidget != null) textWidget.visible = !TitleScreenModule.loadingScreen();
    }

    @Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$backdrop(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!TitleScreenModule.loadingScreen()) return;
        if (textWidget != null) textWidget.visible = false;
        if (Minecraft.getInstance().level == null && TitleScreenModule.menuBackground()) {
            CobaltStyle.menuBackdrop(new VersionCanvas(g), g.guiWidth(), g.guiHeight(), mouseX, mouseY);
            card(g);
            ci.cancel();
        }
    }

    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void cobalmoon$card(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (TitleScreenModule.loadingScreen()) card(g);
    }

    private void card(GuiGraphicsExtractor g) {
        LoadingScreenStyle.message(new VersionCanvas(g), this, ((Screen) (Object) this).getTitle().getString(), null, -1);
    }
}
