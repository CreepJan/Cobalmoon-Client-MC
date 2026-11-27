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
 * Victory Emblem: above the place of the kill an emblem (a simple crown, a geometric badge, a star or rings) draws its
 * lines in a short sequence, pulses once, then breaks into points that fade. No text, no logo; it stays above head
 * height so it does not hide anyone near. Gold and white by default.
 */
public final class VictoryEmblem extends KillEffectBase {
    public enum Symbol { CROWN, BADGE, STAR, RINGS }

    final EnumSetting<Symbol> symbol;
    final ColorSetting color, color2;
    final NumberSetting scale, thickness, intensity, drawSpeed, duration;

    /** The emblems as closed outlines in a unit square (x right, y up), centred. */
    static final float[] CROWN = {-0.5f, -0.3f, 0.5f, -0.3f, 0.5f, 0.15f, 0.25f, -0.05f, 0f, 0.3f, -0.25f, -0.05f, -0.5f, 0.15f};
    static final float[] BADGE = {0f, 0.5f, 0.43f, 0.25f, 0.43f, -0.25f, 0f, -0.5f, -0.43f, -0.25f, -0.43f, 0.25f};
    static final float[] STAR = star(5, 0.5f, 0.22f), RINGS = star(24, 0.5f, 0.5f);

    public VictoryEmblem(PlayerKillEffects.SettingFactory f) {
        super("emblem", f);
        symbol = choice(look, "symbol", Symbol.CROWN);
        color = color(look, "color", 0xFFFFD24A);
        color2 = color(look, "color2", 0xFFFFFFFF);
        scale = number(look, "scale", 1, 0.5, 1.6, 0.05);
        thickness = number(look, "thickness", 0.045, 0.02, 0.1, 0.005);
        intensity = number(look, "intensity", 1, 0, 1.5, 0.05);
        drawSpeed = number(motion, "draw_speed", 1, 0.4, 2.5, 0.1);
        duration = number(motion, "duration", 2.4, 1.4, 4, 0.1);
    }

    @Override public float duration() { return duration.get().floatValue(); }

    /** The emblem's outline (pairs of x, y) for a symbol. Tested. */
    static float[] outline(Symbol s) {
        return switch (s) {
            case CROWN -> CROWN;
            case BADGE -> BADGE;
            case STAR -> STAR;
            case RINGS -> RINGS;
        };
    }

    private static float[] star(int points, float outer, float inner) {
        float[] out = new float[points * 4];
        for (int i = 0; i < points * 2; i++) {
            double a = Math.PI / 2 + Math.PI * i / points;
            float r = i % 2 == 0 ? outer : inner;
            out[i * 2] = (float) Math.cos(a) * r;
            out[i * 2 + 1] = (float) Math.sin(a) * r;
        }
        return out;
    }

    @Override
    public void draw(KillInstance k, float t, float fade, KillCanvas c) {
        KillSnapshot s = k.snapshot;
        float d = duration(), u = t / d;
        replica(c, s, 0, 0, 0, 0, 1f, 0, fade * (1f - smooth(0.1f, 0.45f, u)), null);
        float cx = (float) (s.x() - c.camX()), cy = (float) (s.y() + 2.9f - c.camY()), cz = (float) (s.z() - c.camZ());
        float sc = 1.1f * scale.get().floatValue(), th = thickness.get().floatValue(), power = intensity.get().floatValue();
        float[] shape = outline(symbol.get());
        int nPts = shape.length / 2;
        float drawn = Math.min(1f, t * drawSpeed.get().floatValue() / (d * 0.35f)); // share of the outline drawn
        float breakUp = smooth(0.68f, 0.78f, u);
        c.quads(out -> {
            float[] b = basis(styleBasis, cx, cy, cz);
            float pulse = smooth(0.42f, 0.5f, u) * (1f - smooth(0.5f, 0.62f, u));
            float a = fade * (1f - breakUp);
            if (a > 0.01f) {
                // the drawn part of the outline: whole segments, then the one being drawn
                float along = drawn * nPts;
                int full = (int) Math.floor(along);
                int m = 0;
                for (int i = 0; i <= Math.min(full, nPts); i++) {
                    int j = i % nPts;
                    planar(b, cx, cy, cz, m++, shape[j * 2] * sc, shape[j * 2 + 1] * sc);
                }
                if (full < nPts) {
                    int i0 = full % nPts, i1 = (full + 1) % nPts;
                    float f = along - full;
                    planar(b, cx, cy, cz, m++, (shape[i0 * 2] + (shape[i1 * 2] - shape[i0 * 2]) * f) * sc,
                            (shape[i0 * 2 + 1] + (shape[i1 * 2 + 1] - shape[i0 * 2 + 1]) * f) * sc);
                }
                for (int i = 0; i < m; i++) {
                    wid[i] = th * (1f + 0.6f * pulse);
                    cols[i] = alpha(lerp(color.get(), color2.get(), pulse * 0.6f), a);
                }
                glowAmt = 0.3f + 0.7f * power * pulse;
                if (m >= 2) ribbon(m, false, false, out);
                glowAmt = 0.6f;
                if (symbol.get() == Symbol.RINGS && drawn >= 1f) polygon(out, cx, cy, cz, 0.28f * sc, 24, false, 0, th * 0.8f, alpha(color.get(), a), false);
                if (pulse > 0.01f) glowDot(cx, cy, cz, 0.35f * sc, color.get(), fade * pulse * 0.5f * power, out);
            }
            // breaking into points that drift out and fade
            if (breakUp > 0f) {
                float life = smooth(0.68f, 1f, u);
                for (int i = 0; i < nPts; i++) {
                    float px = shape[i * 2] * sc * (1f + life * 0.6f), py = shape[i * 2 + 1] * sc * (1f + life * 0.6f) + life * 0.3f;
                    glowDot(cx + b[0] * px + b[3] * py, cy + b[1] * px + b[4] * py, cz + b[2] * px + b[5] * py, 0.04f * sc, i % 2 == 0 ? color.get() : color2.get(), fade * (1f - life), out);
                }
            }
        });
    }
}
