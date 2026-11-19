/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.configs;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.CobalmoonClient;
import dev.cobalmoon.core.module.ModuleManager;
import dev.cobalmoon.core.share.ConfigShare;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Saved configurations ("Configs"): named snapshots of every module (on/off, settings, HUD layout), kept as
 * local files next to the other Cobalmoon settings and tagged with the Minecraft version, the loader and the
 * account they were saved with. A config holds exactly what a share code holds ({@link ConfigShare}): no
 * accounts, tokens, servers or worlds; the account tag stays in the local file and never goes into a code.
 *
 * <p>Nothing here overwrites or deletes a saved config, or changes the live settings, except through an explicit
 * call (apply, save, rename, delete); imports become a new config and are only applied when asked.
 */
public final class Configs {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Gson PLAIN = new Gson();

    /** One saved config (as listed). */
    public record Entry(String id, String name, long saved, String mc, String loader, String profile, Map<String, Object> modules) {}

    /** What an import would do, shown before anything changes. */
    public record Preview(String name, String mc, String loader, boolean otherVersion, List<String> modules,
                          List<String> unknownModules, int unknownSettings, int defaultedSettings, Map<String, Object> data) {}

    private final ModuleManager manager;
    private final Path dir;
    private final String mcVersion, loader;
    private final java.util.function.Supplier<String> profile;
    private List<Entry> cache;
    private String active;
    private long dirtyCheckedAt;
    private boolean dirty;

    public Configs(ModuleManager manager, Path dir, String mcVersion, String loader, java.util.function.Supplier<String> profile) {
        this.manager = manager;
        this.dir = dir;
        this.mcVersion = mcVersion;
        this.loader = loader;
        this.profile = profile;
        this.active = readActive();
    }

    public String mcVersion() { return mcVersion; }

    public String loader() { return loader; }

    // ---- listing --------------------------------------------------------------------------------------

    /** Every saved config, newest save first. */
    public synchronized List<Entry> list() {
        if (cache == null) cache = load();
        return cache;
    }

    public synchronized String activeId() { return active; }

    public Entry find(String id) {
        if (id == null) return null;
        for (Entry e : list()) if (e.id().equals(id)) return e;
        return null;
    }

    /** True when the live settings differ from the active config (checked at most twice a second). */
    public synchronized boolean activeHasChanges() {
        long now = System.currentTimeMillis();
        if (now - dirtyCheckedAt > 500) {
            dirtyCheckedAt = now;
            Entry e = find(active);
            dirty = e != null && !same(e.modules(), current());
        }
        return dirty;
    }

    /** Modules whose live state differs from the active config (for "unsaved changes in ..."). */
    public synchronized List<String> changedModules() {
        Entry e = find(active);
        List<String> out = new ArrayList<>();
        if (e == null) return out;
        Map<String, Object> now = current();
        for (String id : now.keySet()) {
            if (!same(now.get(id), e.modules().get(id))) out.add(id);
        }
        return out;
    }

    /** The live state of every shareable module, in the share-code format. */
    @SuppressWarnings("unchecked")
    Map<String, Object> current() {
        return (Map<String, Object>) ConfigShare.collect(manager.all(), ConfigShare.Scope.ALL, ConfigShare.NOT_SHARED).get("modules");
    }

    static boolean same(Object a, Object b) {
        return same(PLAIN.toJsonTree(a), PLAIN.toJsonTree(b));
    }

    /**
     * Deep comparison where numbers count as equal within 1e-4: a value saved as 0.8999999761 and read back as
     * 0.9 is the same setting, not an "unsaved change".
     */
    static boolean same(JsonElement x, JsonElement y) {
        if (x == null || x.isJsonNull()) return y == null || y.isJsonNull();
        if (y == null || y.isJsonNull()) return false;
        if (x.isJsonPrimitive() && y.isJsonPrimitive()) {
            var p = x.getAsJsonPrimitive();
            var q = y.getAsJsonPrimitive();
            if (p.isNumber() && q.isNumber()) return Math.abs(p.getAsDouble() - q.getAsDouble()) < 1e-4;
            return p.equals(q);
        }
        if (x.isJsonObject() && y.isJsonObject()) {
            var o = x.getAsJsonObject();
            var r = y.getAsJsonObject();
            if (!o.keySet().equals(r.keySet())) return false;
            for (String k : o.keySet()) if (!same(o.get(k), r.get(k))) return false;
            return true;
        }
        if (x.isJsonArray() && y.isJsonArray()) {
            var o = x.getAsJsonArray();
            var r = y.getAsJsonArray();
            if (o.size() != r.size()) return false;
            for (int i = 0; i < o.size(); i++) if (!same(o.get(i), r.get(i))) return false;
            return true;
        }
        return false;
    }

    // ---- actions (each one explicit) ------------------------------------------------------------------

    /** Saves the live settings as a new config and makes it the active one. */
    public synchronized Entry create(String name) throws IOException {
        Entry e = new Entry(newId(), clean(name), System.currentTimeMillis(), mcVersion, loader, profile.get(), current());
        write(e);
        setActive(e.id());
        return e;
    }

    /** Overwrites a config with the live settings (the "save changes" button). */
    public synchronized void saveCurrent(String id) throws IOException {
        Entry old = require(id);
        write(new Entry(old.id(), old.name(), System.currentTimeMillis(), mcVersion, loader, profile.get(), current()));
        dirtyCheckedAt = 0;
    }

    /**
     * Restores a config: every module it has gets exactly its values; a setting it lacks (an older or other
     * version) and a module it does not mention go back to their defaults. Then it becomes the active one.
     */
    public synchronized void apply(String id) throws IOException {
        Entry e = require(id);
        applyModules(e.modules());
        setActive(id);
        dirtyCheckedAt = 0;
    }

    void applyModules(Map<String, Object> mods) {
        for (Module m : manager.all()) {
            if (ConfigShare.NOT_SHARED.contains(m.id())) continue;
            for (Setting<?> s : m.settings()) s.reset();
            for (HudElement el : m.hudElements()) el.resetLayout();
            Object state = mods.get(m.id());
            if (state instanceof Map<?, ?> map) {
                manager.importState(m, map);
                if (!(map.get("enabled") instanceof Boolean)) m.setEnabled(m.enabledByDefault());
            } else {
                m.setEnabled(m.enabledByDefault());
                manager.markDirty(m);
            }
        }
    }

    public synchronized void rename(String id, String name) throws IOException {
        Entry e = require(id);
        write(new Entry(e.id(), clean(name), e.saved(), e.mc(), e.loader(), e.profile(), e.modules()));
    }

    public synchronized Entry duplicate(String id, String copySuffix) throws IOException {
        Entry e = require(id);
        Entry copy = new Entry(newId(), clean(e.name() + " " + copySuffix), System.currentTimeMillis(), e.mc(), e.loader(), e.profile(), e.modules());
        write(copy);
        return copy;
    }

    /** Deletes a config file (the UI asks first). Deleting the active one leaves the live settings as they are. */
    public synchronized void delete(String id) throws IOException {
        require(id);
        Files.deleteIfExists(file(id));
        if (id.equals(active)) setActive(null);
        cache = null;
    }

    // ---- sharing --------------------------------------------------------------------------------------

    /** A share code of a config: module settings, plus its name and the version it was made on. */
    public String export(String id) {
        Entry e = require(id);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("v", 1);
        root.put("scope", ConfigShare.Scope.ALL.name());
        root.put("name", e.name());
        root.put("mc", e.mc());
        root.put("loader", e.loader());
        root.put("modules", e.modules());
        return ConfigShare.encode(root);
    }

    /**
     * Reads a code and says what it would do, changing nothing. Throws {@link IllegalArgumentException} with a
     * readable reason if it is not a valid code. The code is only data: it is parsed, never run.
     */
    public Preview preview(String code) {
        Map<String, Object> data = ConfigShare.decode(code);
        Map<?, ?> mods = (Map<?, ?>) data.get("modules");
        List<String> known = new ArrayList<>(), unknown = new ArrayList<>();
        int unknownSettings = 0, defaulted = 0;
        for (Module m : manager.all()) {
            if (ConfigShare.NOT_SHARED.contains(m.id())) continue;
            if (!(mods.get(m.id()) instanceof Map<?, ?> state)) continue;
            known.add(m.id());
            Map<?, ?> settings = state.get("settings") instanceof Map<?, ?> s ? s : Map.of();
            for (Setting<?> s : m.settings()) {
                if (s.toJson() != null && !settings.containsKey(s.key())) defaulted++;
            }
            Set<String> here = new java.util.HashSet<>();
            for (Setting<?> s : m.settings()) here.add(s.key());
            for (Object k : settings.keySet()) if (!here.contains(String.valueOf(k))) unknownSettings++;
        }
        for (Object k : mods.keySet()) {
            String id = String.valueOf(k);
            if (ConfigShare.NOT_SHARED.contains(id)) continue;
            if (manager.get(id).isEmpty()) unknown.add(id);
        }
        String mc = data.get("mc") instanceof String s ? s : "?";
        String ld = data.get("loader") instanceof String s ? s : "?";
        String name = data.get("name") instanceof String s && !s.isBlank() ? clean(s) : "Import";
        boolean other = !mc.equals(mcVersion) || !ld.equalsIgnoreCase(loader);
        return new Preview(name, mc, ld, other, known, unknown, unknownSettings, defaulted, data);
    }

    /** Stores a previewed import as a new config (not applied). Modules this version lacks are dropped. */
    public synchronized Entry importAsNew(Preview p) throws IOException {
        Map<?, ?> mods = (Map<?, ?>) p.data().get("modules");
        Map<String, Object> kept = new LinkedHashMap<>();
        for (Object k : mods.keySet()) {
            String id = String.valueOf(k);
            if (ConfigShare.NOT_SHARED.contains(id) || manager.get(id).isEmpty()) continue;
            kept.put(id, mods.get(k));
        }
        Entry e = new Entry(newId(), p.name(), System.currentTimeMillis(), p.mc(), p.loader(), profile.get(), kept);
        write(e);
        return e;
    }

    // ---- files ----------------------------------------------------------------------------------------

    private Entry require(String id) {
        Entry e = find(id);
        if (e == null) throw new IllegalArgumentException("no such config: " + id);
        return e;
    }

    private Path file(String id) { return dir.resolve(id + ".json"); }

    private String newId() {
        String base = "config-" + Long.toString(System.currentTimeMillis(), 36);
        String id = base;
        for (int i = 2; Files.exists(file(id)); i++) id = base + "-" + i;
        return id;
    }

    static String clean(String name) {
        String n = name == null ? "" : name.replaceAll("\\p{Cntrl}", "").trim();
        if (n.isEmpty()) n = "Config";
        return n.length() > 32 ? n.substring(0, 32) : n;
    }

    private void write(Entry e) throws IOException {
        Files.createDirectories(dir);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("v", 1);
        root.put("name", e.name());
        root.put("saved", e.saved());
        root.put("mc", e.mc());
        root.put("loader", e.loader());
        root.put("profile", e.profile()); // local only: never part of a share code
        root.put("modules", e.modules());
        Path tmp = dir.resolve("_" + e.id() + ".tmp"); // "_" files are never listed
        Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
        Files.move(tmp, file(e.id()), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        cache = null;
    }

    private List<Entry> load() {
        List<Entry> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".json") && !p.getFileName().toString().startsWith("_")).toList()) {
                try {
                    Map<String, Object> m = PLAIN.fromJson(Files.readString(f, StandardCharsets.UTF_8), new TypeToken<LinkedHashMap<String, Object>>() {}.getType());
                    if (m == null || !(m.get("modules") instanceof Map<?, ?> mods)) continue;
                    String id = f.getFileName().toString().replaceFirst("\\.json$", "");
                    @SuppressWarnings("unchecked") Map<String, Object> modules = (Map<String, Object>) mods;
                    out.add(new Entry(id, clean(String.valueOf(m.getOrDefault("name", id))),
                            m.get("saved") instanceof Number n ? n.longValue() : 0L,
                            String.valueOf(m.getOrDefault("mc", "?")), String.valueOf(m.getOrDefault("loader", "?")),
                            String.valueOf(m.getOrDefault("profile", "")), modules));
                } catch (IOException | JsonParseException | ClassCastException ex) {
                    CobalmoonClient.LOG.warn("Skipping unreadable config {}", f.getFileName(), ex);
                }
            }
        } catch (IOException e) {
            CobalmoonClient.LOG.warn("Could not list configs", e);
        }
        out.sort(Comparator.comparingLong(Entry::saved).reversed());
        return out;
    }

    private String readActive() {
        try {
            Path f = dir.resolve("_active.json");
            if (!Files.exists(f)) return null;
            Map<?, ?> m = PLAIN.fromJson(Files.readString(f, StandardCharsets.UTF_8), Map.class);
            return m != null && m.get("active") instanceof String s ? s : null;
        } catch (IOException | JsonParseException e) {
            return null;
        }
    }

    private void setActive(String id) throws IOException {
        active = id;
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("_active.json"), PLAIN.toJson(id == null ? Map.of() : Map.of("active", id)), StandardCharsets.UTF_8);
    }

    /** Short date for the list ("19 nov 2026, 15:40"). */
    public static String date(long millis, Locale locale) {
        if (millis <= 0) return "-";
        return java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", locale)
                .format(java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()));
    }
}
