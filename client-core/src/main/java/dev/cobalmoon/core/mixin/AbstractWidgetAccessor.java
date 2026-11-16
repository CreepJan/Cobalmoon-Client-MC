/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A widget's fade (screens fade their buttons in); the cobalt style honours it. */
@Mixin(AbstractWidget.class)
public interface AbstractWidgetAccessor {
    @Accessor("alpha")
    float cobalmoon$alpha();
}
