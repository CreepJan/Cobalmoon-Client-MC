/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.combat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DeathMessagesTest {
    @BeforeEach
    void clean() { DeathMessages.clear(); }

    @Test
    void onlyDeathLinesAreParsed() {
        assertNull(DeathMessages.parse("chat.type.text", new Object[]{"a", "b"}, 0));
        assertNull(DeathMessages.parse("death.attack.player", new Object[0], 0));
        var d = DeathMessages.parse("death.attack.player.item", new Object[]{"Alex", "You", "Sword"}, 5);
        assertEquals("Alex", d.victim());
        assertEquals("You", d.killer());
        assertNull(DeathMessages.parse("death.fell.accident.generic", new Object[]{"Alex"}, 5).killer(), "nobody named");
    }

    @Test
    void verdictNamesTheKiller() {
        long now = 100_000;
        DeathMessages.record("Alex", "Me", now - 200);
        DeathMessages.record("Sam", "Other", now - 200);
        DeathMessages.record("Kim", null, now - 200);
        assertEquals(DeathMessages.Verdict.BY_YOU, DeathMessages.verdict("Alex", "Me", "[VIP] Me", now, 3000));
        assertEquals(DeathMessages.Verdict.BY_OTHER, DeathMessages.verdict("Sam", "Me", "Me", now, 3000));
        assertEquals(DeathMessages.Verdict.BY_OTHER, DeathMessages.verdict("Kim", "Me", "Me", now, 3000), "fell, nobody named");
        assertEquals(DeathMessages.Verdict.UNKNOWN, DeathMessages.verdict("Nobody", "Me", "Me", now, 3000));
        assertEquals(DeathMessages.Verdict.UNKNOWN, DeathMessages.verdict("Alex", "Me", "Me", now + 10_000, 3000), "too old");
        DeathMessages.record("Lee", "[VIP] Me", now);
        assertEquals(DeathMessages.Verdict.BY_YOU, DeathMessages.verdict("Lee", "Me", "[VIP] Me", now, 3000), "display name");
    }
}
