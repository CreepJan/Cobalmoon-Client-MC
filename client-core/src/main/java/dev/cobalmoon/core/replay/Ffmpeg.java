/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.replay;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * FFmpeg for Replay Mod: found on this computer (a path you give, Cobalmoon's own copy, or the system PATH), or
 * downloaded once when you press the button. The download is the official BtbN build of FFmpeg (GPL, which matches
 * Cobalmoon's GPLv3 licence and includes the x264 encoder) from GitHub, checked against the SHA-256 that build
 * publishes, and kept in Cobalmoon's folder. Nothing is downloaded without you asking for it.
 */
public final class Ffmpeg {
    public enum State { MISSING, DOWNLOADING, READY, FAILED, UNSUPPORTED_OS }

    static final String RELEASE = "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/";

    private final Path home;
    private volatile State state = State.MISSING;
    private volatile String error = "";
    private volatile long downloaded, total;
    private volatile Path executable;
    private volatile String encoder;

    public Ffmpeg(Path cobalmoonDir) {
        this.home = cobalmoonDir.resolve("ffmpeg");
    }

    public State state() { return state; }
    public String error() { return error; }
    public Path executable() { return executable; }
    public String encoder() { return encoder; }
    public double progress() { return total <= 0 ? 0 : Math.min(1, downloaded / (double) total); }
    public long downloadSize() { return total; }

    static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    static boolean linux() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    }

    /** The build for this system, or null (macOS: no official static build to download). Tested. */
    static String archive(boolean windows, boolean linux) {
        if (windows) return "ffmpeg-master-latest-win64-gpl.zip";
        if (linux) return "ffmpeg-master-latest-linux64-gpl.tar.xz";
        return null;
    }

    private Path ownCopy() {
        return home.resolve(windows() ? "ffmpeg.exe" : "ffmpeg");
    }

    /** Looks for FFmpeg (custom path, own copy, then PATH) and picks an encoder. Runs off the game thread. */
    public synchronized void locate(String customPath) {
        if (state == State.DOWNLOADING) return;
        List<Path> candidates = new java.util.ArrayList<>();
        if (customPath != null && !customPath.isBlank()) candidates.add(Path.of(customPath.trim()));
        candidates.add(ownCopy());
        candidates.add(Path.of(windows() ? "ffmpeg.exe" : "ffmpeg")); // on the PATH
        for (Path p : candidates) {
            if (works(p)) {
                executable = p;
                encoder = pickEncoder(p);
                state = encoder != null ? State.READY : State.FAILED;
                error = encoder != null ? "" : "no H.264 encoder";
                return;
            }
        }
        executable = null;
        state = archive(windows(), linux()) == null ? State.UNSUPPORTED_OS : State.MISSING;
    }

    private static boolean works(Path exe) {
        try {
            Process p = new ProcessBuilder(exe.toString(), "-hide_banner", "-version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException | InterruptedException | RuntimeException e) {
            return false;
        }
    }

    /** Encoders tried in order: graphics card ones first (fast), then x264 on the processor. */
    static final List<String> ENCODERS = List.of("h264_nvenc", "h264_amf", "h264_qsv", "libx264");

    private static String pickEncoder(Path exe) {
        for (String enc : ENCODERS) {
            try {
                Process p = new ProcessBuilder(exe.toString(), "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i",
                        "color=c=black:s=320x240:d=0.2", "-c:v", enc, "-f", "null", "-").redirectErrorStream(true).start();
                p.getInputStream().readAllBytes();
                if (p.waitFor(20, TimeUnit.SECONDS) && p.exitValue() == 0) return enc;
            } catch (IOException | InterruptedException | RuntimeException ignored) {
                // try the next one
            }
        }
        return null;
    }

    /** Downloads, checks and unpacks FFmpeg (only when the player asks). Runs off the game thread. */
    public void download(String customPath) {
        String name = archive(windows(), linux());
        if (name == null) {
            state = State.UNSUPPORTED_OS;
            return;
        }
        synchronized (this) {
            if (state == State.DOWNLOADING) return;
            state = State.DOWNLOADING;
        }
        downloaded = 0;
        total = 0;
        error = "";
        try {
            Files.createDirectories(home);
            HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(20)).build();
            String sums = http.send(request(RELEASE + "checksums.sha256"), HttpResponse.BodyHandlers.ofString()).body();
            String expected = expectedHash(sums, name);
            if (expected == null) throw new IOException("no checksum published for " + name);
            Path tmp = home.resolve(name + ".part");
            HttpResponse<InputStream> resp = http.send(request(RELEASE + name), HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() != 200) throw new IOException("HTTP " + resp.statusCode());
            total = resp.headers().firstValueAsLong("content-length").orElse(0);
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = resp.body(); var out = Files.newOutputStream(tmp)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    sha.update(buf, 0, n);
                    downloaded += n;
                }
            }
            String got = HexFormat.of().formatHex(sha.digest());
            if (!got.equalsIgnoreCase(expected)) {
                Files.deleteIfExists(tmp);
                throw new IOException("checksum mismatch");
            }
            unpack(tmp, name);
            Files.deleteIfExists(tmp);
            state = State.MISSING;
            locate(customPath);
            if (state != State.READY) throw new IOException(error.isEmpty() ? "downloaded FFmpeg does not run" : error);
        } catch (Exception e) {
            error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            state = State.FAILED;
        }
    }

    private static HttpRequest request(String url) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(10)).header("User-Agent", "Cobalmoon-Client").GET().build();
    }

    /** The hash for {@code name} in a "hash  file" list. Tested. */
    static String expectedHash(String sums, String name) {
        for (String line : sums.split("\\R")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length >= 2 && parts[parts.length - 1].replace("*", "").equals(name)) return parts[0];
        }
        return null;
    }

    private void unpack(Path archive, String name) throws IOException, InterruptedException {
        Path target = ownCopy();
        if (name.endsWith(".zip")) {
            try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
                ZipEntry e;
                while ((e = zip.getNextEntry()) != null) {
                    if (!e.isDirectory() && e.getName().endsWith("/bin/ffmpeg.exe")) {
                        Files.copy(zip, target, StandardCopyOption.REPLACE_EXISTING);
                        return;
                    }
                }
            }
            throw new IOException("ffmpeg.exe not found in the download");
        }
        // tar.xz: the system's tar unpacks it (Java has no xz decoder)
        Path dir = Files.createDirectories(home.resolve("unpack"));
        Process p = new ProcessBuilder("tar", "-xJf", archive.toString(), "-C", dir.toString()).redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        if (!p.waitFor(5, TimeUnit.MINUTES) || p.exitValue() != 0) throw new IOException("could not unpack (tar)");
        try (var files = Files.walk(dir)) {
            Path bin = files.filter(f -> f.getFileName().toString().equals("ffmpeg") && f.getParent().getFileName().toString().equals("bin"))
                    .findFirst().orElseThrow(() -> new IOException("ffmpeg not found in the download"));
            Files.copy(bin, target, StandardCopyOption.REPLACE_EXISTING);
            target.toFile().setExecutable(true);
        }
        try (var files = Files.walk(dir)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
        }
    }

    /** Encoder options for a quality (0 low, 1 medium, 2 high). Tested. */
    static List<String> encoderArgs(String enc, int quality) {
        int q = switch (quality) { case 0 -> 30; case 2 -> 18; default -> 23; };
        return switch (enc) {
            case "h264_nvenc" -> List.of("-c:v", enc, "-preset", "p4", "-rc", "vbr", "-cq", String.valueOf(q), "-b:v", "0");
            case "h264_amf" -> List.of("-c:v", enc, "-quality", "speed", "-rc", "cqp", "-qp_i", String.valueOf(q), "-qp_p", String.valueOf(q));
            case "h264_qsv" -> List.of("-c:v", enc, "-preset", "veryfast", "-global_quality", String.valueOf(q));
            default -> List.of("-c:v", "libx264", "-preset", "veryfast", "-crf", String.valueOf(q));
        };
    }

    static String readAll(Path p) throws IOException {
        return Files.readString(p, StandardCharsets.UTF_8);
    }
}
