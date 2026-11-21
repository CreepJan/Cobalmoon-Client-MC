/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Inventory Tweaks: where a container is drawn, to place the search field above it (same on 1.21.11 and 26.x). */
@Mixin(AbstractContainerScreen.class)
public interface ContainerScreenAccessor {
    @Accessor("leftPos") int cobalmoon$left();

    @Accessor("topPos") int cobalmoon$top();

    @Accessor("imageWidth") int cobalmoon$width();
}
