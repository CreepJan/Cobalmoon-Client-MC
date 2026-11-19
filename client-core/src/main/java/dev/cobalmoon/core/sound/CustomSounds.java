/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.sound;

import dev.cobalmoon.core.CobalmoonClient;
import org.lwjgl.stb.STBVorbis;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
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
 * locally with a volume and pitch. Supported: Ogg Vorbis ({@code .ogg}, decoded with the game's own stb_vorbis)
 * and uncompressed WAV ({@code .wav}, PCM). Files are only read as audio data, never run; anything too long or
 * unreadable is refused with a reason.
 */
public final class CustomSounds {
    public static final List<String> FORMATS = List.of("ogg", "wav");
    /** Big enough for any hit sound, small enough that a wrong file cannot eat memory. */
    static final long MAX_BYTES = 4L * 1024 * 1024;
    static final double MAX_SECONDS = 6;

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
        if (!supported(source)) throw new IOException("unsupported format (use .ogg or .wav)");
        if (Files.size(source) > MAX_BYTES) throw new IOException("file too big (max 4 MB)");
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
        byte[] bytes = Files.readAllBytes(file);
        if (bytes.length > MAX_BYTES) throw new IOException("file too big (max 4 MB)");
        Pcm pcm = n.endsWith(".ogg") ? decodeOgg(bytes) : decodeWav(bytes);
        double seconds = pcm.data().length / 2.0 / pcm.channels() / pcm.rate();
        if (seconds > MAX_SECONDS) throw new IOException("sound too long (max 6 s)");
        return pcm;
    }

    static Pcm decodeOgg(byte[] bytes) throws IOException {
        ByteBuffer in = MemoryUtil.memAlloc(bytes.length);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            in.put(bytes).flip();
            IntBuffer channels = stack.mallocInt(1), rate = stack.mallocInt(1);
            ShortBuffer samples = STBVorbis.stb_vorbis_decode_memory(in, channels, rate);
            if (samples == null) throw new IOException("not a valid Ogg Vorbis file");
            try {
                byte[] out = new byte[samples.remaining() * 2];
                for (int i = 0; samples.hasRemaining(); i += 2) {
                    short s = samples.get();
                    out[i] = (byte) s;
                    out[i + 1] = (byte) (s >> 8);
                }
                return new Pcm(out, channels.get(0), rate.get(0));
            } finally {
                MemoryUtil.memFree(samples);
            }
        } finally {
            MemoryUtil.memFree(in);
        }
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
