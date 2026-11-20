package dev.cobalmoon.core.replay;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReplayTest {
    @Test
    void downloadMatchesTheSystem() {
        assertEquals("ffmpeg-master-latest-win64-gpl.zip", Ffmpeg.archive(true, false));
        assertEquals("ffmpeg-master-latest-linux64-gpl.tar.xz", Ffmpeg.archive(false, true));
        assertNull(Ffmpeg.archive(false, false), "macOS: no official build to download");
    }

    @Test
    void checksumLookup() {
        String sums = "abc123  ffmpeg-master-latest-linux64-gpl.tar.xz\ndef456  ffmpeg-master-latest-win64-gpl.zip\n";
        assertEquals("def456", Ffmpeg.expectedHash(sums, "ffmpeg-master-latest-win64-gpl.zip"));
        assertNull(Ffmpeg.expectedHash(sums, "other.zip"));
    }

    @Test
    void bufferIsBounded() {
        assertEquals(17, Recorder.segmentsFor(30), "15 pieces of 2 s plus the one being written and one spare");
        List<String> a = Recorder.args("ffmpeg", "libx264", Recorder.Kind.BUFFER, 1920, 1080, 30, 720, 1, Path.of("buf"), 30);
        assertTrue(a.contains("-segment_wrap") && a.contains("17"));
        assertTrue(a.contains("scale=-2:720,format=yuv420p"), "scaled down to the chosen height");
        assertTrue(a.contains("-an"), "no audio");
        List<String> f = Recorder.args("ffmpeg", "h264_nvenc", Recorder.Kind.FULL, 1280, 720, 60, 1080, 2, Path.of("v.mp4"), 30);
        assertTrue(f.contains("h264_nvenc") && f.contains("v.mp4"));
        assertFalse(f.contains("scale=-2:1080,format=yuv420p"), "never scaled up");
    }
}
