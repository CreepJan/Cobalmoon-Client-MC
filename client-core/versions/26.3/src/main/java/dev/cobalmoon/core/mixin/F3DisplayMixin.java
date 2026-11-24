/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cobalmoon.core.modules.F3Display;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * F3 Display (26.3): Minecraft's debug text columns drawn at the chosen size (each column keeps its side), with the
 * chosen background, colours and shadow. The lines themselves are Minecraft's.
 */
@Mixin(value = DebugScreenOverlay.class, priority = 1100)
abstract class F3DisplayMixin {
    @Inject(method = "extractLines", at = @At("HEAD"))
    private void cobalmoon$scaleStart(GuiGraphicsExtractor g, List<String> lines, boolean left, int width, CallbackInfo ci) {
        g.pose().pushMatrix();
        float s = F3Display.scale();
        if (s != 1f) {
            float pivot = left ? 0f : g.guiWidth();
            g.pose().translate(pivot, 0f);
            g.pose().scale(s, s);
            g.pose().translate(-pivot, 0f);
        }
    }

    @Inject(method = "extractLines", at = @At("RETURN"))
    private void cobalmoon$scaleEnd(GuiGraphicsExtractor g, List<String> lines, boolean left, int width, CallbackInfo ci) {
        g.pose().popMatrix();
    }

    @WrapOperation(method = "extractLines", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V"))
    private void cobalmoon$background(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int color, Operation<Void> original) {
        int c = F3Display.background(color);
        if ((c >>> 24) != 0) original.call(g, x0, y0, x1, y1, c);
    }

    @WrapOperation(method = "extractLines", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V"))
    private void cobalmoon$line(GuiGraphicsExtractor g, Font font, String line, int x, int y, int color, boolean shadow, Operation<Void> original) {
        line = dev.cobalmoon.core.modules.StreamerMode.f3Line(line);
        boolean sh = F3Display.shadow(shadow);
        int cut = F3Display.twoColors() ? F3Display.split(line) : -1;
        if (cut < 0) {
            original.call(g, font, line, x, y, F3Display.labelColor(color), sh);
            return;
        }
        String label = line.substring(0, cut), value = line.substring(cut);
        original.call(g, font, label, x, y, F3Display.labelColor(color), sh);
        original.call(g, font, value, x + font.width(label), y, F3Display.valueColor(color), sh);
    }
}
