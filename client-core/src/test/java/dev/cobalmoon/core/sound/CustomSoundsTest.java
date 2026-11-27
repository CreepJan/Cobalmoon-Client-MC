package dev.cobalmoon.core.sound;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CustomSoundsTest {
    @TempDir Path dir;

    private Path wav(String name, double seconds) throws IOException {
        int rate = 22050, n = (int) (rate * seconds);
        byte[] pcm = new byte[n * 2];
        for (int i = 0; i < n; i++) {
            short v = (short) (Math.sin(i / 10.0) * 8000);
            pcm[2 * i] = (byte) v;
            pcm[2 * i + 1] = (byte) (v >> 8);
        }
        AudioFormat f = new AudioFormat(rate, 16, 1, true, false);
        Path p = dir.resolve(name);
        AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(pcm), f, n), AudioFileFormat.Type.WAVE, p.toFile());
        return p;
    }

    @Test
    void importsAndListsAWav() throws IOException {
        CustomSounds s = new CustomSounds(dir.resolve("sounds"));
        String name = s.importFile(wav("ding.wav", 0.3));
        assertEquals("ding.wav", name);
        assertEquals(java.util.List.of("ding.wav"), s.list());
        CustomSounds.Pcm pcm = CustomSounds.decode(s.folder().resolve(name));
        assertEquals(22050, pcm.rate());
        assertEquals(1, pcm.channels());
        s.delete(name);
        assertTrue(s.list().isEmpty());
    }

    @Test
    void refusesWhatItCannotPlay() throws IOException {
        CustomSounds s = new CustomSounds(dir.resolve("sounds"));
        Path mp3 = Files.writeString(dir.resolve("song.mp3"), "ID3 not really");
        assertThrows(IOException.class, () -> s.importFile(mp3), "an MP3 that is not audio");
        Path fake = Files.writeString(dir.resolve("fake.wav"), "this is text, not audio");
        assertThrows(IOException.class, () -> s.importFile(fake));
        Path flac = Files.writeString(dir.resolve("song.flac"), "fLaC");
        assertThrows(IOException.class, () -> s.importFile(flac), "not a supported format");
        assertTrue(s.list().isEmpty(), "nothing invalid is kept");
    }

    @Test
    void longSoundsAreCutNotRefused() throws IOException {
        CustomSounds s = new CustomSounds(dir.resolve("sounds"));
        String name = s.importFile(wav("long.wav", 8));
        CustomSounds.Pcm pcm = CustomSounds.decode(s.folder().resolve(name));
        assertEquals(CustomSounds.MAX_SECONDS, CustomSounds.seconds(pcm), 0.01);
    }

    @Test
    void namesCannotLeaveTheFolder() {
        CustomSounds s = new CustomSounds(dir.resolve("sounds"));
        assertThrows(IOException.class, () -> s.delete("../../secret.wav"));
    }
}
