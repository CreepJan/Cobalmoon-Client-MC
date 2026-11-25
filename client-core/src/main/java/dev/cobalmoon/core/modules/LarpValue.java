/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.InfoSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.core.ui.Tr;

import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Larp Mode for a metric on the HUD: instead of the real number, show a fixed one or one that wanders inside a range,
 * stepping or gliding at the chosen pace, in the chosen format. Only the text drawn on your HUD changes: the real
 * metric (frame rate, clicks, latency), the game and the server are untouched, and turning it off shows the real
 * value again at once. Each module gets its own switch and settings (saved per profile like every setting).
 */
public final class LarpValue {
    public enum Kind { FIXED, RANGE }

    /** How thousands are separated: 1234567, 1.234.567, 1,234,567 or 1 234 567. */
    public enum Grouping { NONE, DOT, COMMA, SPACE }

    /**
     * The highest value you can choose: as good as unlimited, and still a whole number a double holds exactly.
     */
    public static final double NO_LIMIT = 999_999_999_999_999d;

    final BooleanSetting enabled;
    final EnumSetting<Kind> kind;
    final NumberSetting fixed, min, max, interval, decimals;
    final BooleanSetting smooth;
    final StringSetting format;
    final EnumSetting<Grouping> grouping;
    private final List<Setting<?>> details;

    /** A module's own setting registration (pass {@code this::setting}). */
    public interface Registrar {
        <S extends Setting<?>> S add(S setting);
    }

    /** Adds the Larp Mode settings through {@code m}, for values between {@code lo} and {@code hi}. */
    public LarpValue(Registrar m, double lo, double hi, double step, double fixedDefault, double minDefault, double maxDefault) {
        m.add(new InfoSetting("larp_title", () -> Tr.of("cobalmoon.larp.title")));
        enabled = m.add(new BooleanSetting("larp", "cobalmoon.larp.enabled", false));
        kind = m.add(new EnumSetting<>("larp_kind", "cobalmoon.larp.kind", Kind.RANGE,
                k -> "cobalmoon.larp.kind." + k.name().toLowerCase(Locale.ROOT)));
        fixed = m.add(new NumberSetting("larp_fixed", "cobalmoon.larp.fixed", fixedDefault, lo, hi, step));
        min = m.add(new NumberSetting("larp_min", "cobalmoon.larp.min", minDefault, lo, hi, step));
        max = m.add(new NumberSetting("larp_max", "cobalmoon.larp.max", maxDefault, lo, hi, step));
        interval = m.add(new NumberSetting("larp_interval", "cobalmoon.larp.interval", 1, 0.1, 5, 0.1));
        smooth = m.add(new BooleanSetting("larp_smooth", "cobalmoon.larp.smooth", true));
        decimals = m.add(new NumberSetting("larp_decimals", "cobalmoon.larp.decimals", 0, 0, 2, 1));
        grouping = m.add(new EnumSetting<>("larp_grouping", "cobalmoon.larp.grouping", Grouping.NONE,
                g -> "cobalmoon.larp.grouping." + g.name().toLowerCase(Locale.ROOT)));
        format = m.add(new StringSetting("larp_format", "cobalmoon.larp.format", "{value}", 32));
        details = List.of(kind, fixed, min, max, interval, smooth, decimals, grouping, format);
        enabled.onChange(v -> refresh());
        kind.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        boolean on = enabled.get();
        for (Setting<?> s : details) s.setHidden(!on);
        if (on) {
            boolean range = kind.get() == Kind.RANGE;
            fixed.setHidden(range);
            min.setHidden(!range);
            max.setHidden(!range);
            interval.setHidden(!range);
            smooth.setHidden(!range);
        }
    }

    public boolean on() { return enabled.get(); }

    /** The simulated number at {@code millis}; {@code seed} gives a second independent value (e.g. right clicks). */
    public double value(long millis, int seed) {
        if (kind.get() == Kind.FIXED) return fixed.get();
        double lo = Math.min(min.get(), max.get()), hi = Math.max(min.get(), max.get());
        long step = Math.max(100, Math.round(interval.get() * 1000));
        long i = Math.floorDiv(millis, step);
        double now = target(i, seed, lo, hi), before = target(i - 1, seed, lo, hi);
        if (!smooth.get()) return now;
        double t = (millis - i * step) / (double) step;
        t = t * t * (3 - 2 * t); // glide from the previous target to this one
        return before + (now - before) * t;
    }

    /** The target for one interval: the same for everyone at the same moment, different per seed. Tested. */
    static double target(long interval, int seed, double lo, double hi) {
        Random r = new Random(interval * 0x9E3779B97F4A7C15L + seed * 31L);
        return lo + r.nextDouble() * (hi - lo);
    }

    /** A number with {@code d} decimals and thousands separated as chosen (decimal comma with the dot). Tested. */
    static String number(double v, int d, Grouping g) {
        String s = String.format(Locale.ROOT, "%." + d + "f", v);
        if (g == Grouping.NONE) return s;
        boolean neg = s.startsWith("-");
        if (neg) s = s.substring(1);
        int dot = s.indexOf('.');
        String whole = dot < 0 ? s : s.substring(0, dot), frac = dot < 0 ? "" : s.substring(dot + 1);
        char sep = switch (g) { case DOT -> '.'; case COMMA -> ','; default -> ' '; };
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < whole.length(); i++) {
            if (i > 0 && (whole.length() - i) % 3 == 0) b.append(sep);
            b.append(whole.charAt(i));
        }
        if (!frac.isEmpty()) b.append(g == Grouping.DOT ? ',' : '.').append(frac);
        return (neg ? "-" : "") + b;
    }

    /** The value as text: rounded to the chosen decimals, put into the format ("{value}" is the number). */
    public String text(long millis, int seed) {
        return format(value(millis, seed));
    }

    String format(double v) {
        String num = number(v, decimals.intValue(), grouping.get());
        String f = format.get();
        return f == null || !f.contains("{value}") ? num : f.replace("{value}", num);
    }
}
