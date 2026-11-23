/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NameTagsTest {
    @Test
    void stripsControlAndFormattingCharacters() {
        assertEquals("Knight", NameTags.strip("Kn\u0000ig\nht"));
        assertEquals("redname", NameTags.strip("§cred§rname"));
        assertEquals("abc", NameTags.strip("a‮b​c")); // bidi override, zero-width space
        assertEquals("Sir  Lancelot ", NameTags.strip("Sir  Lancelot ")); // spaces kept while typing
        assertEquals("", NameTags.strip(null));
    }

    @Test
    void limitsLength() {
        String long40 = "x".repeat(40);
        assertEquals(NameTags.MAX_LARP, NameTags.strip(long40).length());
        String emoji = "🗡".repeat(30); // surrogate pairs are cut on whole characters
        String cut = NameTags.strip(emoji);
        assertEquals(NameTags.MAX_LARP, cut.codePointCount(0, cut.length()));
    }

    @Test
    void cleanTrimsAndCollapsesSpaces() {
        assertEquals("Sir Lancelot", NameTags.clean("  Sir \t  Lancelot  "));
        assertEquals("", NameTags.clean(" \n\t "));
    }

    @Test
    void larpTextFollowsTheToggle() {
        NameTags m = new NameTags();
        m.larpName.set("  The Green Knight ");
        assertNull(m.larpText(), "LARP off: the real name");
        m.larp.set(true);
        assertEquals("The Green Knight", m.larpText());
        m.realName.run();
        assertFalse(m.larp.get(), "\"use my real name\" turns LARP off");
        assertNull(m.larpText());
        m.larp.set(true);
        m.larpName.set("   ");
        assertNull(m.larpText(), "empty text: the real name");
    }

    @Test
    void pastedTextIsCleanedAtOnce() {
        NameTags m = new NameTags();
        m.larpName.set("Bad\u0007Name§k");
        assertEquals("BadName", m.larpName.get());
    }

    @Test
    void settingsAreSavedButTheButtonIsNot() {
        NameTags m = new NameTags();
        assertNull(m.realName.toJson());
        assertNotNull(m.larpName.toJson());
        assertNotNull(m.font.toJson());
    }
}
