/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.music;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.cobalmoon.core.CobalmoonClient;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;

/**
 * The song your music app is playing, read from the operating system (Windows for now: the media session
 * shown in the volume flyout, so Spotify, browsers, Apple Music and others all work).
 *
 * <p>A small PowerShell helper bundled with Cobalmoon ({@code cobalmoon/now-playing.ps1}) prints one JSON
 * line per second; this class reads it on a daemon thread. The helper only reads; it exits on its own when
 * Minecraft closes. Nothing leaves your computer.
 */
public final class NowPlaying {
    /** One reading. Times are milliseconds; {@code updatedAt} is when the app last reported the position. */
    public record Track(String title, String artist, String album, String app, long positionMs, long durationMs,
                        long updatedAt, boolean playing, long receivedAt) {

        /** Position now: interpolated while playing, so the bar moves smoothly between readings. */
        public long positionAt(long nowMs) {
            long base = updatedAt > 0 ? updatedAt : receivedAt;
            long pos = playing ? positionMs + Math.max(0, nowMs - base) : positionMs;
            return durationMs > 0 ? Math.max(0, Math.min(durationMs, pos)) : Math.max(0, pos);
        }
    }

    private static final NowPlaying INSTANCE = new NowPlaying();
    private static final long RESTART_DELAY_MS = 10_000;

    private volatile Track track;
    private volatile byte[] pendingCover;
    private volatile long coverVersion;
    private volatile String status = "";
    private Process process;
    private int users;
    private long nextStart;

    private NowPlaying() {
        Runtime.getRuntime().addShutdownHook(new Thread(this::kill, "cobalmoon-now-playing-stop"));
    }

    public static NowPlaying get() { return INSTANCE; }

    public static boolean supported() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    /** The current track, or null when nothing is playing or the reader is not running. */
    public Track track() { return track; }

    /** Empty when fine; otherwise a short reason (shown in the menu). */
    public String status() { return status; }

    /** PNG bytes of a new album cover to upload (taken once), or null. Empty array: the track has no cover. */
    public byte[] takeCover() {
        byte[] c = pendingCover;
        pendingCover = null;
        return c;
    }

    public long coverVersion() { return coverVersion; }

    /** A module started needing the reader. */
    public synchronized void acquire() {
        users++;
        ensureRunning();
    }

    /** A module stopped needing it; the helper stops when nobody does. */
    public synchronized void release() {
        users = Math.max(0, users - 1);
        if (users == 0) {
            kill();
            track = null;
        }
    }

    /** Called every client tick: restarts the helper if it died while still needed. */
    public synchronized void tick() {
        if (users > 0 && (process == null || !process.isAlive())) ensureRunning();
    }

    private void ensureRunning() {
        if (!supported()) {
            status = "unsupported";
            return;
        }
        if (process != null && process.isAlive()) return;
        long now = System.currentTimeMillis();
        if (now < nextStart) return;
        nextStart = now + RESTART_DELAY_MS;
        try {
            String script = "$parentPid = " + ProcessHandle.current().pid() + "\n" + readScript();
            String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
            ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                    "-WindowStyle", "Hidden", "-EncodedCommand", encoded);
            pb.redirectError(ProcessBuilder.Redirect.DISCARD);
            pb.redirectInput(ProcessBuilder.Redirect.PIPE);
            Process p = pb.start();
            process = p;
            status = "";
            Thread reader = new Thread(() -> read(p), "cobalmoon-now-playing");
            reader.setDaemon(true);
            reader.start();
        } catch (IOException e) {
            status = "error";
            CobalmoonClient.LOG.warn("Music HUD: could not start the now-playing reader: {}", e.getMessage());
        }
    }

    private static String readScript() throws IOException {
        try (InputStream in = NowPlaying.class.getResourceAsStream("/cobalmoon/now-playing.ps1")) {
            if (in == null) throw new IOException("now-playing.ps1 missing from the jar");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private volatile boolean heldForTest;

    /** Game tests: ignore the real reader, so a known track fed with {@link #accept} stays. */
    public void holdForTest(boolean hold) { heldForTest = hold; }

    private void read(Process p) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isBlank()) continue;
                try {
                    if (!heldForTest) accept(JsonParser.parseString(line).getAsJsonObject());
                } catch (RuntimeException e) {
                    // a malformed line: skip it, the next one comes in a second
                }
            }
        } catch (IOException ignored) {
            // the process was stopped
        }
        if (process == p && !heldForTest) track = null;
    }

    /** Applies one line from the helper (also used by the game tests to show a known track). */
    public void accept(JsonObject o) {
        if (!o.has("ok") || !o.get("ok").getAsBoolean()) {
            track = null;
            status = o.has("error") ? "error" : "";
            return;
        }
        status = "";
        track = new Track(str(o, "title"), str(o, "artist"), str(o, "album"), str(o, "app"),
                num(o, "pos"), num(o, "dur"), num(o, "updated"), o.has("playing") && o.get("playing").getAsBoolean(),
                System.currentTimeMillis());
        if (o.has("cover")) {
            String b64 = str(o, "cover");
            try {
                pendingCover = b64.isEmpty() ? new byte[0] : Base64.getDecoder().decode(b64);
                coverVersion++;
            } catch (IllegalArgumentException ignored) {
                pendingCover = new byte[0];
            }
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private static long num(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsLong() : 0L;
    }

    private void kill() {
        Process p = process;
        process = null;
        if (p != null) p.destroy();
    }

    /** "m:ss" (or "h:mm:ss" for long tracks). */
    public static String clock(long ms) {
        long s = Math.max(0, ms) / 1000;
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) : String.format(Locale.ROOT, "%d:%02d", m, sec);
    }
}
