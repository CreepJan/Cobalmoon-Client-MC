/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ServerAddressTest {
    @Test
    void textFromWhatMinecraftKnows() {
        assertEquals("Hypixel", ServerAddress.text(ServerAddress.Show.NAME, "Hypixel", "mc.hypixel.net"));
        assertEquals("mc.hypixel.net", ServerAddress.text(ServerAddress.Show.ADDRESS, "Hypixel", "mc.hypixel.net"));
        assertEquals("Hypixel · mc.hypixel.net", ServerAddress.text(ServerAddress.Show.BOTH, "Hypixel", "mc.hypixel.net"));
        assertEquals("play.x.net", ServerAddress.text(ServerAddress.Show.BOTH, "play.x.net", "play.x.net"), "no repeat");
        assertEquals("1.2.3.4", ServerAddress.text(ServerAddress.Show.NAME, "", "1.2.3.4"), "falls back to the address");
    }
}
