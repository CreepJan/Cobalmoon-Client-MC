/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.compat.Platform;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Gamma Utils: a brightness value of your own (in %, 100% = Minecraft's "Bright"), a second value to switch to with a
 * key, keys to raise or lower it, an optional smooth transition and limits.
 *
 * <p>How it applies (checked in 1.21.11 and 26.3, the same in both): Minecraft turns its brightness option into the
 * lightmap's brightness factor as {@code max(0, gamma - darkness effect)}; the lightmap shader then blends each light
 * level towards a brighter curve by that factor. This module only replaces the gamma value read there. So it changes
 * how light levels look on your screen and nothing else: blocks, the world's light, mobs, what you can see through
 * walls and the server are untouched. Minecraft's own brightness setting is never written: turning the module off or
 * closing the game always gives you your normal brightness back.
 *
 * <p>Values under 0% look the same as 0% in both versions, because Minecraft clamps the factor at 0; that is why
 * the range is 0-1500%.
 */
public final class GammaUtils extends Module {
    public static final int MIN = 0, MAX = 1500;

    private static GammaUtils instance;

    final NumberSetting normal = setting(new NumberSetting("normal", "cobalmoon.gamma.normal", 100, MIN, MAX, 5));
    final NumberSetting alternate = setting(new NumberSetting("alternate", "cobalmoon.gamma.alternate", 1500, MIN, MAX, 5));
    final BooleanSetting remember = setting(new BooleanSetting("remember", "cobalmoon.gamma.remember", false));
    final BooleanSetting smooth = setting(new BooleanSetting("smooth", "cobalmoon.gamma.smooth", false));
    final NumberSetting speed = setting(new NumberSetting("speed", "cobalmoon.gamma.speed", 4500, 100, 10000, 100));
    final BooleanSetting limit = setting(new BooleanSetting("limit", "cobalmoon.gamma.limit", true));
    final NumberSetting min = setting(new NumberSetting("min", "cobalmoon.gamma.min", 0, MIN, MAX, 5));
    final NumberSetting max = setting(new NumberSetting("max", "cobalmoon.gamma.max", 1500, MIN, MAX, 5));
    final NumberSetting step = setting(new NumberSetting("step", "cobalmoon.gamma.step", 10, 1, 500, 1));
    final BooleanSetting message = setting(new BooleanSetting("message", "cobalmoon.gamma.message", true));
    /** The value in use when the game was closed, used at start only with "remember". */
    final NumberSetting last = setting(new NumberSetting("last", "cobalmoon.gamma.last", 100, MIN, MAX, 1));

    private KeyMapping toggleKey, upKey, downKey;
    /** The value the gamma is heading to, and the value shown now (they differ during a smooth transition). */
    private double target, current;
    private boolean onAlternate;
    private long lastNanos;

    public GammaUtils() {
        super("gamma_utils", "cobalmoon.module.gamma_utils", "cobalmoon.module.gamma_utils.desc", Category.VISUAL);
        instance = this;
        last.setHidden(true);
        for (var s : new dev.cobalmoon.api.setting.Setting<?>[]{normal, alternate, remember, smooth, speed, limit, min, max, step, message}) {
            s.setHidden(true); // shown with explanations in the module's panel
        }
        target = current = normal.get();
        on(Events.ClientTick.class, e -> keys());
        normal.onChange(v -> { if (!onAlternate) jump(v); });
        alternate.onChange(v -> { if (onAlternate) jump(v); });
    }

    public static GammaUtils module() { return instance; }

    public void bindKeys(KeyMapping toggle, KeyMapping up, KeyMapping down) {
        toggleKey = toggle;
        upKey = up;
        downKey = down;
    }

    public KeyMapping toggleKey() { return toggleKey; }
    public KeyMapping upKey() { return upKey; }
    public KeyMapping downKey() { return downKey; }

    public NumberSetting normalSetting() { return normal; }
    public NumberSetting alternateSetting() { return alternate; }
    public BooleanSetting rememberSetting() { return remember; }
    public BooleanSetting smoothSetting() { return smooth; }
    public NumberSetting speedSetting() { return speed; }
    public BooleanSetting limitSetting() { return limit; }
    public NumberSetting minSetting() { return min; }
    public NumberSetting maxSetting() { return max; }
    public NumberSetting stepSetting() { return step; }
    public BooleanSetting messageSetting() { return message; }

    @Override
    protected void onEnable() {
        double start = remember.get() ? last.get() : normal.get();
        target = current = clamp(start);
        onAlternate = remember.get() && Math.abs(start - alternate.get()) < 1e-6;
        lastNanos = 0;
    }

    // ---- rules (tested) ------------------------------------------------------------------------------

    /** The limits in use: both values in order, or the whole valid range when limits are off. Tested. */
    static double[] range(boolean limitOn, double lo, double hi) {
        if (!limitOn) return new double[]{MIN, MAX};
        return new double[]{Math.max(MIN, Math.min(lo, hi)), Math.min(MAX, Math.max(lo, hi))};
    }

    double clamp(double v) {
        double[] r = range(limit.get(), min.get(), max.get());
        return Math.max(r[0], Math.min(r[1], v));
    }

    /** One step of a smooth transition: moves at most {@code speed}% per second towards the target. Tested. */
    static double approach(double from, double to, double speedPerSecond, double seconds) {
        double d = speedPerSecond * Math.max(0, seconds);
        if (Math.abs(to - from) <= d) return to;
        return from + Math.signum(to - from) * d;
    }

    /** Lightmap brightness factor for a value in %. */
    static double factor(double percent) {
        return percent / 100.0;
    }

    // ---- state -----------------------------------------------------------------------------------------

    /** True while the alternate value is the one chosen. */
    public boolean toggled() {
        return onAlternate;
    }

    public double target() { return target; }

    /** The value shown now, in %, advancing a smooth transition. */
    public double current() {
        long now = System.nanoTime();
        if (smooth.get() && lastNanos != 0) current = approach(current, target, speed.get(), (now - lastNanos) / 1e9);
        else current = target;
        lastNanos = now;
        return current;
    }

    private void jump(double value) {
        target = clamp(value);
        if (!smooth.get()) current = target;
        last.set(Math.round(target) * 1.0);
    }

    /** Switches between the normal and alternate values. */
    public void switchValue() {
        onAlternate = !onAlternate;
        jump(onAlternate ? alternate.get() : normal.get());
        notice();
    }

    /** Raises (+1) or lowers (-1) the value by the step. */
    public void adjust(int dir) {
        jump(target + dir * step.get());
        notice();
    }

    private void notice() {
        if (message.get()) Platform.overlayMessage(Component.literal(Tr.of("cobalmoon.gamma.notice", Math.round(target))));
    }

    private void keys() {
        if (toggleKey != null) while (toggleKey.consumeClick()) if (isEnabled()) switchValue();
        if (upKey != null) while (upKey.consumeClick()) if (isEnabled()) adjust(1);
        if (downKey != null) while (downKey.consumeClick()) if (isEnabled()) adjust(-1);
    }

    /**
     * The gamma Minecraft should use: the module's value (as a 0-15 factor) while on, otherwise the game's own option.
     * Called where the lightmap reads the brightness option.
     */
    public static Object gamma(Object vanilla) {
        GammaUtils m = instance;
        if (m == null || !m.isEnabled()) return vanilla;
        return factor(m.current());
    }

    /** Minecraft's own brightness option in %, for the panel. */
    public static int vanillaPercent() {
        var o = Minecraft.getInstance().options;
        return o == null ? 50 : (int) Math.round(o.gamma().get() * 100);
    }
}
