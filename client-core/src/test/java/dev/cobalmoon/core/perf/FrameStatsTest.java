/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.perf;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FrameStatsTest {
    @Test
    void averageOnePercentLowAndSlowestFrame() {
        long[] frames = new long[200];
        Arrays.fill(frames, 10_000_000L); // 10 ms = 100 FPS
        frames[50] = 50_000_000L;         // two stutters of 50 ms
        frames[120] = 50_000_000L;
        FrameStats.Result r = FrameStats.result("x", frames);
        assertEquals(200, r.frames());
        assertEquals(200 / 2.08, r.avgFps(), 0.01);
        assertEquals(20.0, r.onePercentLowFps(), 0.01, "the slowest 1 % (2 frames of 50 ms)");
        assertEquals(50.0, r.worstMs(), 0.001);
    }

    @Test
    void measuresOnlyWhileRunningAndEndsOnTime() {
        FrameStats s = new FrameStats();
        assertNull(s.frame(0));
        s.start("p", 1.0, 0);
        FrameStats.Result last = null;
        for (long t = 0; t <= 2_000_000_000L && last == null; t += 16_000_000L) last = s.frame(t);
        assertNotNull(last);
        assertFalse(s.running());
        assertTrue(last.avgFps() > 60 && last.avgFps() < 64);
    }

    @Test
    void videoOptionsSurviveJson() {
        VideoOptions v = VideoOptions.MAX_FPS;
        Map<String, Object> json = new com.google.gson.Gson().fromJson(new com.google.gson.Gson().toJson(v.toJson()),
                new com.google.gson.reflect.TypeToken<Map<String, Object>>() {}.getType());
        assertEquals(v, VideoOptions.fromJson(json));
        assertNull(VideoOptions.fromJson("nope"));
    }

}
