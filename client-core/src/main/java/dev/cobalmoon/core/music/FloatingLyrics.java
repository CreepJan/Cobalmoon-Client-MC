/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.music;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.cobalmoon.core.compat.Platform;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Floating Lyrics (part of Music HUD): the line of the song playing now, as text floating in the world near you, turned
 * towards the camera. It is drawn with the world (so walls hide it), only on your screen, and changes nothing in the
 * game, the server, the chat or the music.
 *
 * <p>Timing: the position comes from the music app through the Windows media session (smoothed between its readings),
 * plus the file's own offset and yours. A pause freezes the line, a seek or a new song moves to the right line; lines
 * scroll and fade instead of jumping. The lyrics come from your {@code .lrc} files ({@link Lyrics}); the folder is only
 * read again when it changed, and a file only when the song changes.
 */
public final class FloatingLyrics {
    /** What is shown (for the panel and the world). */
    public enum Status { NO_TRACK, NO_LYRICS, UNSYNCED, OK, SEARCHING }

    /** Everything the module lets you set. */
    public record Look(boolean above, float distance, float height, float side, float gap, float size, int color, float opacity,
                       boolean shadow, boolean glow, int glowColor, boolean background, float backgroundOpacity, boolean previous,
                       boolean next, float speed, long offsetMs, boolean showMissing, float follow, Stack stack) {}

    /** How each new line picks its place around you. */
    public enum Mode { FIXED, ALTERNATE, CYCLE, CUSTOM }

    /** A place around you where a group of lines stacks. */
    public enum Slot { CENTER, LEFT, RIGHT, UP_LEFT, UP_RIGHT, UP }

    /** Stacking: lines stay and pile up in groups instead of replacing each other. */
    public record Stack(boolean on, Mode mode, List<Slot> order, int max, boolean fadeOld, float spread, boolean highlight) {}

    /** The places new lines take in turn, for a mode. Tested. */
    public static List<Slot> sequence(Mode mode, List<Slot> custom) {
        return switch (mode) {
            case FIXED -> List.of(Slot.CENTER);
            case ALTERNATE -> List.of(Slot.LEFT, Slot.RIGHT);
            case CYCLE -> List.of(Slot.LEFT, Slot.RIGHT, Slot.UP_LEFT, Slot.UP_RIGHT);
            case CUSTOM -> custom == null || custom.isEmpty() ? List.of(Slot.CENTER) : custom;
        };
    }

    /** A custom order as saved ("LEFT,RIGHT,UP"); unknown names are skipped, at most 12 places. Tested. */
    public static List<Slot> parseOrder(String s) {
        List<Slot> out = new ArrayList<>();
        if (s == null) return out;
        for (String part : s.split(",")) {
            if (out.size() >= 12) break;
            try {
                out.add(Slot.valueOf(part.trim().toUpperCase(java.util.Locale.ROOT)));
            } catch (IllegalArgumentException ignored) {
                // not a place
            }
        }
        return out;
    }

    public static String formatOrder(List<Slot> order) {
        StringBuilder b = new StringBuilder();
        for (Slot s : order) b.append(b.isEmpty() ? "" : ",").append(s.name());
        return b.toString();
    }

    /** One line on the stack: which line, its text, its place, and its animation state. */
    private static final class Entry {
        final int index;
        final String text;
        final Slot slot;
        final long born;
        long leaving;
        float row = -0.6f; // slides up into its row as it appears

        Entry(int index, String text, Slot slot, long born) {
            this.index = index;
            this.text = text;
            this.slot = slot;
            this.born = born;
        }
    }

    private final List<Entry> stack = new ArrayList<>();
    private int shown = -1;          // the last line index that went on the stack
    private int placed;              // lines placed this song: picks the next place in the sequence
    private List<Slot> stackSeq;     // the sequence in use (a change of settings starts it again)
    private List<String> texts;      // the sheet's line texts (made once per sheet)
    private Lyrics.Sheet textsOf;
    private float lift = Float.NaN;  // how high the upper places sit

    /** Draws one line; each Minecraft version supplies it. {@code pose} is camera-relative, already facing you. */
    public interface Sink {
        void text(PoseStack pose, String text, float x, float y, int argb, boolean shadow, int background, int outline);
    }

    private final Lyrics.Library library;
    private String key;          // artist|title of the song shown
    private Lyrics.Sheet sheet;
    private Path file;
    private Status status = Status.NO_TRACK;
    private long changedAt, lastCheck, lastFrame;
    private float scroll = Float.NaN; // the line index, gliding towards the current one
    private float yaw = Float.NaN;    // where the text sits around you (in front), following your view softly

    // ---- LRCLIB (optional) ----
    /** Songs already asked about: when to ask again at the earliest (0 = never this session). */
    private final java.util.Map<String, Long> asked = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile boolean searching, fetchedNew;
    private volatile LrcLib.Result lastOnline;
    private volatile String lastOnlineKey;
    /** Nothing is asked before this moment (the server said to wait). */
    private volatile long quietUntil;

    /** What LRCLIB answered for the song shown, or null when it was not asked. */
    public LrcLib.Result onlineResult() { return key != null && key.equals(lastOnlineKey) ? lastOnline : null; }

    public FloatingLyrics(Path folder) {
        library = new Lyrics.Library(folder);
    }

    public Path folder() { return library.dir(); }

    public Status status() { return status; }

    public Path file() { return file; }

    public int filesInFolder() { return library.files(); }

    /** Forgets the song and its lyrics (turned off): nothing stays loaded. */
    public void reset() {
        key = null;
        sheet = null;
        file = null;
        status = Status.NO_TRACK;
        scroll = Float.NaN;
        yaw = Float.NaN;
        clearStack();
    }

    /** Looks again now (the folder or a file was just changed from the menu). */
    public void reload() {
        key = null;
        lastCheck = 0;
    }

    /**
     * Once per client tick: notices a new song and loads its file. The folder is looked at again only when the song
     * changes or every few seconds while the song has no lyrics (so a file you just added shows up).
     */
    public void tick(NowPlaying.Track t, boolean online) {
        if (fetchedNew) { // a file LRCLIB gave was just saved: read it now
            fetchedNew = false;
            key = null;
        }
        if (t == null || t.title().isBlank()) {
            if (status != Status.NO_TRACK) reset();
            return;
        }
        String k = t.artist() + "|" + t.title();
        long now = System.currentTimeMillis();
        boolean retry = sheet == null && now - lastCheck > 5000;
        if (k.equals(key) && !retry) return;
        boolean newSong = !k.equals(key);
        key = k;
        lastCheck = now;
        library.refresh();
        Path found = library.find(t.artist(), t.title());
        if (found != null && (newSong || !found.equals(file) || sheet == null)) {
            try {
                sheet = Lyrics.parse(Files.readString(found, StandardCharsets.UTF_8));
                file = found;
            } catch (IOException e) {
                sheet = null;
                file = null;
            }
        } else if (found == null) {
            sheet = null;
            file = null;
        }
        status = sheet == null ? Status.NO_LYRICS : !sheet.synced() || sheet.lines().isEmpty() ? Status.UNSYNCED : Status.OK;
        if (sheet == null && online) askOnline(t, k, now);
        if (sheet == null && searching) status = Status.SEARCHING;
        if (newSong) {
            changedAt = now;
            scroll = Float.NaN;
            clearStack(); // a new song starts a new sequence
        }
    }

    /**
     * Asks LRCLIB once for a song without a local file (again only after the wait its answer set), in the background;
     * a synced result is saved in the lyrics folder and read on the next tick.
     */
    private void askOnline(NowPlaying.Track t, String k, long now) {
        Long next = asked.get(k);
        if (searching || now < quietUntil || (next != null && (next == 0 || now < next))) return;
        searching = true;
        asked.put(k, 0L);
        Path folder = library.dir();
        LrcLib.fetch(t.artist(), t.title(), t.album(), t.durationMs()).whenComplete((f, err) -> {
            LrcLib.Result r = f == null ? LrcLib.Result.ERROR : f.result();
            if (f != null && f.retryAt() > 0) asked.put(k, f.retryAt());
            if (r == LrcLib.Result.BUSY && f != null) quietUntil = f.retryAt();
            if (r == LrcLib.Result.FOUND && f != null) {
                try {
                    Files.createDirectories(folder);
                    Files.writeString(folder.resolve(Lyrics.fileName(t.artist(), t.title())), f.lrc(), StandardCharsets.UTF_8);
                    fetchedNew = true;
                } catch (IOException e) {
                    r = LrcLib.Result.ERROR;
                }
            }
            lastOnline = r;
            lastOnlineKey = k;
            searching = false;
        });
    }

    /** The lines to show at {@code positionMs}: index of the current one, or -1 before the first. */
    int currentIndex(long positionMs, long userOffsetMs) {
        return sheet == null ? -1 : sheet.indexAt(positionMs + userOffsetMs);
    }

    /**
     * How strongly a line {@code rel} lines away from the current one shows: 1 for the current line, about half for
     * its neighbours when they are wanted, none further out; smooth in between, so lines fade as they scroll. Tested.
     */
    static float weight(float rel, boolean previous, boolean next) {
        float a = Math.abs(rel);
        float neighbour = (rel < 0 ? previous : next) ? 0.42f : 0f;
        if (a <= 1f) return 1f - (1f - neighbour) * smooth(0f, 1f, a);
        return neighbour * (1f - smooth(1f, 1.7f, a));
    }

    private static float smooth(float e0, float e1, float x) {
        float t = Math.max(0f, Math.min(1f, (x - e0) / (e1 - e0)));
        return t * t * (3 - 2 * t);
    }

    /** Draws the lyrics around the player (camera-relative pose stack), every frame while on. */
    public void render(Sink sink, PoseStack pose, Vec3 cam, NowPlaying.Track t, Look look) {
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (p == null || t == null || status == Status.NO_TRACK) return;
        long nowNs = System.nanoTime();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (nowNs - lastFrame) / 1e9f);
        lastFrame = nowNs;

        // where: in front of you (a little to the side, clear of the crosshair) or above your head
        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        Vec3 eye = p.getEyePosition(pt);
        Vec3 at;
        float targetYaw = p.getViewYRot(pt);
        if (Float.isNaN(yaw)) yaw = targetYaw;
        float diff = ((targetYaw - yaw) % 360 + 540) % 360 - 180;
        yaw += diff * (1f - (float) Math.exp(-dt * look.follow()));
        if (look.above()) {
            Vec3 feet = p.getPosition(pt);
            at = feet.add(0, p.getBbHeight() + 0.3 + look.height(), 0);
        } else {
            double r = Math.toRadians(yaw);
            double fx = -Math.sin(r), fz = Math.cos(r), rx = -Math.cos(r), rz = -Math.sin(r);
            at = eye.add(fx * look.distance() + rx * look.side(), look.height(), fz * look.distance() + rz * look.side());
        }
        long timeOff = (long) (look.offsetMs());
        long position = t.positionAt(System.currentTimeMillis());
        float appear = Math.min(1f, (System.currentTimeMillis() - changedAt) / 350f);
        float base = look.opacity() * appear * (t.playing() ? 1f : 0.7f);

        if (status == Status.OK && look.stack() != null && look.stack().on()) {
            renderStack(sink, pose, cam, p, pt, eye, look, currentIndex(position, timeOff), base, dt);
            return;
        }
        pose.pushPose();
        pose.translate(at.x - cam.x, at.y - cam.y, at.z - cam.z);
        pose.mulPose(new Matrix4f().rotation(Platform.mainCamera().rotation()));
        float scale = 0.025f * look.size() * (float) Math.max(1.0, eye.distanceTo(at) / 3.5); // readable whatever the distance
        pose.scale(scale, -scale, scale);
        try {
            if (status != Status.OK) {
                if (look.showMissing()) {
                    String msg = dev.cobalmoon.core.ui.Tr.of(status == Status.UNSYNCED ? "cobalmoon.lyrics.world.unsynced"
                            : status == Status.SEARCHING ? "cobalmoon.lyrics.world.searching"
                            : onlineResult() == LrcLib.Result.INSTRUMENTAL ? "cobalmoon.lyrics.world.instrumental" : "cobalmoon.lyrics.world.missing");
                    line(sink, pose, msg, 0, look, base * 0.55f, 0.8f);
                }
                return;
            }
            int cur = currentIndex(position, timeOff);
            float target = cur;
            if (Float.isNaN(scroll) || Math.abs(target - scroll) > 3f) scroll = target - (Float.isNaN(scroll) ? 0f : Math.signum(target - scroll));
            float speed = 7f * look.speed();
            scroll += (target - scroll) * (1f - (float) Math.exp(-dt * speed));
            if (Math.abs(target - scroll) < 0.002f) scroll = target;
            float lineH = 10f * look.gap();
            int from = (int) Math.floor(scroll) - 2, to = (int) Math.ceil(scroll) + 2;
            for (int i = from; i <= to; i++) {
                if (i < 0 || i >= sheet.lines().size()) continue;
                float rel = i - scroll;
                float w = weight(rel, look.previous(), look.next());
                if (w <= 0.02f) continue;
                String text = sheet.lines().get(i).text();
                if (text.isEmpty()) text = "♪";
                float emphasis = 0.82f + 0.18f * Math.max(0f, 1f - Math.abs(rel));
                pose.pushPose();
                pose.translate(0, rel * lineH, 0);
                pose.scale(emphasis, emphasis, emphasis);
                line(sink, pose, text, 0, look, base * w, emphasis);
                pose.popPose();
            }
        } finally {
            pose.popPose();
        }
    }

    // ---------------------------------------------------------------- stacking

    private static final long LEAVE_MS = 450;
    /** Stacked lines sit side by side, so they start a little smaller than the single line. */
    private static final float STACK_SCALE = 0.72f;

    private void clearStack() {
        stack.clear();
        lift = Float.NaN;
        shown = -1;
        placed = 0;
    }

    /**
     * Moves the stack on to line {@code cur}: only when a new line starts does one go on, taking the next place of the
     * sequence; a seek backwards lets the shown lines go; past the limit the oldest leave (fading). Tested.
     */
    void updateStack(int cur, List<String> lines, Stack cfg, long now) {
        List<Slot> seq = sequence(cfg.mode(), cfg.order());
        if (!seq.equals(stackSeq)) { // another mode or order: start the sequence again
            if (stackSeq != null) clearStack();
            stackSeq = seq;
        }
        if (cur != shown) {
            if (cur < shown) for (Entry e : stack) if (e.leaving == 0) e.leaving = now; // a seek backwards
            shown = cur;
            if (cur >= 0 && cur < lines.size() && !lines.get(cur).isBlank()) {
                stack.add(new Entry(cur, lines.get(cur), seq.get(placed % seq.size()), now));
                placed++;
            }
        }
        int alive = 0;
        for (Entry e : stack) if (e.leaving == 0) alive++;
        for (Entry e : stack) {
            if (alive <= Math.max(1, cfg.max())) break;
            if (e.leaving == 0) {
                e.leaving = now;
                alive--;
            }
        }
        stack.removeIf(e -> e.leaving > 0 && now - e.leaving > LEAVE_MS);
    }

    /** The lines on the stack now, oldest first, as "text@SLOT" (for tests); leaving ones end in "~". */
    public List<String> stacked() {
        List<String> out = new ArrayList<>();
        for (Entry e : stack) out.add(e.text + "@" + e.slot + (e.leaving > 0 ? "~" : ""));
        return out;
    }

    /** Where a place is around you this frame (world position), following you and your view. */
    private Vec3 slotAt(Slot slot, Player p, float pt, Vec3 eye, Vec3 cam, Look look, float lift) {
        double r = Math.toRadians(yaw);
        double fx = -Math.sin(r), fz = Math.cos(r), rx = -Math.cos(r), rz = -Math.sin(r);
        float spread = look.stack().spread();
        Vec3 center = look.above() ? p.getPosition(pt).add(0, p.getBbHeight() + 0.3 + look.height(), 0)
                : eye.add(fx * look.distance(), look.height(), fz * look.distance());
        double side = switch (slot) {
            case CENTER -> look.above() ? 0 : look.side();
            case LEFT -> -spread;
            case RIGHT -> spread;
            case UP_LEFT -> -spread;
            case UP_RIGHT -> spread;
            case UP -> 0;
        };
        double up = switch (slot) {
            case UP_LEFT, UP_RIGHT, UP -> lift;
            default -> 0;
        };
        // the same look from any camera: offsets grow with the distance to it (third person sees them from further away)
        double k = Math.max(1.0, cam.distanceTo(center) / 3.5);
        return center.add(rx * side * k, up * k, rz * side * k); // rx/rz point to the player's right (screen right in first person)
    }

    private void renderStack(Sink sink, PoseStack pose, Vec3 cam, Player p, float pt, Vec3 eye, Look look, int cur, float base, float dt) {
        Stack cfg = look.stack();
        long now = System.currentTimeMillis();
        if (texts == null || textsOf != sheet) {
            texts = sheet.lines().stream().map(Lyrics.Line::text).toList();
            textsOf = sheet;
        }
        updateStack(cur, texts, cfg, now);
        if (stack.isEmpty()) return;
        float lineH = 10f * look.gap();
        // the upper places sit just above the tallest lower group, so groups never overlap (eased when it grows)
        int lowerRows = 1;
        java.util.Map<Slot, Integer> counts = new java.util.EnumMap<>(Slot.class);
        for (Entry e : stack) counts.merge(e.slot, 1, Integer::sum);
        for (Slot s : new Slot[] {Slot.LEFT, Slot.RIGHT, Slot.CENTER}) lowerRows = Math.max(lowerRows, counts.getOrDefault(s, 0));
        float rowWorld = lineH * 0.025f * STACK_SCALE * look.size();
        float liftTarget = rowWorld * (lowerRows + 0.6f) + 0.08f;
        if (Float.isNaN(lift)) lift = liftTarget;
        lift += (liftTarget - lift) * (1f - (float) Math.exp(-dt * 6f));
        float follow = 1f - (float) Math.exp(-dt * 9f * look.speed());
        // rows: within each place the newest line is row 0 and older ones sit above it
        java.util.Map<Slot, Integer> rowsAbove = new java.util.EnumMap<>(Slot.class);
        int aliveCount = 0;
        for (Entry e : stack) if (e.leaving == 0) aliveCount++;
        int rank = 0; // how many alive lines are newer than this one
        for (int i = stack.size() - 1; i >= 0; i--) {
            Entry e = stack.get(i);
            int row = rowsAbove.merge(e.slot, 1, Integer::sum) - 1;
            e.row += (row - e.row) * follow;
            if (Math.abs(row - e.row) < 0.002f) e.row = row;

            float in = Math.min(1f, (now - e.born) / (280f / look.speed()));
            in = in * in * (3 - 2 * in);
            float out = e.leaving > 0 ? 1f - Math.min(1f, (now - e.leaving) / (float) LEAVE_MS) : 1f;
            boolean current = e.leaving == 0 && rank == 0 && e.index == cur;
            float age;
            if (cfg.fadeOld()) age = aliveCount <= 1 ? 1f : 1f - 0.65f * Math.min(1f, rank / (float) Math.max(1, cfg.max() - 1));
            else age = 1f;
            if (cfg.highlight() && !current) age *= 0.82f;
            float alpha = base * in * out * age;
            if (e.leaving == 0) rank++;
            if (alpha < 0.03f) continue;

            Vec3 at = slotAt(e.slot, p, pt, eye, cam, look, lift);
            float scale = 0.025f * STACK_SCALE * look.size() * (float) Math.max(1.0, cam.distanceTo(at) / 3.5);
            float emphasis = cfg.highlight() ? (current ? 1f : 0.88f) : 1f;
            float width = Minecraft.getInstance().font.width(e.text);
            float x = switch (e.slot) { // grow away from the middle of the screen, never across the crosshair
                case LEFT, UP_LEFT -> -width;
                case RIGHT, UP_RIGHT -> 0;
                default -> -width / 2f;
            };
            pose.pushPose();
            pose.translate(at.x - cam.x, at.y - cam.y, at.z - cam.z);
            pose.mulPose(new Matrix4f().rotation(Platform.mainCamera().rotation()));
            pose.scale(scale, -scale, scale);
            pose.translate(0, -e.row * lineH, 0);
            pose.scale(emphasis, emphasis, emphasis);
            int a = Math.round(Math.min(1f, alpha) * 255);
            int color = (a << 24) | (look.color() & 0xFFFFFF);
            int bg = look.background() ? (Math.round(a * look.backgroundOpacity()) << 24) | 0x0A1226 : 0;
            int outline = look.glow() ? (Math.round(a * ((look.glowColor() >>> 24) / 255f)) << 24) | (look.glowColor() & 0xFFFFFF) : 0;
            sink.text(pose, e.text, x, -4.5f, color, look.shadow() && !look.glow(), bg, outline);
            pose.popPose();
        }
    }

    private void line(Sink sink, PoseStack pose, String text, float y, Look look, float alpha, float emphasis) {
        if (alpha < 0.03f) return; // the font treats an alpha under 4/255 as opaque: skip instead
        int a = Math.round(Math.min(1f, alpha) * 255);
        int color = (a << 24) | (look.color() & 0xFFFFFF);
        int bg = look.background() ? (Math.round(a * look.backgroundOpacity()) << 24) | 0x0A1226 : 0;
        int outline = look.glow() ? (Math.round(a * ((look.glowColor() >>> 24) / 255f)) << 24) | (look.glowColor() & 0xFFFFFF) : 0;
        float width = Minecraft.getInstance().font.width(text);
        sink.text(pose, text, -width / 2f, y - 4.5f, color, look.shadow() && !look.glow(), bg, outline);
    }

    /** For the menu: the line playing now and its neighbours, or null when there is nothing to show. */
    public String[] preview(NowPlaying.Track t, long offsetMs) {
        if (status != Status.OK || t == null) return null;
        int cur = currentIndex(t.positionAt(System.currentTimeMillis()), offsetMs);
        String[] out = new String[3];
        for (int d = -1; d <= 1; d++) {
            int i = cur + d;
            out[d + 1] = i >= 0 && i < sheet.lines().size() ? sheet.lines().get(i).text() : "";
        }
        return out;
    }

    /** Uses {@code matrix} for a version whose text call takes a raw matrix. */
    public static Matrix4f matrix(PoseStack pose) { return pose.last().pose(); }
}
