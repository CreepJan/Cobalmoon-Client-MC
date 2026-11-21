/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChatPlusTest {
    @Test
    void mentionsAreWholeWords() {
        assertTrue(ChatPlus.mentions("hi Steve!", "Steve"));
        assertTrue(ChatPlus.mentions("steve, come", "Steve"));
        assertFalse(ChatPlus.mentions("Steven is here", "Steve"));
        assertFalse(ChatPlus.mentions("Steve_2 is here", "Steve"));
        assertTrue(ChatPlus.ownLine("<Steve> hello", "Steve"));
    }

    @Test
    void filterWords() {
        assertTrue(ChatPlus.matchesAny("Buy cheap ranks now", "spam, cheap"));
        assertFalse(ChatPlus.matchesAny("hello", " , "));
    }

    @Test
    void historyOffIsMinecraft() {
        new ChatPlus();
        assertEquals(100, ChatPlus.maxLines(100));
    }
}
