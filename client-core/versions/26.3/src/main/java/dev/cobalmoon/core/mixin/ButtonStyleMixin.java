/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.compat.VersionCanvas;
import dev.cobalmoon.core.modules.TitleScreenModule;
import dev.cobalmoon.core.title.CobaltStyle;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla buttons get the cobalt look: only the background sprite is replaced, so labels, icons and
 * behaviour stay Minecraft's (and other mods' buttons that draw their own background are untouched).
 */
@Mixin(value = AbstractButton.class, priority = 1100)
abstract class ButtonStyleMixin {
    @Unique private final long[] cobalmoon$anim = CobaltStyle.newState();

    @Inject(method = "extractDefaultSprite", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$cobaltButton(GuiGraphicsExtractor g, CallbackInfo ci) {
        if (!TitleScreenModule.buttons()) return;
        AbstractWidget w = (AbstractWidget) (Object) this;
        float hover = CobaltStyle.animate(cobalmoon$anim, w.isHoveredOrFocused(), w.isHovered(), w.isActive());
        float alpha = ((AbstractWidgetAccessor) this).cobalmoon$alpha();
        CobaltStyle.button(new VersionCanvas(g), w.getX(), w.getY(), w.getWidth(), w.getHeight(), false, w.isActive(), hover, alpha);
        ci.cancel();
    }
}
