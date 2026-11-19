package dev.cobalmoon.core.modules;

import dev.cobalmoon.core.modules.MouseTweaks.Direction;
import dev.cobalmoon.core.modules.MouseTweaks.Order;
import dev.cobalmoon.core.modules.MouseTweaks.Scaling;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MouseTweaksTest {
    @Test
    void everythingStartsAsVanilla() {
        MouseTweaks m = new MouseTweaks();
        assertFalse(m.isEnabled());
        assertFalse(m.rmb.get());
        assertFalse(m.lmbItem.get());
        assertFalse(m.lmbEmpty.get());
        assertFalse(m.wheel.get());
    }

    @Test
    void scrollDirection() {
        assertTrue(MouseTweaks.pushes(-1, Direction.DOWN_PUSH));
        assertFalse(MouseTweaks.pushes(1, Direction.DOWN_PUSH));
        assertTrue(MouseTweaks.pushes(1, Direction.UP_PUSH));
    }

    @Test
    void scalingCountsSteps() {
        double[] acc = {0};
        assertEquals(3, MouseTweaks.steps(-3, Scaling.PROPORTIONAL, acc));
        assertEquals(1, MouseTweaks.steps(-3, Scaling.ONE_PER_EVENT, acc));
        acc[0] = 0;
        assertEquals(0, MouseTweaks.steps(0.4, Scaling.PROPORTIONAL, acc), "a smooth wheel adds up fractions");
        assertEquals(0, MouseTweaks.steps(0.4, Scaling.PROPORTIONAL, acc));
        assertEquals(1, MouseTweaks.steps(0.4, Scaling.PROPORTIONAL, acc));
        assertEquals(0, MouseTweaks.steps(-0.5, Scaling.PROPORTIONAL, acc), "turning the other way starts again");
        assertEquals(1, MouseTweaks.steps(-0.5, Scaling.PROPORTIONAL, acc));
    }

    @Test
    void amountsAreBounded() {
        assertEquals(6, MouseTweaks.amount(3, 2, 64, 64));
        assertEquals(4, MouseTweaks.amount(3, 2, 4, 64), "never more than the source has");
        assertEquals(2, MouseTweaks.amount(3, 2, 64, 2), "never more than the target fits");
        assertEquals(64, MouseTweaks.amount(10, 16, 500, 500), "a cap per wheel movement");
    }

    @Test
    void gatherOnlyWhenItFits() {
        assertTrue(MouseTweaks.gatherFits(6, 5, 64));
        assertFalse(MouseTweaks.gatherFits(60, 5, 64), "would split the stack");
        assertFalse(MouseTweaks.gatherFits(1, 64, 64), "cursor already full");
        assertFalse(MouseTweaks.gatherFits(0, 5, 64));
    }

    @Test
    void searchOrder() {
        assertEquals(List.of(3, 2, 1), MouseTweaks.ordered(List.of(1, 2, 3), Order.LAST_TO_FIRST));
        assertEquals(List.of(1, 2, 3), MouseTweaks.ordered(List.of(1, 2, 3), Order.FIRST_TO_LAST));
    }
}
