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
 * Stellar Bloom: a small sphere beside the replica opens into geometric petals of light that part and turn, then fade,
 * leaving for a moment a few points joined like a constellation, which fades too. Compact: no wings, no big blast.
 * Gold to rose by default.
 */
public final class StellarBloom extends KillEffectBase {
    public enum Petal { DIAMOND, LEAF, TRIANGLE }

    final EnumSetting<Petal> petal;
    final ColorSetting color, color2;
    final NumberSetting petals, radius, speed, duration;
    public static final int MAX_PETALS = 12;
    private final float[] petalQ = new float[12], starPts = new float[18];

    public StellarBloom(PlayerKillEffects.SettingFactory f) {
        super("bloom", f);
        petal = choice(look, "petal", Petal.DIAMOND);
        petals = number(look, "petals", 8, 4, MAX_PETALS, 1);
        color = color(look, "color", 0xFFFFD86B);
        color2 = color(look, "color2", 0xFFFF6FA8);
        radius = number(look, "radius", 0.9, 0.4, 1.6, 0.05);
        speed = number(motion, "speed", 1, 0.5, 2, 0.1);
        duration = number(motion, "duration", 2.4, 1.4, 4, 0.1);
    }

    @Override public float duration() { return duration.get().floatValue(); }

    @Override
    public void draw(KillInstance k, float t, float fade, KillCanvas c) {
        KillSnapshot s = k.snapshot;
        float u = Math.min(1f, t / duration() * speed.get().floatValue());
        replica(c, s, 0, 0, 0, 0, 1f, 0, fade * (1f - smooth(0.2f, 0.6f, u)), null);
        double yaw = Math.toRadians(s.bodyYaw());
        float cx = (float) (s.x() - Math.cos(yaw) * 0.9 - c.camX()), cy = (float) (s.y() + 1.2f - c.camY()), cz = (float) (s.z() - Math.sin(yaw) * 0.9 - c.camZ());
        int n = Math.max(4, Math.min(MAX_PETALS, petals.intValue()));
        float r = radius.get().floatValue();
        c.quads(out -> {
            float[] b = basis(styleBasis, cx, cy, cz);
            // the bud
            float bud = easeOut(smooth(0f, 0.12f, u)) * (1f - smooth(0.12f, 0.3f, u));
            if (bud > 0.01f) glowDot(cx, cy, cz, 0.18f * r * bud + 0.02f, color.get(), fade * bud, out);
            // petals: open, part and turn, fade
            float open = easeOut(smooth(0.1f, 0.45f, u)), part = smooth(0.45f, 0.72f, u);
            float pa = fade * smooth(0.1f, 0.2f, u) * (1f - part);
            for (int i = 0; i < n && pa > 0.01f; i++) {
                double ang = Math.PI * 2 * i / n + u * 1.4;
                float dist = 0.12f * r + part * 0.5f * r;
                float len = r * open * (1f - 0.3f * part), w = len * (petal.get() == Petal.LEAF ? 0.32f : 0.26f);
                float ca = (float) Math.cos(ang), sa = (float) Math.sin(ang);
                float baseU = ca * dist, baseV = sa * dist, tipU = ca * (dist + len), tipV = sa * (dist + len);
                float midU = ca * (dist + len * 0.45f), midV = sa * (dist + len * 0.45f);
                int cIn = alpha(color.get(), pa * 0.8f), cOut = alpha(color2.get(), pa * 0.55f);
                float[] q = petalQ;
                switch (petal.get()) {
                    case TRIANGLE -> {
                        planarPoint(b, cx, cy, cz, q, 0, baseU, baseV);
                        planarPoint(b, cx, cy, cz, q, 1, tipU - sa * w, tipV + ca * w);
                        planarPoint(b, cx, cy, cz, q, 2, tipU + sa * w, tipV - ca * w);
                        planarPoint(b, cx, cy, cz, q, 3, baseU, baseV);
                    }
                    default -> {
                        planarPoint(b, cx, cy, cz, q, 0, baseU, baseV);
                        planarPoint(b, cx, cy, cz, q, 1, midU - sa * w, midV + ca * w);
                        planarPoint(b, cx, cy, cz, q, 2, tipU, tipV);
                        planarPoint(b, cx, cy, cz, q, 3, midU + sa * w, midV - ca * w);
                    }
                }
                quad(out, q[0], q[1], q[2], q[3], q[4], q[5], q[6], q[7], q[8], q[9], q[10], q[11], cIn, cIn, cOut, cIn);
            }
            // constellation: a few of the tips, joined, for a moment
            float cons = smooth(0.62f, 0.72f, u) * (1f - smooth(0.82f, 1f, u));
            if (cons > 0.01f) {
                int stars = Math.min(6, n);
                for (int i = 0; i < stars; i++) {
                    double ang = Math.PI * 2 * i / stars + 0.45 * 1.4 + k.random(i) * 0.5;
                    float d = r * (0.55f + 0.45f * k.random(i + 20));
                    planar(b, cx, cy, cz, i, (float) Math.cos(ang) * d, (float) Math.sin(ang) * d);
                    wid[i] = 0.008f;
                    cols[i] = alpha(lerp(color.get(), color2.get(), i / (float) stars), fade * cons * 0.7f);
                }
                // keep the points before the ribbon reuses the buffer
                float[] p = starPts;
                System.arraycopy(pts, 0, p, 0, stars * 3);
                ribbon(stars, false, false, out);
                for (int i = 0; i < stars; i++) glowDot(p[i * 3], p[i * 3 + 1], p[i * 3 + 2], 0.04f, color.get(), fade * cons, out);
            }
        });
    }

    private static void planarPoint(float[] b, float cx, float cy, float cz, float[] q, int i, float u, float v) {
        q[i * 3] = cx + b[0] * u + b[3] * v;
        q[i * 3 + 1] = cy + b[1] * u + b[4] * v;
        q[i * 3 + 2] = cz + b[2] * u + b[5] * v;
    }
}
