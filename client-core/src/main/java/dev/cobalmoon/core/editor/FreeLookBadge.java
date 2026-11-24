/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.editor;

import dev.cobalmoon.core.modules.FreeLook;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.title.RoundRect;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;

import java.util.Locale;

/** A small cobalt glass pill at the top of the screen while FreeLook has the camera, so it is never a mystery. */
public final class FreeLookBadge {
    private FreeLookBadge() {}

    public static void draw(GuiCanvas c) {
        FreeLook m = FreeLook.module();
        if (m == null || !m.isEnabled() || !m.showsIndicator() || !FreeLook.overridesCamera()) return;
        float gs = (float) Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
        c.push(0, 0, 1f / gs);
        try {
            String text = Tr.of("cobalmoon.freelook.badge") + "  ·  "
                    + Tr.of("cobalmoon.freelook.mode." + m.modeName().toLowerCase(Locale.ROOT));
            int size = Math.round(9 * gs), padX = Math.round(8 * gs), h = Math.round(16 * gs);
            int w = c.uiWidth(text, size, true) + padX * 2 + Math.round(10 * gs);
            int x = Math.round(c.screenWidth() * gs / 2f - w / 2f), y = Math.round((dev.cobalmoon.core.modules.BrandHud.bottom() + 3) * gs);
            RoundRect.fill(c, x, y, w, h, h / 2, 0xB80C1530);
            RoundRect.ring(c, x, y, w, h, h / 2, 0x805B86FF);
            int dot = Math.max(3, Math.round(4 * gs));
            boolean live = FreeLook.capturing();
            RoundRect.fill(c, x + padX, y + (h - dot) / 2, dot, dot, dot / 2, live ? 0xFF4ADE9B : 0xFF9DB6FF);
            c.uiText(text, x + padX + dot + Math.round(5 * gs), y + (h - size) / 2, size, true, 0xFFE9EDF2);
        } finally {
            c.pop();
        }
    }
}
