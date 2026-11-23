/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.landing.LandingDetector;
import dev.cobalmoon.core.landing.LandingGeometry;
import dev.cobalmoon.core.landing.LandingGeometry.ColorMode;
import dev.cobalmoon.core.landing.LandingGeometry.Params;
import dev.cobalmoon.core.landing.LandingGeometry.Shape;
import dev.cobalmoon.core.landing.LandingGeometry.Spin;
import dev.cobalmoon.core.landing.LandingGeometry.TileStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Landing FX: when you land after a jump (and, if you want, after a fall), a wave spreads flat on the ground around
 * your feet and fades: a clean geometric shape, radial lines, little glints, or small cubes thrown outwards. Only you
 * see it and it is only a drawing: movement, damage, collisions and what the server knows are untouched, nothing is
 * sent. It is never started in water or lava, inside blocks, while flying, climbing, gliding or riding. Drawn with the
 * world's depth test (walls and blocks in front hide it), at most {@link #MAX_WAVES} waves at once and
 * {@link LandingGeometry#MAX_QUADS} quads each. Same in 1.21.11 and 26.3.
 */
public final class LandingFx extends Module {
    public static final int MAX_WAVES = 3;

    /** Where the symbol's top points: always the same way, or where you were looking when you landed. */
    public enum Align { FIXED, FACING }

    /** Ready-made looks; each only sets the values below, which stay editable afterwards. */
    public enum Preset {
        COBALT_RING, STAR_IMPACT, BLOCK_BURST, SOFT_PULSE, SHOCK_WAVE;

        Map<String, Object> settingsMap() {
            return switch (this) {
                case COBALT_RING -> Map.ofEntries(Map.entry("shape", "RING"), Map.entry("start_size", 0.3), Map.entry("max_radius", 1.8),
                        Map.entry("duration", 0.7), Map.entry("speed", 2.0), Map.entry("thickness", 0.06), Map.entry("rings", 2),
                        Map.entry("lines", 12), Map.entry("sparkles", true), Map.entry("sparkle_count", 8), Map.entry("rotation", 0),
                        Map.entry("height", 0.03), Map.entry("color_mode", "GRADIENT"), Map.entry("primary", "#FF4F7DFF"),
                        Map.entry("secondary", "#FFAFC6FF"), Map.entry("opacity", 0.85), Map.entry("brightness", 1.1),
                        Map.entry("glow", 0.5), Map.entry("intensity", 1.0), Map.entry("spin", "NONE"));
                case STAR_IMPACT -> Map.ofEntries(Map.entry("shape", "STAR"), Map.entry("start_size", 0.2), Map.entry("max_radius", 1.4),
                        Map.entry("duration", 0.6), Map.entry("speed", 3.0), Map.entry("thickness", 0.12), Map.entry("rings", 1),
                        Map.entry("lines", 18), Map.entry("sparkles", true), Map.entry("sparkle_count", 12), Map.entry("rotation", 0),
                        Map.entry("height", 0.03), Map.entry("color_mode", "GRADIENT"), Map.entry("primary", "#FFFFFFFF"),
                        Map.entry("secondary", "#FF9DB6FF"), Map.entry("opacity", 0.9), Map.entry("brightness", 1.2),
                        Map.entry("glow", 0.6), Map.entry("intensity", 1.0), Map.entry("spin", "CLOCKWISE"),
                        Map.entry("spin_speed", 120), Map.entry("slow_spin", true));
                case BLOCK_BURST -> Map.ofEntries(Map.entry("shape", "BLOCKS"), Map.entry("start_size", 0.2), Map.entry("max_radius", 1.6),
                        Map.entry("duration", 0.8), Map.entry("speed", 2.5), Map.entry("thickness", 0.05), Map.entry("blocks", 14),
                        Map.entry("lines", 0), Map.entry("sparkles", true), Map.entry("sparkle_count", 6), Map.entry("rotation", 0),
                        Map.entry("height", 0.03), Map.entry("color_mode", "GRADIENT"), Map.entry("primary", "#FF5B86FF"),
                        Map.entry("secondary", "#FF2D55E0"), Map.entry("opacity", 0.95), Map.entry("brightness", 1.0),
                        Map.entry("glow", 0.3), Map.entry("intensity", 1.0), Map.entry("spin", "NONE"));
                case SOFT_PULSE -> Map.ofEntries(Map.entry("shape", "CIRCLE"), Map.entry("start_size", 0.4), Map.entry("max_radius", 1.2),
                        Map.entry("duration", 0.9), Map.entry("speed", 1.0), Map.entry("thickness", 0.08), Map.entry("rings", 1),
                        Map.entry("lines", 0), Map.entry("sparkles", false), Map.entry("rotation", 0), Map.entry("height", 0.03),
                        Map.entry("color_mode", "SOLID"), Map.entry("primary", "#FF5B86FF"), Map.entry("opacity", 0.6),
                        Map.entry("brightness", 1.0), Map.entry("glow", 0.7), Map.entry("intensity", 0.9), Map.entry("spin", "NONE"));
                case SHOCK_WAVE -> Map.ofEntries(Map.entry("shape", "GROUND_WAVE"), Map.entry("wave_range", 6.0), Map.entry("band", 1.6),
                        Map.entry("tile_style", "CHECKER"), Map.entry("trail", 0.25), Map.entry("follow_terrain", true),
                        Map.entry("duration", 1.3), Map.entry("speed", 1.2), Map.entry("lines", 0), Map.entry("sparkles", false),
                        Map.entry("height", 0.03), Map.entry("color_mode", "GRADIENT"), Map.entry("primary", "#FFFFFFFF"),
                        Map.entry("secondary", "#FF9DB6FF"), Map.entry("opacity", 0.55), Map.entry("brightness", 1.2),
                        Map.entry("glow", 0.4), Map.entry("intensity", 1.0));
            };
        }
    }

    private static LandingFx instance;

    // when
    final BooleanSetting onJump = setting(new BooleanSetting("on_jump", "cobalmoon.landing.on_jump", true));
    final NumberSetting minRise = setting(new NumberSetting("min_rise", "cobalmoon.landing.min_rise", 0.5, 0.2, 1.2, 0.05));
    final BooleanSetting onFall = setting(new BooleanSetting("on_fall", "cobalmoon.landing.on_fall", false));
    final NumberSetting minFall = setting(new NumberSetting("min_fall", "cobalmoon.landing.min_fall", 3, 1.5, 20, 0.5));
    // shape
    final EnumSetting<Shape> shape = setting(new EnumSetting<>("shape", "cobalmoon.landing.shape", Shape.RING,
            s -> "cobalmoon.landing.shape." + s.name().toLowerCase(Locale.ROOT)));
    final NumberSetting startSize = setting(new NumberSetting("start_size", "cobalmoon.landing.start_size", 0.3, 0.1, 1.5, 0.05));
    final NumberSetting maxRadius = setting(new NumberSetting("max_radius", "cobalmoon.landing.max_radius", 1.8, 0.5, 4, 0.1));
    final NumberSetting thickness = setting(new NumberSetting("thickness", "cobalmoon.landing.thickness", 0.06, 0.02, 0.3, 0.01));
    final NumberSetting rings = setting(new NumberSetting("rings", "cobalmoon.landing.rings", 2, 1, 4, 1));
    final NumberSetting blocks = setting(new NumberSetting("blocks", "cobalmoon.landing.blocks", 14, 4, 24, 1));
    final NumberSetting lines = setting(new NumberSetting("lines", "cobalmoon.landing.lines", 12, 0, 32, 1));
    final BooleanSetting sparkles = setting(new BooleanSetting("sparkles", "cobalmoon.landing.sparkles", true));
    final NumberSetting sparkleCount = setting(new NumberSetting("sparkle_count", "cobalmoon.landing.sparkle_count", 8, 1, 24, 1));
    // the ground wave
    final NumberSetting waveRange = setting(new NumberSetting("wave_range", "cobalmoon.landing.wave_range", 6, 2, 8, 0.5));
    final NumberSetting band = setting(new NumberSetting("band", "cobalmoon.landing.band", 1.5, 0.5, 4, 0.1));
    final EnumSetting<TileStyle> tileStyle = setting(new EnumSetting<>("tile_style", "cobalmoon.landing.tile_style", TileStyle.CHECKER,
            s -> "cobalmoon.landing.tile_style." + s.name().toLowerCase(Locale.ROOT)));
    final NumberSetting trail = setting(new NumberSetting("trail", "cobalmoon.landing.trail", 0.25, 0, 1, 0.05));
    final BooleanSetting followTerrain = setting(new BooleanSetting("follow_terrain", "cobalmoon.landing.follow_terrain", true));
    // rotation
    final NumberSetting rotation = setting(new NumberSetting("rotation", "cobalmoon.landing.rotation", 0, 0, 180, 5));
    final EnumSetting<Spin> spin = setting(new EnumSetting<>("spin", "cobalmoon.landing.spin", Spin.NONE,
            s -> "cobalmoon.landing.spin." + s.name().toLowerCase(Locale.ROOT)));
    final NumberSetting spinSpeed = setting(new NumberSetting("spin_speed", "cobalmoon.landing.spin_speed", 120, 10, 720, 10));
    final BooleanSetting slowSpin = setting(new BooleanSetting("slow_spin", "cobalmoon.landing.slow_spin", true));
    final EnumSetting<Align> align = setting(new EnumSetting<>("align", "cobalmoon.landing.align", Align.FIXED,
            s -> "cobalmoon.landing.align." + s.name().toLowerCase(Locale.ROOT)));
    final NumberSetting height = setting(new NumberSetting("height", "cobalmoon.landing.height", 0.03, 0.01, 0.3, 0.01));
    // motion
    final NumberSetting duration = setting(new NumberSetting("duration", "cobalmoon.landing.duration", 0.7, 0.2, 2, 0.05));
    final NumberSetting speed = setting(new NumberSetting("speed", "cobalmoon.landing.speed", 2, 0.5, 4, 0.1));
    // colour and light
    final EnumSetting<ColorMode> colorMode = setting(new EnumSetting<>("color_mode", "cobalmoon.landing.color_mode", ColorMode.GRADIENT,
            m -> "cobalmoon.landing.color_mode." + m.name().toLowerCase(Locale.ROOT)));
    final ColorSetting primary = setting(new ColorSetting("primary", "cobalmoon.landing.primary", 0xFF4F7DFF));
    final ColorSetting secondary = setting(new ColorSetting("secondary", "cobalmoon.landing.secondary", 0xFFAFC6FF));
    final NumberSetting opacity = setting(new NumberSetting("opacity", "cobalmoon.landing.opacity", 0.85, 0.1, 1, 0.05));
    final NumberSetting brightness = setting(new NumberSetting("brightness", "cobalmoon.landing.brightness", 1.1, 0.5, 1.5, 0.05));
    final NumberSetting glow = setting(new NumberSetting("glow", "cobalmoon.landing.glow", 0.5, 0, 1, 0.05));
    final NumberSetting intensity = setting(new NumberSetting("intensity", "cobalmoon.landing.intensity", 1, 0.25, 1.5, 0.05));

    /**
     * A wave on the ground: where, when (nanoTime), its random seed, the way you were looking (radians) and, for the
     * ground wave, the tops of the blocks around ({x, y, z, parity} from the landing point; null = flat).
     */
    record Wave(double x, double y, double z, long start, long seed, float yaw, float[][] tiles) {}

    private final ArrayDeque<Wave> waves = new ArrayDeque<>();
    private final LandingDetector detector = new LandingDetector();
    private Object lastLevel;
    private long landings, quadsDrawn;

    public LandingFx() {
        super("landing_fx", "cobalmoon.module.landing_fx", "cobalmoon.module.landing_fx.desc", Category.VISUAL);
        instance = this;
        for (Setting<?> s : List.of(onJump, onFall, shape, sparkles, colorMode, lines, spin, tileStyle)) s.onChange(v -> refresh());
        refresh();
        on(Events.ClientTick.class, e -> tick());
    }

    private void refresh() {
        minRise.setHidden(!onJump.get());
        minFall.setHidden(!onFall.get());
        Shape s = shape.get();
        boolean cubes = s == Shape.BLOCKS, wave = s == Shape.GROUND_WAVE, symbol = s.symbol();
        rings.setHidden(!symbol);
        startSize.setHidden(wave);
        maxRadius.setHidden(wave);
        thickness.setHidden(!symbol && lines.get() == 0 && !(wave && tileStyle.get() == TileStyle.OUTLINE));
        blocks.setHidden(!cubes);
        for (Setting<?> g : List.of(waveRange, band, tileStyle, trail, followTerrain)) g.setHidden(!wave);
        boolean turns = symbol || lines.get() > 0;
        rotation.setHidden(!turns);
        spin.setHidden(!turns);
        align.setHidden(!turns);
        spinSpeed.setHidden(!turns || spin.get() == Spin.NONE);
        slowSpin.setHidden(!turns || spin.get() == Spin.NONE);
        sparkleCount.setHidden(!sparkles.get());
        secondary.setHidden(colorMode.get() == ColorMode.SOLID);
    }

    public static LandingFx module() { return instance; }

    /** The panel's sections: when, shape, rotation, motion, colour and light. */
    public List<List<Setting<?>>> sections() {
        refresh();
        return List.of(List.of(onJump, minRise, onFall, minFall),
                List.of(shape, waveRange, band, tileStyle, trail, followTerrain, startSize, maxRadius, thickness, rings, blocks,
                        lines, sparkles, sparkleCount, height),
                List.of(rotation, spin, spinSpeed, slowSpin, align),
                List.of(duration, speed),
                List.of(colorMode, primary, secondary, opacity, brightness, glow, intensity));
    }

    /** Sets the preset's values (every one stays editable afterwards). */
    public void apply(Preset p) {
        for (var e : p.settingsMap().entrySet()) {
            Setting<?> s = setting(e.getKey());
            if (s != null) s.fromJson(e.getValue());
        }
        refresh();
    }

    /** Which preset the current values match exactly, or null when they were changed. */
    public Preset matching() {
        outer:
        for (Preset p : Preset.values()) {
            for (var e : p.settingsMap().entrySet()) {
                Setting<?> s = setting(e.getKey());
                Object now = s == null ? null : s.toJson();
                Object want = e.getValue();
                if (now instanceof Number a && want instanceof Number b) {
                    if (Math.abs(a.doubleValue() - b.doubleValue()) > 1e-6) continue outer;
                } else if (now instanceof String a && want instanceof String b) {
                    if (!a.equalsIgnoreCase(b)) continue outer;
                } else if (!java.util.Objects.equals(now, want)) continue outer;
            }
            return p;
        }
        return null;
    }

    public Params params() {
        return new Params(shape.get(), startSize.get().floatValue(), maxRadius.get().floatValue(), duration.get().floatValue(),
                speed.get().floatValue(), thickness.get().floatValue(), rings.intValue(), lines.intValue(),
                sparkles.get() ? sparkleCount.intValue() : 0, blocks.intValue(), rotation.get().floatValue(),
                height.get().floatValue(), colorMode.get(), primary.get(), secondary.get(), opacity.get().floatValue(),
                brightness.get().floatValue(), glow.get().floatValue(), intensity.get().floatValue(),
                spin.get(), spinSpeed.get().floatValue(), slowSpin.get(),
                waveRange.get().floatValue(), band.get().floatValue(), tileStyle.get(), trail.get().floatValue());
    }

    public long landings() { return landings; }

    public long quadsDrawn() { return quadsDrawn; }

    public int activeWaves() { return waves.size(); }

    @Override
    protected void onDisable() {
        waves.clear();
        detector.reset();
    }

    // ---- when -------------------------------------------------------------------------------------------

    private void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            detector.reset();
            return;
        }
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            detector.reset();
            waves.clear();
        }
        boolean excluded = p.isInWater() || p.isInLava() || p.getAbilities().flying || p.isFallFlying() || p.isPassenger()
                || p.onClimbable() || p.isSpectator() || p.isSwimming();
        LandingDetector.Kind kind = detector.tick(p.onGround(), excluded, p.getY(), p.getDeltaMovement().y,
                onJump.get(), minRise.get(), onFall.get(), minFall.get());
        if (kind != null) land(mc, p);
        long now = System.nanoTime();
        float dur = duration.get().floatValue();
        waves.removeIf(w -> (now - w.start()) / 1e9f >= dur);
    }

    private void land(Minecraft mc, LocalPlayer p) {
        BlockPos feet = BlockPos.containing(p.getX(), p.getY() + 0.05, p.getZ());
        // never in water, lava or inside a block (a landing in a cobweb, powder snow, a door…)
        if (!mc.level.getFluidState(feet).isEmpty() || mc.level.getBlockState(feet).isSuffocating(mc.level, feet)) return;
        trigger(p.getX(), p.getY(), p.getZ(), p.getYRot());
    }

    /** Starts a wave at this point, looking along {@code yawDeg} (also used by the tests). */
    public void trigger(double x, double y, double z, float yawDeg) {
        while (waves.size() >= MAX_WAVES) waves.pollFirst();
        long now = System.nanoTime();
        float[][] tiles = shape.get() == Shape.GROUND_WAVE ? tiles(x, y, z) : null;
        waves.addLast(new Wave(x, y, z, now, now ^ (long) (x * 31) ^ ((long) (z * 17) << 20), (float) Math.toRadians(yawDeg), tiles));
        landings++;
    }

    public void trigger(double x, double y, double z) { trigger(x, y, z, 0f); }

    /**
     * The tops of the blocks within the wave's range, read once at landing: for each column the highest surface a
     * little above or below your feet with open air over it (slabs, stairs and paths at their real height); columns
     * with no such surface (a drop, a wall, water) stay dark. Flat ground at your height without "follow terrain".
     */
    private float[][] tiles(double x, double y, double z) {
        float range = waveRange.get().floatValue();
        var level = Minecraft.getInstance().level;
        if (!followTerrain.get() || level == null) return null;
        int r = (int) Math.ceil(range), fx = (int) Math.floor(x), fz = (int) Math.floor(z), fy = (int) Math.floor(y + 0.05);
        java.util.List<float[]> out = new java.util.ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(), above = new BlockPos.MutableBlockPos();
        for (int bx = fx - r; bx <= fx + r; bx++) {
            for (int bz = fz - r; bz <= fz + r; bz++) {
                double cx = bx + 0.5 - x, cz = bz + 0.5 - z;
                if (cx * cx + cz * cz > (range + 0.5) * (range + 0.5)) continue;
                for (int by = fy + 2; by >= fy - 3; by--) {
                    pos.set(bx, by, bz);
                    var state = level.getBlockState(pos);
                    var shapeHere = state.getCollisionShape(level, pos);
                    if (shapeHere.isEmpty()) continue;
                    double top = by + shapeHere.max(net.minecraft.core.Direction.Axis.Y);
                    above.set(bx, by + 1, bz);
                    if (!level.getBlockState(above).getCollisionShape(level, above).isEmpty()
                            || !level.getFluidState(above).isEmpty()) break; // covered: not a surface you see
                    if (!level.getFluidState(pos).isEmpty()) break;
                    out.add(new float[]{(float) cx, (float) (top - y), (float) cz, (bx + bz) & 1});
                    break;
                }
            }
        }
        return out.toArray(new float[0][]);
    }

    // ---- drawing ------------------------------------------------------------------------------------------

    /** Draws the waves; vertices relative to the camera {@code cam}. Position+colour quads (debug quads). */
    public void draw(PoseStack.Pose pose, VertexConsumer vc, Vec3 cam) {
        if (waves.isEmpty()) return;
        Params prm = params();
        long now = System.nanoTime();
        for (Wave w : new ArrayList<>(waves)) {
            float t = (now - w.start()) / 1e9f;
            if (!LandingGeometry.alive(prm, t)) continue;
            float ox = (float) (w.x() - cam.x), oy = (float) (w.y() - cam.y), oz = (float) (w.z() - cam.z);
            float len = (float) Math.sqrt(ox * ox + oy * oy + oz * oz);
            float[] view = len < 1e-4f ? new float[]{0, 1, 0} : new float[]{-ox / len, -oy / len, -oz / len};
            float facing = align.get() == Align.FACING ? w.yaw() + (float) Math.PI : 0f;
            quadsDrawn += LandingGeometry.build(prm, t, w.seed(), facing, w.tiles(), view, (xyz, c0, c1, c2, c3) -> {
                vc.addVertex(pose, ox + xyz[0], oy + xyz[1], oz + xyz[2]).setColor(c0);
                vc.addVertex(pose, ox + xyz[3], oy + xyz[4], oz + xyz[5]).setColor(c1);
                vc.addVertex(pose, ox + xyz[6], oy + xyz[7], oz + xyz[8]).setColor(c2);
                vc.addVertex(pose, ox + xyz[9], oy + xyz[10], oz + xyz[11]).setColor(c3);
            });
        }
    }
}
