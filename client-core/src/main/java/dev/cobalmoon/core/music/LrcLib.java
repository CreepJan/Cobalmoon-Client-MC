/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Optional online source for Floating Lyrics: LRCLIB (lrclib.net), a free, open, community database of synced lyrics.
 * Off unless you switch it on. For a song without a local {@code .lrc} it is asked once, with only the song's artist,
 * title, album and length (nothing about you, no account); a synced result is saved in your lyrics folder, so the
 * song never needs asking again. The client names itself in the User-Agent and honours the server's limits.
 */
public final class LrcLib {
    public enum Result { FOUND, NOT_FOUND, UNSYNCED, INSTRUMENTAL, BUSY, ERROR }

    /** The outcome, the LRC text when found, and when to ask again at the earliest (ms since epoch, 0 = never). */
    public record Fetched(Result result, String lrc, long retryAt) {}

    private static final String API = "https://lrclib.net/api";
    private static HttpClient http;

    private LrcLib() {}

    static String userAgent() {
        String version = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("cobalmoon")
                .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("dev");
        return "Cobalmoon Client v" + version + " (https://github.com/cobalmoon/cobalmoon-client)";
    }

    private static HttpClient client() {
        if (http == null) http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NORMAL).build();
        return http;
    }

    private static String q(String s) { return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8); }

    private static HttpRequest request(String pathAndQuery) {
        return HttpRequest.newBuilder(URI.create(API + pathAndQuery)).timeout(Duration.ofSeconds(12))
                .header("User-Agent", userAgent()).header("Accept", "application/json").GET().build();
    }

    /** Looks a song up: by its exact signature first (length within ±2 s), then by a search. Never blocks. */
    public static CompletableFuture<Fetched> fetch(String artist, String title, String album, long durationMs) {
        long sec = Math.round(durationMs / 1000.0);
        StringBuilder get = new StringBuilder("/get?track_name=").append(q(title)).append("&artist_name=").append(q(artist));
        if (album != null && !album.isBlank()) get.append("&album_name=").append(q(album));
        if (sec >= 1 && sec <= 3600) get.append("&duration=").append(sec);
        return client().sendAsync(request(get.toString()), HttpResponse.BodyHandlers.ofString()).thenCompose(res -> {
            if (res.statusCode() == 200 && json(res)) {
                Fetched f = fromRecord(JsonParser.parseString(res.body()).getAsJsonObject(), artist, title, album);
                if (f.result() == Result.FOUND || f.result() == Result.INSTRUMENTAL) return CompletableFuture.completedFuture(f);
            }
            if (res.statusCode() == 429 || res.statusCode() == 503) return CompletableFuture.completedFuture(busy(res));
            String search = "/search?track_name=" + q(title) + "&artist_name=" + q(artist);
            return client().sendAsync(request(search), HttpResponse.BodyHandlers.ofString()).thenApply(s -> {
                if (s.statusCode() == 429 || s.statusCode() == 503) return busy(s);
                if (s.statusCode() != 200 || !json(s)) return new Fetched(Result.ERROR, null, System.currentTimeMillis() + 10 * 60_000L);
                JsonObject best = pick(JsonParser.parseString(s.body()).getAsJsonArray(), sec);
                return best == null ? new Fetched(Result.NOT_FOUND, null, System.currentTimeMillis() + 6 * 3_600_000L)
                        : fromRecord(best, artist, title, album);
            });
        }).exceptionally(e -> new Fetched(Result.ERROR, null, System.currentTimeMillis() + 5 * 60_000L));
    }

    private static boolean json(HttpResponse<String> r) {
        return r.headers().firstValue("Content-Type").map(t -> t.contains("json")).orElse(true);
    }

    /** Too many requests or overloaded: wait what the server asks (plus a little), never less than 30 s. */
    private static Fetched busy(HttpResponse<String> r) {
        long wait = r.headers().firstValue("Retry-After").map(v -> {
            try {
                return Long.parseLong(v.trim());
            } catch (NumberFormatException e) {
                return 60L;
            }
        }).orElse(60L);
        long jitter = (long) (wait * 1000 * 0.3 * Math.random());
        return new Fetched(Result.BUSY, null, System.currentTimeMillis() + Math.max(30_000L, wait * 1000 + jitter));
    }

    /**
     * The best search result: one with synced lyrics, the closest in length (within 3 s when the length is known),
     * or null. Tested.
     */
    static JsonObject pick(JsonArray results, long durationSec) {
        JsonObject best = null;
        double bestDiff = Double.MAX_VALUE;
        for (JsonElement e : results) {
            if (!e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            if (!o.has("syncedLyrics") || o.get("syncedLyrics").isJsonNull()) continue;
            double d = o.has("duration") && !o.get("duration").isJsonNull() ? o.get("duration").getAsDouble() : -1;
            double diff = durationSec > 0 && d > 0 ? Math.abs(d - durationSec) : 0;
            if (durationSec > 0 && d > 0 && diff > 3) continue;
            if (diff < bestDiff) {
                best = o;
                bestDiff = diff;
            }
        }
        return best;
    }

    /** One LRCLIB record as a result; synced lyrics become an .lrc with the song's tags on top. Tested. */
    static Fetched fromRecord(JsonObject o, String artist, String title, String album) {
        if (o.has("instrumental") && o.get("instrumental").getAsBoolean()) return new Fetched(Result.INSTRUMENTAL, null, 0);
        if (!o.has("syncedLyrics") || o.get("syncedLyrics").isJsonNull() || o.get("syncedLyrics").getAsString().isBlank()) {
            return new Fetched(Result.UNSYNCED, null, System.currentTimeMillis() + 24 * 3_600_000L);
        }
        String lrc = "[ar:" + artist + "]\n[ti:" + title + "]\n" + (album == null || album.isBlank() ? "" : "[al:" + album + "]\n")
                + "[re:LRCLIB (lrclib.net)]\n" + o.get("syncedLyrics").getAsString().strip() + "\n";
        return new Fetched(Result.FOUND, lrc, 0);
    }
}
