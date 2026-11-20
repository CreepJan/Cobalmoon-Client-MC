/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.render;

import net.minecraft.world.inventory.tooltip.TooltipComponent;

/**
 * A picture drawn inside an item's tooltip (shulker contents, food values). Minecraft lays it out below the tooltip
 * text and keeps the whole tooltip on screen; each version wraps it in its own tooltip part.
 */
public interface TooltipPicture extends TooltipComponent {
    /** Width and height in GUI pixels for a screen {@code screenHeight} tall. */
    int[] size(int screenHeight);

    /** Draws with the top-left corner at (x, y). */
    void draw(GuiCanvas c, int x, int y, int screenHeight);
}
