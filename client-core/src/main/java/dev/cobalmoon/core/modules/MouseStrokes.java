/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudCanvas;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.compat.Platform;
import net.minecraft.client.Minecraft;

/**
 * Mouse Strokes: a short trail of your recent mouse movement, drawn in a small HUD area.
 *
 * <p>In game the cursor is captured, so there is no cursor position to show. The trail is built from the same
 * relative turn Minecraft applies to your view each frame (read where {@code MouseHandler.turnPlayer} hands it to
 * the player, after sensitivity and invert-Y; identical in 1.21.11 and 26.3): a point that moves with each turn and
 * glides back to the centre, so the trail shows direction and speed, not a position. Only read, never changed; the
 * points live in memory for a couple of seconds at most and are cleared when a screen opens, the window loses focus
 * or you leave the world.
 */
public final class MouseStrokes extends Module {
    /** Most points kept; older ones are overwritten (no allocation per frame). */
    static final int MAX_POINTS = 240;

    private static MouseStrokes instance;

    final NumberSetting size = setting(new NumberSetting("size", "cobalmoon.strokes.size", 70, 30, 160, 1));
    final NumberSetting sensitivity = setting(new NumberSetting("sensitivity", "cobalmoon.strokes.sensitivity", 1, 0.1, 5, 0.1));
    final NumberSetting thickness = setting(new NumberSetting("thickness", "cobalmoon.strokes.thickness", 2, 1, 5, 1));
    final NumberSetting duration = setting(new NumberSetting("duration", "cobalmoon.strokes.duration", 0.6, 0.1, 2, 0.05));
    final NumberSetting smoothing = setting(new NumberSetting("smoothing", "cobalmoon.strokes.smoothing", 0.3, 0, 0.9, 0.05));
    final ColorSetting color = setting(new ColorSetting("color", "cobalmoon.strokes.color", 0xFF9DB6FF));
    final ColorSetting background = setting(new ColorSetting("background", "cobalmoon.strokes.background", 0x660A1226));
    final BooleanSetting centre = setting(new BooleanSetting("centre", "cobalmoon.strokes.centre", true));

    private final float[] xs = new float[MAX_POINTS], ys = new float[MAX_POINTS];
    private final long[] ts = new long[MAX_POINTS];
    private int head, count;
    private float px, py, sdx, sdy;
    private long lastNanos;

    public MouseStrokes() {
        super("mouse_strokes", "cobalmoon.module.mouse_strokes", "cobalmoon.module.mouse_strokes.desc", Category.HUD);
        instance = this;
        on(Events.ClientTick.class, e -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || Platform.isScreenOpen() || !mc.isWindowActive()) clear();
        });
        on(Events.ServerLeave.class, e -> clear());
        hud(new Element());
    }

    public static MouseStrokes module() { return instance; }

    public void clear() {
        head = count = 0;
        px = py = sdx = sdy = 0;
        lastNanos = 0;
    }

    @Override
    protected void onDisable() { clear(); }

    /** The relative turn Minecraft is about to apply to the view (only observed). */
    public static void turned(double dx, double dy) {
        MouseStrokes m = instance;
        if (m == null || !m.isEnabled() || Platform.isScreenOpen()) return;
        m.add((float) dx, (float) dy, System.nanoTime());
    }

    void add(float dx, float dy, long now) {
        float half = size.get().floatValue() / 2f;
        float k = smoothing.get().floatValue();
        sdx = sdx * k + dx * (1 - k);
        sdy = sdy * k + dy * (1 - k);
        double dt = lastNanos == 0 ? 0.016 : Math.min(0.25, (now - lastNanos) / 1e9);
        lastNanos = now;
        float back = (float) Math.exp(-dt / Math.max(0.05, duration.get() * 0.5)); // glide back to the centre
        float gain = 0.15f * sensitivity.get().floatValue();
        px = clamp(px * back + sdx * gain, half);
        py = clamp(py * back + sdy * gain, half);
        xs[head] = px;
        ys[head] = py;
        ts[head] = now;
        head = (head + 1) % MAX_POINTS;
        if (count < MAX_POINTS) count++;
    }

    static float clamp(float v, float half) {
        return Math.max(-half, Math.min(half, v));
    }

    /** Points still inside the duration, oldest first, as {x, y, age 0..1}. Tested. */
    int visible(long now, float[] outX, float[] outY, float[] outAge) {
        long life = Math.round(duration.get() * 1e9);
        int n = 0;
        for (int i = count; i >= 1; i--) {
            int idx = Math.floorMod(head - i, MAX_POINTS);
            long age = now - ts[idx];
            if (age > life) continue;
            outX[n] = xs[idx];
            outY[n] = ys[idx];
            outAge[n] = age / (float) life;
            n++;
        }
        return n;
    }

    private final float[] vx = new float[MAX_POINTS], vy = new float[MAX_POINTS], va = new float[MAX_POINTS];

    /** Visible points now and the newest point's x (for tests and the panel). */
    public float[] state() {
        int n = visible(System.nanoTime(), vx, vy, va);
        return new float[]{n, n == 0 ? 0 : vx[n - 1]};
    }

    private final class Element extends HudElement {
        Element() {
            super("mouse_strokes", "cobalmoon.module.mouse_strokes", new HudLayout(Anchor.BOTTOM_RIGHT, 6, 60));
        }

        @Override public boolean supportsBackground() { return false; }

        @Override public int width(HudCanvas c, boolean preview) { return size.intValue(); }

        @Override public int height(HudCanvas c, boolean preview) { return size.intValue(); }

        @Override
        public void render(HudCanvas c, boolean preview) {
            int s = size.intValue(), half = s / 2;
            // its own background colour, in the HUD's panel look (rounded, edge, shadow)
            if (c instanceof dev.cobalmoon.core.render.GuiCanvas g && c.style().base() != dev.cobalmoon.api.hud.HudStyle.Base.MINIMAL) {
                dev.cobalmoon.core.render.Panels.box(g, 0, 0, s, s, c.style(), background.get());
            } else {
                c.fill(0, 0, s, s, background.get());
            }
            int n;
            if (preview && count == 0) {
                n = sampleTrail(System.nanoTime(), half);
            } else {
                n = visible(System.nanoTime(), vx, vy, va);
            }
            int t = thickness.intValue(), base = color.get();
            for (int i = 1; i < n; i++) {
                int a = Math.round(((base >>> 24) & 0xFF) * (1 - va[i]));
                if (a <= 4) continue;
                line(c, half + vx[i - 1], half + vy[i - 1], half + vx[i], half + vy[i], t, (a << 24) | (base & 0xFFFFFF), s);
            }
            if (centre.get()) {
                int d = Math.max(1, t);
                c.fill(half - d, half - d, half + d, half + d, (0xCC << 24) | (base & 0xFFFFFF));
            }
        }

        /** A figure-eight drawn in the preview (HUD editor and the module panel), clearly not real input. */
        private int sampleTrail(long now, int half) {
            int n = 40;
            double t0 = now / 1e9;
            for (int i = 0; i < n; i++) {
                double t = t0 - (n - 1 - i) * 0.02;
                vx[i] = (float) (Math.sin(t * 2.2) * half * 0.6);
                vy[i] = (float) (Math.sin(t * 4.4) * half * 0.3);
                va[i] = (n - 1 - i) / (float) n;
            }
            return n;
        }
    }

    /** A thick line from fills, stepping one pixel at a time, clipped to the area. */
    private static void line(HudCanvas c, float x0, float y0, float x1, float y1, int t, int col, int s) {
        float dx = x1 - x0, dy = y1 - y0;
        int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy))));
        if (steps > 400) steps = 400;
        for (int i = 0; i <= steps; i++) {
            int x = Math.round(x0 + dx * i / steps - t / 2f), y = Math.round(y0 + dy * i / steps - t / 2f);
            int xa = Math.max(0, x), ya = Math.max(0, y), xb = Math.min(s, x + t), yb = Math.min(s, y + t);
            if (xb > xa && yb > ya) c.fill(xa, ya, xb, yb, col);
        }
    }
}
