/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.render;

import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.hud.HudStyle;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Draws HUD elements according to their layout and appearance. Shared by the in-game HUD and the HUD editor.
 *
 * <p>Each element is drawn with its appearance (the shared HUD Appearance, or its own): for the duration of the draw
 * the layout's colours and text shadow are those of the appearance (put back afterwards, like RGB mode), so every
 * element that reads its layout follows it, add-ons included; text elements also get the font, size and spacing
 * through the canvas. The panel is drawn here, rounded and in real pixels. In game, an element that appears fades
 * and grows in, and its panel follows size changes smoothly (both off with "animations" or "reduce animations").
 */
public final class HudRenderer {
    private HudRenderer() {}

    /** Screen-space rectangle of an element (scaled size). */
    public record Bounds(int x, int y, int w, int h) {
        public boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
        public int right() { return x + w; }
        public int bottom() { return y + h; }
    }

    /** Per element: how far it has faded in, its drawn panel width, when it was last drawn. Allocated once per element. */
    private static final class Motion {
        float shown, panelW = -1;
        long lastSeen;
    }

    private static final Map<HudElement, Motion> MOTION = new IdentityHashMap<>();
    private static final long APPEAR_GAP = 250_000_000L, APPEAR_NANOS = 180_000_000L;

    private static float guiScale() {
        try {
            return (float) net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale();
        } catch (Throwable t) {
            return 1f;
        }
    }

    public static Bounds bounds(HudElement e, GuiCanvas c, boolean preview) {
        HudLayout l = e.layout();
        HudStyle prev = HudStyles.begin(HudStyles.resolve(e), guiScale() * l.scale);
        try {
            int w = Math.max(1, Math.round(e.width(c, preview) * l.scale));
            int h = Math.max(1, Math.round(e.height(c, preview) * l.scale));
            int x = l.x(c.screenWidth(), w), y = l.y(c.screenHeight(), h);
            if (!e.locked()) y = dev.cobalmoon.core.modules.BrandHud.clearOf(dev.cobalmoon.core.modules.BrandHud.area(c), x, y, w, h, c.screenHeight());
            return new Bounds(x, y, w, h);
        } finally {
            HudStyles.end(prev);
        }
    }

    /** Draws one element; errors are reported instead of crashing the frame. */
    public static void render(HudElement e, GuiCanvas c, boolean preview, Consumer<Throwable> onError) {
        HudLayout l = e.layout();
        HudStyle s = HudStyles.resolve(e);
        // the appearance's colours for this draw (RGB mode on top), the saved ones put back afterwards
        int savedAccent = l.accentColor, savedText = l.textColor, savedBg = l.backgroundColor;
        boolean savedShadow = l.shadow, savedBackground = l.background;
        HudStyle prev = HudStyles.current();
        try {
            l.accentColor = s.accent();
            l.textColor = s.text();
            l.backgroundColor = s.background();
            l.shadow = s.textShadow();
            l.background = s.panel();
            Bounds b = bounds(e, c, preview);
            if (l.rgb) {
                // shifted by position so several RGB elements flow across the screen as one wave
                double offset = (b.x() + b.w() / 2.0) / Math.max(1, c.screenWidth()) * 0.35;
                l.accentColor = Rainbow.at(s.accent(), l.rgbSpeed, offset);
                if (l.rgbText) l.textColor = Rainbow.at(s.text(), l.rgbSpeed, offset + 0.12);
            }
            HudStyles.begin(s, guiScale() * l.scale);
            int w = e.width(c, preview), h = e.height(c, preview);
            float appear = 1f, panelW = w;
            if (!preview && s.animate() && !dev.cobalmoon.core.CobalmoonClient.reduceMotion()) {
                Motion m = MOTION.computeIfAbsent(e, k -> new Motion());
                long now = System.nanoTime();
                float dt = m.lastSeen == 0 ? 0f : Math.min(0.1f, (now - m.lastSeen) / 1e9f);
                if (m.lastSeen == 0 || now - m.lastSeen > APPEAR_GAP) { // (re)appears: fade in from nothing
                    m.shown = 0f;
                    m.panelW = w;
                    dt = 0f;
                }
                m.lastSeen = now;
                m.shown = Math.min(1f, m.shown + dt * 1e9f / APPEAR_NANOS);
                // the panel follows a change of size in about a tenth of a second
                m.panelW += (w - m.panelW) * (1f - (float) Math.exp(-dt * 22f));
                if (Math.abs(m.panelW - w) < 0.5f) m.panelW = w;
                appear = m.shown == 0f && dt == 0f ? 0.02f : m.shown;
                panelW = m.panelW;
            }
            float eased = 1f - (1f - appear) * (1f - appear) * (1f - appear);
            float prevAlpha = c.setAlpha(c.alpha() * l.opacity * eased);
            float grow = 0.96f + 0.04f * eased;
            c.push(b.x() + b.w() * (1 - grow) / 2f, b.y() + b.h() * (1 - grow) / 2f, l.scale * grow);
            try {
                if (l.background && e.supportsBackground()) {
                    int pw = Math.max(1, Math.round(panelW));
                    int px = e.layout().anchor.ax == 1 ? w - pw : e.layout().anchor.ax == 0.5f ? (w - pw) / 2 : 0;
                    Panels.box(c, px, 0, pw, h, s, s.background());
                }
                e.render(c, preview);
            } finally {
                c.pop();
                c.setAlpha(prevAlpha);
            }
        } catch (Throwable t) {
            onError.accept(t);
        } finally {
            HudStyles.end(prev);
            l.accentColor = savedAccent;
            l.textColor = savedText;
            l.backgroundColor = savedBg;
            l.shadow = savedShadow;
            l.background = savedBackground;
        }
    }
}
