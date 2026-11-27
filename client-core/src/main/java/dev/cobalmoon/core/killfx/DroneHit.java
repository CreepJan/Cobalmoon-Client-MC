/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx;

import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.landing.LandingGeometry;
import dev.cobalmoon.core.modules.PlayerKillEffects;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import org.joml.Matrix4f;

import java.util.List;
import java.util.Locale;

/**
 * Drone Hit: the eliminated player's replica drops what it held, turns and runs away from where it faced; a quadcopter
 * drone (about the size of a player's head) comes in from a distance, speeds up and hits it; a fiery explosion follows
 * (a billowing fireball going from white-hot to smoke, a rising smoke column, sparks, pieces of the drone thrown out
 * with smoke trails, a scorch mark and a dust ring along the ground) and it is over.
 *
 * <p>The whole timeline is a pure function of time and the captured snapshot (nothing kept between frames). Everything
 * is a drawing: the replica is the player model with the captured skin, the item a drawn copy, the drone and the
 * explosion coloured quads. No entity, item, explosion of the game, damage or knockback happens.
 */
public final class DroneHit extends KillEffectBase {
    public enum Entry { CHASE, SKY, HEAD_ON, SIDE }

    public enum WaveShape { RING, HEXAGON, STAR }

    final ColorSetting droneColor, droneAccent, flashColor, waveColor;
    final EnumSetting<WaveShape> waveShape;
    final EnumSetting<Entry> entry;
    final NumberSetting scale, droneSize, runSpeed, droneSpeed, droneDistance, duration, intensity, blastSize, fragments, volume;
    final BooleanSetting showItem;
    private final List<Setting<?>> settings;

    private final double[] droneA = new double[3], droneB = new double[3], trailP = new double[3];

    /** At most this many drone pieces, whatever the settings say. */
    public static final int MAX_FRAGMENTS = 16;
    static final int SPARKS = 18;

    static final SoundEvent BOOM = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("cobalmoon", "killfx.boom"));
    static final SoundEvent DRONE = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("cobalmoon", "killfx.drone"));

    public DroneHit(PlayerKillEffects.SettingFactory f) {
        super("drone_hit", f);
        droneColor = f.add(new ColorSetting("drone_hit_drone_color", "cobalmoon.drone_hit.drone_color", 0xFF3A4048));
        droneAccent = f.add(new ColorSetting("drone_hit_drone_accent", "cobalmoon.drone_hit.drone_accent", 0xFFFF6A1A));
        droneSize = f.add(new NumberSetting("drone_hit_drone_size", "cobalmoon.drone_hit.drone_size", 1, 0.5, 2, 0.05));
        flashColor = f.add(new ColorSetting("drone_hit_flash_color", "cobalmoon.drone_hit.flash_color", 0xFFFFD27A));
        waveColor = f.add(new ColorSetting("drone_hit_wave_color", "cobalmoon.drone_hit.wave_color", 0xFFC9B79C));
        waveShape = f.add(new EnumSetting<>("drone_hit_wave_shape", "cobalmoon.drone_hit.wave_shape", WaveShape.RING,
                e -> "cobalmoon.drone_hit.wave_shape." + e.name().toLowerCase(Locale.ROOT)));
        scale = f.add(new NumberSetting("drone_hit_scale", "cobalmoon.drone_hit.scale", 1, 0.6, 1.5, 0.05));
        runSpeed = f.add(new NumberSetting("drone_hit_run_speed", "cobalmoon.drone_hit.run_speed", 5, 2, 9, 0.5));
        droneSpeed = f.add(new NumberSetting("drone_hit_drone_speed", "cobalmoon.drone_hit.drone_speed", 18, 6, 40, 1));
        droneDistance = f.add(new NumberSetting("drone_hit_drone_distance", "cobalmoon.drone_hit.drone_distance", 14, 6, 30, 1));
        entry = f.add(new EnumSetting<>("drone_hit_entry", "cobalmoon.drone_hit.entry", Entry.SIDE,
                e -> "cobalmoon.drone_hit.entry." + e.name().toLowerCase(Locale.ROOT)));
        duration = f.add(new NumberSetting("drone_hit_duration", "cobalmoon.drone_hit.duration", 4.6, 2.5, 7, 0.1));
        intensity = f.add(new NumberSetting("drone_hit_intensity", "cobalmoon.drone_hit.intensity", 1, 0.3, 1.5, 0.05));
        blastSize = f.add(new NumberSetting("drone_hit_blast_size", "cobalmoon.drone_hit.blast_size", 1.6, 0.6, 2.5, 0.05));
        fragments = f.add(new NumberSetting("drone_hit_fragments", "cobalmoon.drone_hit.fragments", 8, 0, MAX_FRAGMENTS, 1));
        showItem = f.add(new BooleanSetting("drone_hit_show_item", "cobalmoon.drone_hit.show_item", true));
        volume = f.add(new NumberSetting("drone_hit_volume", "cobalmoon.drone_hit.volume", 0.6, 0, 1, 0.05));
        settings = List.of(droneColor, droneAccent, droneSize, flashColor, waveColor, waveShape, scale, runSpeed, droneSpeed, droneDistance, entry,
                duration, intensity, blastSize, fragments, showItem, volume);
        discSegs = 14;
    }

    @Override public List<Setting<?>> settings() { return settings; }

    @Override public String sectionTitle(int i) { return "cobalmoon.drone_hit.section." + i; }

    @Override public float duration() { return duration.get().floatValue(); }

    /** Drone, explosion, movement, and the rest. */
    @Override
    public List<List<Setting<?>>> sections() {
        return List.of(List.of(droneColor, droneAccent, droneSize, droneSpeed, droneDistance, entry),
                List.of(flashColor, waveColor, waveShape, intensity, blastSize, fragments),
                List.of(scale, runSpeed, duration),
                List.of(showItem, volume));
    }

    // ---- the timeline (pure, tested) ---------------------------------------------------------------------

    static final float RUN_START = 0.12f, LAUNCH = 0.35f, ACCEL = 0.25f;

    /** The timeline for a set of values: when the drone hits and how long the explosion lasts. Tested. */
    public record Timeline(float duration, float flight, float impact, float blast) {
        public static Timeline of(float duration, float distance, float droneSpeed) {
            float flight = Math.max(0.35f, Math.min(duration - LAUNCH - 0.8f, distance / Math.max(1f, droneSpeed) * 1.35f));
            float impact = LAUNCH + flight;
            return new Timeline(duration, flight, impact, Math.max(0.5f, Math.min(3.2f, duration - impact)));
        }
    }

    /** Distance run after {@code t} seconds: speeding up for a quarter second, then steady. Tested. */
    static float runDistance(float t, float speed) {
        float u = Math.max(0f, t - RUN_START);
        return u < ACCEL ? speed * u * u / (2 * ACCEL) : speed * (u - ACCEL / 2);
    }

    /** The direction it runs (unit, x and z): away from where it faced. Tested. */
    static double[] runDirection(KillSnapshot s, double camX, double camZ) {
        double yaw = Math.toRadians(s.bodyYaw());
        double fx = -Math.sin(yaw), fz = Math.cos(yaw);
        if (Double.isFinite(fx) && Double.isFinite(fz) && Math.hypot(fx, fz) > 0.5) return new double[]{-fx, -fz};
        double ax = s.x() - camX, az = s.z() - camZ, l = Math.hypot(ax, az); // no facing: straight away from you
        return l < 1e-4 ? new double[]{0, 1} : new double[]{ax / l, az / l};
    }

    // ---- drawing -----------------------------------------------------------------------------------------

    @Override
    public void draw(KillInstance k, float t, float fade, KillCanvas c) {
        KillSnapshot s = k.snapshot;
        float sc = scale.get().floatValue();
        Timeline tl = Timeline.of(duration(), droneDistance.get().floatValue(), droneSpeed.get().floatValue());
        double[] dir = runDirection(s, c.camX(), c.camZ());
        float speed = runSpeed.get().floatValue();
        double cx = c.camX(), cy = c.camY(), cz = c.camZ();
        int light = light(s);

        // sounds, once each
        float vol = volume.get().floatValue();
        if (t >= LAUNCH && k.once(0)) play(DRONE, vol * 0.7f);
        if (t >= tl.impact() && k.once(1)) play(BOOM, vol);

        // 1. the dropped item: falls from the hand, spinning, rests a moment, then shrinks away
        if (showItem.get() && s.held() != null && !s.held().isEmpty() && t < 1.7f) {
            double yaw = Math.toRadians(s.bodyYaw());
            double rx = -Math.cos(yaw), rz = -Math.sin(yaw); // its right
            float fall = Math.min(t, 0.5f);
            double ix = s.x() + rx * 0.35 * sc + rx * 0.5 * fall, iz = s.z() + rz * 0.35 * sc + rz * 0.5 * fall;
            double iy = Math.max(s.y() + 0.12, s.y() + 0.85 * sc + 1.4 * fall - 9.0 * fall * fall); // tossed a little, then gravity
            float spin = (float) Math.toRadians(Math.min(t, 0.5f) * 620);
            float shrink = t < 1.3f ? 1f : Math.max(0f, 1f - (t - 1.3f) / 0.4f);
            float sz = 0.9f * sc * shrink * fade;
            if (sz > 0.01f) {
                c.item(s.held(), new Matrix4f().translate((float) (ix - cx), (float) (iy - cy), (float) (iz - cz)).rotateY(spin).rotateZ(spin * 0.4f).scale(sz), light);
            }
        }

        // 2. the replica runs until the drone hits it (drawn solid, like a player)
        float dist = runDistance(t, speed);
        double px = s.x() + dir[0] * dist, py = s.y(), pz = s.z() + dir[1] * dist;
        if (t < tl.impact()) {
            float runYaw = (float) Math.toDegrees(Math.atan2(-dir[0], dir[1]));
            float in = Math.min(1f, t / 0.1f) * fade;
            int argb = (Math.round(255 * in) << 24) | 0xFFFFFF;
            float phase = dist * 4.6f, amount = Math.min(1f, Math.max(0f, (t - RUN_START) / ACCEL));
            Matrix4f place = new Matrix4f().translate((float) (px - cx), (float) (py - cy) + bob(phase, amount) * sc, (float) (pz - cz))
                    .rotateY((float) Math.toRadians(180f - runYaw)).scale(-sc, -sc, sc).translate(0, -1.501f, 0);
            c.player(s.skin(), s.slim(), place, m -> runPose(m, phase, amount), light, argb);
        }

        // 3. the drone, from its entry point to the runner, faster and faster
        double[] e = entryVector(dir);
        float dDist = droneDistance.get().floatValue();
        double impX = s.x() + dir[0] * runDistance(tl.impact(), speed), impZ = s.z() + dir[1] * runDistance(tl.impact(), speed);
        double impY = s.y() + 1.1 * sc;
        double sx = impX + e[0] * dDist, sy = impY + e[1] * dDist, sz = impZ + e[2] * dDist;
        int frags = Math.max(0, Math.min(MAX_FRAGMENTS, fragments.intValue()));
        float ds = droneSize.get().floatValue() * sc;
        c.quads(out -> {
            quads = 0;
            glowAmt = intensity.get().floatValue() * 0.7f;
            if (t >= LAUNCH && t < tl.impact()) {
                float u = (t - LAUNCH) / tl.flight();
                double[] p0 = dronePos(droneA, u, s, dir, speed, sx, sy, sz, sc, tl);
                double[] p1 = dronePos(droneB, Math.min(1f, u + 0.02f), s, dir, speed, sx, sy, sz, sc, tl);
                float appear = Math.min(1f, u / 0.12f) * fade;
                trail(out, s, dir, speed, sx, sy, sz, sc, tl, u, appear, cx, cy, cz, ds);
                drone(out, (float) (p0[0] - cx), (float) (p0[1] - cy), (float) (p0[2] - cz),
                        (float) (p1[0] - p0[0]), (float) (p1[1] - p0[1]), (float) (p1[2] - p0[2]), ds, t, appear);
            }
            if (t >= tl.impact()) explosionGeometry(out, k, (float) (impX - cx), (float) (s.y() - cy), (float) (impZ - cz),
                    t - tl.impact(), tl.blast(), sc, ds, frags, fade);
        });
        // the explosion sits on the ground where the drone hit (not at head height)
        if (t >= tl.impact()) explosionSprites(c, k, (float) (impX - cx), (float) (s.y() - cy), (float) (impZ - cz),
                t - tl.impact(), tl.blast(), sc, fade, light);
    }

    private static float bob(float phase, float amount) {
        return (float) Math.abs(Math.sin(phase * 0.6662f)) * 0.06f * amount;
    }

    /**
     * A recognisable run, swinging arms and legs the way the game animates a sprinting player (same amplitudes, arms
     * opposite their legs). Only the main parts are turned: the outer skin layer (sleeves, trousers, hat) are their
     * children in the model and follow on their own.
     */
    static void runPose(net.minecraft.client.model.player.PlayerModel m, float phase, float amount) {
        float a = phase * 0.6662f;
        m.rightArm.xRot = (float) Math.cos(a + Math.PI) * amount;
        m.leftArm.xRot = (float) Math.cos(a) * amount;
        // like the game: the arms always lean a little outwards, so swinging ones never cut into the body (the sleeves
        // and the jacket would mix their textures there)
        float lean = 0.06f + 0.04f * (float) Math.cos(phase * 0.35f);
        m.rightArm.zRot = lean;
        m.leftArm.zRot = -lean;
        m.rightLeg.xRot = (float) Math.cos(a) * 1.4f * amount;
        m.leftLeg.xRot = (float) Math.cos(a + Math.PI) * 1.4f * amount;
        m.head.xRot = 0.1f * amount;
    }

    /** Where the drone comes from, relative to the run direction (unit, x y z). */
    double[] entryVector(double[] dir) {
        double x, y, z;
        switch (entry.get()) {
            case CHASE -> { x = -dir[0]; y = 0.45; z = -dir[1]; }
            case SKY -> { x = -dir[0] * 0.3; y = 1.0; z = -dir[1] * 0.3; }
            case HEAD_ON -> { x = dir[0]; y = 0.35; z = dir[1]; }
            default -> { x = -dir[1]; y = 0.3; z = dir[0]; } // from the runner's side
        }
        double l = Math.sqrt(x * x + y * y + z * z);
        return new double[]{x / l, y / l, z / l};
    }

    /** The drone at flight fraction {@code u} (0..1): homing on the runner's chest, accelerating. */
    static double[] dronePos(double[] dst, float u, KillSnapshot s, double[] dir, float speed, double sx, double sy, double sz, float sc, Timeline tl) {
        float t = LAUNCH + u * tl.flight();
        float d = runDistance(t, speed);
        double tx = s.x() + dir[0] * d, ty = s.y() + 1.1 * sc, tz = s.z() + dir[1] * d;
        double k = Math.pow(u, 2.2);
        dst[0] = sx + (tx - sx) * k;
        dst[1] = sy + (ty - sy) * k;
        dst[2] = sz + (tz - sz) * k;
        return dst;
    }

    /** A faint streak of disturbed air behind the drone. */
    private void trail(LandingGeometry.Sink out, KillSnapshot s, double[] dir, float speed, double sx, double sy, double sz, float sc,
                       Timeline tl, float u, float a, double cx, double cy, double cz, float ds) {
        int n = 8;
        for (int i = 0; i < n; i++) {
            float ui = Math.max(0f, u - i * 0.02f);
            double[] p = dronePos(trailP, ui, s, dir, speed, sx, sy, sz, sc, tl);
            pts[i * 3] = (float) (p[0] - cx);
            pts[i * 3 + 1] = (float) (p[1] - cy);
            pts[i * 3 + 2] = (float) (p[2] - cz);
            float life = 1f - i / (float) (n - 1);
            wid[i] = 0.07f * ds * life;
            cols[i] = alpha(0xFFEFF2F5, a * 0.22f * life);
        }
        ribbon(n, false, false, out);
    }

    /**
     * A quadcopter about the size of a player's head at size 1: a body with a lighter shell and a coloured stripe, four
     * arms with motors and spinning two-blade propellers, a camera on a gimbal under the nose, landing skids, and
     * navigation lights (red left, green right, a white strobe at the back). Pitched along its flight.
     */
    private void drone(LandingGeometry.Sink out, float x, float y, float z, float hx, float hy, float hz, float ds, float t, float a) {
        float hl = (float) Math.sqrt(hx * hx + hy * hy + hz * hz);
        float fx = hl < 1e-5f ? 0 : hx / hl, fy = hl < 1e-5f ? 0 : hy / hl, fz = hl < 1e-5f ? 1 : hz / hl;
        // drones fly almost level, leaning a little nose-down into their flight (whatever the path's slope)
        float hz2 = (float) Math.sqrt(fx * fx + fz * fz);
        if (hz2 < 1e-4f) { fx = 0; fz = 1; hz2 = 1; }
        fx /= hz2;
        fz /= hz2;
        fy = -0.3f;
        float fl = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        fx /= fl;
        fy /= fl;
        fz /= fl;
        float rx = fz, ry = 0, rz = -fx, rl = (float) Math.sqrt(rx * rx + rz * rz);
        if (rl < 1e-4f) { rx = 1; rz = 0; rl = 1; }
        rx /= rl;
        rz /= rl;
        float ux = ry * fz - rz * fy, uy = rz * fx - rx * fz, uz = rx * fy - ry * fx;
        if (uy < 0) { ux = -ux; uy = -uy; uz = -uz; rx = -rx; rz = -rz; }
        int body = alpha(droneColor.get(), a), dark = alpha(lerp(droneColor.get(), 0xFF000000, 0.45f), a);
        int shell = alpha(lerp(droneColor.get(), 0xFFFFFFFF, 0.3f), a), accent = alpha(droneAccent.get(), a);
        int arm = alpha(lerp(droneColor.get(), 0xFFFFFFFF, 0.5f), a), armDark = alpha(lerp(droneColor.get(), 0xFFFFFFFF, 0.2f), a);
        int black = alpha(0xFF141518, a);
        // body, shell and stripe
        box(out, x, y, z, fx, fy, fz, rx, ry, rz, ux, uy, uz, 0.09f * ds, 0.045f * ds, 0.13f * ds, body, dark);
        box(out, x + ux * 0.055f * ds, y + uy * 0.055f * ds, z + uz * 0.055f * ds, fx, fy, fz, rx, ry, rz, ux, uy, uz,
                0.065f * ds, 0.018f * ds, 0.1f * ds, shell, body);
        box(out, x + ux * 0.075f * ds, y + uy * 0.075f * ds, z + uz * 0.075f * ds, fx, fy, fz, rx, ry, rz, ux, uy, uz,
                0.015f * ds, 0.004f * ds, 0.085f * ds, accent, accent);
        // camera gimbal under the nose, with a dark lens
        float gx = x + fx * 0.1f * ds - ux * 0.06f * ds, gy = y + fy * 0.1f * ds - uy * 0.06f * ds, gz = z + fz * 0.1f * ds - uz * 0.06f * ds;
        box(out, gx, gy, gz, fx, fy, fz, rx, ry, rz, ux, uy, uz, 0.035f * ds, 0.03f * ds, 0.03f * ds, black, black);
        glowDot(gx + fx * 0.032f * ds, gy + fy * 0.032f * ds, gz + fz * 0.032f * ds, 0.014f * ds, 0xFF7FB2FF, a * 0.6f, out);
        // landing skids
        for (int side = -1; side <= 1; side += 2) {
            float kx = x + rx * 0.07f * ds * side - ux * 0.085f * ds, ky = y + ry * 0.07f * ds * side - uy * 0.085f * ds, kz = z + rz * 0.07f * ds * side - uz * 0.085f * ds;
            box(out, kx, ky, kz, fx, fy, fz, rx, ry, rz, ux, uy, uz, 0.008f * ds, 0.008f * ds, 0.12f * ds, dark, dark);
            box(out, kx + ux * 0.03f * ds, ky + uy * 0.03f * ds, kz + uz * 0.03f * ds, fx, fy, fz, rx, ry, rz, ux, uy, uz,
                    0.006f * ds, 0.03f * ds, 0.006f * ds, dark, dark);
        }
        // arms, motors, propellers
        for (int i = 0; i < 4; i++) {
            float sf = i < 2 ? 1 : -1, sr = i % 2 == 0 ? 1 : -1;
            float ax = (fx * sf + rx * sr) * 0.17f * ds, ay = (fy * sf + ry * sr) * 0.17f * ds, az = (fz * sf + rz * sr) * 0.17f * ds;
            box(out, x + ax * 0.5f, y + ay * 0.5f, z + az * 0.5f, ax, ay, az, rx * sf - fx * sr, ry * sf - fy * sr, rz * sf - fz * sr, ux, uy, uz,
                    0.018f * ds, 0.016f * ds, 0.125f * ds, arm, armDark);
            float mx = x + ax + ux * 0.015f * ds, my = y + ay + uy * 0.015f * ds, mz = z + az + uz * 0.015f * ds;
            box(out, mx, my, mz, fx, fy, fz, rx, ry, rz, ux, uy, uz, 0.028f * ds, 0.032f * ds, 0.028f * ds, arm, black);
            rotor(out, mx + ux * 0.035f * ds, my + uy * 0.035f * ds, mz + uz * 0.035f * ds, fx, fy, fz, rx, ry, rz, 0.115f * ds,
                    t * 70f * (i % 3 == 0 ? 1 : -1) + i, a);
            // navigation lights on the front arms, under the motors
            if (sf > 0) glowDot(mx - ux * 0.03f * ds, my - uy * 0.03f * ds, mz - uz * 0.03f * ds, 0.014f * ds, sr > 0 ? 0xFF3DFF6A : 0xFFFF3030, a, out);
        }
        float strobe = (t * 2.5f) % 1f < 0.15f ? 1f : 0f;
        if (strobe > 0) glowDot(x - fx * 0.14f * ds, y - fy * 0.14f * ds, z - fz * 0.14f * ds, 0.02f * ds, 0xFFFFFFFF, a, out);
    }

    /** A spinning rotor: a faint blurred disc and two blades. */
    private void rotor(LandingGeometry.Sink out, float x, float y, float z, float fx, float fy, float fz, float rx, float ry, float rz, float r, float spin, float a) {
        int disc = alpha(0xFFE4E8EE, a * 0.38f), edge = alpha(0xFFE4E8EE, a * 0.12f);
        int segs = 14;
        for (int i = 0; i < segs; i++) {
            double t0 = Math.PI * 2 * i / segs, t1 = Math.PI * 2 * (i + 1) / segs;
            float c0 = (float) Math.cos(t0), s0 = (float) Math.sin(t0), c1 = (float) Math.cos(t1), s1 = (float) Math.sin(t1);
            quad(out, x, y, z, x, y, z, x + (fx * c1 + rx * s1) * r, y + (fy * c1 + ry * s1) * r, z + (fz * c1 + rz * s1) * r,
                    x + (fx * c0 + rx * s0) * r, y + (fy * c0 + ry * s0) * r, z + (fz * c0 + rz * s0) * r, disc, disc, edge, edge);
        }
        int blade = alpha(0xFF1B1D21, a * 0.85f);
        for (int b = 0; b < 2; b++) {
            float ang = spin + b * (float) Math.PI;
            float cs = (float) Math.cos(ang), sn = (float) Math.sin(ang);
            float w = r * 0.14f;
            float dx = fx * cs + rx * sn, dy = fy * cs + ry * sn, dz = fz * cs + rz * sn;
            float nx = -fx * sn + rx * cs, ny = -fy * sn + ry * cs, nz = -fz * sn + rz * cs;
            quad(out, x - nx * w * 0.5f, y - ny * w * 0.5f, z - nz * w * 0.5f, x + nx * w * 0.5f, y + ny * w * 0.5f, z + nz * w * 0.5f,
                    x + dx * r + nx * w * 0.3f, y + dy * r + ny * w * 0.3f, z + dz * r + nz * w * 0.3f, x + dx * r - nx * w * 0.3f, y + dy * r - ny * w * 0.3f, z + dz * r - nz * w * 0.3f,
                    blade, blade, blade, blade);
        }
    }

    // ---- the explosion -----------------------------------------------------------------------------------

    /** Fire flipbook, smoke puffs and a glow in one texture, so they are drawn together, back to front. */
    static final Identifier ATLAS = Identifier.fromNamespaceAndPath("cobalmoon", "textures/effect/explosion.png");
    static final int FIRE_SPRITES = 22, POPS = 2, POP_SPRITES = 5, SMOKE_SPRITES = 14, DUST = 10, EMBERS = 18;
    // where the parts are in the atlas (texture fractions): fire frames, smoke puffs, the glow
    private static final float FIRE_CELL = 0.125f, SMOKE_U = 0.5f, SMOKE_CELL = 0.25f, GLOW_V = 0.5f, GLOW_CELL = 0.25f;
    // blended sprites are drawn back to front: their places, kept and sorted each frame (no allocation)
    private final Batch parts = new Batch(SMOKE_SPRITES + DUST + FIRE_SPRITES + POPS * POP_SPRITES + EMBERS + 1);

    /** Sprites to draw back to front, each with its rectangle of the atlas and its light. */
    private final class Batch {
        final float[] x, y, z, half, rot, u, v, cell, d;
        final int[] col, light, order;
        int n;

        Batch(int size) {
            x = new float[size]; y = new float[size]; z = new float[size]; half = new float[size]; rot = new float[size];
            u = new float[size]; v = new float[size]; cell = new float[size]; d = new float[size];
            col = new int[size]; light = new int[size]; order = new int[size];
        }

        void add(float px, float py, float pz, float h, float r, float u0, float v0, float size, int argb, int lit) {
            if (n == x.length || (argb >>> 24) < 2) return;
            x[n] = px; y[n] = py; z[n] = pz; half[n] = h; rot[n] = r; u[n] = u0; v[n] = v0; cell[n] = size; col[n] = argb; light[n] = lit;
            n++;
        }

        void sort() {
            for (int i = 0; i < n; i++) {
                d[i] = x[i] * x[i] + y[i] * y[i] + z[i] * z[i];
                order[i] = i;
            }
            for (int i = 1; i < n; i++) { // farthest first
                int o = order[i];
                int j = i - 1;
                while (j >= 0 && d[order[j]] < d[o]) {
                    order[j + 1] = order[j];
                    j--;
                }
                order[j + 1] = o;
            }
        }

        void draw(KillCanvas.SpriteSink out) {
            for (int i = 0; i < n; i++) {
                int o = order[i];
                sprite(out, x[o], y[o], z[o], half[o], rot[o], u[o], v[o], u[o] + cell[o], v[o] + cell[o], col[o], light[o]);
            }
        }
    }

    /** Burning gas by age: white-hot, then {@code hot}, orange, red-orange, deep red, and gone. Tested. */
    static int fireGlow(float age, int hot) {
        float a = Math.max(0f, Math.min(1f, age));
        int c;
        if (a < 0.12f) c = lerp(0xFFFFFBEA, hot, a / 0.12f);
        else if (a < 0.4f) c = lerp(hot, 0xFFFFA640, (a - 0.12f) / 0.28f);
        else if (a < 0.7f) c = lerp(0xFFFFA640, 0xFFF0602A, (a - 0.4f) / 0.3f);
        else c = lerp(0xFFF0602A, 0xFF8A2410, (a - 0.7f) / 0.3f);
        float alpha = a < 0.5f ? 1f : Math.max(0f, 1f - (a - 0.5f) / 0.45f);
        return alpha(c | 0xFF000000, alpha);
    }

    /**
     * The explosion's solid parts, as coloured quads: the scorch mark and the dust ring on the ground, sparks, and pieces
     * of the drone thrown out (they bounce once and come to rest), trailing smoke while they fly.
     */
    private void explosionGeometry(LandingGeometry.Sink out, KillInstance k, float x, float groundY, float z, float e, float len, float sc,
                                   float ds, int frags, float fade) {
        float size = blastSize.get().floatValue() * sc;
        float u = e / len;
        if (u >= 1f) return;
        float end = fade * (1f - smooth(0.88f, 1f, u));
        float y = groundY + 0.6f * size;
        groundDisc(out, x, groundY + 0.02f, z, 1.5f * size, 20, alpha(0xFF120E0B, end * 0.65f), alpha(0xFF120E0B, 0));
        float ringU = Math.min(1f, e / 0.55f), ringA = end * 0.65f * (1f - ringU);
        if (ringA > 0.01f) {
            int sides = switch (waveShape.get()) {
                case RING -> 48;
                case HEXAGON -> 6;
                case STAR -> 5;
            };
            polygon(out, x, groundY + 0.05f, z, 0.5f + 4.5f * size * easeOut(ringU), sides, waveShape.get() == WaveShape.STAR, 0,
                    0.16f * size * (1f - 0.5f * ringU), alpha(waveColor.get(), ringA), true);
        }
        // sparks: short bright streaks thrown out, falling
        for (int i = 0; i < SPARKS; i++) {
            float r1 = k.random(300 + i * 3), r2 = k.random(301 + i * 3), r3 = k.random(302 + i * 3);
            float life = e / (0.4f + 0.4f * r3);
            if (life >= 1f) continue;
            double th = r1 * Math.PI * 2, up = 0.15 + 0.8 * r2;
            float h = (float) Math.sqrt(1 - up * up), sp = (7f + 8f * r3) * size;
            float vx = (float) Math.cos(th) * h * sp, vy = (float) up * sp, vz = (float) Math.sin(th) * h * sp;
            float px = x + vx * e, py = Math.max(groundY + 0.03f, y + vy * e - 4.9f * e * e), pz = z + vz * e;
            float tx = px - vx * 0.04f, ty = py - (vy - 9.8f * e) * 0.04f, tz = pz - vz * 0.04f;
            pts[0] = px; pts[1] = py; pts[2] = pz;
            pts[3] = tx; pts[4] = ty; pts[5] = tz;
            wid[0] = 0.014f * size;
            wid[1] = 0.004f * size;
            int col = lerp(0xFFFFF2B0, 0xFFFF7A22, life);
            cols[0] = alpha(col, end * (1f - life));
            cols[1] = alpha(col, end * (1f - life) * 0.3f);
            ribbon(2, false, false, out);
        }
        // pieces of the drone: thrown out, a bounce, then still on the ground
        for (int i = 0; i < frags; i++) {
            float r1 = k.random(500 + i * 4), r2 = k.random(501 + i * 4), r3 = k.random(502 + i * 4), r4 = k.random(503 + i * 4);
            double th = r1 * Math.PI * 2, up = 0.35 + 0.55 * r2;
            float h = (float) Math.sqrt(1 - up * up), sp = (3.5f + 4f * r3) * size;
            float vx = (float) Math.cos(th) * h * sp, vy = (float) up * sp, vz = (float) Math.sin(th) * h * sp;
            float hit = groundTime(y - groundY, vy);
            float px, py, pz, spinT;
            boolean flying = e < hit;
            if (flying) {
                px = x + vx * e;
                py = y + vy * e - 4.9f * e * e;
                pz = z + vz * e;
                spinT = e;
            } else {
                float vb = 0.35f * Math.abs(vy - 9.8f * hit), t2 = e - hit, up2 = 2 * vb / 9.8f;
                float tb = Math.min(t2, up2 + 0.25f); // the bounce, then sliding to a stop
                px = x + vx * hit + vx * 0.4f * tb;
                pz = z + vz * hit + vz * 0.4f * tb;
                py = groundY + Math.max(0f, vb * Math.min(t2, up2) - 4.9f * Math.min(t2, up2) * Math.min(t2, up2));
                spinT = hit + tb * 0.5f;
            }
            py = Math.max(groundY + 0.03f, py);
            float a = end;
            if (a < 0.02f) continue;
            float half = (0.025f + 0.03f * r4) * ds, spin = spinT * (8f + 10f * r4);
            box(out, px, py, pz, (float) Math.cos(spin), (float) Math.sin(spin * 0.7f), (float) Math.sin(spin), (float) -Math.sin(spin), 0, (float) Math.cos(spin),
                    0, 1, 0, half, half * 0.7f, half * 1.3f, alpha(i % 3 == 0 ? droneAccent.get() : droneColor.get(), a), alpha(0xFF111214, a));
            if (flying) {
                for (int j = 0; j < 4; j++) {
                    float tj = Math.max(0f, e - j * 0.07f);
                    pts[j * 3] = x + vx * tj;
                    pts[j * 3 + 1] = Math.max(groundY + 0.03f, y + vy * tj - 4.9f * tj * tj);
                    pts[j * 3 + 2] = z + vz * tj;
                    wid[j] = 0.035f * size * (1f + j * 0.7f);
                    cols[j] = alpha(0xFF3A3633, a * 0.5f * (1f - j / 4f));
                }
                ribbon(4, false, false, out);
            }
        }
    }

    /**
     * The explosion's light, fire and smoke, as textured quads from one atlas, all sorted and drawn back to front: a brief
     * flash, a big fireball of animated fire puffs at ground level plus two small battery pops, a smoke column rising,
     * growing and drifting with the wind, dust running along the ground, floating embers, and a glow on the ground.     */
    private void explosionSprites(KillCanvas c, KillInstance k, float x, float groundY, float z, float e, float len, float sc, float fade, int light) {
        float size = blastSize.get().floatValue() * sc, power = Math.min(1.5f, intensity.get().floatValue());
        float u = e / len;
        if (u >= 1f) return;
        float end = fade * (1f - smooth(0.88f, 1f, u));
        float base = groundY + 0.35f * size;
        int hot = flashColor.get();

        Batch b = parts;
        b.n = 0;
        // smoke and dust (lit by the world)
        for (int j = 0; j < SMOKE_SPRITES; j++) {
            float r1 = k.random(100 + j * 5), r2 = k.random(101 + j * 5), r3 = k.random(102 + j * 5), r4 = k.random(103 + j * 5), r5 = k.random(104 + j * 5);
            float born = 0.3f + 0.6f * r1, life = 2.0f + 0.9f * r2, l = (e - born) / life;
            if (l <= 0f || l >= 1f) continue;
            float te = e - born;
            double a = r3 * Math.PI * 2;
            float spread = (0.3f + 0.7f * r3) * size * (0.4f + l);
            int v = j % 4;
            b.add(x + (float) Math.cos(a) * spread + 0.35f * te, base + 0.7f * size + (0.6f + 0.6f * r4) * size * te * 0.9f,
                    z + (float) Math.sin(a) * spread + 0.1f * te, (0.8f + 0.5f * r4) * size * (0.6f + 1.3f * easeOut(l)), r5 * 6.28f + 0.25f * te,
                    SMOKE_U + (v % 2) * SMOKE_CELL, (v / 2) * SMOKE_CELL, SMOKE_CELL,
                    alpha(lerp(0xFF2E2B28, 0xFF85807A, l), end * 0.75f * Math.min(1f, l * 6f) * (float) Math.pow(1f - l, 1.2)), light);
        }
        for (int j = 0; j < DUST; j++) {
            float r1 = k.random(200 + j * 3), r2 = k.random(201 + j * 3), r3 = k.random(202 + j * 3);
            float l = e / (1.4f + 0.6f * r1);
            if (l >= 1f) continue;
            double a = Math.PI * 2 * j / DUST + r2 * 0.5;
            float rad = (0.6f + 3.4f * easeOut(Math.min(1f, l * 1.6f))) * size;
            int v = j % 4;
            b.add(x + (float) Math.cos(a) * rad, groundY + 0.25f * size + 0.25f * size * l, z + (float) Math.sin(a) * rad,
                    (0.45f + 0.8f * l) * size * (0.8f + 0.4f * r3), r3 * 6.28f, SMOKE_U + (v % 2) * SMOKE_CELL, (v / 2) * SMOKE_CELL, SMOKE_CELL,
                    alpha(waveColor.get(), end * 0.6f * (float) Math.pow(1f - l, 1.3) * Math.min(1f, l * 10f)), light);
        }

        // fire (full bright): the fireball and two small battery pops
        int nFire = Math.round(FIRE_SPRITES * (0.6f + 0.4f * power));
        for (int i = 0; i < nFire; i++) fireSprite(k, i, x, base, z, e, size, 1f, end * power, hot);
        for (int p = 0; p < POPS; p++) {
            float tp = 0.28f + 0.24f * p, ep = e - tp;
            if (ep <= 0f) continue;
            double a = k.random(400 + p) * Math.PI * 2;
            float px = x + (float) Math.cos(a) * 0.9f * size, pz = z + (float) Math.sin(a) * 0.9f * size;
            for (int i = 0; i < POP_SPRITES; i++) fireSprite(k, 60 + p * 10 + i, px, base + 0.2f * size, pz, ep, size * 0.45f, 0.6f, end * power, hot);
        }

        // light (full bright): the flash, embers
        float flash = end * power * (1f - smooth(0.02f, 0.2f, e));
        if (flash > 0.01f) b.add(x, base + 0.5f * size, z, 2.4f * size * easeOut(Math.min(1f, e / 0.05f)), 0, 0, GLOW_V, GLOW_CELL,
                alpha(0xFFFFF4D8, flash), 0xF000F0);
        for (int i = 0; i < EMBERS; i++) {
            float r1 = k.random(700 + i * 4), r2 = k.random(701 + i * 4), r3 = k.random(702 + i * 4), r4 = k.random(703 + i * 4);
            float born = 0.05f + 0.4f * r1, life = 1.2f + 1.3f * r2, te = e - born, l = te / life;
            if (l <= 0f || l >= 1f) continue;
            double a = r3 * Math.PI * 2;
            float hs = (1f + 2f * r4) * size, vy = (2f + 3f * r2) * size;
            float px = x + (float) Math.cos(a) * hs * te + 0.3f * te, pz = z + (float) Math.sin(a) * hs * te;
            float py = Math.max(groundY + 0.05f, base + vy * te - 0.9f * te * te * size);
            float flicker = 0.6f + 0.4f * (float) Math.sin(e * 22f + i * 1.7f);
            int col = lerp(0xFFFFE08A, 0xFFFF5A1A, l);
            b.add(px, py, pz, (0.05f + 0.03f * r4) * size, 0, 0, GLOW_V, GLOW_CELL, alpha(col, end * flicker * (1f - l)), 0xF000F0);
        }
        b.sort();
        c.sprites(ATLAS, false, b::draw);
        // the glow on the ground, under everything else
        float ground = end * power * 0.85f * (1f - smooth(0.05f, 1.0f, e));
        if (ground > 0.01f) c.sprites(ATLAS, true, out -> flatSprite(out, x, groundY + 0.04f, z, 4.2f * size, 0, GLOW_V, GLOW_CELL, GLOW_V + GLOW_CELL,
                alpha(0xFFFF8A2A, ground), 0xF000F0));
    }

    /** One puff of the fireball: thrown out from the centre, rising, growing, playing its burning frames. */
    private void fireSprite(KillInstance k, int i, float x, float y, float z, float e, float size, float lifeScale,
                            float strength, int hot) {
        float r1 = k.random(i * 6), r2 = k.random(i * 6 + 1), r3 = k.random(i * 6 + 2), r4 = k.random(i * 6 + 3), r5 = k.random(i * 6 + 4), r6 = k.random(i * 6 + 5);
        float life = (0.8f + 0.7f * r5) * lifeScale, age = e / life;
        if (age >= 1f) return;
        double th = r1 * Math.PI * 2, up = 0.15 + 0.85 * r2;
        float h = (float) Math.sqrt(1 - up * up);
        float dist = (0.15f + 0.85f * r3) * size * easeOut(Math.min(1f, e / 0.32f));
        float px = x + (float) Math.cos(th) * h * dist, pz = z + (float) Math.sin(th) * h * dist;
        float py = y + (float) up * dist * 0.8f + 0.55f * size * e;
        float half = (0.55f + 0.45f * r4) * size * (0.5f + 0.8f * easeOut(Math.min(1f, e / 0.5f)));
        int frame = Math.min(15, (int) (age * 16));
        float u0 = (frame % 4) * FIRE_CELL, v0 = (frame / 4) * FIRE_CELL;
        int col = fireGlow(age, hot);
        col = alpha(col | 0xFF000000, ((col >>> 24) / 255f) * Math.min(1f, strength));
        parts.add(px, py, pz, half, r6 * 6.28f + e * (r6 - 0.5f) * 1.5f, u0, v0, FIRE_CELL, col, 0xF000F0);
    }

    /** When something thrown up at {@code vy} from {@code height} above the ground lands (seconds). Tested. */
    static float groundTime(float height, float vy) {
        // height + vy t - 4.9 t² = 0
        float disc = vy * vy + 4 * 4.9f * Math.max(0f, height);
        return (vy + (float) Math.sqrt(disc)) / (2 * 4.9f);
    }
}
