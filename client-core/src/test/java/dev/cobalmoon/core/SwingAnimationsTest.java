package dev.cobalmoon.core;

import dev.cobalmoon.core.modules.SwingAnimations;
import dev.cobalmoon.core.modules.SwingAnimations.Anim;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SwingAnimationsTest {
    /** Where a point near the hand ends up: the movement must not jump at its start or end. */
    private static Vector3f moved(Anim a, float t, float amp, int side) {
        Matrix4f m = new Matrix4f();
        SwingAnimations.transform(m, a, t, amp, side);
        return m.transformPosition(new Vector3f(0.1f, 0.3f, 0.05f));
    }

    @Test
    void everyMovementStartsAndEndsAtRest() {
        Vector3f rest = new Vector3f(0.1f, 0.3f, 0.05f);
        for (Anim a : Anim.values()) {
            for (float amp : new float[]{0.2f, 1f, 2f}) {
                for (int side : new int[]{1, -1}) {
                    assertTrue(moved(a, 0f, amp, side).distance(rest) < 1e-3f, a + " start, amp " + amp);
                    assertTrue(moved(a, 1f, amp, side).distance(rest) < 1e-3f, a + " end, amp " + amp);
                }
            }
        }
    }

    @Test
    void movementsActuallyMoveHalfway() {
        Vector3f rest = new Vector3f(0.1f, 0.3f, 0.05f);
        for (Anim a : Anim.values()) {
            if (a == Anim.VANILLA) continue;
            float max = 0f;
            for (int i = 1; i < 20; i++) max = Math.max(max, moved(a, i / 20f, 1f, 1).distance(rest));
            assertTrue(max > 0.02f, a + " moves");
        }
    }

    @Test
    void leftArmIsTheMirrorOfTheRight() {
        Vector3f r = moved(Anim.SLASH, 0.4f, 1f, 1), l = moved(Anim.SLASH, 0.4f, 1f, -1);
        assertNotEquals(r.x, l.x, 1e-4f);
    }

    @Test
    void randomNeverRepeatsTwiceInARow() {
        Random rnd = new Random(42);
        Anim last = null;
        for (int i = 0; i < 2000; i++) {
            Anim next = SwingAnimations.randomExcept(last, rnd);
            assertNotEquals(Anim.VANILLA, next);
            assertNotEquals(last, next);
            last = next;
        }
    }
}
