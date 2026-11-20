/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.compat.Platform;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * Custom Brightness: Normal (Minecraft's brightness), Fullbright, or your own value; plus an optional visual night
 * vision. It works on the same single place as Gamma Utils, where the lightmap reads the brightness option, so the
 * two can never fight: only one of them is on at a time (turning one on turns the other off, with a note), and if a
 * profile has both on, Gamma Utils wins. Minecraft's saved brightness is never written, so turning the module off,
 * changing world or closing the game leaves your normal brightness exactly as it was.
 *
 * <p>Night vision here is only the lightmap part of the effect (light levels drawn brighter, the way the effect does
 * it). No effect is given to the player, nothing is sent, and the fog and sky tint the real effect adds are not
 * copied. Nothing makes blocks, fog or walls see-through.
 */
public final class CustomBrightness extends Module {
    public enum Mode { NORMAL, FULLBRIGHT, CUSTOM }

    public static final int MAX = 1500;

    private static CustomBrightness instance;

    final EnumSetting<Mode> mode = setting(new EnumSetting<>("mode", "cobalmoon.brightness.mode", Mode.FULLBRIGHT,
            v -> "cobalmoon.brightness.mode." + v.name().toLowerCase(Locale.ROOT)));
    final NumberSetting custom = setting(new NumberSetting("custom", "cobalmoon.brightness.custom", 400, 0, MAX, 5));
    final BooleanSetting nightVision = setting(new BooleanSetting("night_vision", "cobalmoon.brightness.night_vision", false));

    private KeyMapping key;

    public CustomBrightness() {
        super("custom_brightness", "cobalmoon.module.custom_brightness", "cobalmoon.module.custom_brightness.desc", Category.VISUAL);
        instance = this;
        mode.onChange(v -> custom.setHidden(v != Mode.CUSTOM));
        custom.setHidden(mode.get() != Mode.CUSTOM);
        on(Events.ClientTick.class, e -> {
            if (key != null) while (key.consumeClick()) if (isEnabled()) cycle();
            GammaUtils g = GammaUtils.module();
            if (isEnabled() && g != null && g.isEnabled()) setEnabled(false); // a profile with both on: Gamma Utils wins
        });
    }

    /** Keeps the two modules exclusive: Gamma Utils turning on turns this one off. */
    public void linkGammaUtils(GammaUtils g) {
        g.onToggle(m -> {
            if (m.isEnabled() && isEnabled()) {
                setEnabled(false);
                Platform.overlayMessage(Component.literal(Tr.of("cobalmoon.brightness.off_for_gamma")));
            }
        });
    }

    @Override
    protected void onEnable() {
        GammaUtils g = GammaUtils.module();
        if (g != null && g.isEnabled()) {
            g.setEnabled(false);
            Platform.overlayMessage(Component.literal(Tr.of("cobalmoon.brightness.gamma_off")));
        }
    }

    public static CustomBrightness module() { return instance; }

    public void bindKey(KeyMapping k) { key = k; }

    public KeyMapping key() { return key; }

    public EnumSetting<Mode> modeSetting() { return mode; }

    /** Next mode (Normal, Fullbright, Custom), with a short message. */
    public void cycle() {
        Mode[] all = Mode.values();
        mode.set(all[(mode.get().ordinal() + 1) % all.length]);
        Platform.overlayMessage(Component.literal(Tr.of("cobalmoon.brightness.notice", Tr.of(mode.label(mode.get())))));
    }

    /** Brightness in % for a mode, or -1 for "Minecraft's own". Tested. */
    static double percent(Mode mode, double custom) {
        return switch (mode) {
            case NORMAL -> -1;
            case FULLBRIGHT -> MAX;
            case CUSTOM -> Math.max(0, Math.min(MAX, custom));
        };
    }

    /**
     * The gamma the lightmap uses, for both brightness modules: Gamma Utils when it is on, otherwise this module's
     * mode, otherwise Minecraft's own value.
     */
    public static Object gamma(Object vanilla) {
        GammaUtils g = GammaUtils.module();
        if (g != null && g.isEnabled()) return GammaUtils.gamma(vanilla);
        CustomBrightness m = instance;
        if (m == null || !m.isEnabled()) return vanilla;
        double p = percent(m.mode.get(), m.custom.get());
        return p < 0 ? vanilla : p / 100.0;
    }

    /** Night vision strength for the lightmap: at least full while the visual option is on. */
    public static float nightVision(float vanilla) {
        CustomBrightness m = instance;
        return m != null && m.isEnabled() && m.nightVision.get() ? Math.max(vanilla, 1f) : vanilla;
    }
}
