/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

/**
 * Audio Subtitles: the look of Minecraft's own subtitles (Options › Accessibility › Show Subtitles). Nothing new is
 * listened to or shown: the same subtitles, for the same sounds Minecraft heard, with their own left/right arrows, are
 * drawn bigger or smaller, elsewhere, in other colours, with or without shadow and background, for longer or shorter.
 *
 * <p>Same in 1.21.11 and 26.3 ({@code SubtitleOverlay}): each line is placed with one translate and one scale, its
 * background is one fill and its text and arrows are drawn with the font; those calls are what change here.
 */
public final class AudioSubtitles extends Module {
    public enum Side { RIGHT, LEFT }

    public enum Vertical { BOTTOM, TOP }

    private static AudioSubtitles instance;

    final NumberSetting scale = setting(new NumberSetting("scale", "cobalmoon.subtitles.scale", 1, 0.5, 2, 0.05));
    final ColorSetting textColor = setting(new ColorSetting("text_color", "cobalmoon.subtitles.text_color", 0xFFFFFFFF));
    final BooleanSetting shadow = setting(new BooleanSetting("shadow", "cobalmoon.subtitles.shadow", true));
    final BooleanSetting background = setting(new BooleanSetting("background", "cobalmoon.subtitles.background", true));
    final ColorSetting backgroundColor = setting(new ColorSetting("background_color", "cobalmoon.subtitles.background_color", 0xCC000000));
    final NumberSetting duration = setting(new NumberSetting("duration", "cobalmoon.subtitles.duration", 3, 1, 10, 0.5));
    final BooleanSetting lockVanilla = setting(new BooleanSetting("lock_vanilla", "cobalmoon.subtitles.lock_vanilla", false));
    final EnumSetting<Side> side = setting(new EnumSetting<>("side", "cobalmoon.subtitles.side", Side.RIGHT,
            v -> "cobalmoon.subtitles.side." + v.name().toLowerCase(Locale.ROOT)));
    final EnumSetting<Vertical> vertical = setting(new EnumSetting<>("vertical", "cobalmoon.subtitles.vertical", Vertical.BOTTOM,
            v -> "cobalmoon.subtitles.vertical." + v.name().toLowerCase(Locale.ROOT)));
    final NumberSetting offsetX = setting(new NumberSetting("offset_x", "cobalmoon.subtitles.offset_x", 0, 0, 300, 1));
    final NumberSetting offsetY = setting(new NumberSetting("offset_y", "cobalmoon.subtitles.offset_y", 0, 0, 300, 1));

    private KeyMapping toggleKey;

    public AudioSubtitles() {
        super("audio_subtitles", "cobalmoon.module.audio_subtitles", "cobalmoon.module.audio_subtitles.desc", Category.HUD);
        instance = this;
        for (var s : List.of(background, lockVanilla)) s.onChange(v -> refresh());
        refresh();
        on(Events.ClientTick.class, e -> {
            if (toggleKey != null) while (toggleKey.consumeClick()) toggleSubtitles();
        });
    }

    private void refresh() {
        backgroundColor.setHidden(!background.get());
        for (Setting<?> s : List.of(side, vertical, offsetX, offsetY)) s.setHidden(lockVanilla.get());
    }

    public static AudioSubtitles module() { return instance; }

    public void bindKey(KeyMapping k) { toggleKey = k; }

    public KeyMapping key() { return toggleKey; }

    /** The panel's sections: look, timing, position. */
    public List<List<Setting<?>>> sections() {
        return List.of(List.of(scale, textColor, shadow, background, backgroundColor), List.of(duration),
                List.of(lockVanilla, side, vertical, offsetX, offsetY));
    }

    /** Minecraft's own switch (Options › Accessibility › Show Subtitles). */
    public static boolean subtitlesOn() {
        return Minecraft.getInstance().options.showSubtitles().get();
    }

    /** Turns Minecraft's subtitles on or off (the same option as in Accessibility) and says so. */
    public static void toggleSubtitles() {
        var opt = Minecraft.getInstance().options.showSubtitles();
        opt.set(!opt.get());
        Minecraft.getInstance().options.save();
        dev.cobalmoon.core.compat.Platform.overlayMessage(Component.literal(Tr.of(opt.get() ? "cobalmoon.subtitles.on" : "cobalmoon.subtitles.off")));
    }

    private static boolean on() {
        AudioSubtitles m = instance;
        return m != null && m.isEnabled();
    }

    // ---- the drawing (called while Minecraft draws the subtitles) -------------------------------------------

    /** How long a subtitle stays, in milliseconds (Minecraft: 3000). */
    public static double durationMs(double vanilla) {
        return on() ? instance.duration.get() * 1000.0 : vanilla;
    }

    /** The scale of each line. */
    public static float scale() {
        return on() ? instance.scale.get().floatValue() : 1f;
    }

    /**
     * Where a line goes. Minecraft puts it at {@code x = width - halfWidth - 2}, {@code y = height - 35 - row}; the same
     * line is placed for the chosen side, height, offsets and scale. Tested.
     */
    public static float[] position(float x, float y, int guiW, int guiH) {
        if (!on()) return new float[]{x, y};
        AudioSubtitles m = instance;
        float s = m.scale.get().floatValue();
        float halfW = guiW - 2 - x, row = guiH - 35 - y;
        if (m.lockVanilla.get()) return new float[]{guiW - 2 - halfW * s, guiH - 35 - row * s};
        float ox = m.offsetX.get().floatValue(), oy = m.offsetY.get().floatValue();
        float nx = m.side.get() == Side.RIGHT ? guiW - 2 - halfW * s - ox : 2 + halfW * s + ox;
        float ny = m.vertical.get() == Vertical.BOTTOM ? guiH - 35 - row * s - oy : 6 * s + 4 + row * s + oy;
        return new float[]{nx, ny};
    }

    /** The background of a line: the chosen colour, or none ({@code 0}). */
    public static int background(int vanilla) {
        if (!on()) return vanilla;
        return instance.background.get() ? instance.backgroundColor.get() : 0;
    }

    /** The text colour, keeping the fade Minecraft gives older subtitles (it darkens their grey). Tested. */
    public static int textColor(int vanilla) {
        if (!on()) return vanilla;
        int c = instance.textColor.get();
        float fade = (vanilla & 0xFF) / 255f;
        int a = (int) (((c >>> 24) & 0xFF) * (((vanilla >>> 24) & 0xFF) / 255f));
        int r = (int) (((c >> 16) & 0xFF) * fade), g = (int) (((c >> 8) & 0xFF) * fade), b = (int) ((c & 0xFF) * fade);
        return a << 24 | r << 16 | g << 8 | b;
    }

    public static boolean shadow() {
        return !on() || instance.shadow.get();
    }
}
