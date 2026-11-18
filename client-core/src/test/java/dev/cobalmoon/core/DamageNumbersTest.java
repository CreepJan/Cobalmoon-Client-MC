package dev.cobalmoon.core;

import dev.cobalmoon.core.modules.DamageNumbers;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DamageNumbersTest {
    @Test
    void formatFollowsDecimalsAndMarksHeals() {
        DamageNumbers d = new DamageNumbers();
        assertEquals("4.5", d.format(4.5f, false));
        assertEquals("+2.0", d.format(2f, true));
        d.setting("decimals").fromJson(0);
        assertEquals("5", d.format(4.5f, false));
        d.setting("decimals").fromJson(2);
        assertEquals("3.25", d.format(3.25f, false));
    }

    @Test
    void offByDefaultAndHealOptionsAppearWithShowHeals() {
        DamageNumbers d = new DamageNumbers();
        assertFalse(d.enabledByDefault());
        assertFalse(d.showsHeals());
        assertTrue(d.setting("heal_color").isHidden());
        d.setting("show_heals").fromJson(true);
        assertFalse(d.setting("heal_color").isHidden());
        d.setting("group").fromJson(false);
        assertTrue(d.setting("group_window").isHidden());
    }

    @Test
    void previewNumbersAgeAndFade() {
        DamageNumbers d = new DamageNumbers();
        var list = d.preview(10_000);
        assertFalse(list.isEmpty(), "there is always something in the preview");
        for (var n : list) {
            assertTrue(n.alpha() >= 0 && n.alpha() <= 1);
            assertFalse(n.text().startsWith("+"), "no heals unless asked");
        }
    }
}
