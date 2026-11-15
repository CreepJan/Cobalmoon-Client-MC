/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.input;

import com.mojang.blaze3d.platform.InputConstants;

/**
 * Mouse button numbers differ per Minecraft version: GLFW on 1.21.11 (left 0, right 1, middle 2) and SDL on
 * 26.x (left 1, middle 2, right 3). Cobalmoon's API ({@code Events.MouseButton.LEFT/RIGHT}) and all of its UI
 * use the GLFW numbering, so every raw button from the game goes through {@link #normalize} first.
 */
public final class Buttons {
    public static final int LEFT = 0, RIGHT = 1, MIDDLE = 2;

    private Buttons() {}

    /** Game button → Cobalmoon button (identity on GLFW versions; other buttons pass through unchanged). */
    public static int normalize(int raw) {
        if (raw == InputConstants.MOUSE_BUTTON_LEFT) return LEFT;
        if (raw == InputConstants.MOUSE_BUTTON_RIGHT) return RIGHT;
        if (raw == InputConstants.MOUSE_BUTTON_MIDDLE) return MIDDLE;
        return raw;
    }
}
