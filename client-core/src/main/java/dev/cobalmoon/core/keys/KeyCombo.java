/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.keys;

import java.util.Locale;
import java.util.function.UnaryOperator;

/**
 * A key with optional modifiers, saved as text: {@code "ctrl+shift+key.keyboard.g"}. The key is Minecraft's portable
 * key name, the same on 1.21.11 and 26.x. Modifiers must match exactly, so G, Ctrl+G and Ctrl+Shift+G are three
 * different shortcuts. A modifier used as the key itself (Left Alt alone) ignores the modifier flags.
 */
public record KeyCombo(boolean ctrl, boolean shift, boolean alt, String key) {
    public KeyCombo {
        key = key == null ? "" : key;
    }

    /** Parses a saved combo; null when empty or not a key name. Tested. */
    public static KeyCombo parse(String s) {
        if (s == null) return null;
        s = s.trim();
        if (s.isEmpty()) return null;
        boolean ctrl = false, shift = false, alt = false;
        String[] parts = s.split("\\+");
        String key = parts[parts.length - 1].trim();
        for (int i = 0; i < parts.length - 1; i++) {
            switch (parts[i].trim().toLowerCase(Locale.ROOT)) {
                case "ctrl" -> ctrl = true;
                case "shift" -> shift = true;
                case "alt" -> alt = true;
                default -> { return null; }
            }
        }
        if (!key.startsWith("key.") || key.length() < 6) return null;
        return new KeyCombo(ctrl, shift, alt, key);
    }

    public String serialize() {
        return (ctrl ? "ctrl+" : "") + (shift ? "shift+" : "") + (alt ? "alt+" : "") + key;
    }

    /** Whether the key itself is a modifier (then the modifier flags are not checked). */
    public static boolean isModifier(String key) {
        return key.endsWith(".control") || key.endsWith(".shift") || key.endsWith(".alt")
                || key.endsWith(".win") || key.endsWith(".super");
    }

    /** Whether this combo is what was just pressed. Tested. */
    public boolean matches(String pressed, boolean ctrlDown, boolean shiftDown, boolean altDown) {
        if (!key.equals(pressed)) return false;
        if (isModifier(key)) return true;
        return ctrl == ctrlDown && shift == shiftDown && alt == altDown;
    }

    /** "Ctrl + Shift + G" with the key's name as the game shows it. Tested. */
    public String display(UnaryOperator<String> keyName) {
        StringBuilder b = new StringBuilder();
        if (ctrl) b.append("Ctrl + ");
        if (shift) b.append("Shift + ");
        if (alt) b.append("Alt + ");
        return b.append(keyName.apply(key)).toString();
    }
}
