package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VisualRatioTest {
    @Test
    void labelsKnownRatios() {
        assertEquals("4:3", VisualRatio.label(4.0 / 3.0));
        assertEquals("16:10", VisualRatio.label(1.6));
        assertEquals("16:9", VisualRatio.label(16.0 / 9.0));
        assertEquals("1.50", VisualRatio.label(1.5));
    }

    @Test
    void stretchFollowsTheWindow() {
        assertEquals(4.0 / 3.0, VisualRatio.stretch(16.0 / 9.0, 4.0 / 3.0), 1e-9, "4:3 on 16:9 is a third wider");
        assertEquals(1.0, VisualRatio.stretch(16.0 / 9.0, 16.0 / 9.0), 1e-9);
        assertTrue(VisualRatio.stretch(16.0 / 9.0, 2.2) < 1, "a wider ratio than the window looks narrower");
    }

    @Test
    void offByDefaultAndStartsAtFourThree() {
        VisualRatio m = new VisualRatio();
        assertFalse(m.isEnabled());
        assertEquals(4.0 / 3.0, m.ratio.get(), 0.006);
    }
}
