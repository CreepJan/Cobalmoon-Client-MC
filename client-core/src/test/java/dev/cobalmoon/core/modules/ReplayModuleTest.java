package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class ReplayModuleTest {
    @Test
    void namesNeverOverwrite() throws Exception {
        Path dir = Files.createTempDirectory("cbreplay");
        LocalDateTime t = LocalDateTime.of(2026, 11, 20, 15, 3, 22);
        Path first = ReplayModule.uniqueName(dir, t, "clip");
        assertEquals("cobalmoon_2026-11-20_15-03-22_clip.mp4", first.getFileName().toString());
        Files.createFile(first);
        assertEquals("cobalmoon_2026-11-20_15-03-22_clip_2.mp4", ReplayModule.uniqueName(dir, t, "clip").getFileName().toString());
    }

    @Test
    void clock() {
        assertEquals("01:05", ReplayModule.clock(65.4));
    }
}
