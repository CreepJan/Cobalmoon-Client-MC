/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.mojang.blaze3d.platform.NativeImage;
import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.TextHudElement;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.core.compat.Platform;
import dev.cobalmoon.core.replay.Ffmpeg;
import dev.cobalmoon.core.replay.Recorder;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Replay Mod: Instant Replay (keep the last seconds and save them with a key, like Medal) and full recordings.
 *
 * <p>Video only, of Minecraft's own picture: each frame is copied from the game's render target
 * ({@code Screenshot.takeScreenshot}, the same in 1.21.11 and 26.3), right before or right after the HUD and menus
 * are drawn, and encoded by FFmpeg. No other window, no microphone and no system sound are captured, nothing is sent
 * anywhere, and files stay in the folder you choose. Replays of world data (watching from other cameras) are a
 * different thing and are not part of this module.
 */
public final class ReplayModule extends Module {
    public enum Resolution {
        NATIVE(0), P1080(1080), P720(720), P480(480);
        final int height;

        Resolution(int h) { height = h; }
    }

    public enum Fps { FPS30, FPS60 }

    public enum Quality { LOW, MEDIUM, HIGH }

    private static ReplayModule instance;

    final BooleanSetting buffer = setting(new BooleanSetting("buffer", "cobalmoon.replay.buffer", false));
    final NumberSetting bufferSeconds = setting(new NumberSetting("buffer_seconds", "cobalmoon.replay.buffer_seconds", 30, 10, 120, 5));
    final BooleanSetting autoRecord = setting(new BooleanSetting("auto_record", "cobalmoon.replay.auto_record", false));
    final BooleanSetting includeHud = setting(new BooleanSetting("include_hud", "cobalmoon.replay.include_hud", true));
    final EnumSetting<Resolution> resolution = setting(new EnumSetting<>("resolution", "cobalmoon.replay.resolution", Resolution.P720,
            v -> "cobalmoon.replay.resolution." + v.name().toLowerCase(Locale.ROOT)));
    final EnumSetting<Fps> fps = setting(new EnumSetting<>("fps", "cobalmoon.replay.fps", Fps.FPS30,
            v -> "cobalmoon.replay.fps." + v.name().toLowerCase(Locale.ROOT)));
    final EnumSetting<Quality> quality = setting(new EnumSetting<>("quality", "cobalmoon.replay.quality", Quality.MEDIUM,
            v -> "cobalmoon.replay.quality." + v.name().toLowerCase(Locale.ROOT)));
    final BooleanSetting notify = setting(new BooleanSetting("notify", "cobalmoon.replay.notify", true));
    final StringSetting folder = setting(new StringSetting("folder", "cobalmoon.replay.folder", "", 260));
    final StringSetting ffmpegPath = setting(new StringSetting("ffmpeg_path", "cobalmoon.replay.ffmpeg_path", "", 260));

    private final Ffmpeg ffmpeg;
    private final Path bufferDir;
    private KeyMapping recordKey, clipKey, pauseKey;
    private volatile Recorder full, ring;
    private long nextFrameNanos;
    private final AtomicInteger pending = new AtomicInteger();
    private volatile String lastSaved = "";

    public ReplayModule(Path configRoot) {
        super("replay_mod", "cobalmoon.module.replay_mod", "cobalmoon.module.replay_mod.desc", Category.OTHER);
        instance = this;
        ffmpeg = new Ffmpeg(configRoot);
        bufferDir = configRoot.resolve("replay-buffer");
        Thread t = new Thread(() -> ffmpeg.locate(ffmpegPath.get()), "Cobalmoon FFmpeg check");
        t.setDaemon(true);
        t.start();
        on(Events.ClientTick.class, e -> tick());
        on(Events.ServerJoin.class, e -> {
            if (isEnabled() && autoRecord.get()) startFull();
        });
        on(Events.ServerLeave.class, e -> {
            stopFull(true);
            stopRing();
        });
        hud(new TextHudElement("replay_status", "cobalmoon.replay.status_hud", Anchor.TOP_RIGHT, 6, 6) {
            @Override
            protected boolean shouldRender() {
                return full != null || ring != null;
            }

            @Override
            protected List<String> lines(boolean preview) {
                java.util.ArrayList<String> out = new java.util.ArrayList<>();
                Recorder f = full, r = ring;
                if (f != null) out.add(Tr.of(f.paused() ? "cobalmoon.replay.hud_paused" : "cobalmoon.replay.hud_rec", clock(f.seconds())));
                if (r != null) out.add(Tr.of("cobalmoon.replay.hud_buffer", Math.min(bufferSeconds.intValue(), (int) r.seconds())));
                if (struggling()) out.add(Tr.of("cobalmoon.replay.hud_slow"));
                if (preview && out.isEmpty()) out.add(Tr.of("cobalmoon.replay.hud_rec", "00:42"));
                return out;
            }
        });
    }

    @Override
    protected void onDisable() {
        stopFull(true);
        stopRing();
    }

    public static ReplayModule module() { return instance; }

    public Ffmpeg ffmpeg() { return ffmpeg; }

    public void bindKeys(KeyMapping record, KeyMapping clip, KeyMapping pause) {
        recordKey = record;
        clipKey = clip;
        pauseKey = pause;
    }

    public KeyMapping recordKey() { return recordKey; }
    public KeyMapping clipKey() { return clipKey; }
    public KeyMapping pauseKey() { return pauseKey; }
    public Recorder fullRecorder() { return full; }
    public Recorder ringRecorder() { return ring; }
    public String lastSaved() { return lastSaved; }
    public StringSetting folderSetting() { return folder; }
    public StringSetting ffmpegPathSetting() { return ffmpegPath; }

    // ---- files ---------------------------------------------------------------------------------------------

    public Path outputDir() {
        String f = folder.get().trim();
        return f.isEmpty() ? Minecraft.getInstance().gameDirectory.toPath().resolve("cobalmoon-recordings") : Path.of(f);
    }

    /** "cobalmoon_2026-11-20_15-03-22_clip.mp4", with "_2", "_3"... when the name is taken. Tested. */
    static Path uniqueName(Path dir, LocalDateTime time, String kind) {
        String base = "cobalmoon_" + time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + "_" + kind;
        Path p = dir.resolve(base + ".mp4");
        for (int i = 2; Files.exists(p); i++) p = dir.resolve(base + "_" + i + ".mp4");
        return p;
    }

    static String clock(double seconds) {
        int s = (int) seconds;
        return String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60);
    }

    // ---- control -------------------------------------------------------------------------------------------

    private void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (recordKey != null) while (recordKey.consumeClick()) if (isEnabled()) toggleFull();
        if (clipKey != null) while (clipKey.consumeClick()) if (isEnabled()) saveClip();
        if (pauseKey != null) while (pauseKey.consumeClick()) if (isEnabled()) togglePause();
        boolean wantRing = isEnabled() && buffer.get() && mc.player != null && ffmpeg.state() == Ffmpeg.State.READY;
        if (wantRing && ring == null) startRing();
        else if (!wantRing && ring != null) stopRing();
        if (full != null && !full.alive() && full.frames() > 0) {
            stopFull(false);
            notice("cobalmoon.replay.notice_failed");
        }
    }

    private boolean ready() {
        if (ffmpeg.state() == Ffmpeg.State.READY) return true;
        notice("cobalmoon.replay.notice_no_ffmpeg");
        return false;
    }

    public void toggleFull() {
        if (full != null) stopFull(true);
        else startFull();
    }

    private int[] size() {
        var t = Platform.mainRenderTarget();
        return new int[]{t.width, t.height};
    }

    public void startFull() {
        if (full != null || !ready() || Minecraft.getInstance().player == null) return;
        try {
            int[] s = size();
            full = Recorder.start(ffmpeg, Recorder.Kind.FULL, s[0], s[1], fpsValue(), resolution.get().height, quality.get().ordinal(),
                    uniqueName(outputDir(), LocalDateTime.now(), "recording"), bufferSeconds.intValue());
            notice("cobalmoon.replay.notice_started");
        } catch (Exception e) {
            full = null;
            notice("cobalmoon.replay.notice_failed");
        }
    }

    public void stopFull(boolean announce) {
        Recorder f = full;
        if (f == null) return;
        full = null;
        Thread t = new Thread(() -> {
            f.stop();
            lastSaved = f.target.getFileName().toString();
            if (announce) notice("cobalmoon.replay.notice_saved", lastSaved);
        }, "Cobalmoon recording stop");
        t.setDaemon(true);
        t.start();
    }

    public void togglePause() {
        Recorder f = full;
        if (f == null) return;
        f.setPaused(!f.paused());
        notice(f.paused() ? "cobalmoon.replay.notice_paused" : "cobalmoon.replay.notice_resumed");
    }

    private void startRing() {
        try {
            int[] s = size();
            ring = Recorder.start(ffmpeg, Recorder.Kind.BUFFER, s[0], s[1], fpsValue(), resolution.get().height, quality.get().ordinal(),
                    bufferDir, bufferSeconds.intValue());
        } catch (Exception e) {
            ring = null;
            buffer.set(false);
            notice("cobalmoon.replay.notice_failed");
        }
    }

    private void stopRing() {
        Recorder r = ring;
        ring = null;
        if (r != null) {
            Thread t = new Thread(r::stop, "Cobalmoon buffer stop");
            t.setDaemon(true);
            t.start();
        }
    }

    /** Saves the last seconds of the buffer, once the piece being written closes (at most 2 s later). */
    public void saveClip() {
        Recorder r = ring;
        if (r == null) {
            notice(ready() ? "cobalmoon.replay.notice_no_buffer" : "cobalmoon.replay.notice_no_ffmpeg");
            return;
        }
        int secs = bufferSeconds.intValue();
        Path out = uniqueName(outputDir(), LocalDateTime.now(), "clip");
        notice("cobalmoon.replay.notice_saving");
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(2300); // let the current 2-second piece finish so the clip reaches the key press
                Recorder.saveClip(ffmpeg, bufferDir, secs, out);
                lastSaved = out.getFileName().toString();
                notice("cobalmoon.replay.notice_saved", lastSaved);
            } catch (Exception e) {
                notice("cobalmoon.replay.notice_clip_failed");
            }
        }, "Cobalmoon clip save");
        t.setDaemon(true);
        t.start();
    }

    private int fpsValue() {
        return fps.get() == Fps.FPS60 ? 60 : 30;
    }

    /** True when many frames were dropped lately (the computer cannot keep up with these settings). */
    public boolean struggling() {
        for (Recorder r : new Recorder[]{full, ring}) {
            if (r != null && r.frames() + r.dropped() > 60 && r.dropped() * 10 > r.frames() + r.dropped()) return true;
        }
        return false;
    }

    private void notice(String key, Object... args) {
        if (!notify.get() && !key.contains("failed") && !key.contains("no_")) return;
        String text = Tr.of(key, args);
        Minecraft.getInstance().execute(() -> Platform.overlayMessage(Component.literal(text)));
    }

    // ---- frames -------------------------------------------------------------------------------------------------

    /** Called right before ({@code afterGui} false) and after the HUD and menus are drawn. */
    public static void frame(boolean afterGui) {
        ReplayModule m = instance;
        if (m == null || (m.full == null && m.ring == null) || m.includeHud.get() != afterGui) return;
        long now = System.nanoTime();
        long step = 1_000_000_000L / m.fpsValue();
        if (now < m.nextFrameNanos) return;
        m.nextFrameNanos = Math.max(m.nextFrameNanos + step, now - step);
        if (m.pending.get() >= 2) return; // the graphics card is still copying the last frames
        m.pending.incrementAndGet();
        try {
            net.minecraft.client.Screenshot.takeScreenshot(Platform.mainRenderTarget(), img -> {
                try {
                    m.deliver(img);
                } finally {
                    img.close();
                    m.pending.decrementAndGet();
                }
            });
        } catch (RuntimeException e) {
            m.pending.decrementAndGet();
        }
    }

    private void deliver(NativeImage img) {
        int w = img.getWidth(), h = img.getHeight();
        for (Recorder r : new Recorder[]{full, ring}) {
            if (r == null) continue;
            if (r.width != w || r.height != h) { // the window changed size: start over with the new size
                if (r == ring) {
                    stopRing();
                } else {
                    stopFull(true);
                }
                continue;
            }
            byte[] buf = r.buffer();
            org.lwjgl.system.MemoryUtil.memByteBuffer(img.getPointer(), buf.length).get(buf);
            r.offer(buf);
        }
    }
}
