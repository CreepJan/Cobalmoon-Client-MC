/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.ui;

import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.title.RoundRect;
import net.minecraft.client.Minecraft;

import java.util.Locale;

/**
 * Cobalmoon's look for the world loading screen (joining a world or server, changing dimension): a glass card like
 * the client menu with the brand, what is happening and a progress bar. Only the drawing changes; the game loads and
 * closes the screen exactly as before.
 *
 * <p>Progress is real or not shown: a percentage only while Minecraft reports one (a world on this computer, while its
 * server prepares the terrain); otherwise the bar moves back and forth without a number.
 */
public final class LoadingScreenStyle {
    /** Why the screen shows (from the game). */
    public enum Kind { NETHER_PORTAL, END_PORTAL, OTHER }

    /**
     * What the game tells about the load this frame.
     *
     * @param stage    the integrated server's stage name (START_SERVER, PREPARE_GLOBAL_SPAWN, LOAD_INITIAL_CHUNKS,
     *                 LOAD_PLAYER_CHUNKS), or null when there is none (a server, or a dimension change)
     * @param progress the server's progress 0..1, meaningful only with a stage
     * @param ready    the world is ready: the screen is about to close
     */
    public record Info(Kind kind, String stage, float progress, boolean ready, boolean hasPlayer) {}

    private static Object screen;      // the screen the animation state belongs to
    private static long shownAt, lastFrame;
    private static float shown = 0f;   // the bar's drawn progress, eased towards the real one
    private static float indeterminate; // phase of the moving bar

    private LoadingScreenStyle() {}

    /** The headline, a key of the language files. Tested. */
    static String titleKey(Info i, boolean hasLevel) {
        return switch (i.kind()) {
            case NETHER_PORTAL -> "cobalmoon.loading.title.nether";
            case END_PORTAL -> "cobalmoon.loading.title.end";
            case OTHER -> hasLevel ? "cobalmoon.loading.title.terrain" : "cobalmoon.loading.title.world";
        };
    }

    /** What is happening now, a key of the language files, from the real stage the game reports. Tested. */
    static String phaseKey(Info i) {
        if (i.ready()) return "cobalmoon.loading.phase.ready";
        if (i.stage() != null && i.progress() < 0.999f) {
            return "cobalmoon.loading.phase." + i.stage().toLowerCase(Locale.ROOT);
        }
        return i.hasPlayer() ? "cobalmoon.loading.phase.chunks" : "cobalmoon.loading.phase.receiving";
    }

    /** Whether a real percentage can be shown. Tested. */
    static boolean determinate(Info i) {
        return i.ready() || (i.stage() != null && i.progress() < 0.999f);
    }

    /** Draws the card over the (vanilla, or Cobalmoon) background. {@code owner} is the screen, to restart animations. */
    public static void draw(GuiCanvas c, Object owner, Info info, boolean hasLevel) {
        card(c, owner, Tr.of(titleKey(info, hasLevel)), Tr.of(phaseKey(info)), determinate(info),
                info.ready() ? 1f : Math.max(0f, Math.min(1f, info.progress())), info.ready());
    }

    /**
     * The other screens shown while a world opens or closes ("Preparing resources", "Reading world data", "Saving
     * world"…): their own message as the title, an optional detail, and a percentage only when the screen has one.
     *
     * @param percent the screen's own progress 0..100, or -1 when it has none
     */
    public static void message(GuiCanvas c, Object owner, String title, String detail, int percent) {
        String head = title == null || title.isBlank() ? Tr.of("cobalmoon.loading.title.world") : title;
        String sub = detail == null || detail.isBlank() ? Tr.of("cobalmoon.loading.phase.wait") : detail;
        card(c, owner, head, sub, percent > 0, Math.max(0, Math.min(100, percent)) / 100f, false);
    }

    private static void card(GuiCanvas c, Object owner, String titleText, String phaseText, boolean det, float target, boolean ready) {
        Minecraft mc = Minecraft.getInstance();
        int gs = Math.max(1, mc.getWindow().getGuiScale());
        int W = c.screenWidth() * gs, H = c.screenHeight() * gs;
        float dp = Math.max(0.5f, Math.min(1.6f, Math.min(W / 1600f, H / 900f)));
        long now = System.nanoTime();
        if (owner != screen) {
            screen = owner;
            shownAt = now;
            lastFrame = now;
            shown = 0f;
            indeterminate = 0f;
        }
        float dt = Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        float age = (now - shownAt) / 1e9f;

        if (det) shown += (target - shown) * (1f - (float) Math.exp(-dt * 7f));
        indeterminate += dt * 0.55f;

        c.push(0, 0, 1f / gs);
        try {
            // a soft cobalt shade behind the card, so the text reads on any background
            c.gradient(0, 0, W, H, 0x30060B1C, 0x8A050914);

            float in = Math.min(1f, age / 0.28f);
            in = in * in * (3 - 2 * in);
            float prevAlpha = c.setAlpha(c.alpha() * in);
            try {
                int margin = d(24, dp);
                int cw = Math.min(W - 2 * margin, d(470, dp));
                int pad = d(24, dp);
                int title = fs(21, dp), phase = fs(13, dp), small = fs(11, dp);
                int eh = d(26, dp), ew = eh * 385 / 270;
                int barH = Math.max(4, d(8, dp));
                int ch = pad + eh + d(18, dp) + title + d(10, dp) + phase + d(20, dp) + barH + d(12, dp) + small + pad;
                int cx = (W - cw) / 2;
                int cy = (H - ch) / 2 + Math.round((1f - in) * d(10, dp));

                RoundRect.glow(c, cx, cy, cw, ch, d(18, dp), 0x553D6BFF, 0.6f);
                Glass.panel(c, cx, cy, cw, ch, d(18, dp), Glass.WINDOW, Glass.BORDER);
                int ix = cx + pad, iw = cw - 2 * pad, y = cy + pad;

                // brand, discreet
                c.image("textures/gui/title_emblem.png", ix - d(3, dp), y, ew, eh, 385, 270, 0xFFFFFFFF);
                int bx = ix - d(3, dp) + ew + d(6, dp);
                String brand = "COBALMOON CLIENT";
                c.uiText(Glass.ellipsize(c, brand, ix + iw - bx, small, true), bx, y + (eh - small) / 2, small, true, Glass.FAINT);
                y += eh + d(18, dp);

                c.uiText(Glass.ellipsize(c, titleText, iw, title, true), ix, y, title, true, Glass.TEXT);
                y += title + d(10, dp);

                // what is happening, with a quiet pulsing dot
                int dotR = Math.max(2, d(4, dp));
                float pulse = 0.55f + 0.45f * (float) Math.sin(age * 4.0);
                int dotColor = ready ? Glass.OK : Glass.withAlpha(Glass.SKY, Math.round(255 * pulse));
                Glass.dot(c, ix + dotR, y + phase / 2, dotR, dotColor);
                int tx = ix + dotR * 2 + d(8, dp);
                c.uiText(Glass.ellipsize(c, phaseText, ix + iw - tx, phase, false), tx, y, phase, false, Glass.MUTED);
                y += phase + d(20, dp);

                // the bar: real progress, or a gliding segment when the game gives none
                RoundRect.fill(c, ix, y, iw, barH, barH / 2, 0x40A9C1FF);
                if (det) {
                    int fw = Math.max(barH, Math.round(iw * shown));
                    RoundRect.gradient(c, ix, y, fw, barH, barH / 2, Glass.COBALT_SOFT, Glass.COBALT);
                    float sheen = (age * 0.6f) % 1.4f - 0.2f; // a light passing along the filled part
                    int sw = Math.max(barH, iw / 8), sx = ix + Math.round(sheen * fw) - sw / 2;
                    int x1 = Math.max(ix, sx), x2 = Math.min(ix + fw, sx + sw);
                    if (x2 - x1 > barH) RoundRect.fill(c, x1, y, x2 - x1, barH, barH / 2, 0x40FFFFFF);
                } else {
                    float t = (float) (0.5 - 0.5 * Math.cos(indeterminate * Math.PI * 2)); // eases at both ends
                    int sw = Math.max(barH * 3, Math.round(iw * 0.32f));
                    int sx = ix + Math.round(t * (iw - sw));
                    RoundRect.gradient(c, sx, y, sw, barH, barH / 2, Glass.COBALT_SOFT, Glass.COBALT);
                }
                y += barH + d(12, dp);

                // a number only when it is real
                String left = Tr.of(det ? "cobalmoon.loading.progress" : "cobalmoon.loading.waiting");
                c.uiText(Glass.ellipsize(c, left, iw * 2 / 3, small, false), ix, y, small, false, Glass.FAINT);
                if (det) {
                    String pct = Math.round(shown * 100) + "%";
                    c.uiText(pct, ix + iw - c.uiWidth(pct, small, true), y, small, true, Glass.SKY);
                }
            } finally {
                c.setAlpha(prevAlpha);
            }
        } finally {
            c.pop();
        }
    }

    private static int d(float v, float dp) { return Math.round(v * dp); }

    private static int fs(float v, float dp) { return UiFont.snap(Math.max(9f, v * dp)); }
}
