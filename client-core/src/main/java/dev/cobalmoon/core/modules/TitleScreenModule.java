/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;

/**
 * Cobalmoon's menu look: its own title screen, the space background in every menu outside a world, cobalt
 * buttons and sliders, and a soft hover sound. On by default; each part can be turned off, and turning the
 * module off brings back all of vanilla's menus (useful with mods that restyle or add to them).
 */
public final class TitleScreenModule extends Module {
    private static volatile TitleScreenModule instance;
    private final BooleanSetting titleScreen = setting(new BooleanSetting("title_screen", "cobalmoon.setting.ui.title_screen", true));
    private final BooleanSetting playerModel = setting(new BooleanSetting("player_model", "cobalmoon.setting.title.player_model", true));
    private final BooleanSetting menuBackground = setting(new BooleanSetting("menu_background", "cobalmoon.setting.ui.menu_background", true));
    private final BooleanSetting loadingScreen = setting(new BooleanSetting("loading_screen", "cobalmoon.setting.ui.loading_screen", true));
    private final BooleanSetting buttons = setting(new BooleanSetting("buttons", "cobalmoon.setting.ui.buttons", true));
    private final BooleanSetting hoverSound = setting(new BooleanSetting("hover_sound", "cobalmoon.setting.ui.hover_sound", true));

    public TitleScreenModule() {
        super("cobalmoon_ui", "cobalmoon.module.cobalmoon_ui", "cobalmoon.module.cobalmoon_ui.desc", Category.VISUAL);
        instance = this;
    }

    @Override
    public boolean enabledByDefault() {
        return true;
    }

    private static boolean on(java.util.function.Function<TitleScreenModule, BooleanSetting> part) {
        TitleScreenModule m = instance;
        return m != null && m.isEnabled() && part.apply(m).get();
    }

    /** True when the Cobalmoon title screen should replace the vanilla one. */
    public static boolean active() { return on(m -> m.titleScreen); }

    public static boolean showPlayerModel() { return on(m -> m.playerModel); }

    /** Space background in menus outside a world. */
    public static boolean menuBackground() { return on(m -> m.menuBackground); }

    /** Cobalt style for vanilla buttons and sliders. */
    public static boolean buttons() { return on(m -> m.buttons); }

    /** Cobalmoon style for the world loading screen. */
    public static boolean loadingScreen() { return on(m -> m.loadingScreen); }

    public static boolean hoverSound() { return on(m -> m.hoverSound); }
}
