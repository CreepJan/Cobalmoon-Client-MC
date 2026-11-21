/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.api.setting.StringSetting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Tier Tagger: a player's PvP tier from MCTiers (mctiers.net) next to their name tag, for the game mode you choose
 * (and optionally a second one). Tiers are never guessed: only what MCTiers publishes for that account is shown, and
 * nothing at all while it is unknown, loading, out of date or unreachable.
 *
 * <p>What goes over the network, and only while the module and its "connect" switch are on: one HTTPS request to
 * {@code https://mctiers.net/api/v2/profile/<uuid>/rankings} per player you see (their account id, nothing about you),
 * and once {@code /v2/mode/list} for the names of the game modes. What comes back: that player's rankings (tier 1-5,
 * high or low, peak, retired). Answers are kept in memory for 30 minutes, requests are spaced out (at most one every
 * 300 ms, a failed player is not asked again for 5 minutes), and the cache can be cleared at any time. Offline-mode
 * and server NPC ids (not version 4) are never looked up. Names, ranks and what the server sends are not changed.
 */
public final class TierTagger extends Module {
    public static final String API = "https://mctiers.net/api";
    static final long TTL_MS = 30 * 60_000L, FAIL_RETRY_MS = 5 * 60_000L, SPACING_MS = 300;

    private static TierTagger instance;

    final BooleanSetting connect = setting(new BooleanSetting("connect", "cobalmoon.tiers.connect", true));
    final StringSetting primary = setting(new StringSetting("primary", "cobalmoon.tiers.primary", "highest", 32));
    final BooleanSetting secondaryOn = setting(new BooleanSetting("secondary_on", "cobalmoon.tiers.secondary_on", false));
    final StringSetting secondary = setting(new StringSetting("secondary", "cobalmoon.tiers.secondary", "sword", 32));
    final BooleanSetting switchOrder = setting(new BooleanSetting("switch_order", "cobalmoon.tiers.switch_order", false));
    final BooleanSetting combine = setting(new BooleanSetting("combine", "cobalmoon.tiers.combine", true));
    final BooleanSetting showRetired = setting(new BooleanSetting("show_retired", "cobalmoon.tiers.show_retired", true));
    final Map<String, ColorSetting> colors = new LinkedHashMap<>();

    /** Default colour of each tier, best first (HT1 … LT5). */
    static final int[] DEFAULT_COLORS = {0xFFFFD24A, 0xFFE0BD5C, 0xFFB7C6DB, 0xFF97A3B4, 0xFFE58F4E, 0xFFBE7238,
            0xFF8E85B3, 0xFF7A7298, 0xFF6F8A9E, 0xFF5E7383};

    /** A player's rankings by game mode (empty map: on MCTiers with no tier). */
    public record Ranking(int tier, boolean high, boolean retired) {}

    private record Entry(Map<String, Ranking> rankings, long at, boolean failed) {}

    private final Map<UUID, Entry> cache = new ConcurrentHashMap<>();
    private final ConcurrentLinkedDeque<UUID> queue = new ConcurrentLinkedDeque<>();
    private final Map<String, String> modeTitles = new ConcurrentHashMap<>();
    private volatile boolean modesAsked;
    private volatile long lastRequest;
    private volatile int requests, failures;
    private volatile String lastError = "";
    private HttpClient http;

    public TierTagger() {
        super("tier_tagger", "cobalmoon.module.tier_tagger", "cobalmoon.module.tier_tagger.desc", Category.COMBAT);
        instance = this;
        String[] names = labels();
        for (int i = 0; i < names.length; i++) {
            colors.put(names[i], setting(new ColorSetting("color_" + names[i].toLowerCase(Locale.ROOT), "cobalmoon.tiers.color." + names[i].toLowerCase(Locale.ROOT), DEFAULT_COLORS[i])));
        }
        secondaryOn.onChange(v -> refresh());
        refresh();
        on(dev.cobalmoon.api.event.Events.ClientTick.class, e -> pump());
        on(dev.cobalmoon.api.event.Events.ServerLeave.class, e -> queue.clear());
    }

    private void refresh() {
        secondary.setHidden(!secondaryOn.get());
        switchOrder.setHidden(!secondaryOn.get());
        combine.setHidden(!secondaryOn.get());
    }

    public static TierTagger module() { return instance; }

    public List<List<Setting<?>>> sections() {
        return List.of(List.of(connect), List.of(primary, secondaryOn, secondary, switchOrder, combine, showRetired),
                new ArrayList<>(colors.values()));
    }

    /** "HT1", "LT1", … "LT5": best first. */
    static String[] labels() {
        String[] out = new String[10];
        for (int t = 1; t <= 5; t++) {
            out[(t - 1) * 2] = "HT" + t;
            out[(t - 1) * 2 + 1] = "LT" + t;
        }
        return out;
    }

    /** "HT3" for tier 3 high. Tested. */
    static String label(Ranking r) {
        return (r.high() ? "HT" : "LT") + r.tier();
    }

    /** Lower is better: HT1 = 0, LT1 = 1, HT2 = 2 … Tested. */
    static int rank(Ranking r) {
        return (r.tier() - 1) * 2 + (r.high() ? 0 : 1);
    }

    /** The ranking for a mode id, or the best of all with "highest". Retired ones only if allowed. Tested. */
    static Map.Entry<String, Ranking> pick(Map<String, Ranking> rankings, String mode, boolean retiredToo) {
        if (rankings == null || rankings.isEmpty()) return null;
        if (!"highest".equalsIgnoreCase(mode)) {
            Ranking r = rankings.get(mode.toLowerCase(Locale.ROOT));
            return r == null || (r.retired() && !retiredToo) ? null : Map.entry(mode.toLowerCase(Locale.ROOT), r);
        }
        Map.Entry<String, Ranking> best = null;
        for (var e : rankings.entrySet()) {
            if (e.getValue().retired() && !retiredToo) continue;
            if (best == null || rank(e.getValue()) < rank(best.getValue())) best = e;
        }
        return best;
    }

    /** Reads the rankings MCTiers returns: {"sword": {"tier": 3, "pos": 0, "retired": false, …}, …}. Tested. */
    static Map<String, Ranking> parse(String json) {
        Map<String, Ranking> out = new LinkedHashMap<>();
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) return out;
        for (var e : root.getAsJsonObject().entrySet()) {
            if (!e.getValue().isJsonObject()) continue;
            JsonObject o = e.getValue().getAsJsonObject();
            if (!o.has("tier") || !o.has("pos")) continue;
            int tier = o.get("tier").getAsInt();
            if (tier < 1 || tier > 5) continue;
            boolean high = o.get("pos").getAsInt() == 0;
            boolean retired = o.has("retired") && o.get("retired").getAsBoolean();
            out.put(e.getKey().toLowerCase(Locale.ROOT), new Ranking(tier, high, retired));
        }
        return out;
    }

    // ---- network ----------------------------------------------------------------------------------------------

    private boolean online() { return isEnabled() && connect.get(); }

    private HttpClient client() {
        if (http == null) http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
        return http;
    }

    private HttpRequest request(String path) {
        return HttpRequest.newBuilder(URI.create(API + path)).timeout(Duration.ofSeconds(10))
                .header("User-Agent", "Cobalmoon-Client").GET().build();
    }

    /** Sends at most one waiting request per spacing interval (every tick checks). */
    private void pump() {
        if (!online()) return;
        long now = System.currentTimeMillis();
        if (!modesAsked) {
            modesAsked = true;
            fetchModes();
        }
        if (now - lastRequest < SPACING_MS) return;
        UUID id = queue.pollFirst();
        if (id == null) return;
        lastRequest = now;
        requests++;
        client().sendAsync(request("/v2/profile/" + id + "/rankings"), HttpResponse.BodyHandlers.ofString())
                .whenComplete((res, err) -> {
                    long t = System.currentTimeMillis();
                    if (err != null || res == null) {
                        failures++;
                        lastError = err == null ? "?" : err.getClass().getSimpleName();
                        cache.put(id, new Entry(Map.of(), t, true));
                    } else if (res.statusCode() == 404) {
                        cache.put(id, new Entry(Map.of(), t, false)); // not on MCTiers: no tier
                    } else if (res.statusCode() != 200) {
                        failures++;
                        lastError = "HTTP " + res.statusCode();
                        cache.put(id, new Entry(Map.of(), t, true));
                    } else {
                        try {
                            cache.put(id, new Entry(parse(res.body()), t, false));
                        } catch (RuntimeException ex) {
                            failures++;
                            lastError = "JSON";
                            cache.put(id, new Entry(Map.of(), t, true));
                        }
                    }
                });
    }

    private void fetchModes() {
        client().sendAsync(request("/v2/mode/list"), HttpResponse.BodyHandlers.ofString()).whenComplete((res, err) -> {
            if (err != null || res == null || res.statusCode() != 200) return;
            try {
                for (var e : JsonParser.parseString(res.body()).getAsJsonObject().entrySet()) {
                    JsonElement title = e.getValue().isJsonObject() ? e.getValue().getAsJsonObject().get("title") : null;
                    modeTitles.put(e.getKey(), title == null ? e.getKey() : title.getAsString());
                }
            } catch (RuntimeException ignored) {
                // the names are only for the panel
            }
        });
    }

    /** The cached rankings of a player, asking MCTiers when unknown or out of date (null while not known). */
    Map<String, Ranking> rankings(UUID id) {
        long now = System.currentTimeMillis();
        Entry e = cache.get(id);
        if (e != null && now - e.at() < (e.failed() ? FAIL_RETRY_MS : TTL_MS)) return e.failed() ? null : e.rankings();
        if (online() && id.version() == 4 && !queue.contains(id) && queue.size() < 64) queue.addLast(id);
        return e == null || e.failed() || now - e.at() >= TTL_MS ? null : e.rankings(); // out of date: show nothing
    }

    public void clearCache() {
        cache.clear();
        queue.clear();
        modesAsked = false;
    }

    public String status() {
        return dev.cobalmoon.core.ui.Tr.of("cobalmoon.tiers.status", cache.size(), requests, failures,
                lastError.isEmpty() ? "-" : lastError);
    }

    public Map<String, String> modeTitles() { return modeTitles; }

    // ---- name tags ----------------------------------------------------------------------------------------------

    private Component tag(Map.Entry<String, Ranking> e) {
        Ranking r = e.getValue();
        String text = (r.retired() ? "R" : "") + label(r);
        int color = colors.get(label(r)).get();
        return Component.literal(text).withStyle(Style.EMPTY.withColor(TextColor.fromRgb(color & 0xFFFFFF)));
    }

    /** A player's name tag with their tier(s) before it ("HT3 | Steve"), when known. */
    public static Component nameTag(Entity entity, Component tag) {
        TierTagger m = instance;
        if (tag == null || m == null || !m.isEnabled() || !(entity instanceof Player p)) return tag;
        Map<String, Ranking> rk = m.rankings(p.getUUID());
        if (rk == null || rk.isEmpty()) return tag;
        var first = pick(rk, m.primary.get(), m.showRetired.get());
        var second = m.secondaryOn.get() ? pick(rk, m.secondary.get(), m.showRetired.get()) : null;
        if (m.switchOrder.get() && second != null) {
            var t = first;
            first = second;
            second = t;
        }
        if (second != null && first != null && !m.combine.get()) second = null; // one tag: the second only stands in
        if (first == null && second == null) return tag;
        MutableComponent out = Component.empty();
        if (first != null) out.append(m.tag(first));
        if (second != null) {
            if (first != null) out.append(Component.literal(" ").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0x8291B8))));
            out.append(m.tag(second));
        }
        out.append(Component.literal(" | ").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0x8291B8))));
        return out.append(tag);
    }
}
