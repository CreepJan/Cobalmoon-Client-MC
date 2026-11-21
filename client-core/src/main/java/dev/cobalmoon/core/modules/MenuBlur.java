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
 * Menu Blur: how the game behind a menu looks, per kind of menu (the client menu, inventories and containers, the pause
 * menu and other menus opened from a world). Uses Minecraft's own menu blur, so the picture is blurred once, only while
 * a menu is open, and the world itself is drawn as always. With the module off everything is vanilla, including your
 * "Menu background blur" option, which is never changed.
 *
 * <p>Same in 1.21.11 and 26.3: Minecraft blurs the frame behind {@code Screen.*BlurredBackground} (once per frame) with
 * the radius from {@code Options.getMenuBackgroundBlurriness}. Inventories are not blurred by Minecraft (they get a
 * dark gradient); here they can be. Menus without a world behind (title, loading, disconnected) have nothing to blur
 * and are left alone.
 */
public final class MenuBlur extends Module {
    public enum Kind { CLIENT_MENU, CONTAINER, PAUSE }

    private static MenuBlur instance;

    final NumberSetting strength = setting(new NumberSetting("strength", "cobalmoon.menublur.strength", 5, 1, 10, 1));
    final BooleanSetting lowCost = setting(new BooleanSetting("low_cost", "cobalmoon.menublur.low_cost", false));

    final BooleanSetting clientMenu = setting(new BooleanSetting("client_menu", "cobalmoon.menublur.client_menu", true));
    final ColorSetting clientMenuColor = setting(new ColorSetting("client_menu_color", "cobalmoon.menublur.client_menu_color", 0x590A1022));
    final BooleanSetting containers = setting(new BooleanSetting("containers", "cobalmoon.menublur.containers", true));
    final ColorSetting containersColor = setting(new ColorSetting("containers_color", "cobalmoon.menublur.containers_color", 0x6F000000));
    final BooleanSetting pause = setting(new BooleanSetting("pause", "cobalmoon.menublur.pause", true));
    final ColorSetting pauseColor = setting(new ColorSetting("pause_color", "cobalmoon.menublur.pause_color", 0x6F000000));

    /** The client menu's own tint (the one it had before this module). */
    public static final int CLIENT_MENU_TINT = 0x590A1022;

    public MenuBlur() {
        super("menu_blur", "cobalmoon.module.menu_blur", "cobalmoon.module.menu_blur.desc", Category.VISUAL);
        instance = this;
        lowCost.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        strength.setHidden(lowCost.get());
    }

    public static MenuBlur module() { return instance; }

    /** The panel's sections: strength and cost, then each kind of menu. */
    public List<List<Setting<?>>> sections() {
        return List.of(List.of(strength, lowCost),
                List.of(clientMenu, clientMenuColor),
                List.of(containers, containersColor),
                List.of(pause, pauseColor));
    }

    private static boolean on() {
        MenuBlur m = instance;
        return m != null && m.isEnabled();
    }

    /** Whether the module decides how menus of this kind look (false: Minecraft's own look). */
    public static boolean handles(Kind kind) { return on(); }

    /** Whether the game behind menus of this kind is blurred. Tested. */
    public static boolean blurs(Kind kind) {
        MenuBlur m = instance;
        if (!on() || m.lowCost.get()) return false;
        return switch (kind) {
            case CLIENT_MENU -> m.clientMenu.get();
            case CONTAINER -> m.containers.get();
            case PAUSE -> m.pause.get();
        };
    }

    /** The colour layer drawn over the game behind menus of this kind. */
    public static int color(Kind kind) {
        MenuBlur m = instance;
        if (!on()) return kind == Kind.CLIENT_MENU ? CLIENT_MENU_TINT : 0;
        return switch (kind) {
            case CLIENT_MENU -> m.clientMenuColor.get();
            case CONTAINER -> m.containersColor.get();
            case PAUSE -> m.pauseColor.get();
        };
    }

    /** Whether the client menu blurs the game behind it (it always did; the module can turn that off). */
    public static boolean blursClientMenu() {
        return !on() || blurs(Kind.CLIENT_MENU);
    }

    /** The blur radius Minecraft uses: yours while the module is on, Minecraft's option otherwise. Tested. */
    public static int radius(int vanilla) {
        MenuBlur m = instance;
        // only behind menus opened from a world: the title screen's panorama keeps Minecraft's own blur
        return on() && net.minecraft.client.Minecraft.getInstance().level != null ? m.strength.intValue() : vanilla;
    }
}
