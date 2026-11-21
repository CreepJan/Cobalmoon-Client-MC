/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AudioSubtitlesTest {
    @Test
    void offAndDefaultsKeepMinecraftsLook() {
        AudioSubtitles m = new AudioSubtitles();
        assertArrayEquals(new float[]{300f, 200f}, AudioSubtitles.position(300f, 200f, 427, 240));
        assertEquals(3000.0, AudioSubtitles.durationMs(3000.0));
        m.setEnabled(true);
        float[] p = AudioSubtitles.position(300f, 195f, 427, 240);
        assertEquals(300f, p[0], 1e-4, "defaults: right side, no offset");
        assertEquals(195f, p[1], 1e-4);
        assertEquals(3000.0, AudioSubtitles.durationMs(9999.0), 1e-9);
        m.setEnabled(false);
    }

    @Test
    void leftSideMirrorsTheLine() {
        AudioSubtitles m = new AudioSubtitles();
        m.setEnabled(true);
        m.side.set(AudioSubtitles.Side.LEFT);
        float[] p = AudioSubtitles.position(300f, 195f, 427, 240); // half width 125
        assertEquals(127f, p[0], 1e-4);
        m.setEnabled(false);
    }

    @Test
    void textKeepsTheFade() {
        AudioSubtitles m = new AudioSubtitles();
        m.setEnabled(true);
        m.textColor.set(0xFFFF0000);
        int faded = AudioSubtitles.textColor(0xFF4B4B4B); // Minecraft's grey for an old subtitle (75)
        assertEquals(0xFF4B0000, faded);
        m.setEnabled(false);
    }
}
