/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.compat;

import dev.cobalmoon.core.render.TooltipPicture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;

/**
 * (26.3) A Cobalmoon tooltip picture as a part of Minecraft's tooltip, which lays it out under the text and keeps it
 * on screen. The drawing itself is shared with the other version through {@link VersionCanvas}.
 */
final class PictureTooltipComponent implements ClientTooltipComponent {
    private final TooltipPicture picture;

    PictureTooltipComponent(TooltipPicture picture) {
        this.picture = picture;
    }

    private static int screenHeight() {
        return Minecraft.getInstance().getWindow().getGuiScaledHeight();
    }

    @Override public int getHeight(Font font) { return picture.size(screenHeight())[1]; }

    @Override public int getWidth(Font font) { return picture.size(screenHeight())[0]; }

    @Override
    public void extractImage(Font font, int x, int y, int width, int height, net.minecraft.client.gui.GuiGraphicsExtractor g) {
        picture.draw(new VersionCanvas(g), x, y, screenHeight());
    }

    static void register() {
        net.fabricmc.fabric.api.client.rendering.v1.ClientTooltipComponentCallback.EVENT.register(data -> data instanceof TooltipPicture p ? new PictureTooltipComponent(p) : null);
    }
}
