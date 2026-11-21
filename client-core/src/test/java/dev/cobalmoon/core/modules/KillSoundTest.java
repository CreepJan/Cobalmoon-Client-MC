/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class KillSoundTest {
    @Test
    void oldProfilesKeepTheirSound() {
        var s = new KillEffectModules.Sound();
        assertEquals("kill:CRYSTAL", s.choiceFor(true));
        assertEquals("none", s.choiceFor(false), "players only, as before");
    }

    @Test
    void separateChoices() {
        var s = new KillEffectModules.Sound();
        s.playerSound.set("game:minecraft:entity.player.levelup");
        s.mobSound.set("kill:BELL");
        assertEquals("game:minecraft:entity.player.levelup", s.choiceFor(true));
        assertEquals("kill:BELL", s.choiceFor(false));
        s.mobSound.set("none");
        assertEquals("none", s.choiceFor(false));
    }
}
