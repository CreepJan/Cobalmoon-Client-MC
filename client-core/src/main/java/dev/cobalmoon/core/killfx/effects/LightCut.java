/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx.effects;

import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.killfx.KillCanvas;
import dev.cobalmoon.core.killfx.KillEffectBase;
import dev.cobalmoon.core.killfx.KillInstance;
import dev.cobalmoon.core.killfx.KillSnapshot;
import dev.cobalmoon.core.modules.PlayerKillEffects;

/**
 * Light Cut: the replica holds still for a short beat (only the effect pauses: the game keeps running and your camera is
 * yours), then a thin line of light crosses beside it, a fainter second trail follows, both fade, and the replica
 * dissolves into a few points of light. Icy white by default. The line passes beside the body, not through it.
 */
public final class LightCut extends KillEffectBase {
    public enum Direction { DIAGONAL, DIAGONAL_REVERSE, HORIZONTAL, VERTICAL }

    final ColorSetting color;
    final EnumSetting<Direction> direction;
    final NumberSetting thickness, length, points, pause, duration;
    public static final int MAX_POINTS = 24;

    public LightCut(PlayerKillEffects.SettingFactory f) {
        super("lightcut", f);
        color = color(look, "color", 0xFFE9F7FF);
        direction = choice(look, "direction", Direction.DIAGONAL);
        thickness = number(look, "thickness", 0.035, 0.01, 0.1, 0.005);
        length = number(look, "length", 3, 1.5, 5, 0.1);
        points = number(look, "points", 10, 3, MAX_POINTS, 1);
        pause = number(motion, "pause", 0.15, 0, 0.4, 0.05);
        duration = number(motion, "duration", 1.4, 0.8, 3, 0.1);
    }

    @Override public float duration() { return duration.get().floatValue(); }

    @Override
    public void draw(KillInstance k, float t, float fade, KillCanvas c) {
        KillSnapshot s = k.snapshot;
        float p = pause.get().floatValue(), cut = t - p; // seconds since the cut started
        float dissolve = smooth(0.08f, 0.3f, cut);
        replica(c, s, 0, 0, 0, 0, 1f, 0, fade * (1f - dissolve), null);
        float ox = (float) (s.x() - c.camX()), oy = (float) (s.y() - c.camY()), oz = (float) (s.z() - c.camZ());
        float len = length.get().floatValue(), th = thickness.get().floatValue();
        int n = Math.max(3, Math.min(MAX_POINTS, points.intValue()));
        float rest = duration() - p;
        c.quads(out -> {
            if (cut < 0f) return; // the beat: everything holds still
            // the line, in the plane facing you, beside the body (offset to the side)
            float[] b = basis(styleBasis, ox, oy + 1f, oz);
            float dx, dy;
            switch (direction.get()) {
                case DIAGONAL -> { dx = 0.75f; dy = 0.66f; }
                case DIAGONAL_REVERSE -> { dx = -0.75f; dy = 0.66f; }
                case HORIZONTAL -> { dx = 1f; dy = 0f; }
                default -> { dx = 0f; dy = 1f; }
            }
            float sideU = 0.55f, sideV = 0f; // beside the body, not through it
            if (direction.get() == Direction.VERTICAL) sideU = 0.6f;
            if (direction.get() == Direction.HORIZONTAL) { sideU = 0f; sideV = 1.25f; }
            for (int line = 0; line < 2; line++) {
                float delay = line * 0.05f, off = line * 0.16f;
                float grow = easeOut(Math.min(1f, Math.max(0f, (cut - delay) / 0.12f)));
                float a = fade * (line == 0 ? 1f : 0.35f) * (1f - smooth(0.15f, rest * 0.55f, cut - delay));
                if (grow <= 0f || a <= 0.01f) continue;
                int m = 16;
                for (int i = 0; i < m; i++) {
                    float f = i / (float) (m - 1);
                    float along = (-0.5f + f * grow) * len;
                    float u = sideU + off * -dy + along * dx, v = 1f + sideV + off * dx + along * dy - 1f;
                    planar(b, ox, oy + 1f, oz, i, u, v);
                    wid[i] = th * (line == 0 ? 1f : 0.6f) * (float) Math.sin(Math.PI * Math.max(0.05f, f));
                    cols[i] = alpha(color.get(), a);
                }
                ribbon(m, false, false, out);
            }
            // the replica turns into a few points of light that drift and fade
            float life = smooth(0.08f, rest * 0.9f, cut);
            if (life > 0f && life < 1f) {
                for (int i = 0; i < n; i++) {
                    float[] q = bodyPoint(k.random(i * 4), k.random(i * 4 + 1), k.random(i * 4 + 2), s.bodyYaw());
                    float drift = easeOut(life) * 0.6f;
                    glowDot(ox + q[0] * (1f + drift), oy + q[1] + drift * 0.8f * k.random(i * 4 + 3), oz + q[2] * (1f + drift),
                            0.05f, color.get(), fade * Math.min(1f, life * 8f) * (1f - life), out);
                }
            }
        });
    }
}
