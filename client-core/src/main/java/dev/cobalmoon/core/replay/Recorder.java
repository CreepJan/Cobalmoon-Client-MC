/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.replay;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * One FFmpeg process fed with raw frames of Minecraft's own picture. A full recording writes one video file; the
 * instant replay buffer writes 2-second pieces into a small ring of files on disk (so memory stays bounded and the
 * disk use is at most "buffer length + a few seconds"). Frames wait in a short queue; when the computer cannot keep
 * up they are dropped (counted, so the player can be told) instead of slowing the game down.
 */
public final class Recorder {
    public enum Kind { FULL, BUFFER }

    static final int SEGMENT_SECONDS = 2;
    private static final byte[] END = new byte[0];

    public final Kind kind;
    public final int width, height, fps;
    public final Path target;
    private final Process process;
    private final OutputStream stdin;
    private final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(6);
    private final ArrayBlockingQueue<byte[]> pool = new ArrayBlockingQueue<>(8);
    private final Thread writer;
    private final long startedNanos = System.nanoTime();
    private volatile boolean closed, failed;
    private volatile long frames, dropped;
    private volatile boolean paused;

    private Recorder(Kind kind, int w, int h, int fps, Path target, Process process) {
        this.kind = kind;
        this.width = w;
        this.height = h;
        this.fps = fps;
        this.target = target;
        this.process = process;
        this.stdin = process.getOutputStream();
        this.writer = new Thread(this::writeLoop, "Cobalmoon replay writer");
        writer.setDaemon(true);
        writer.start();
    }

    /** FFmpeg arguments for a recording of this size (tested for the parts that matter). */
    static List<String> args(String ffmpeg, String encoder, Kind kind, int w, int h, int fps, int outHeight, int quality,
                             Path target, int bufferSeconds) {
        List<String> a = new ArrayList<>(List.of(ffmpeg, "-hide_banner", "-loglevel", "error", "-y",
                "-f", "rawvideo", "-pix_fmt", "rgba", "-s", w + "x" + h, "-r", String.valueOf(fps), "-i", "-"));
        String vf = outHeight > 0 && outHeight < h ? "scale=-2:" + outHeight + ",format=yuv420p" : "scale=trunc(iw/2)*2:trunc(ih/2)*2,format=yuv420p";
        a.addAll(List.of("-vf", vf));
        a.addAll(Ffmpeg.encoderArgs(encoder, quality));
        a.addAll(List.of("-g", String.valueOf(fps * SEGMENT_SECONDS), "-an"));
        if (kind == Kind.FULL) {
            a.addAll(List.of("-movflags", "+frag_keyframe+empty_moov+default_base_moof", target.toString()));
        } else {
            a.addAll(List.of("-force_key_frames", "expr:gte(t,n_forced*" + SEGMENT_SECONDS + ")", "-f", "segment",
                    "-segment_time", String.valueOf(SEGMENT_SECONDS), "-segment_wrap", String.valueOf(segmentsFor(bufferSeconds)),
                    "-reset_timestamps", "1", "-segment_format", "mp4", target.resolve("seg_%03d.mp4").toString()));
        }
        return a;
    }

    /** Pieces kept on disk for a buffer of {@code seconds}: enough to cover it plus the piece being written. Tested. */
    static int segmentsFor(int seconds) {
        return (int) Math.ceil(seconds / (double) SEGMENT_SECONDS) + 2;
    }

    public static Recorder start(Ffmpeg ff, Kind kind, int w, int h, int fps, int outHeight, int quality, Path target,
                                 int bufferSeconds) throws IOException {
        if (kind == Kind.BUFFER) {
            Files.createDirectories(target);
            try (var old = Files.list(target)) {
                for (Path p : old.toList()) Files.deleteIfExists(p); // never mix with an older buffer
            }
        } else {
            Files.createDirectories(target.getParent());
        }
        Path log = (kind == Kind.BUFFER ? target : target.getParent()).resolve("ffmpeg-last.log");
        Process p = new ProcessBuilder(args(ff.executable().toString(), ff.encoder(), kind, w, h, fps, outHeight, quality, target, bufferSeconds))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(log.toFile()).start();
        return new Recorder(kind, w, h, fps, target, p);
    }

    /** A frame buffer to fill (reused when possible, so recording does not allocate a new one each frame). */
    public byte[] buffer() {
        byte[] b = pool.poll();
        return b != null && b.length == width * height * 4 ? b : new byte[width * height * 4];
    }

    /** Queues a filled frame; false (and counted) when the queue is full. */
    public boolean offer(byte[] frame) {
        if (closed || paused || failed) {
            pool.offer(frame);
            return false;
        }
        if (!queue.offer(frame)) {
            dropped++;
            pool.offer(frame);
            return false;
        }
        frames++;
        return true;
    }

    private void writeLoop() {
        try {
            while (true) {
                byte[] f = queue.take();
                if (f == END) break;
                stdin.write(f);
                pool.offer(f);
            }
        } catch (IOException | InterruptedException e) {
            failed = true;
        } finally {
            try {
                stdin.close();
            } catch (IOException ignored) {
                // FFmpeg already gone
            }
        }
    }

    /** Ends the recording and waits for FFmpeg to finish the file(s). */
    public void stop() {
        if (closed) return;
        closed = true;
        try {
            queue.put(END);
            writer.join(10_000);
            if (!process.waitFor(30, TimeUnit.SECONDS)) process.destroyForcibly();
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    public boolean alive() { return !closed && !failed && process.isAlive(); }
    public void setPaused(boolean p) { paused = p; }
    public boolean paused() { return paused; }
    public long frames() { return frames; }
    public long dropped() { return dropped; }
    public double seconds() { return frames / (double) fps; }
    public long ageMillis() { return (System.nanoTime() - startedNanos) / 1_000_000; }

    /** Disk used by the buffer's pieces. */
    public long bufferBytes() {
        if (kind != Kind.BUFFER) return 0;
        try (var files = Files.list(target)) {
            return files.filter(f -> f.getFileName().toString().startsWith("seg_")).mapToLong(f -> f.toFile().length()).sum();
        } catch (IOException e) {
            return 0;
        }
    }

    /**
     * Joins the finished pieces covering the last {@code seconds} into {@code out} (no re-encoding). The piece still
     * being written is left out, so the clip ends at most {@value #SEGMENT_SECONDS} seconds before the call. Off the
     * game thread.
     */
    public static void saveClip(Ffmpeg ff, Path bufferDir, int seconds, Path out) throws IOException, InterruptedException {
        List<Path> pieces;
        try (var files = Files.list(bufferDir)) {
            pieces = files.filter(f -> f.getFileName().toString().startsWith("seg_") && f.toFile().length() > 0)
                    .sorted(Comparator.comparingLong(f -> f.toFile().lastModified())).toList();
        }
        if (pieces.size() < 2) throw new IOException("buffer still empty");
        List<Path> done = pieces.subList(0, pieces.size() - 1); // the newest one is still being written
        int keep = (int) Math.ceil(seconds / (double) SEGMENT_SECONDS);
        List<Path> chosen = done.subList(Math.max(0, done.size() - keep), done.size());
        Path list = bufferDir.resolve("clip-list.txt");
        StringBuilder sb = new StringBuilder();
        for (Path p : chosen) sb.append("file '").append(p.toAbsolutePath().toString().replace("\\", "/").replace("'", "'\\''")).append("'\n");
        Files.writeString(list, sb.toString(), StandardCharsets.UTF_8);
        Files.createDirectories(out.getParent());
        Process p = new ProcessBuilder(ff.executable().toString(), "-hide_banner", "-loglevel", "error", "-y", "-f", "concat", "-safe", "0",
                "-i", list.toString(), "-c", "copy", "-movflags", "+faststart", out.toString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(bufferDir.resolve("ffmpeg-clip.log").toFile()).start();
        if (!p.waitFor(60, TimeUnit.SECONDS) || p.exitValue() != 0) throw new IOException("FFmpeg could not join the clip");
    }
}
