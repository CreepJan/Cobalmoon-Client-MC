package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlayerModelTest {
    @Test
    void lookPointTurnsTheModelByTheWantedAngle() {
        float[] p = PlayerModel.lookPoint(100, 100, 0, 0);
        assertEquals(100, p[0], 1e-4, "no turn: look at the centre");
        assertEquals(100, p[1], 1e-4);
        float[] q = PlayerModel.lookPoint(100, 100, 15, 0);
        // the inventory routine turns the body by atan((cx - x) / 40) * 20 degrees
        assertEquals(15, Math.atan((100 - q[0]) / 40.0) * 20, 1e-3);
        float[] r = PlayerModel.lookPoint(100, 100, 0, 30);
        // and tilts the head by -atan((cy - y) / 40) * 20 degrees
        assertEquals(30, -Math.atan((100 - r[1]) / 40.0) * 20, 1e-3);
    }
}
