/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.hud.TextHudElement;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.CobalmoonClient;
import dev.cobalmoon.core.render.GuiCanvas;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.util.List;
import java.util.Locale;

/**
 * Zoom (default key C): hold or toggle, a smooth glide in and out at the speed you choose, the mouse wheel zooming
 * further in or out within your limits (or remembered for next time), the mouse turning slower as you zoom in (so aim
 * feels the same at every zoom), an optional soft vignette, and the zoom level shown for a moment. Field of view and
 * mouse speed only; nothing else changes.
 */
public final class ZoomModule extends Module {
    public enum Mode { HOLD, TOGGLE }

    /** How the mouse speed follows the zoom: unchanged, or slower in proportion. */
    public enum Sensitivity { OFF, PROPORTIONAL }

    private static volatile ZoomModule instance;

    private final NumberSetting factor = setting(new NumberSetting("factor", "cobalmoon.setting.zoom.factor", 4, 1.5, 15, 0.5));
    private final EnumSetting<Mode> mode = setting(new EnumSetting<>("mode", "cobalmoon.setting.zoom.mode", Mode.HOLD,
            m -> "cobalmoon.zoom.mode." + m.name().toLowerCase(Locale.ROOT)));
    private final BooleanSetting smooth = setting(new BooleanSetting("smooth", "cobalmoon.setting.zoom.smooth", true));
    private final NumberSetting smoothSpeed = setting(new NumberSetting("smooth_speed", "cobalmoon.zoom.smooth_speed", 14, 3, 40, 1));
    // wheel
    private final BooleanSetting scroll = setting(new BooleanSetting("scroll", "cobalmoon.setting.zoom.scroll", true));
    private final NumberSetting scrollStep = setting(new NumberSetting("scroll_step", "cobalmoon.zoom.scroll_step", 1.15, 1.02, 1.6, 0.01));
    private final NumberSetting minZoom = setting(new NumberSetting("min_zoom", "cobalmoon.zoom.min_zoom", 1.5, 1.1, 10, 0.1));
    private final NumberSetting maxZoom = setting(new NumberSetting("max_zoom", "cobalmoon.zoom.max_zoom", 16, 2, 50, 0.5));
    private final BooleanSetting invertScroll = setting(new BooleanSetting("invert_scroll", "cobalmoon.zoom.invert_scroll", false));
    private final BooleanSetting rememberScroll = setting(new BooleanSetting("remember_scroll", "cobalmoon.zoom.remember_scroll", false));
    // aim
    private final EnumSetting<Sensitivity> sensitivity = setting(new EnumSetting<>("sensitivity", "cobalmoon.zoom.sensitivity", Sensitivity.PROPORTIONAL,
            s -> "cobalmoon.zoom.sensitivity." + s.name().toLowerCase(Locale.ROOT)));
    private final NumberSetting sensitivityStrength = setting(new NumberSetting("sensitivity_strength", "cobalmoon.zoom.sensitivity_strength", 1, 0.1, 1.5, 0.05));
    private final BooleanSetting cinematic = setting(new BooleanSetting("cinematic", "cobalmoon.setting.zoom.cinematic", false));
    // look
    private final NumberSetting vignette = setting(new NumberSetting("vignette", "cobalmoon.zoom.vignette", 0, 0, 1, 0.05));
    private final BooleanSetting showLevel = setting(new BooleanSetting("show_level", "cobalmoon.zoom.show_level", true));

    private KeyMapping key;
    private boolean active;
    private boolean toggled;
    private double level = -1; // the zoom chosen with the wheel (absolute), -1 = the default factor
    private double current = 1;
    private long lastFrame, levelShownAt;
    private boolean cinematicSet;

    public ZoomModule() {
        super("zoom", "cobalmoon.module.zoom", "cobalmoon.module.zoom.desc", Category.VISUAL);
        instance = this;
        for (Setting<?> s : List.of(smooth, scroll, sensitivity)) s.onChange(v -> refresh());
        refresh();
        HudLayout l = new HudLayout(Anchor.CENTER, 0, 28);
        hud(new TextHudElement("zoom_level", "cobalmoon.zoom.level_hud", l) {
            @Override
            protected boolean shouldRender() {
                return showLevel.get() && active && System.nanoTime() - levelShownAt < 1_200_000_000L;
            }

            @Override
            protected List<String> lines(boolean preview) {
                double z = preview && !active ? factor.get() : target();
                return List.of(labeled("Zoom", String.format(Locale.ROOT, "%.1fx", z)));
            }
        });
        on(Events.ClientTick.class, e -> tick());
    }

    private void refresh() {
        smoothSpeed.setHidden(!smooth.get());
        for (Setting<?> s : List.of(scrollStep, minZoom, maxZoom, invertScroll, rememberScroll)) s.setHidden(!scroll.get());
        sensitivityStrength.setHidden(sensitivity.get() == Sensitivity.OFF);
    }

    public List<List<Setting<?>>> sections() {
        refresh();
        return List.of(List.of(factor, mode, smooth, smoothSpeed),
                List.of(scroll, scrollStep, minZoom, maxZoom, invertScroll, rememberScroll),
                List.of(sensitivity, sensitivityStrength, cinematic),
                List.of(vignette, showLevel));
    }

    @Override
    public boolean enabledByDefault() {
        return true;
    }

    public void bindKey(KeyMapping key) {
        this.key = key;
    }

    private void tick() {
        if (key == null) return;
        if (mode.get() == Mode.TOGGLE) {
            while (key.consumeClick()) toggled = !toggled;
        } else {
            while (key.consumeClick()) { /* drain */ }
            toggled = key.isDown();
        }
        boolean was = active;
        active = toggled && Minecraft.getInstance().player != null;
        if (active && !was) {
            if (!rememberScroll.get()) level = -1;
            levelShownAt = System.nanoTime();
        }
        Minecraft mc = Minecraft.getInstance();
        if (cinematic.get() && active != cinematicSet) {
            mc.options.smoothCamera = active;
            cinematicSet = active;
        }
    }

    @Override
    protected void onDisable() {
        active = false;
        toggled = false;
        current = 1;
        if (cinematicSet) {
            Minecraft.getInstance().options.smoothCamera = false;
            cinematicSet = false;
        }
    }

    /** The zoom wanted now (1 = none). */
    double target() {
        if (!active) return 1;
        double z = level > 0 ? level : factor.get();
        return clampZoom(z, minZoom.get(), maxZoom.get());
    }

    /** Within the limits (and never below 1). Tested. */
    static double clampZoom(double z, double min, double max) {
        double lo = Math.max(1, Math.min(min, max)), hi = Math.max(min, max);
        return Math.max(lo, Math.min(hi, z));
    }

    /** One wheel notch: zoom further in or out by the step. Tested. */
    static double stepZoom(double z, double dy, double step, boolean invert, double min, double max) {
        boolean in = (dy > 0) != invert;
        return clampZoom(in ? z * step : z / step, min, max);
    }

    /** Applied to the game's field of view every frame by the version-specific FOV mixin. */
    public static float fov(float base) {
        ZoomModule z = instance;
        if (z == null || !z.isEnabled()) return base;
        long now = System.nanoTime();
        double dt = z.lastFrame == 0 ? 0.016 : Math.min(0.1, (now - z.lastFrame) / 1e9);
        z.lastFrame = now;
        double t = z.target();
        if (!z.smooth.get() || CobalmoonClient.reduceMotion()) z.current = t;
        else z.current += (t - z.current) * (1 - Math.exp(-dt * z.smoothSpeed.get()));
        if (Math.abs(z.current - t) < 0.005) z.current = t; // land exactly, no endless tail
        if (Math.abs(z.current - 1) < 1e-3) return base;
        return (float) (base / z.current);
    }

    /**
     * How much the mouse turns the player now: slower as you zoom in (1/zoom^strength), so the same hand movement
     * covers the same part of the screen at every zoom. Tested.
     */
    public static double mouseScale() {
        ZoomModule z = instance;
        // released: normal speed at once, even while the view glides back out
        if (z == null || !z.isEnabled() || !z.active || z.sensitivity.get() == Sensitivity.OFF || z.current <= 1.001) return 1;
        return scaleFor(z.current, z.sensitivityStrength.get());
    }

    static double scaleFor(double zoom, double strength) {
        return Math.pow(1 / Math.max(1, zoom), Math.max(0, strength));
    }

    /** Mouse wheel while zoomed: returns true if consumed. */
    public static boolean consumeScroll(double dy) {
        ZoomModule z = instance;
        if (z == null || !z.isEnabled() || !z.active || !z.scroll.get() || dy == 0) return false;
        z.level = stepZoom(z.target(), dy, z.scrollStep.get(), z.invertScroll.get(), z.minZoom.get(), z.maxZoom.get());
        z.levelShownAt = System.nanoTime();
        return true;
    }

    public static boolean isZooming() {
        ZoomModule z = instance;
        return z != null && z.isEnabled() && z.active;
    }

    /** The soft dark edges while zoomed (drawn under the HUD). */
    public static void drawOverlay(GuiCanvas c) {
        ZoomModule z = instance;
        if (z == null || !z.isEnabled() || z.vignette.get() <= 0.01 || z.current <= 1.01) return;
        float k = (float) Math.min(1, (z.current - 1) / 1.5) * z.vignette.get().floatValue();
        int a = Math.round(200 * k);
        if (a <= 2) return;
        int w = c.screenWidth(), h = c.screenHeight(), e = Math.max(8, Math.min(w, h) / 4);
        int dark = a << 24;
        c.gradient(0, 0, w, e, dark, 0);
        c.gradient(0, h - e, w, h, 0, dark);
        for (int i = 0; i < e; i += 2) { // left and right: columns fading towards the middle
            int ai = Math.round(a * (1 - i / (float) e));
            c.fill(i, 0, i + 2, h, (ai / 2) << 24);
            c.fill(w - i - 2, 0, w - i, h, (ai / 2) << 24);
        }
    }
}
