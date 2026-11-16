/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.cobalmoon.core.compat.VersionCanvas;
import dev.cobalmoon.core.modules.TitleScreenModule;
import dev.cobalmoon.core.title.CobaltStyle;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Vanilla sliders (volume, FOV…) get a cobalt track that fills up to a glowing handle. */
@Mixin(value = AbstractSliderButton.class, priority = 1100)
abstract class SliderStyleMixin {
    @Shadow protected double value;
    @Unique private final long[] cobalmoon$anim = CobaltStyle.newState();

    @WrapOperation(method = "extractWidgetRenderState", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V"))
    private void cobalmoon$track(GuiGraphicsExtractor g, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h, int color, Operation<Void> original) {
        if (!TitleScreenModule.buttons()) {
            original.call(g, pipeline, sprite, x, y, w, h, color);
            return;
        }
        AbstractWidget self = (AbstractWidget) (Object) this;
        float hover = CobaltStyle.animate(cobalmoon$anim, self.isHoveredOrFocused(), self.isHovered(), self.isActive());
        CobaltStyle.sliderTrack(new VersionCanvas(g), x, y, w, h, value, self.isActive(), hover, (color >>> 24) / 255f);
    }

    @WrapOperation(method = "extractWidgetRenderState", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V"))
    private void cobalmoon$handle(GuiGraphicsExtractor g, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h, int color, Operation<Void> original) {
        if (!TitleScreenModule.buttons()) {
            original.call(g, pipeline, sprite, x, y, w, h, color);
            return;
        }
        AbstractWidget self = (AbstractWidget) (Object) this;
        float hover = Float.intBitsToFloat((int) cobalmoon$anim[0]);
        CobaltStyle.sliderHandle(new VersionCanvas(g), x, y + 1, w, h - 2, self.isActive(), hover, (color >>> 24) / 255f);
    }
}
