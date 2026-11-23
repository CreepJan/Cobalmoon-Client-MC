/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.landing.LandingGeometry;
import dev.cobalmoon.core.trail.TrailGeometry;
import dev.cobalmoon.core.trail.TrailGeometry.ColorMode;
import dev.cobalmoon.core.trail.TrailGeometry.Params;
import dev.cobalmoon.core.trail.TrailGeometry.Style;
import dev.cobalmoon.core.trail.TrailGeometry.TrailShape;
import dev.cobalmoon.core.trail.TrailPath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Trails: a soft trail that follows where your own player has been in the world and fades away: a ribbon, a soft
 * line, particles, footprints or small symbols. Only you see it and it is only a drawing: movement, collisions and
 * what the server knows are untouched, nothing is sent, other players never get one. Where you have been is sampled
 * every frame (at the interpolated position, only after moving a little) into a fixed buffer; the drawing smooths
 * it with a curve. Drawn with the world's depth test. Same in 1.21.11 and 26.3.
 */
public final class Trails extends Module {
    /** Ready-made looks; each sets the values below, which stay editable. CUSTOM: none chosen. */
    public enum Preset {
        COBALT_RIBBON, NEON_TRAIL, FOOTSTEPS, STARDUST, PRISM, CUSTOM;

        Map<String, Object> settingsMap() {
            return switch (this) {
                case COBALT_RIBBON -> Map.ofEntries(Map.entry("style", "RIBBON"), Map.entry("width_start", 0.35), Map.entry("width_end", 0.0),
                        Map.entry("height", 0.15), Map.entry("life", 1.2), Map.entry("glow", 0.4), Map.entry("color_mode", "GRADIENT"),
                        Map.entry("primary", "#FF4F7DFF"), Map.entry("secondary", "#FFAFC6FF"), Map.entry("opacity", 0.75),
                        Map.entry("fade", 1.5), Map.entry("brightness", 1.1));
                case NEON_TRAIL -> Map.ofEntries(Map.entry("style", "LINE"), Map.entry("width_start", 0.2), Map.entry("width_end", 0.04),
                        Map.entry("height", 0.9), Map.entry("life", 1.6), Map.entry("glow", 0.8), Map.entry("color_mode", "RAINBOW"),
                        Map.entry("rainbow_speed", 3.0), Map.entry("opacity", 0.95), Map.entry("fade", 1.2), Map.entry("brightness", 1.3));
                case FOOTSTEPS -> Map.ofEntries(Map.entry("style", "FOOTSTEPS"), Map.entry("step_spacing", 0.7), Map.entry("step_separation", 0.28),
                        Map.entry("print_size", 1.0), Map.entry("life", 4.0), Map.entry("color_mode", "SOLID"), Map.entry("primary", "#FF9DB6FF"),
                        Map.entry("opacity", 0.7), Map.entry("fade", 1.0), Map.entry("brightness", 1.0));
                case STARDUST -> Map.ofEntries(Map.entry("style", "PARTICLES"), Map.entry("density", 6.0), Map.entry("particle_size", 0.08),
                        Map.entry("spread", 0.3), Map.entry("height", 0.5), Map.entry("life", 1.5), Map.entry("color_mode", "GRADIENT"),
                        Map.entry("primary", "#FFFFFFFF"), Map.entry("secondary", "#FF9DB6FF"), Map.entry("opacity", 0.9),
                        Map.entry("fade", 1.3), Map.entry("brightness", 1.2));
                case PRISM -> Map.ofEntries(Map.entry("style", "SHAPES"), Map.entry("shape", "STAR"), Map.entry("shape_spacing", 0.9),
                        Map.entry("shape_size", 0.3), Map.entry("height", 0.6), Map.entry("life", 1.4), Map.entry("color_mode", "RAINBOW"),
                        Map.entry("rainbow_speed", 4.0), Map.entry("opacity", 0.85), Map.entry("fade", 1.2), Map.entry("brightness", 1.1));
                case CUSTOM -> Map.of();
            };
        }
    }

    private static Trails instance;

    final EnumSetting<Preset> preset = setting(new EnumSetting<>("preset", "cobalmoon.trails.preset", Preset.COBALT_RIBBON,
            p -> "cobalmoon.trails.preset." + p.name().toLowerCase(Locale.ROOT)));
    final EnumSetting<Style> style = setting(new EnumSetting<>("style", "cobalmoon.trails.style", Style.RIBBON,
            s -> "cobalmoon.trails.style." + s.name().toLowerCase(Locale.ROOT)));
    // when
    final BooleanSetting onWalk = setting(new BooleanSetting("on_walk", "cobalmoon.trails.on_walk", true));
    final BooleanSetting onSprint = setting(new BooleanSetting("on_sprint", "cobalmoon.trails.on_sprint", true));
    final BooleanSetting onJump = setting(new BooleanSetting("on_jump", "cobalmoon.trails.on_jump", true));
    final BooleanSetting onFly = setting(new BooleanSetting("on_fly", "cobalmoon.trails.on_fly", true));
    // shape and length
    final NumberSetting widthStart = setting(new NumberSetting("width_start", "cobalmoon.trails.width_start", 0.35, 0.02, 1, 0.01));
    final NumberSetting widthEnd = setting(new NumberSetting("width_end", "cobalmoon.trails.width_end", 0, 0, 1, 0.01));
    final NumberSetting height = setting(new NumberSetting("height", "cobalmoon.trails.height", 0.15, 0, 2, 0.05));
    final NumberSetting life = setting(new NumberSetting("life", "cobalmoon.trails.life", 1.2, 0.2, 6, 0.1));
    final NumberSetting maxPoints = setting(new NumberSetting("max_points", "cobalmoon.trails.max_points", 400, 64, TrailPath.HARD_CAP, 16));
    final NumberSetting glow = setting(new NumberSetting("glow", "cobalmoon.trails.glow", 0.4, 0, 1, 0.05));
    // particles
    final NumberSetting density = setting(new NumberSetting("density", "cobalmoon.trails.density", 6, 1, 20, 0.5));
    final NumberSetting particleSize = setting(new NumberSetting("particle_size", "cobalmoon.trails.particle_size", 0.08, 0.02, 0.4, 0.01));
    final NumberSetting spread = setting(new NumberSetting("spread", "cobalmoon.trails.spread", 0.3, 0, 1, 0.05));
    // footprints
    final NumberSetting stepSpacing = setting(new NumberSetting("step_spacing", "cobalmoon.trails.step_spacing", 0.7, 0.3, 2, 0.05));
    final NumberSetting stepSeparation = setting(new NumberSetting("step_separation", "cobalmoon.trails.step_separation", 0.28, 0, 0.6, 0.02));
    final NumberSetting printSize = setting(new NumberSetting("print_size", "cobalmoon.trails.print_size", 1, 0.5, 2.5, 0.05));
    // symbols
    final EnumSetting<TrailShape> shape = setting(new EnumSetting<>("shape", "cobalmoon.trails.shape", TrailShape.STAR,
            s -> "cobalmoon.landing.shape." + s.name().toLowerCase(Locale.ROOT)));
    final NumberSetting shapeSpacing = setting(new NumberSetting("shape_spacing", "cobalmoon.trails.shape_spacing", 0.9, 0.3, 3, 0.05));
    final NumberSetting shapeSize = setting(new NumberSetting("shape_size", "cobalmoon.trails.shape_size", 0.3, 0.1, 1, 0.02));
    // colour and light
    final EnumSetting<ColorMode> colorMode = setting(new EnumSetting<>("color_mode", "cobalmoon.trails.color_mode", ColorMode.GRADIENT,
            m -> "cobalmoon.trails.color_mode." + m.name().toLowerCase(Locale.ROOT)));
    final ColorSetting primary = setting(new ColorSetting("primary", "cobalmoon.trails.primary", 0xFF4F7DFF));
    final ColorSetting secondary = setting(new ColorSetting("secondary", "cobalmoon.trails.secondary", 0xFFAFC6FF));
    final NumberSetting rainbowSpeed = setting(new NumberSetting("rainbow_speed", "cobalmoon.trails.rainbow_speed", 3, 1, 20, 0.5));
    final NumberSetting opacity = setting(new NumberSetting("opacity", "cobalmoon.trails.opacity", 0.75, 0.1, 1, 0.05));
    final NumberSetting fade = setting(new NumberSetting("fade", "cobalmoon.trails.fade", 1.5, 0.3, 4, 0.1));
    final NumberSetting brightness = setting(new NumberSetting("brightness", "cobalmoon.trails.brightness", 1.1, 0.5, 1.5, 0.05));

    private final TrailPath path = new TrailPath();
    private final TrailPath previewPath = new TrailPath();
    private Object lastLevel;
    private long drawnQuads;

    /** Reused every frame: writes the trail's quads into the world buffer. */
    private final class WorldSink implements LandingGeometry.Sink {
        PoseStack.Pose pose;
        VertexConsumer vc;

        @Override
        public void quad(float[] q, int c0, int c1, int c2, int c3) {
            vc.addVertex(pose, q[0], q[1], q[2]).setColor(c0);
            vc.addVertex(pose, q[3], q[4], q[5]).setColor(c1);
            vc.addVertex(pose, q[6], q[7], q[8]).setColor(c2);
            vc.addVertex(pose, q[9], q[10], q[11]).setColor(c3);
        }
    }

    private final WorldSink sink = new WorldSink();

    public Trails() {
        super("trails", "cobalmoon.module.trails", "cobalmoon.module.trails.desc", Category.VISUAL);
        instance = this;
        preset.setHidden(true); // chosen with the preset buttons
        for (Setting<?> s : List.of(style, colorMode)) s.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        Style s = style.get();
        boolean band = s == Style.RIBBON || s == Style.LINE;
        widthStart.setHidden(!band);
        widthEnd.setHidden(!band);
        glow.setHidden(!band);
        height.setHidden(s == Style.FOOTSTEPS);
        for (Setting<?> x : List.of(density, particleSize, spread)) x.setHidden(s != Style.PARTICLES);
        for (Setting<?> x : List.of(stepSpacing, stepSeparation, printSize)) x.setHidden(s != Style.FOOTSTEPS);
        for (Setting<?> x : List.of(shape, shapeSpacing, shapeSize)) x.setHidden(s != Style.SHAPES);
        ColorMode m = colorMode.get();
        primary.setHidden(m == ColorMode.RAINBOW);
        secondary.setHidden(m != ColorMode.GRADIENT);
        rainbowSpeed.setHidden(m != ColorMode.RAINBOW);
    }

    public static Trails module() { return instance; }

    /** The panel's sections: style, when, size and length, the style's own options, colour and light. */
    public List<List<Setting<?>>> sections() {
        refresh();
        return List.of(List.of(style),
                List.of(onWalk, onSprint, onJump, onFly),
                List.of(widthStart, widthEnd, height, life, maxPoints, glow),
                List.of(density, particleSize, spread, stepSpacing, stepSeparation, printSize, shape, shapeSpacing, shapeSize),
                List.of(colorMode, primary, secondary, rainbowSpeed, opacity, fade, brightness));
    }

    // ---- presets ----------------------------------------------------------------------------------------------

    public Preset selectedPreset() { return preset.get(); }

    /** Sets the preset's values and remembers it as chosen (saved with the profile); everything stays editable. */
    public void apply(Preset p) {
        for (var e : p.settingsMap().entrySet()) {
            Setting<?> s = setting(e.getKey());
            if (s != null) s.fromJson(e.getValue());
        }
        preset.set(p);
        refresh();
    }

    /** Whether the values still match the chosen preset (false once one was edited). */
    public boolean presetUnchanged() {
        Preset p = preset.get();
        if (p == Preset.CUSTOM) return false;
        for (var e : p.settingsMap().entrySet()) {
            Object now = setting(e.getKey()).toJson(), want = e.getValue();
            if (now instanceof Number a && want instanceof Number b) {
                if (Math.abs(a.doubleValue() - b.doubleValue()) > 1e-6) return false;
            } else if (now instanceof String a && want instanceof String b) {
                if (!a.equalsIgnoreCase(b)) return false;
            } else if (!Objects.equals(now, want)) return false;
        }
        return true;
    }

    public Params params() {
        Style s = style.get();
        float size = switch (s) {
            case PARTICLES -> particleSize.get().floatValue();
            case FOOTSTEPS -> printSize.get().floatValue();
            case SHAPES -> shapeSize.get().floatValue();
            default -> 0f;
        };
        float spacing = s == Style.SHAPES ? shapeSpacing.get().floatValue() : stepSpacing.get().floatValue();
        return new Params(s, colorMode.get(), primary.get(), secondary.get(), rainbowSpeed.get().floatValue(),
                opacity.get().floatValue(), fade.get().floatValue(), brightness.get().floatValue(), glow.get().floatValue(),
                widthStart.get().floatValue(), widthEnd.get().floatValue(), height.get().floatValue(), life.get().floatValue(),
                density.get().floatValue(), size, spread.get().floatValue(), spacing, stepSeparation.get().floatValue(), shape.get());
    }

    public int samples() { return path.size(); }

    public long drawnQuads() { return drawnQuads; }

    @Override
    protected void onDisable() {
        path.clear(); // nothing pending stays behind
        previewPath.clear();
    }

    // ---- which movements leave a trail --------------------------------------------------------------------------

    /** What the player is doing (flying beats jumping beats sprinting beats walking). Tested. */
    public enum Motion { WALK, SPRINT, JUMP, FLY }

    static Motion motion(boolean flying, boolean onGround, boolean sprinting) {
        if (flying) return Motion.FLY;
        if (!onGround) return Motion.JUMP;
        return sprinting ? Motion.SPRINT : Motion.WALK;
    }

    boolean shows(Motion m) {
        return switch (m) {
            case WALK -> onWalk.get();
            case SPRINT -> onSprint.get();
            case JUMP -> onJump.get();
            case FLY -> onFly.get();
        };
    }

    // ---- drawing (render thread, every frame) -----------------------------------------------------------------

    /** Samples where you are now and draws the trail; vertices relative to the camera {@code cam}. */
    public void draw(PoseStack.Pose pose, VertexConsumer vc, Vec3 cam) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            path.clear();
            return;
        }
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            path.clear();
        }
        long now = System.nanoTime();
        path.setCap(maxPoints.intValue());
        path.expire(now, (long) (life.get() * 1e9));
        double hx = Double.NaN, hy = 0, hz = 0;
        if (!p.isSpectator() && !p.isRemoved()) {
            float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            Vec3 pos = p.getPosition(pt);
            Motion m = motion(p.getAbilities().flying || p.isFallFlying(), p.onGround() || p.isInWater() || p.isPassenger(), p.isSprinting());
            if (shows(m)) {
                path.offer(pos.x, pos.y, pos.z, now, p.onGround());
                hx = pos.x;
                hy = pos.y;
                hz = pos.z;
            } else {
                path.breakHere();
            }
        } else {
            path.breakHere();
        }
        if (path.size() == 0) return;
        sink.pose = pose;
        sink.vc = vc;
        drawnQuads += TrailGeometry.build(params(), path, now, hx, hy, hz, cam.x, cam.y, cam.z, sink);
    }

    // ---- menu preview ---------------------------------------------------------------------------------------

    /** Where the preview's walker is at time {@code s} (seconds): a figure of eight. */
    private static double[] walker(double s) {
        return new double[]{Math.sin(s * 1.1) * 1.8, Math.max(0, Math.sin(s * 2.2)) * 0.25, Math.sin(s * 2.2) * 0.7};
    }

    /**
     * Builds the preview: the trail of a walker going round a figure of eight, with the same settings as in game.
     * {@code cam} is where the preview camera is; quads are relative to it.
     */
    public void preview(long now, double[] cam, LandingGeometry.Sink out) {
        TrailPath pp = previewPath;
        pp.clear();
        pp.setCap(maxPoints.intValue());
        float l = life.get().floatValue();
        double tNow = now / 1e9;
        int n = (int) Math.min(pp.cap(), Math.ceil(l * 60));
        for (int i = n; i >= 0; i--) {
            double s = tNow - i / 60.0;
            double[] w = walker(s);
            pp.offer(w[0], w[1], w[2], now - (long) (i / 60.0 * 1e9), w[1] < 0.02);
        }
        double[] h = walker(tNow);
        TrailGeometry.build(params(), pp, now, h[0], h[1], h[2], cam[0], cam[1], cam[2], out);
    }

    /** Where the preview's walker is now (for the figure). */
    public static double[] walkerNow(long now) { return walker(now / 1e9); }
}
