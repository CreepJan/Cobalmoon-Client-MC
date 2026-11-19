package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.InteractionHand.OFF_HAND;
import static org.junit.jupiter.api.Assertions.*;

class FireworkFixedTest {
    @Test
    void onlyWhileGlidingAndOnlyWhenOn() {
        assertTrue(FireworkFixed.skipBlock(true, true, true, MAIN_HAND, true, false, false));
        assertFalse(FireworkFixed.skipBlock(true, true, false, MAIN_HAND, true, false, false), "on foot: normal block use");
        assertFalse(FireworkFixed.skipBlock(false, true, true, MAIN_HAND, true, false, false), "module off: vanilla");
    }

    @Test
    void onlyTheHandWithTheRocket() {
        // a sword or a block in the main hand keeps its normal block use; the off hand rocket still gets its turn
        assertFalse(FireworkFixed.skipBlock(true, true, true, MAIN_HAND, false, false, true));
        assertTrue(FireworkFixed.skipBlock(true, true, true, OFF_HAND, false, false, true));
        assertFalse(FireworkFixed.skipBlock(true, true, true, OFF_HAND, true, false, false), "no rocket in the off hand");
    }

    @Test
    void emptyMainHandWithOffhandRocketIsAnOption() {
        assertTrue(FireworkFixed.skipBlock(true, true, true, MAIN_HAND, false, true, true));
        assertFalse(FireworkFixed.skipBlock(true, false, true, MAIN_HAND, false, true, true));
        assertFalse(FireworkFixed.skipBlock(true, true, true, MAIN_HAND, false, true, false), "nothing to boost with");
    }
}
