/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShieldsTest {
    @Test
    void coloursBlend() {
        assertEquals(0xFF000000, Shields.lerp(0xFF000000, 0xFFFFFFFF, 0f));
        assertEquals(0xFFFFFFFF, Shields.lerp(0xFF000000, 0xFFFFFFFF, 1f));
        assertEquals(0xFF808080, Shields.lerp(0xFF000000, 0xFFFFFFFF, 0.5f));
        assertEquals(0xFFFFFFFF, Shields.mixWithWhite(0xFFFF0000, 0f), "strength 0: Minecraft's own look");
        assertEquals(0xFFFF0000, Shields.mixWithWhite(0xFFFF0000, 1f));
    }

    @Test
    void offKeepsMinecraftsTint() {
        new Shields();
        assertEquals(0xFFFFFFFF, Shields.tint(0xFFFFFFFF));
    }
}
