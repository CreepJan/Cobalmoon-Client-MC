/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.hud.HudStyle;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;

import java.util.List;
import java.util.Locale;

/**
 * HUD Appearance: the look every HUD panel and its text share (FPS, CPS, coordinates, combo, keystrokes, Waila…):
 * the panel style, corners, background, edge, shadow, text font, size and colour, accent, spacing and the gentle
 * animations. An element can override it with its own appearance from its own panel. Saved per profile like any
 * module; it is part of the client and always on. The style is rebuilt only when a setting changes.
 */
public final class HudAppearance extends Module {
    private static HudAppearance instance;

    final EnumSetting<HudStyle.Base> base = setting(new EnumSetting<>("base", "cobalmoon.appearance.base", HudStyle.Base.COBALT_GLASS,
            b -> "cobalmoon.appearance.base." + b.name().toLowerCase(Locale.ROOT)));
    final NumberSetting radius = setting(new NumberSetting("radius", "cobalmoon.appearance.radius", 4, 0, 12, 0.5));
    // panel
    final ColorSetting background = setting(new ColorSetting("background", "cobalmoon.appearance.background", 0xFF0B1430));
    final NumberSetting backgroundOpacity = setting(new NumberSetting("background_opacity", "cobalmoon.appearance.background_opacity", 0.72, 0, 1, 0.02));
    final ColorSetting border = setting(new ColorSetting("border", "cobalmoon.appearance.border", 0xFF5B86FF));
    final NumberSetting borderOpacity = setting(new NumberSetting("border_opacity", "cobalmoon.appearance.border_opacity", 0.45, 0, 1, 0.05));
    final NumberSetting borderWidth = setting(new NumberSetting("border_width", "cobalmoon.appearance.border_width", 1, 0, 4, 0.5));
    final NumberSetting shadow = setting(new NumberSetting("shadow", "cobalmoon.appearance.shadow", 0.45, 0, 1, 0.05));
    final NumberSetting shadowBlur = setting(new NumberSetting("shadow_blur", "cobalmoon.appearance.shadow_blur", 3, 0, 10, 0.5));
    // text
    final ColorSetting text = setting(new ColorSetting("text", "cobalmoon.appearance.text", 0xFFE9EDF2));
    final EnumSetting<HudStyle.Font> font = setting(new EnumSetting<>("font", "cobalmoon.appearance.font", HudStyle.Font.INTER_BOLD,
            f -> "cobalmoon.appearance.font." + f.name().toLowerCase(Locale.ROOT)));
    final NumberSetting textScale = setting(new NumberSetting("text_scale", "cobalmoon.appearance.text_scale", 1, 0.75, 1.5, 0.05));
    final BooleanSetting textShadow = setting(new BooleanSetting("text_shadow", "cobalmoon.appearance.text_shadow", true));
    final ColorSetting accent = setting(new ColorSetting("accent", "cobalmoon.appearance.accent", 0xFF8FAEFF));
    // spacing
    final NumberSetting padding = setting(new NumberSetting("padding", "cobalmoon.appearance.padding", 4, 0, 12, 1));
    final NumberSetting lineSpacing = setting(new NumberSetting("line_spacing", "cobalmoon.appearance.line_spacing", 2, 0, 10, 1));
    final NumberSetting iconSize = setting(new NumberSetting("icon_size", "cobalmoon.appearance.icon_size", 16, 8, 32, 1));
    // motion
    final BooleanSetting animate = setting(new BooleanSetting("animate", "cobalmoon.appearance.animate", true));

    private HudStyle cached;

    public HudAppearance() {
        super("hud_appearance", "cobalmoon.module.hud_appearance", "cobalmoon.module.hud_appearance.desc", Category.HUD);
        instance = this;
        for (Setting<?> s : settings()) s.onChange(v -> cached = null);
    }

    public static HudAppearance module() { return instance; }

    /** Part of the client: the appearance always applies. */
    @Override public boolean alwaysOn() { return true; }

    @Override public boolean enabledByDefault() { return true; }

    public List<List<Setting<?>>> sections() {
        return List.of(List.of(base, radius),
                List.of(background, backgroundOpacity, border, borderOpacity, borderWidth, shadow, shadowBlur),
                List.of(text, font, textScale, textShadow, accent),
                List.of(padding, lineSpacing, iconSize),
                List.of(animate));
    }

    /** The shared appearance (built once per change). */
    public HudStyle style() {
        HudStyle s = cached;
        if (s == null) {
            s = new HudStyle(base.get(), radius.get().floatValue(), withAlpha(background.get(), backgroundOpacity.get()),
                    withAlpha(border.get(), borderOpacity.get()), borderWidth.get().floatValue(), shadow.get().floatValue(),
                    shadowBlur.get().floatValue(), 0xFF000000 | text.get(), 0xFF000000 | accent.get(), font.get(),
                    textScale.get().floatValue(), textShadow.get(), padding.intValue(), lineSpacing.intValue(),
                    iconSize.intValue(), animate.get());
            cached = s;
        }
        return s;
    }

    /** The shared appearance, or the classic look if the module is not there (tests, early start). */
    public static HudStyle global() {
        HudAppearance m = instance;
        return m == null ? HudStyle.CLASSIC : m.style();
    }

    static int withAlpha(int rgb, double alpha) {
        int a = (int) Math.round(Math.max(0, Math.min(1, alpha)) * 255);
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    /** Back to the defaults (every element that follows the shared look follows them too). */
    public void resetAll() {
        for (Setting<?> s : settings()) s.reset();
    }
}
