/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.music;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Song lyrics from your own {@code .lrc} files. The media session Windows gives Cobalmoon (title, artist, position)
 * has no lyrics, and no music app offers them through an official interface, so this is the one source used: files
 * you put in {@code config/cobalmoon/lyrics}. Nothing is downloaded and no time is ever made up: a file without
 * timestamps is reported as not synchronised.
 */
public final class Lyrics {
    /** One timed line ({@code text} may be empty: an instrumental gap). */
    public record Line(long timeMs, String text) {}

    /** A parsed file: its timed lines (sorted), its tags and whether it had any timestamps at all. */
    public record Sheet(List<Line> lines, String title, String artist, long offsetMs, boolean synced) {
        /** The index of the line at {@code positionMs} (the last one that has started), or -1 before the first. Tested. */
        public int indexAt(long positionMs) {
            int lo = 0, hi = lines.size() - 1, found = -1;
            long pos = positionMs + offsetMs;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (lines.get(mid).timeMs() <= pos) {
                    found = mid;
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            return found;
        }
    }

    private static final Pattern TIME = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");
    private static final Pattern TAG = Pattern.compile("^\\[([a-zA-Z]+):(.*)]\\s*$");
    private static final Pattern WORD_TIME = Pattern.compile("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>");

    private Lyrics() {}

    /**
     * Reads LRC text: {@code [mm:ss.xx]line} (several times on one line repeat it), the tags {@code [ti:]},
     * {@code [ar:]} and {@code [offset:]} (milliseconds, positive = earlier), word timings {@code <mm:ss.xx>} removed.
     * Tested.
     */
    public static Sheet parse(String text) {
        List<Line> lines = new ArrayList<>();
        String title = "", artist = "";
        long offset = 0;
        boolean synced = false;
        for (String raw : text.replace("﻿", "").split("\\r?\\n")) {
            String line = raw.strip();
            if (line.isEmpty()) continue;
            Matcher t = TIME.matcher(line);
            List<Long> times = new ArrayList<>();
            int end = 0;
            while (true) { // one or more [mm:ss.xx] in a row at the start of the line
                t.region(end, line.length());
                if (!t.lookingAt()) break;
                long min = Long.parseLong(t.group(1)), sec = Long.parseLong(t.group(2));
                String f = t.group(3);
                long ms = f == null ? 0 : f.length() == 1 ? Long.parseLong(f) * 100 : f.length() == 2 ? Long.parseLong(f) * 10 : Long.parseLong(f);
                times.add(min * 60_000 + sec * 1000 + ms);
                end = t.end();
            }
            if (!times.isEmpty()) {
                synced = true;
                String words = WORD_TIME.matcher(line.substring(end)).replaceAll("").strip();
                for (long time : times) lines.add(new Line(time, words));
                continue;
            }
            Matcher g = TAG.matcher(line);
            if (g.matches()) {
                String key = g.group(1).toLowerCase(Locale.ROOT), value = g.group(2).strip();
                switch (key) {
                    case "ti" -> title = value;
                    case "ar" -> artist = value;
                    case "offset" -> {
                        try {
                            offset = Long.parseLong(value.replace("+", ""));
                        } catch (NumberFormatException ignored) {
                            // a broken offset tag: no offset
                        }
                    }
                    default -> { }
                }
            }
        }
        lines.sort((a, b) -> Long.compare(a.timeMs(), b.timeMs()));
        return new Sheet(List.copyOf(lines), title, artist, offset, synced);
    }

    /**
     * A song name made comparable: lower case, no accents, no "(feat. …)" / "[Remastered]" / "- Live" endings, only
     * letters and digits separated by single spaces. Tested.
     */
    public static String normalize(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        n = n.replaceAll("[(\\[][^)\\]]*[)\\]]", " ");
        n = n.replaceAll("\\s-\\s(remaster(ed)?|live|radio edit|single version|explicit|acoustic|official.*)\\b.*$", " ");
        n = n.replaceAll("[^\\p{L}\\p{Nd}]+", " ").strip();
        return n;
    }

    /** The keys a song is looked up by: "artist - title" first, then the title alone. */
    static List<String> keys(String artist, String title) {
        List<String> k = new ArrayList<>();
        String t = normalize(title), a = normalize(artist);
        if (!t.isEmpty() && !a.isEmpty()) k.add(a + " " + t);
        if (!t.isEmpty()) k.add(t);
        return k;
    }

    /** The {@code .lrc} files of a folder (and one level of subfolders), indexed by their names and their tags. */
    public static final class Library {
        private final Path dir;
        private final Map<String, Path> index = new HashMap<>();
        private long scannedStamp = Long.MIN_VALUE;
        private int files;

        public Library(Path dir) {
            this.dir = dir;
        }

        public Path dir() { return dir; }

        public int files() { return files; }

        /** Re-reads the folder only when it changed (its newest modification time), so lookups stay cheap. */
        public synchronized void refresh() {
            long stamp = stamp();
            if (stamp == scannedStamp) return;
            scannedStamp = stamp;
            index.clear();
            files = 0;
            if (!Files.isDirectory(dir)) return;
            try (Stream<Path> s = Files.walk(dir, 2)) {
                for (Path p : (Iterable<Path>) s::iterator) {
                    if (!Files.isRegularFile(p) || !p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".lrc")) continue;
                    files++;
                    String name = p.getFileName().toString();
                    name = name.substring(0, name.length() - 4);
                    int dash = name.indexOf(" - ");
                    if (dash > 0) {
                        for (String key : keys(name.substring(0, dash), name.substring(dash + 3))) index.putIfAbsent(key, p);
                    } else {
                        index.putIfAbsent(normalize(name), p);
                    }
                    try { // the file's own tags, when it has them
                        Sheet head = parse(Files.readString(p, StandardCharsets.UTF_8));
                        for (String key : keys(head.artist(), head.title())) index.putIfAbsent(key, p);
                    } catch (IOException | RuntimeException ignored) {
                        // unreadable: found by its name only
                    }
                }
            } catch (IOException ignored) {
                // the folder went away: no lyrics
            }
        }

        private long stamp() {
            if (!Files.isDirectory(dir)) return -1;
            long h = 17; // changes when a file is added, removed, renamed or edited
            try (Stream<Path> s = Files.walk(dir, 2)) {
                for (Path p : (Iterable<Path>) s::iterator) h = h * 31 + Files.getLastModifiedTime(p).toMillis() * 7 + p.toString().hashCode();
            } catch (IOException e) {
                return -1;
            }
            return h;
        }

        /** The file for a song, or null. Tested. */
        public synchronized Path find(String artist, String title) {
            for (String key : keys(artist, title)) {
                Path p = index.get(key);
                if (p != null) return p;
            }
            return null;
        }
    }

    /** The name to save a song's lyrics as ("Artist - Title.lrc"), safe for any file system. Tested. */
    public static String fileName(String artist, String title) {
        String base = (artist == null || artist.isBlank() ? "" : artist.strip() + " - ") + (title == null ? "" : title.strip());
        base = base.replaceAll("[\\\\/:*?\"<>|]", "_").strip();
        if (base.isEmpty()) base = "lyrics";
        return (base.length() > 120 ? base.substring(0, 120) : base) + ".lrc";
    }
}
