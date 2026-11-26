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
import dev.cobalmoon.core.target.CrosshairTarget;
import dev.cobalmoon.core.target.TargetFx;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Target Effects: an animated effect around the player or mob your crosshair is on (Minecraft's own pick, shared with
 * Target HUD and Target Ring), in one of six styles. Drawing only: what you target, reach, hitboxes, combat and what is
 * sent to the server never change. It is drawn with the level's geometry and the depth test, so walls hide it.
 *
 * <p>Per frame: one read of the crosshair target, then at most a few hundred quads from reused buffers.
 */
public final class TargetEffects extends Module {
    // General
    final EnumSetting<TargetFx.Style> style;
    final BooleanSetting players, mobs;
    // Colour
    final ColorSetting color, color2;
    final NumberSetting opacity, glow;
    // Size and position
    final NumberSetting scale, gap;
    // Animation
    final NumberSetting speed;
    final BooleanSetting still;
    // Performance
    final EnumSetting<TargetFx.Quality> quality;
    // Cobalt Orbit
    final NumberSetting orbitTilt, orbitNodes, orbitPulse;
    // Focus Prism
    final EnumSetting<TargetFx.PrismShape> prismShape;
    final NumberSetting prismSize, prismThickness, prismEntry;
    final BooleanSetting prismStill;
    // Landing Waves
    final EnumSetting<TargetFx.WaveShape> waveShape;
    final NumberSetting waveRadius, waveCount, waveInterval, waveDuration;
    final BooleanSetting waveRepeat;
    // Comet Trail
    final NumberSetting cometLength, cometWidth, cometSegments, cometFade, cometFollow;
    // Stellar Crown
    final EnumSetting<TargetFx.CrownSymbol> crownSymbol;
    final NumberSetting crownSize, crownCount;
    // Scan Pulse
    final EnumSetting<TargetFx.ScanShape> scanShape;
    final EnumSetting<TargetFx.ScanDirection> scanDirection;
    final NumberSetting scanThickness, scanDuration, scanInterval;
    final BooleanSetting scanRepeat;

    private static volatile TargetEffects instance;
    private volatile TargetFx.Params params, paramsStill;
    private final TargetFx fx = new TargetFx(), previewFx = new TargetFx();
    /** The target now and, while it fades out, the one before. Reused, never reallocated. */
    private final Slot[] slots = {new Slot(), new Slot()};
    private final TargetFx.Target previewTarget = new TargetFx.Target();
    private long lastFrame;
    private static long quadsDrawn;

    /** One target: which entity, and its animation state. */
    private static final class Slot {
        LivingEntity entity;
        final TargetFx.Target fx = new TargetFx.Target();

        void clear() {
            entity = null;
            fx.reset();
        }
    }

    public TargetEffects() {
        super("target_effects", "cobalmoon.module.target_effects", "cobalmoon.module.target_effects.desc", Category.VISUAL);
        style = setting(new EnumSetting<>("style", "cobalmoon.tfx.style", TargetFx.Style.ORBIT, e -> "cobalmoon.tfx.style." + low(e)));
        players = setting(new BooleanSetting("players", "cobalmoon.tfx.players", true));
        mobs = setting(new BooleanSetting("mobs", "cobalmoon.tfx.mobs", true));
        color = setting(new ColorSetting("color", "cobalmoon.tfx.color", 0xFF4F7BFF));
        color2 = setting(new ColorSetting("color2", "cobalmoon.tfx.color2", 0xFFD6E2FF));
        opacity = setting(new NumberSetting("opacity", "cobalmoon.tfx.opacity", 0.85, 0.1, 1, 0.05));
        glow = setting(new NumberSetting("glow", "cobalmoon.tfx.glow", 0.5, 0, 1, 0.05));
        scale = setting(new NumberSetting("scale", "cobalmoon.tfx.scale", 1, 0.5, 2, 0.05));
        gap = setting(new NumberSetting("gap", "cobalmoon.tfx.gap", 0.15, 0, 1, 0.05));
        speed = setting(new NumberSetting("speed", "cobalmoon.tfx.speed", 1, 0.2, 3, 0.05));
        still = setting(new BooleanSetting("still", "cobalmoon.tfx.still", false));
        quality = setting(new EnumSetting<>("quality", "cobalmoon.tfx.quality", TargetFx.Quality.MEDIUM, e -> "cobalmoon.tfx.quality." + low(e)));

        orbitTilt = setting(new NumberSetting("orbit_tilt", "cobalmoon.tfx.orbit_tilt", 18, 0, 60, 1));
        orbitNodes = setting(new NumberSetting("orbit_nodes", "cobalmoon.tfx.orbit_nodes", 2, 1, 3, 1));
        orbitPulse = setting(new NumberSetting("orbit_pulse", "cobalmoon.tfx.orbit_pulse", 0.4, 0, 1, 0.05));

        prismShape = setting(new EnumSetting<>("prism_shape", "cobalmoon.tfx.prism_shape", TargetFx.PrismShape.DIAMOND, e -> "cobalmoon.tfx.prism_shape." + low(e)));
        prismSize = setting(new NumberSetting("prism_size", "cobalmoon.tfx.prism_size", 0.09, 0.04, 0.25, 0.01));
        prismThickness = setting(new NumberSetting("prism_thickness", "cobalmoon.tfx.prism_thickness", 0.014, 0.004, 0.05, 0.002));
        prismEntry = setting(new NumberSetting("prism_entry", "cobalmoon.tfx.prism_entry", 1, 0.3, 3, 0.1));
        prismStill = setting(new BooleanSetting("prism_still", "cobalmoon.tfx.prism_still", false));

        waveShape = setting(new EnumSetting<>("wave_shape", "cobalmoon.tfx.wave_shape", TargetFx.WaveShape.HEXAGON, e -> "cobalmoon.tfx.wave_shape." + low(e)));
        waveRadius = setting(new NumberSetting("wave_radius", "cobalmoon.tfx.wave_radius", 1.1, 0.4, 3, 0.05));
        waveCount = setting(new NumberSetting("wave_count", "cobalmoon.tfx.wave_count", 3, 1, 5, 1));
        waveInterval = setting(new NumberSetting("wave_interval", "cobalmoon.tfx.wave_interval", 0.7, 0.2, 3, 0.05));
        waveDuration = setting(new NumberSetting("wave_duration", "cobalmoon.tfx.wave_duration", 1.6, 0.3, 4, 0.1));
        waveRepeat = setting(new BooleanSetting("wave_repeat", "cobalmoon.tfx.wave_repeat", true));

        cometLength = setting(new NumberSetting("comet_length", "cobalmoon.tfx.comet_length", 0.5, 0.1, 1.2, 0.05));
        cometWidth = setting(new NumberSetting("comet_width", "cobalmoon.tfx.comet_width", 0.07, 0.01, 0.15, 0.005));
        cometSegments = setting(new NumberSetting("comet_segments", "cobalmoon.tfx.comet_segments", 24, 6, TargetFx.COMET_CAP, 1));
        cometFade = setting(new NumberSetting("comet_fade", "cobalmoon.tfx.comet_fade", 1.2, 0.3, 3, 0.1));
        cometFollow = setting(new NumberSetting("comet_follow", "cobalmoon.tfx.comet_follow", 0.45, 0.05, 1, 0.05));

        crownSymbol = setting(new EnumSetting<>("crown_symbol", "cobalmoon.tfx.crown_symbol", TargetFx.CrownSymbol.STARS, e -> "cobalmoon.tfx.crown_symbol." + low(e)));
        crownSize = setting(new NumberSetting("crown_size", "cobalmoon.tfx.crown_size", 0.07, 0.03, 0.15, 0.005));
        crownCount = setting(new NumberSetting("crown_count", "cobalmoon.tfx.crown_count", 3, 1, 6, 1));

        scanShape = setting(new EnumSetting<>("scan_shape", "cobalmoon.tfx.scan_shape", TargetFx.ScanShape.LINE, e -> "cobalmoon.tfx.scan_shape." + low(e)));
        scanDirection = setting(new EnumSetting<>("scan_direction", "cobalmoon.tfx.scan_direction", TargetFx.ScanDirection.UP, e -> "cobalmoon.tfx.scan_direction." + low(e)));
        scanThickness = setting(new NumberSetting("scan_thickness", "cobalmoon.tfx.scan_thickness", 0.025, 0.005, 0.08, 0.005));
        scanDuration = setting(new NumberSetting("scan_duration", "cobalmoon.tfx.scan_duration", 0.55, 0.2, 2, 0.05));
        scanRepeat = setting(new BooleanSetting("scan_repeat", "cobalmoon.tfx.scan_repeat", false));
        scanInterval = setting(new NumberSetting("scan_interval", "cobalmoon.tfx.scan_interval", 3, 1, 10, 0.5));

        for (Setting<?> s : settings()) {
            s.setHidden(true); // the panel draws them, grouped and per style
            s.onChange(v -> rebuild());
        }
        style.onChange(v -> {
            rebuild();
            clearSlots(); // no leftovers of the old style
        });
        rebuild();
        instance = this;
    }

    private static String low(Enum<?> e) { return e.name().toLowerCase(Locale.ROOT); }

    public static TargetEffects module() { return instance; }

    public static long quadsDrawn() { return quadsDrawn; }

    /** The settings as plain values, rebuilt only when one changes (never per frame). */
    private void rebuild() {
        if (style == null || scanInterval == null) return; // still being built
        params = new TargetFx.Params(style.get(), color.get(), color2.get(), opacity.get().floatValue(), glow.get().floatValue(),
                scale.get().floatValue(), gap.get().floatValue(), speed.get().floatValue(), still.get(), quality.get(),
                orbitTilt.get().floatValue(), orbitNodes.intValue(), orbitPulse.get().floatValue(),
                prismShape.get(), prismSize.get().floatValue(), prismThickness.get().floatValue(), prismEntry.get().floatValue(), prismStill.get(),
                waveShape.get(), waveRadius.get().floatValue(), waveCount.intValue(), waveInterval.get().floatValue(), waveDuration.get().floatValue(), waveRepeat.get(),
                cometLength.get().floatValue(), cometWidth.get().floatValue(), cometSegments.intValue(), cometFade.get().floatValue(), cometFollow.get().floatValue(),
                crownSymbol.get(), crownSize.get().floatValue(), crownCount.intValue(),
                scanShape.get(), scanDirection.get(), scanThickness.get().floatValue(), scanDuration.get().floatValue(), scanRepeat.get(), scanInterval.get().floatValue());
        paramsStill = withoutMotion(params);
    }

    /** The effective parameters: with "reduce motion" (here or the client's) the continuous motion stops. */
    private TargetFx.Params effective() {
        return dev.cobalmoon.core.CobalmoonClient.reduceMotion() ? paramsStill : params;
    }

    /** The same parameters without continuous motion (for the client's "reduce motion"); built with the others. */
    private static TargetFx.Params withoutMotion(TargetFx.Params p) {
        {
            return new TargetFx.Params(p.style(), p.color(), p.color2(), p.opacity(), p.glow(), p.scale(), p.gap(), p.speed(), true, p.quality(),
                    p.orbitTilt(), p.orbitNodes(), p.orbitPulse(), p.prismShape(), p.prismSize(), p.prismThickness(), p.prismEntry(), true,
                    p.waveShape(), p.waveRadius(), p.waveCount(), p.waveInterval(), p.waveDuration(), p.waveRepeat(),
                    p.cometLength(), p.cometWidth(), p.cometSegments(), p.cometFade(), p.cometFollow(),
                    p.crownSymbol(), p.crownSize(), p.crownCount(), p.scanShape(), p.scanDirection(), p.scanThickness(),
                    p.scanDuration(), p.scanRepeat(), p.scanInterval());
        }
    }

    public TargetFx.Style style() { return style.get(); }

    public void setStyle(TargetFx.Style s) { style.set(s); }

    @Override
    protected void onDisable() { clearSlots(); }

    private void clearSlots() {
        for (Slot s : slots) s.clear();
    }

    /** Settings that belong to a style (shown only for it). */
    public List<Setting<?>> styleSettings(TargetFx.Style s) {
        return switch (s) {
            case ORBIT -> List.of(orbitTilt, orbitNodes, orbitPulse);
            case PRISM -> List.of(prismShape, prismSize, prismThickness, prismEntry, prismStill);
            case WAVES -> List.of(waveShape, waveRadius, waveCount, waveInterval, waveDuration, waveRepeat);
            case COMET -> List.of(cometLength, cometWidth, cometSegments, cometFade, cometFollow);
            case CROWN -> List.of(crownSymbol, crownSize, crownCount);
            case SCAN -> List.of(scanShape, scanDirection, scanThickness, scanDuration, scanRepeat, scanInterval);
        };
    }

    /** The common settings by section, for the panel. Some have no effect in a style and are left out there. */
    public List<List<Setting<?>>> commonSections(TargetFx.Style s) {
        List<Setting<?>> col = List.of(color, color2, opacity, glow); // every style uses both colours
        List<Setting<?>> size = new ArrayList<>(List.of(scale));
        if (s != TargetFx.Style.WAVES) size.add(gap);
        List<Setting<?>> anim = new ArrayList<>();
        anim.add(speed);
        anim.add(still);
        return List.of(List.of(players, mobs), col, size, anim, List.of(quality));
    }

    /** Back to the defaults: the style's own settings, or everything. */
    public void resetStyle() {
        for (Setting<?> s : styleSettings(style.get())) s.reset();
    }

    public void resetAll() {
        for (Setting<?> s : settings()) s.reset();
    }

    // ---- the target --------------------------------------------------------------------------------------

    /** The crosshair's target (the one shared selection), if this module shows on its kind. */
    LivingEntity target(Minecraft mc) {
        LivingEntity e = CrosshairTarget.living(mc, mc.player);
        if (e == null) return null;
        boolean player = e instanceof Player;
        return (player ? players.get() : mobs.get()) ? e : null;
    }

    /** Once per frame from the world render: follows the target and draws. {@code cam} is the camera position. */
    public void draw(PoseStack.Pose pose, VertexConsumer vc, Vec3 cam) {
        TargetFx.Params p = effective();
        Minecraft mc = Minecraft.getInstance();
        if (p == null || mc.level == null) return;
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0f : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        double time = now / 1e9;

        LivingEntity target = target(mc);
        if (target != slots[0].entity) {
            if (target != null && target == slots[1].entity) {
                // looked back at the one fading out: it carries on from where it was
                swapSlots();
                slots[0].fx.leaving = false;
                if (slots[1].entity != null) slots[1].fx.leaving = true;
            } else {
                // the current one (if any) fades out; the new one starts from nothing
                if (slots[0].entity != null) {
                    swapSlots();
                    slots[1].fx.leaving = true;
                }
                slots[0].clear();
                slots[0].entity = target;
            }
        }
        Slot cur = slots[0];
        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        for (Slot s : slots) {
            LivingEntity e = s.entity;
            if (e == null) continue;
            if (e.isRemoved() || e.level() != mc.level) {
                s.clear();
                continue;
            }
            boolean on = s == cur && !s.fx.leaving;
            s.fx.fade = Math.max(0f, Math.min(1f, s.fx.fade + (on ? dt * 6f : -dt * 4f)));
            s.fx.age += dt;
            if (!on && s.fx.fade <= 0f) {
                s.clear();
                continue;
            }
            Vec3 pos = e.getPosition(pt); // between the last two ticks: no shaking
            s.fx.x = (float) (pos.x - cam.x);
            s.fx.y = (float) (pos.y - cam.y);
            s.fx.z = (float) (pos.z - cam.z);
            s.fx.width = e.getBbWidth();
            s.fx.height = e.getBbHeight();
            if (p.style() == TargetFx.Style.COMET) TargetFx.sampleComet(p, s.fx, time, pos.x, pos.y, pos.z);
            int n = fx.draw(p, s.fx, time, cam.x, cam.y, cam.z, (xyz, c0, c1, c2, c3) -> {
                vc.addVertex(pose, xyz[0], xyz[1], xyz[2]).setColor(c0);
                vc.addVertex(pose, xyz[3], xyz[4], xyz[5]).setColor(c1);
                vc.addVertex(pose, xyz[6], xyz[7], xyz[8]).setColor(c2);
                vc.addVertex(pose, xyz[9], xyz[10], xyz[11]).setColor(c3);
            });
            quadsDrawn += n;
        }
    }

    private void swapSlots() {
        Slot s = slots[0];
        slots[0] = slots[1];
        slots[1] = s;
    }

    /** Whether anything is being shown now (for the version hooks to skip all work). */
    public boolean busy() {
        Minecraft mc = Minecraft.getInstance();
        return slots[0].entity != null || slots[1].entity != null || target(mc) != null;
    }

    // ---- menu preview ------------------------------------------------------------------------------------

    /**
     * The chosen style on a standing figure, seen from a fixed camera ({@code cam}, world units relative to its feet):
     * the effect starts again every few seconds, so its entrance shows too, and it walks a little for the comet.
     */
    public void preview(long nowNanos, double[] cam, LandingGeometry.Sink out) {
        TargetFx.Params p = effective();
        if (p == null) return;
        double time = nowNanos / 1e9;
        double cycle = 4.5;
        float age = (float) (time % cycle);
        TargetFx.Target t = previewTarget;
        if (age < 0.05f) t.reset();
        t.age = age;
        t.leaving = age > cycle - 0.6;
        t.fade = Math.min(1f, age * 6f) * (t.leaving ? (float) Math.max(0, (cycle - age) / 0.6) : 1f);
        double walk = p.style() == TargetFx.Style.COMET ? Math.sin(time * 0.9) * 0.9 : 0;
        t.width = 0.6f;
        t.height = 1.8f;
        t.x = (float) (walk - cam[0]);
        t.y = (float) (0 - cam[1]);
        t.z = (float) (0 - cam[2]);
        if (p.style() == TargetFx.Style.COMET) TargetFx.sampleComet(p, t, time, walk, 0, 0);
        previewFx.draw(p, t, time, cam[0], cam[1], cam[2], out);
    }

    /** Where the preview figure stands this frame (x offset), so the panel can draw it under the effect. */
    public double previewWalk(long nowNanos) {
        TargetFx.Params p = params;
        return p != null && p.style() == TargetFx.Style.COMET ? Math.sin(nowNanos / 1e9 * 0.9) * 0.9 : 0;
    }
}
