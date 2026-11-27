/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx.effects;

import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.killfx.KillCanvas;
import dev.cobalmoon.core.killfx.KillEffectBase;
import dev.cobalmoon.core.killfx.KillInstance;
import dev.cobalmoon.core.killfx.KillSnapshot;
import dev.cobalmoon.core.modules.PlayerKillEffects;

/**
 * Meteor Impact: a glowing rock crosses the sky diagonally and lands beside the place of the kill: a short flash, a low
 * ring along the ground and some light dust; the replica vanishes in the flash. Only drawn: no fire, no broken blocks,
 * no damage or push. Molten orange by default.
 */
public final class MeteorImpact extends KillEffectBase {
    final ColorSetting color, color2;
    final NumberSetting size, entryAngle, speed, duration, waveRadius, flash, dust;
    /** At most this many dust puffs. */
    public static final int MAX_DUST = 24;

    public MeteorImpact(PlayerKillEffects.SettingFactory f) {
        super("meteor", f);
        color = color(look, "color", 0xFFFF7B2E);
        color2 = color(look, "color2", 0xFFFFF1C2);
        size = number(look, "size", 0.45, 0.2, 1, 0.05);
        flash = number(look, "flash", 1, 0, 1.5, 0.05);
        waveRadius = number(look, "wave_radius", 2.5, 1, 5, 0.1);
        dust = number(look, "dust", 12, 0, MAX_DUST, 1);
        entryAngle = number(motion, "entry_angle", 35, -180, 180, 5);
        speed = number(motion, "speed", 28, 10, 60, 1);
        duration = number(motion, "duration", 2.4, 1.5, 4, 0.1);
    }

    @Override public float duration() { return duration.get().floatValue(); }

    /** When it lands (seconds). Tested. */
    public static float impactTime(float duration, float speed) {
        return 0.15f + Math.max(0.4f, Math.min(duration * 0.5f, 34f / Math.max(1f, speed)));
    }

    @Override
    public void draw(KillInstance k, float t, float fade, KillCanvas c) {
        KillSnapshot s = k.snapshot;
        float d = duration(), impact = impactTime(d, speed.get().floatValue());
        // lands a little to the side of the player, as seen from you
        double vx = s.x() - c.camX(), vz = s.z() - c.camZ(), vl = Math.max(1e-4, Math.hypot(vx, vz));
        double sideX = -vz / vl, sideZ = vx / vl;
        float ix = (float) (s.x() + sideX * 0.9 - c.camX()), iy = (float) (s.y() - c.camY()), iz = (float) (s.z() + sideZ * 0.9 - c.camZ());
        // comes from the sky at the chosen angle around your view of it
        double base = Math.atan2(vz, vx) + Math.PI + Math.toRadians(entryAngle.get());
        float sx = ix + (float) Math.cos(base) * 20f, sy = iy + 24f, sz = iz + (float) Math.sin(base) * 20f;
        replica(c, s, 0, 0, 0, 0, 1f, 0, fade * (1f - smooth(impact, impact + 0.12f, t)), null);
        float rs = size.get().floatValue(), fl = flash.get().floatValue();
        int dustN = Math.max(0, Math.min(MAX_DUST, dust.intValue()));
        c.quads(out -> {
            if (t < impact) {
                float u = Math.max(0f, (t - 0.15f) / (impact - 0.15f));
                if (t >= 0.15f) {
                    float x = sx + (ix - sx) * u, y = sy + (iy + rs - sy) * u, z = sz + (iz - sz) * u;
                    // trail
                    int n = 12;
                    for (int i = 0; i < n; i++) {
                        float back = Math.max(0f, u - i * 0.035f);
                        pts[i * 3] = sx + (ix - sx) * back;
                        pts[i * 3 + 1] = sy + (iy + rs - sy) * back;
                        pts[i * 3 + 2] = sz + (iz - sz) * back;
                        float life = 1f - i / (float) (n - 1);
                        wid[i] = rs * 0.55f * life;
                        cols[i] = alpha(lerp(color.get(), color2.get(), life * 0.5f), fade * life * 0.8f);
                    }
                    ribbon(n, false, false, out);
                    glowDot(x, y, z, rs * 1.1f, color.get(), fade, out);
                    uprightBox(out, x, y, z, rs * 0.42f, rs * 0.38f, rs * 0.45f, t * 7f, alpha(0xFF5A3A2A, fade), alpha(0xFF2A1C16, fade));
                    glowDot(x, y, z, rs * 0.45f, color2.get(), fade, out);
                }
            } else {
                float e = t - impact, rem = d - impact;
                // flash
                float fa = fade * fl * (1f - smooth(0.04f, 0.35f, e));
                if (fa > 0.01f) {
                    glowDot(ix, iy + 0.4f, iz, rs * 3.2f * easeOut(Math.min(1f, e / 0.08f)), color2.get(), Math.min(1f, fa), out);
                    glowDot(ix, iy + 0.4f, iz, rs * 1.6f, color.get(), Math.min(1f, fa) * 0.8f, out);
                }
                // low ring along the ground
                float wu = Math.min(1f, e / (rem * 0.6f));
                float wa = fade * (float) Math.pow(1f - wu, 1.3);
                if (wa > 0.01f) {
                    polygon(out, ix, iy + 0.04f, iz, 0.3f + waveRadius.get().floatValue() * easeOut(wu), 40, false, 0, 0.06f, alpha(color.get(), wa), true);
                    groundDisc(out, ix, iy + 0.02f, iz, 0.6f * rs + 0.4f, 16, alpha(0xFF201410, wa * 0.6f), alpha(0xFF201410, 0));
                }
                // dust: soft grey puffs rising slowly and spreading
                for (int i = 0; i < dustN; i++) {
                    float r1 = k.random(i * 3), r2 = k.random(i * 3 + 1), r3 = k.random(i * 3 + 2);
                    float life = e / (rem * (0.7f + 0.3f * r3));
                    if (life >= 1f) continue;
                    double a = r1 * Math.PI * 2;
                    float dist = (0.4f + 1.4f * r2) * easeOut(life) * (0.6f + rs);
                    float px = ix + (float) Math.cos(a) * dist, py = iy + 0.2f + 0.8f * r3 * easeOut(life), pz = iz + (float) Math.sin(a) * dist;
                    glowDot(px, py, pz, (0.18f + 0.25f * life) * (0.6f + rs), 0xFF9A8C7C, fade * 0.45f * (1f - life), out);
                }
            }
        });
    }
}
