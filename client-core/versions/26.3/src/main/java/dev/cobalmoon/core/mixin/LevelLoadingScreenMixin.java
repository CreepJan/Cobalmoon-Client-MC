/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.cobalmoon.core.compat.VersionCanvas;
import dev.cobalmoon.core.modules.TitleScreenModule;
import dev.cobalmoon.core.title.CobaltStyle;
import dev.cobalmoon.core.ui.LoadingScreenStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.multiplayer.LevelLoadTracker;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.progress.ChunkLoadStatusView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The world loading screen in Cobalmoon's style: vanilla's chunk map, text and bar are skipped and the Cobalmoon card is
 * drawn instead. Everything else (loading, narration, closing when the world is ready) stays vanilla's.
 */
@Mixin(value = LevelLoadingScreen.class, priority = 1100)
abstract class LevelLoadingScreenMixin {
    @Shadow private LevelLoadTracker loadTracker;
    @Shadow private LevelLoadingScreen.Reason reason;
    /** Opened from the menus (no world yet): keeps Cobalmoon's backdrop and title until it closes, even once the world arrives. */
    @org.spongepowered.asm.mixin.Unique private Boolean cobalmoon$fromMenus;

    @org.spongepowered.asm.mixin.Unique
    private boolean cobalmoon$fromMenus() {
        if (cobalmoon$fromMenus == null) cobalmoon$fromMenus = Minecraft.getInstance().level == null;
        return cobalmoon$fromMenus;
    }

    @WrapWithCondition(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/LevelLoadingScreen;extractChunksForRendering(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIIILnet/minecraft/server/level/progress/ChunkLoadStatusView;)V"))
    private boolean cobalmoon$chunks(GuiGraphicsExtractor g, int x, int y, int a, int b, ChunkLoadStatusView view) {
        return !TitleScreenModule.loadingScreen();
    }

    @WrapWithCondition(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;centeredText(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"))
    private boolean cobalmoon$text(GuiGraphicsExtractor g, Font font, Component text, int x, int y, int color) {
        return !TitleScreenModule.loadingScreen();
    }

    @WrapWithCondition(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/LevelLoadingScreen;drawProgressBar(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIIIF)V"))
    private boolean cobalmoon$bar(LevelLoadingScreen self, GuiGraphicsExtractor g, int x, int y, int w, int h, float p) {
        return !TitleScreenModule.loadingScreen();
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void cobalmoon$card(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!TitleScreenModule.loadingScreen() || loadTracker == null) return;
        Minecraft mc = Minecraft.getInstance();
        var stage = ((LevelLoadTrackerAccessor) loadTracker).cobalmoon$stage();
        LoadingScreenStyle.Kind kind = reason == null ? LoadingScreenStyle.Kind.OTHER : switch (reason) {
            case NETHER_PORTAL -> LoadingScreenStyle.Kind.NETHER_PORTAL;
            case END_PORTAL -> LoadingScreenStyle.Kind.END_PORTAL;
            default -> LoadingScreenStyle.Kind.OTHER;
        };
        var info = new LoadingScreenStyle.Info(kind, stage == null ? null : stage.name(),
                loadTracker.hasProgress() ? loadTracker.serverProgress() : 0f, loadTracker.isLevelReady(), mc.player != null);
        LoadingScreenStyle.draw(new VersionCanvas(g), this, info, !cobalmoon$fromMenus());
    }

    /** Joining from the menus (no world behind yet): Cobalmoon's space backdrop instead of the panorama. */
    @Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$backdrop(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!TitleScreenModule.loadingScreen() || !TitleScreenModule.menuBackground()) return;
        if (!cobalmoon$fromMenus() || (reason != null && reason != LevelLoadingScreen.Reason.OTHER)) return;
        CobaltStyle.menuBackdrop(new VersionCanvas(g), g.guiWidth(), g.guiHeight(), mouseX, mouseY);
        ci.cancel();
    }
}
