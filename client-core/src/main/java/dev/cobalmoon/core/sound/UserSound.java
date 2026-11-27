/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.sound;

import com.mojang.blaze3d.audio.SoundBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import javax.sound.sampled.AudioFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/**
 * Your own hitsound, played through Minecraft's sound engine: one of your sound files (imported with {@link CustomSounds},
 * MP3, WAV or OGG) is decoded once in the background and handed to the engine whenever it asks for the silent placeholder
 * {@code cobalmoon:hitsounds/user} (see the sound buffer mixin). So the game's volume sliders apply, nothing is read
 * from disk while playing, and nothing leaves your computer.
 */
public final class UserSound {
    /** The placeholder sound's file, as the sound engine asks for it. */
    public static final Identifier PLACEHOLDER = Identifier.fromNamespaceAndPath("cobalmoon", "sounds/hitsounds/user.ogg");

    public enum State { NONE, LOADING, READY, FAILED }

    private static volatile SoundBuffer buffer;
    private static volatile State state = State.NONE;
    private static volatile String error = "";
    private static volatile double seconds;
    private static volatile String loaded = "";

    private UserSound() {}

    public static State state() { return state; }

    public static String error() { return error; }

    public static double seconds() { return seconds; }

    /** The buffer to play for the placeholder, or null (the placeholder is silent then). */
    public static SoundBuffer buffer() { return buffer; }

    /** Loads a file (in the background); the same file twice is not decoded again. Null forgets it. */
    public static void load(Path file) {
        String key = file == null ? "" : file.toAbsolutePath().toString();
        if (key.equals(loaded) && state != State.FAILED) return;
        loaded = key;
        if (file == null) {
            replace(null);
            state = State.NONE;
            return;
        }
        state = State.LOADING;
        CompletableFuture.supplyAsync(() -> {
            try {
                return CustomSounds.decode(file);
            } catch (Exception | LinkageError e) {
                throw new RuntimeException(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
            }
        }).whenComplete((pcm, err) -> {
            if (!key.equals(loaded)) return; // another file was chosen meanwhile
            if (err != null) {
                Throwable cause = err.getCause() != null ? err.getCause() : err;
                error = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
                state = State.FAILED;
                replace(null);
                return;
            }
            ByteBuffer direct = ByteBuffer.allocateDirect(pcm.data().length).order(ByteOrder.LITTLE_ENDIAN);
            direct.put(pcm.data()).flip();
            seconds = CustomSounds.seconds(pcm);
            replace(new SoundBuffer(direct, new AudioFormat(pcm.rate(), 16, pcm.channels(), true, false)));
            state = State.READY;
        });
    }

    /** Swaps the buffer; the old one's OpenAL memory is freed on the main thread, where Minecraft frees its own. */
    private static void replace(SoundBuffer next) {
        SoundBuffer old = buffer;
        buffer = next;
        if (old != null) Minecraft.getInstance().execute(old::discardAlBuffer);
    }
}
