/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cobalmoon.core.modules.AudioSubtitles;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.SubtitleOverlay;
import net.minecraft.network.chat.Component;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Audio Subtitles (26.3): Minecraft's subtitles, drawn with the chosen place, size, colours, shadow, background and
 * duration. Which sounds get a subtitle and their arrows stay Minecraft's.
 */
@Mixin(value = SubtitleOverlay.class, priority = 1100)
abstract class AudioSubtitlesMixin {
    @ModifyConstant(method = "extractRenderState", constant = @Constant(doubleValue = 3000.0))
    private double cobalmoon$duration(double vanilla) {
        return AudioSubtitles.durationMs(vanilla);
    }

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lorg/joml/Matrix3x2fStack;translate(FF)Lorg/joml/Matrix3x2f;"))
    private Matrix3x2f cobalmoon$place(Matrix3x2fStack pose, float x, float y, Operation<Matrix3x2f> original) {
        var w = Minecraft.getInstance().getWindow();
        float[] p = AudioSubtitles.position(x, y, w.getGuiScaledWidth(), w.getGuiScaledHeight());
        return original.call(pose, p[0], p[1]);
    }

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lorg/joml/Matrix3x2fStack;scale(FF)Lorg/joml/Matrix3x2f;"))
    private Matrix3x2f cobalmoon$scale(Matrix3x2fStack pose, float x, float y, Operation<Matrix3x2f> original) {
        float s = AudioSubtitles.scale();
        return original.call(pose, x * s, y * s);
    }

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V"))
    private void cobalmoon$background(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int color, Operation<Void> original) {
        int c = AudioSubtitles.background(color);
        if ((c >>> 24) != 0) original.call(g, x0, y0, x1, y1, c);
    }

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Ljava/lang/String;III)V"))
    private void cobalmoon$arrow(GuiGraphicsExtractor g, Font font, String s, int x, int y, int color, Operation<Void> original) {
        g.text(font, s, x, y, AudioSubtitles.textColor(color), AudioSubtitles.shadow());
    }

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"))
    private void cobalmoon$text(GuiGraphicsExtractor g, Font font, Component s, int x, int y, int color, Operation<Void> original) {
        g.text(font, s, x, y, AudioSubtitles.textColor(color), AudioSubtitles.shadow());
    }
}
