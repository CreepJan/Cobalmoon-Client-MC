package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.setting.Setting;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LarpValueTest {
    private final Map<String, Setting<?>> settings = new LinkedHashMap<>();

    private LarpValue larp() {
        return new LarpValue(new LarpValue.Registrar() {
            @Override public <S extends Setting<?>> S add(S s) {
                settings.put(s.key(), s);
                return s;
            }
        }, 0, LarpValue.NO_LIMIT, 1, 240, 220, 260);
    }

    @Test
    void offByDefaultWithItsSettingsHidden() {
        LarpValue l = larp();
        assertFalse(l.on());
        assertTrue(settings.get("larp_min").isHidden());
        settings.get("larp").fromJson(true);
        assertFalse(settings.get("larp_min").isHidden());
        assertTrue(settings.get("larp_fixed").isHidden(), "range by default: the fixed value is not used");
    }

    @Test
    void fixedValueAndFormat() {
        LarpValue l = larp();
        settings.get("larp").fromJson(true);
        settings.get("larp_kind").fromJson("FIXED");
        settings.get("larp_fixed").fromJson(144);
        assertEquals("144", l.text(0, 0));
        settings.get("larp_decimals").fromJson(1);
        settings.get("larp_format").fromJson("~{value}");
        assertEquals("~144.0", l.text(123456, 0));
        settings.get("larp_format").fromJson("no placeholder");
        assertEquals("144.0", l.text(0, 0), "a format without {value} falls back to the number");
    }

    @Test
    void rangeStaysInsideAndGlides() {
        LarpValue l = larp();
        settings.get("larp").fromJson(true);
        double prev = l.value(0, 0);
        for (long t = 0; t < 20_000; t += 16) {
            double v = l.value(t, 0);
            assertTrue(v >= 220 && v <= 260, "inside the range: " + v);
            assertTrue(Math.abs(v - prev) < 5, "smooth: no jumps between frames (" + prev + " -> " + v + ")");
            prev = v;
        }
    }

    @Test
    void stepsWithoutSmoothing() {
        LarpValue l = larp();
        settings.get("larp").fromJson(true);
        settings.get("larp_smooth").fromJson(false);
        assertEquals(l.value(1000, 0), l.value(1999, 0), "holds one value for the whole interval");
        assertNotEquals(l.value(0, 0), l.value(0, 1), "another seed is another value");
    }

    @Test
    void hugeValuesAreKeptAndGrouped() {
        LarpValue l = larp();
        settings.get("larp").fromJson(true);
        settings.get("larp_kind").fromJson("FIXED");
        settings.get("larp_fixed").fromJson(123456789012345d);
        assertEquals("123456789012345", l.text(0, 0), "far beyond the old 2000");
        settings.get("larp_grouping").fromJson("DOT");
        assertEquals("123.456.789.012.345", l.text(0, 0));
        assertEquals("1,234,567.50", LarpValue.number(1234567.5, 2, LarpValue.Grouping.COMMA));
        assertEquals("-1.000,5", LarpValue.number(-1000.5, 1, LarpValue.Grouping.DOT));
        assertEquals("999 999", LarpValue.number(999999, 0, LarpValue.Grouping.SPACE));
        settings.get("larp_fixed").fromJson(1e30);
        assertEquals(LarpValue.NO_LIMIT, l.value(0, 0), "capped at the highest exact whole number");
    }
}
