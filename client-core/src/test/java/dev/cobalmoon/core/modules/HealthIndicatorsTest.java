package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HealthIndicatorsTest {
    @Test
    void numberText() {
        assertEquals("20 ❤", HealthIndicators.numberText(20f, 0));
        assertEquals("7.5 ❤", HealthIndicators.numberText(7.5f, 0));
        assertEquals("20 ❤ +4", HealthIndicators.numberText(20f, 4f), "absorption is shown apart");
    }

    @Test
    void defaults() {
        HealthIndicators h = new HealthIndicators();
        assertFalse(h.isEnabled());
        assertFalse(h.self.get());
        assertTrue(h.recentSeconds.isHidden(), "the time only matters with the 'recently hurt' filter");
        assertTrue(h.textColor.isHidden(), "text colours only in number mode");
        h.style.set(HealthIndicators.Style.NUMBERS);
        assertFalse(h.textColor.isHidden());
        assertTrue(h.perRow.isHidden());
    }
}
