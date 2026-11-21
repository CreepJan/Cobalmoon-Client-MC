/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NickHiderTest {
    @Test
    void replacesWholeNamesOnly() {
        assertEquals("<You> hi You!", NickHider.replaceWord("<Steve> hi steve!", "Steve", "You"));
        assertEquals("Steven waves", NickHider.replaceWord("Steven waves", "Steve", "You"));
        assertEquals("Steve_2", NickHider.replaceWord("Steve_2", "Steve", "You"));
    }

    @Test
    void exceptions() {
        assertTrue(NickHider.excepted("alex", "Steve, Alex"));
        assertFalse(NickHider.excepted("Bob", ""));
    }
}
