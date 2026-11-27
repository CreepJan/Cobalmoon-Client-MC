/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.sound;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CustomSoundsDecodeTest {
    /** The fixtures in client-core/src/test/resources/sounds (tests run from each version's folder). */
    private static Path res(String name) {
        for (Path d = Path.of("").toAbsolutePath(); d != null; d = d.getParent()) {
            Path f = d.resolve("client-core/src/test/resources/sounds").resolve(name);
            if (java.nio.file.Files.exists(f)) return f;
            Path g = d.resolve("src/test/resources/sounds").resolve(name);
            if (java.nio.file.Files.exists(g)) return g;
        }
        throw new IllegalStateException("fixture not found: " + name);
    }

    /** Peak of the 16-bit samples: a real tone, not silence. */
    private static int peak(CustomSounds.Pcm p) {
        int max = 0;
        for (int i = 0; i + 1 < p.data().length; i += 2) max = Math.max(max, Math.abs((short) ((p.data()[i] & 0xFF) | (p.data()[i + 1] << 8))));
        return max;
    }

    @Test
    void mp3Decodes() throws Exception {
        CustomSounds.Pcm p = CustomSounds.decode(res("tone.mp3"));
        assertEquals(2, p.channels());
        assertEquals(0.5, CustomSounds.seconds(p), 0.1);
        assertTrue(peak(p) > 2000, "a tone, not silence");
    }

    @Test
    void wavDecodes() throws Exception {
        CustomSounds.Pcm p = CustomSounds.decode(res("tone.wav"));
        assertEquals(1, p.channels());
        assertEquals(22050, p.rate());
        assertEquals(0.5, CustomSounds.seconds(p), 0.02);
        assertTrue(peak(p) > 2000);
    }

    @Test
    void oggDecodes() throws Exception {
        CustomSounds.Pcm p = CustomSounds.decode(res("tone.ogg"));
        assertEquals(0.5, CustomSounds.seconds(p), 0.05);
        assertTrue(peak(p) > 2000);
    }

    @Test
    void longFilesAreCutToTheLimit() throws Exception {
        CustomSounds.Pcm p = CustomSounds.decode(res("long.wav"));
        assertEquals(CustomSounds.MAX_SECONDS, CustomSounds.seconds(p), 0.01);
        assertEquals(0, p.data().length % (2 * p.channels()), "whole frames");
    }

    @Test
    void onlyKnownFormats() {
        assertTrue(CustomSounds.supportedName("Hit.MP3"));
        assertTrue(CustomSounds.supportedName("a.wav"));
        assertTrue(CustomSounds.supportedName("a.ogg"));
        assertFalse(CustomSounds.supportedName("a.flac"));
    }
}
