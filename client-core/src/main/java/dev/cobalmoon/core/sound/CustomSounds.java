/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.sound;

import dev.cobalmoon.core.CobalmoonClient;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/**
 * The player's own short sounds: files copied into Cobalmoon's sound folder, decoded once to 16-bit PCM and played
 * locally with a volume and pitch. Supported: Ogg Vorbis ({@code .ogg}, decoded with the game's own JOrbis),
 * uncompressed WAV ({@code .wav}, PCM) and MP3 ({@code .mp3}, decoded with JLayer). Files are only read as audio data,
 * never run; anything unreadable is refused with a reason, and sounds longer than {@link #MAX_SECONDS} are cut there
 * (with a short fade) instead of being refused.
 */
public final class CustomSounds {
    public static final List<String> FORMATS = List.of("ogg", "wav", "mp3");
    /** Big enough for any hit sound (and a whole song as MP3, which is cut), small enough that a wrong file cannot eat memory. */
    public static final long MAX_BYTES = 10L * 1024 * 1024;
    public static final double MAX_SECONDS = 6;

    /** Decoded audio: interleaved signed 16-bit little-endian samples. */
    record Pcm(byte[] data, int channels, int rate) {}

    private final Path dir;
    private final Map<String, Pcm> cache = new ConcurrentHashMap<>();
    private final ExecutorService player = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Cobalmoon custom sounds");
        t.setDaemon(true);
        return t;
    });

    public CustomSounds(Path dir) { this.dir = dir; }

    public Path folder() { return dir; }

    /** The imported sound files, by name. */
    public List<String> list() {
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(CustomSounds::supported).map(p -> p.getFileName().toString()).sorted().forEach(out::add);
        } catch (IOException e) {
            CobalmoonClient.LOG.warn("Could not list custom sounds", e);
        }
        return out;
    }

    /** Whether a file name has one of the supported extensions. */
    public static boolean supportedName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        return dot > 0 && FORMATS.contains(n.substring(dot + 1));
    }

    static boolean supported(Path p) {
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        return Files.isRegularFile(p) && dot > 0 && FORMATS.contains(n.substring(dot + 1));
    }

    /**
     * Copies a file into the sound folder after checking it really decodes. Returns its name there. Throws
     * {@link IOException} with a readable reason otherwise (wrong format, too big, too long).
     */
    public String importFile(Path source) throws IOException {
        if (!supported(source)) throw new IOException("unsupported format (use .mp3, .ogg or .wav)");
        if (Files.size(source) > MAX_BYTES) throw new IOException("file too big (max 10 MB)");
        decode(source); // validates: throws if it is not audio we can play
        Files.createDirectories(dir);
        String name = source.getFileName().toString().replaceAll("[^A-Za-z0-9._ -]", "_");
        Path target = dir.resolve(name);
        Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        cache.remove(name);
        return name;
    }

    public void delete(String name) throws IOException {
        Path p = resolve(name);
        cache.remove(name);
        Files.deleteIfExists(p);
    }

    private Path resolve(String name) throws IOException {
        Path p = dir.resolve(name).normalize();
        if (!p.startsWith(dir.normalize())) throw new IOException("bad name");
        return p;
    }

    /**
     * Plays a sound: {@code volume} 0..1 (already including the game's master volume), {@code pitch} 0.5..2
     * (by playing the samples faster or slower, like the game). Off the game thread; failures are logged.
     */
    public void play(String name, float volume, float pitch) {
        player.execute(() -> {
            try {
                Pcm pcm = cache.computeIfAbsent(name, n -> {
                    try {
                        return decode(resolve(n));
                    } catch (IOException e) {
                        throw new IllegalStateException(e.getMessage(), e);
                    }
                });
                float rate = pcm.rate() * Math.max(0.5f, Math.min(2f, pitch));
                AudioFormat fmt = new AudioFormat(rate, 16, pcm.channels(), true, false);
                Clip clip = AudioSystem.getClip();
                clip.open(fmt, pcm.data(), 0, pcm.data().length);
                if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                    FloatControl gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
                    float db = volume <= 0.0001f ? gain.getMinimum() : (float) (20 * Math.log10(volume));
                    gain.setValue(Math.max(gain.getMinimum(), Math.min(gain.getMaximum(), db)));
                }
                clip.addLineListener(ev -> {
                    if (ev.getType() == javax.sound.sampled.LineEvent.Type.STOP) clip.close();
                });
                clip.start();
            } catch (Exception e) {
                CobalmoonClient.LOG.warn("Could not play custom sound {}", name, e);
            }
        });
    }

    // ---- decoding ---------------------------------------------------------------------------------------

    static Pcm decode(Path file) throws IOException {
        String n = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (Files.size(file) > MAX_BYTES) throw new IOException("file too big (max 10 MB)");
        byte[] bytes = Files.readAllBytes(file);
        Pcm pcm = n.endsWith(".ogg") ? decodeOgg(bytes) : n.endsWith(".mp3") ? decodeMp3(bytes) : decodeWav(bytes);
        if (pcm.channels() > 2) pcm = firstTwoChannels(pcm);
        return cut(pcm);
    }

    /** Length in seconds. */
    static double seconds(Pcm p) { return p.data().length / 2.0 / p.channels() / p.rate(); }

    /** Cut to {@link #MAX_SECONDS}, on a whole frame, with a short fade so the cut does not click. Tested. */
    static Pcm cut(Pcm p) {
        int frame = 2 * p.channels();
        long limit = (long) (p.rate() * MAX_SECONDS) * frame;
        if (p.data().length <= limit) return p;
        int max = (int) limit;
        byte[] d = java.util.Arrays.copyOf(p.data(), max);
        int fadeFrames = Math.min(max / frame, p.rate() / 50);
        for (int i = 0; i < fadeFrames; i++) {
            float g = (fadeFrames - i) / (float) fadeFrames;
            for (int c = 0; c < p.channels(); c++) {
                int at = max - (fadeFrames - i) * frame + c * 2;
                short s = (short) ((d[at] & 0xFF) | (d[at + 1] << 8));
                s = (short) (s * g);
                d[at] = (byte) s;
                d[at + 1] = (byte) (s >> 8);
            }
        }
        return new Pcm(d, p.channels(), p.rate());
    }

    private static Pcm firstTwoChannels(Pcm p) {
        int ch = p.channels(), frames = p.data().length / (2 * ch);
        byte[] out = new byte[frames * 4];
        for (int i = 0; i < frames; i++) System.arraycopy(p.data(), i * 2 * ch, out, i * 4, 4);
        return new Pcm(out, 2, p.rate());
    }

    /** MP3 (MPEG-1/2 layer III) with JLayer; stops reading once it has more than the maximum length. */
    static Pcm decodeMp3(byte[] bytes) throws IOException {
        javazoom.jl.decoder.Bitstream bits = new javazoom.jl.decoder.Bitstream(new ByteArrayInputStream(bytes));
        javazoom.jl.decoder.Decoder dec = new javazoom.jl.decoder.Decoder();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int rate = 0, channels = 0;
        try {
            while (true) {
                javazoom.jl.decoder.Header h = bits.readFrame();
                if (h == null) break;
                javazoom.jl.decoder.SampleBuffer sb = (javazoom.jl.decoder.SampleBuffer) dec.decodeFrame(h, bits);
                if (rate == 0) {
                    rate = sb.getSampleFrequency();
                    channels = sb.getChannelCount();
                }
                short[] s = sb.getBuffer();
                for (int i = 0, len = sb.getBufferLength(); i < len; i++) {
                    out.write(s[i] & 0xFF);
                    out.write((s[i] >> 8) & 0xFF);
                }
                bits.closeFrame();
                if (out.size() > (long) (rate * (MAX_SECONDS + 0.5)) * channels * 2) break; // the rest would be cut anyway
            }
        } catch (javazoom.jl.decoder.JavaLayerException e) {
            if (out.size() == 0) throw new IOException("not a readable MP3 file");
        } finally {
            try {
                bits.close();
            } catch (javazoom.jl.decoder.BitstreamException ignored) {
                // closing only
            }
        }
        if (rate == 0 || out.size() == 0) throw new IOException("no audio in this MP3 file");
        return new Pcm(out.toByteArray(), channels, rate);
    }

    /**
     * Ogg Vorbis with the game's own pure-Java decoder (JOrbis): no native memory to hand back, so nothing can be freed
     * with the wrong allocator. Stops reading once it has more than the maximum length.
     */
    static Pcm decodeOgg(byte[] bytes) throws IOException {
        net.minecraft.client.sounds.JOrbisAudioStream src;
        try {
            src = new net.minecraft.client.sounds.JOrbisAudioStream(new ByteArrayInputStream(bytes));
        } catch (IOException | RuntimeException e) {
            throw new IOException("not a valid Ogg Vorbis file");
        }
        AudioFormat f = src.getFormat();
        int channels = f.getChannels(), rate = Math.round(f.getSampleRate());
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        long limit = (long) (rate * (MAX_SECONDS + 0.5)) * channels * 2;
        try {
            while (out.size() < limit && src.readChunk(v -> {
                int s = Math.round(Math.max(-1f, Math.min(1f, v)) * 32767f);
                out.write(s & 0xFF);
                out.write((s >> 8) & 0xFF);
            })) {
                // keeps reading
            }
        } catch (RuntimeException e) {
            throw new IOException("not a valid Ogg Vorbis file");
        } finally {
            src.close();
        }
        if (out.size() == 0) throw new IOException("no audio in this Ogg file");
        return new Pcm(out.toByteArray(), channels, rate);
    }

    static Pcm decodeWav(byte[] bytes) throws IOException {
        try (AudioInputStream src = AudioSystem.getAudioInputStream(new ByteArrayInputStream(bytes))) {
            AudioFormat f = src.getFormat();
            AudioFormat target = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, f.getSampleRate(), 16, f.getChannels(),
                    f.getChannels() * 2, f.getSampleRate(), false);
            try (AudioInputStream pcm = AudioSystem.getAudioInputStream(target, src)) {
                return new Pcm(pcm.readAllBytes(), f.getChannels(), Math.round(f.getSampleRate()));
            }
        } catch (javax.sound.sampled.UnsupportedAudioFileException | IllegalArgumentException e) {
            throw new IOException("not a WAV file this client can read (use PCM WAV or .ogg)");
        }
    }
}
