/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx;

import dev.cobalmoon.api.setting.Setting;

import java.util.List;

/**
 * One player kill effect (the extension point of {@code PlayerKillEffects}): a self-contained animation at the place of
 * a confirmed player kill. The module does the common work (detecting and confirming the kill, capturing the
 * {@link KillSnapshot}, limiting how many run at once, fading out on cancel, cleaning up); an effect only says how long
 * it lasts, which settings it has, and what it looks like at a moment of its timeline.
 *
 * <p>To add one: implement this, create its settings through the module's setting factory (so they are saved with the
 * config and profiles), and add it to the module's list of effects. Drawing must be a pure function of the instance
 * and the time (no state kept between frames), so a frame can be skipped or drawn twice safely.
 */
public interface PlayerKillEffect {
    /** Stable id (used in setting keys and translations). */
    String id();

    /** This effect's own settings, shown in the panel only when it is the chosen effect. */
    List<Setting<?>> settings();

    /** Its settings in groups for the panel (titles: {@code cobalmoon.<id>.section.<index>}). One group by default. */
    default List<List<Setting<?>>> sections() { return List.of(settings()); }

    /** The translation key of group {@code i}'s title. */
    default String sectionTitle(int i) { return "cobalmoon." + id() + ".section." + i; }

    /** Total length in seconds. */
    float duration();

    /** Once when an instance starts (for example a sound). Must not change the game. */
    default void start(KillInstance k) {}

    /** Once per frame while the instance runs: {@code t} is seconds since it started, {@code fade} 0..1 (1 = fully shown). */
    void draw(KillInstance k, float t, float fade, KillCanvas c);
}
