/*
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */
package dev.cobalmoon.api.module;

/** Groups modules in the menu. */
public enum Category {
    HUD,
    VISUAL,
    GAMEPLAY,
    /** Fight analysis and practice: measures your play, never plays for you. */
    TRAINING,
    PERFORMANCE,
    /** Community Lua scripts (sandboxed, with permissions the player grants). */
    SCRIPTS,
    /** PvP effects and feedback (hit colour, hit sounds…). */
    COMBAT,
    /** Movement helpers (toggle sprint…). */
    MOVEMENT,
    /** Client-only look of the world: time of day, weather, sky colour, ambient particles. */
    ATMOSPHERE,
    /** Effects when you eliminate something you hit (lightning, particles, sound, notice). */
    KILL_EFFECTS,
    OTHER;

    /** Translation key, e.g. {@code cobalmoon.category.hud}. */
    public String translationKey() {
        return "cobalmoon.category." + name().toLowerCase(java.util.Locale.ROOT);
    }
}
