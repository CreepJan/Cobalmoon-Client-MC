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
import dev.cobalmoon.api.setting.StringSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Chat Plus: reading comfort for the chat, on top of Minecraft's own chat options (opacity, scale, width, height,
 * line spacing, colours and links stay in Options › Chat and are not repeated here). What a message says and who sent
 * it never change: your name can be highlighted (only its look), a time can be shown before each line, a sound can
 * play when someone mentions you, more lines can be kept, the chat can survive a server change, and lines with words
 * you choose can be hidden (off by default; nothing is deleted, they are simply not shown while the filter is on).
 *
 * <p>Same in 1.21.11 and 26.3 ({@code ChatComponent.addMessage}). Links are never opened by themselves.
 */
public final class ChatPlus extends Module {
    private static ChatPlus instance;

    final BooleanSetting highlight = setting(new BooleanSetting("highlight", "cobalmoon.chat.highlight", false));
    final ColorSetting highlightColor = setting(new ColorSetting("highlight_color", "cobalmoon.chat.highlight_color", 0xFF5B86FF));
    final BooleanSetting bold = setting(new BooleanSetting("bold", "cobalmoon.chat.bold", false));
    final BooleanSetting italic = setting(new BooleanSetting("italic", "cobalmoon.chat.italic", false));
    final BooleanSetting underline = setting(new BooleanSetting("underline", "cobalmoon.chat.underline", false));
    final BooleanSetting strike = setting(new BooleanSetting("strike", "cobalmoon.chat.strike", false));
    final BooleanSetting mentionSound = setting(new BooleanSetting("mention_sound", "cobalmoon.chat.mention_sound", false));
    final StringSetting mentionSoundId = setting(new StringSetting("mention_sound_id", "cobalmoon.chat.mention_sound_id",
            "minecraft:entity.experience_orb.pickup", 100));
    final BooleanSetting timestamps = setting(new BooleanSetting("timestamps", "cobalmoon.chat.timestamps", false));
    final BooleanSetting seconds = setting(new BooleanSetting("seconds", "cobalmoon.chat.seconds", false));
    final ColorSetting timestampColor = setting(new ColorSetting("timestamp_color", "cobalmoon.chat.timestamp_color", 0xFF8291B8));
    final BooleanSetting longHistory = setting(new BooleanSetting("long_history", "cobalmoon.chat.long_history", false));
    final NumberSetting historyLines = setting(new NumberSetting("history_lines", "cobalmoon.chat.history_lines", 500, 100, 2000, 50));
    final BooleanSetting keepHistory = setting(new BooleanSetting("keep_history", "cobalmoon.chat.keep_history", false));
    final BooleanSetting filter = setting(new BooleanSetting("filter", "cobalmoon.chat.filter", false));
    final StringSetting filterWords = setting(new StringSetting("filter_words", "cobalmoon.chat.filter_words", "", 300));

    private int hiddenCount;

    public ChatPlus() {
        super("chat_plus", "cobalmoon.module.chat_plus", "cobalmoon.module.chat_plus.desc", Category.GAMEPLAY);
        instance = this;
        for (var s : List.of(highlight, mentionSound, timestamps, longHistory, filter)) s.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        for (Setting<?> s : List.of(highlightColor, bold, italic, underline, strike)) s.setHidden(!highlight.get());
        mentionSoundId.setHidden(!mentionSound.get());
        seconds.setHidden(!timestamps.get());
        timestampColor.setHidden(!timestamps.get());
        historyLines.setHidden(!longHistory.get());
        filterWords.setHidden(!filter.get());
    }

    public static ChatPlus module() { return instance; }

    public List<List<Setting<?>>> sections() {
        return List.of(List.of(highlight, highlightColor, bold, italic, underline, strike, mentionSound, mentionSoundId),
                List.of(timestamps, seconds, timestampColor), List.of(longHistory, historyLines, keepHistory),
                List.of(filter, filterWords));
    }

    public int hiddenCount() { return hiddenCount; }

    private static boolean on() {
        ChatPlus m = instance;
        return m != null && m.isEnabled();
    }

    // ---- messages ------------------------------------------------------------------------------------------

    /** Whether a message is hidden by the word filter (counted). */
    public static boolean hide(Component message) {
        if (!on() || !instance.filter.get()) return false;
        if (!matchesAny(message.getString(), instance.filterWords.get())) return false;
        instance.hiddenCount++;
        return true;
    }

    /** Whether text contains one of the comma-separated words (case-insensitive). Tested. */
    static boolean matchesAny(String text, String words) {
        String t = text.toLowerCase(Locale.ROOT);
        for (String w : words.split(",")) {
            String k = w.trim().toLowerCase(Locale.ROOT);
            if (!k.isEmpty() && t.contains(k)) return true;
        }
        return false;
    }

    /** The message as shown: same text and sender, with your name highlighted and the time before it if chosen. */
    public static Component decorate(Component message) {
        if (!on()) return message;
        ChatPlus m = instance;
        var player = Minecraft.getInstance().player;
        String name = player == null ? null : player.getGameProfile().name();
        Component out = message;
        boolean mentioned = name != null && !name.isEmpty() && mentions(message.getString(), name);
        if (mentioned && m.mentionSound.get() && !ownLine(message.getString(), name)) m.playMention();
        if (mentioned && m.highlight.get()) out = highlight(out, name, m.highlightStyle());
        if (m.timestamps.get()) {
            String time = LocalTime.now().format(DateTimeFormatter.ofPattern(m.seconds.get() ? "HH:mm:ss" : "HH:mm"));
            out = Component.literal("[" + time + "] ").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(m.timestampColor.get() & 0xFFFFFF)))
                    .append(out);
        }
        return out;
    }

    /** Whether the text names you as a whole word (so "Steve" is not found in "Steven"). Tested. */
    static boolean mentions(String text, String name) {
        String t = text.toLowerCase(Locale.ROOT), n = name.toLowerCase(Locale.ROOT);
        int i = t.indexOf(n);
        while (i >= 0) {
            boolean before = i == 0 || !Character.isLetterOrDigit(t.charAt(i - 1)) && t.charAt(i - 1) != '_';
            int end = i + n.length();
            boolean after = end >= t.length() || !Character.isLetterOrDigit(t.charAt(end)) && t.charAt(end) != '_';
            if (before && after) return true;
            i = t.indexOf(n, i + 1);
        }
        return false;
    }

    /** A line you wrote yourself ("<Steve> …"): no mention sound for it. */
    static boolean ownLine(String text, String name) {
        return text.startsWith("<" + name + ">");
    }

    private Style highlightStyle() {
        Style s = Style.EMPTY.withColor(TextColor.fromRgb(highlightColor.get() & 0xFFFFFF));
        if (bold.get()) s = s.withBold(true);
        if (italic.get()) s = s.withItalic(true);
        if (underline.get()) s = s.withUnderlined(true);
        if (strike.get()) s = s.withStrikethrough(true);
        return s;
    }

    /** The same message with every whole-word occurrence of {@code name} drawn with {@code look} (other styles kept). */
    static Component highlight(Component message, String name, Style look) {
        MutableComponent out = Component.empty();
        List<Object[]> parts = new ArrayList<>();
        message.visit((style, text) -> {
            parts.add(new Object[]{style, text});
            return Optional.empty();
        }, Style.EMPTY);
        String lowerName = name.toLowerCase(Locale.ROOT);
        for (Object[] p : parts) {
            Style style = (Style) p[0];
            String text = (String) p[1];
            String lower = text.toLowerCase(Locale.ROOT);
            int from = 0, i = lower.indexOf(lowerName);
            while (i >= 0) {
                if (mentions(text.substring(Math.max(0, i - 1), Math.min(text.length(), i + name.length() + 1)), name)) {
                    if (i > from) out.append(Component.literal(text.substring(from, i)).withStyle(style));
                    out.append(Component.literal(text.substring(i, i + name.length())).withStyle(look.applyTo(style)));
                    from = i + name.length();
                }
                i = lower.indexOf(lowerName, i + 1);
            }
            if (from < text.length()) out.append(Component.literal(text.substring(from)).withStyle(style));
        }
        return out;
    }

    private void playMention() {
        Identifier id = Identifier.tryParse(mentionSoundId.get().trim());
        if (id == null) return;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvent.createVariableRangeEvent(id), 1f, 0.8f));
    }

    // ---- history ---------------------------------------------------------------------------------------------

    /** How many lines the chat keeps (Minecraft: 100). */
    public static int maxLines(int vanilla) {
        return on() && instance.longHistory.get() ? instance.historyLines.intValue() : vanilla;
    }

    /** Whether the chat is kept when you leave a world or server (F3+D still clears it). */
    public static boolean keepOnClear() {
        return on() && instance.keepHistory.get() && !dev.cobalmoon.core.compat.Platform.isF3Down();
    }
}
