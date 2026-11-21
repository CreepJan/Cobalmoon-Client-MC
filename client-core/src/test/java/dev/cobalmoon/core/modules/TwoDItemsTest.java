/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TwoDItemsTest {
    @Test
    void spriteIsAsBigAsTheGroundModel() {
        AABB ground = new AABB(-0.25, 0, -0.03, 0.25, 0.5, 0.03); // a flat item on the ground: half a block
        AABB gui = new AABB(-0.5, -0.5, -0.03, 0.5, 0.5, 0.03);   // the same item in the inventory: one block
        assertEquals(0.5f, TwoDItems.scale(ground, gui), 1e-6);
        assertEquals(0.5f, TwoDItems.scale(ground, new AABB(0, 0, 0, 0, 0, 0)), "empty model: a safe default");
    }

    @Test
    void liftKeepsTheBottomOnTheGround() {
        AABB gui = new AABB(-0.5, -0.5, 0, 0.5, 0.5, 0);
        float bob = 0.07f;
        float vanillaY = bob + 0.5f + 0.0625f; // what Minecraft passes: bob + 1/16 - minY
        float y = TwoDItems.lift(vanillaY, gui, 0.5f, true);
        // the sprite's lowest point (minY * scale) ends where the vanilla model's did, above the bob
        assertEquals(bob + 0.0625f, y + (float) gui.minY * 0.5f, 1e-6);
        assertEquals(0.1f + 0.0625f, TwoDItems.lift(vanillaY, gui, 0.5f, false) + (float) gui.minY * 0.5f, 1e-6);
    }
}
