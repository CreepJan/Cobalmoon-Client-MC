/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.cobalmoon.core.compat.VersionCanvas;
import dev.cobalmoon.core.modules.TitleScreenModule;
import dev.cobalmoon.core.ui.LoadingScreenStyle;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The progress screen (a header, a stage and the game's own percentage) in Cobalmoon's style. Its logic (closing when
 * stopped) stays vanilla's; only its two lines of text are replaced by the card.
 */
@Mixin(value = ProgressScreen.class, priority = 1100)
abstract class ProgressScreenMixin {
    @Shadow private Component header;
    @Shadow private Component stage;
    @Shadow private int progress;

    @WrapWithCondition(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;centeredText(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"))
    private boolean cobalmoon$text(GuiGraphicsExtractor g, Font font, Component text, int x, int y, int color) {
        return !TitleScreenModule.loadingScreen();
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void cobalmoon$card(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!TitleScreenModule.loadingScreen()) return;
        LoadingScreenStyle.message(new VersionCanvas(g), this, header == null ? null : header.getString(),
                stage == null ? null : stage.getString(), stage != null && progress > 0 ? progress : -1);
    }
}
