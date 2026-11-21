/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;

import java.util.List;

/**
 * F3 Display: the look of Minecraft's debug screen (F3). Its information stays Minecraft's own: which groups show is
 * chosen in Minecraft's "Debug Options" screen (F3+F6 in game, or the button in the panel), and every line is drawn
 * as Minecraft wrote it, only bigger or smaller, in other colours, with or without shadow and background. F3 and its
 * combinations (F3+G, F3+B…) keep working as always.
 *
 * <p>Same in 1.21.11 and 26.3 ({@code DebugScreenOverlay}): the text columns are drawn line by line with a background
 * fill and the font; those calls are what change. The charts (F3+1/2/3) keep Minecraft's look.
 */
public final class F3Display extends Module {
    static final int VANILLA_TEXT = 0xFFE0E0E0, VANILLA_BACKGROUND = 0x90505050;

    private static F3Display instance;

    final NumberSetting scale = setting(new NumberSetting("scale", "cobalmoon.f3.scale", 1, 0.5, 1.5, 0.05));
    final ColorSetting labelColor = setting(new ColorSetting("label_color", "cobalmoon.f3.label_color", VANILLA_TEXT));
    final ColorSetting valueColor = setting(new ColorSetting("value_color", "cobalmoon.f3.value_color", VANILLA_TEXT));
    final BooleanSetting shadow = setting(new BooleanSetting("shadow", "cobalmoon.f3.shadow", false));
    final BooleanSetting background = setting(new BooleanSetting("background", "cobalmoon.f3.background", true));
    final ColorSetting backgroundColor = setting(new ColorSetting("background_color", "cobalmoon.f3.background_color", VANILLA_BACKGROUND));

    public F3Display() {
        super("f3_display", "cobalmoon.module.f3_display", "cobalmoon.module.f3_display.desc", Category.HUD);
        instance = this;
        background.onChange(v -> backgroundColor.setHidden(!v));
        backgroundColor.setHidden(!background.get());
    }

    public static F3Display module() { return instance; }

    public List<List<Setting<?>>> sections() {
        return List.of(List.of(scale), List.of(labelColor, valueColor, shadow, background, backgroundColor));
    }

    private static boolean on() {
        F3Display m = instance;
        return m != null && m.isEnabled();
    }

    public static float scale() { return on() ? instance.scale.get().floatValue() : 1f; }

    public static int background(int vanilla) {
        if (!on()) return vanilla;
        return instance.background.get() ? instance.backgroundColor.get() : 0;
    }

    public static boolean shadow(boolean vanilla) { return on() ? instance.shadow.get() : vanilla; }

    /** Where a line splits into label and value ("XYZ: 1 2 3" → 4): after the first ": ", or -1. Tested. */
    public static int split(String line) {
        int i = line.indexOf(": ");
        return i < 0 ? -1 : i + 1;
    }

    public static int labelColor(int vanilla) { return on() ? instance.labelColor.get() : vanilla; }

    public static int valueColor(int vanilla) { return on() ? instance.valueColor.get() : vanilla; }

    /** Whether the line needs two colours (they differ). */
    public static boolean twoColors() { return on() && !instance.labelColor.get().equals(instance.valueColor.get()); }
}
