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
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Profiles (the menu's "Profiles" page, formerly "Configs"): named sets of every module (on/off, settings, HUD layout)
 * plus the menu preferences and theme, kept as local files next to the other Cobalmoon settings.
 *
 * <ul>
 *   <li><b>Default</b> is the base. On the first start with profiles it is made from the settings you already had,
 *   so nothing changes.</li>
 *   <li><b>Mode profiles</b> (Classic, NoDebuff, BedWars...) start from {@link ProfileTemplates}: Default plus a few
 *   differences. Until one is saved it has no file and follows Default; once saved it is a full, independent copy.
 *   Reset drops its own file and it is the template again.</li>
 *   <li><b>Your own profiles</b> are full copies; they remember how they started, for Reset.</li>
 * </ul>
 * Default and the mode profiles are protected: they can be renamed, edited and reset, never deleted.
 *
 * <p>Switching applies a profile in place: every module it has gets exactly its values, settings it lacks (newer than
 * the profile) take their defaults, and nothing else is written. Other profiles never change. "Unsaved changes" are
 * the differences from the moment the active profile was applied or saved.
 *
 * <p>Files (format {@value #FORMAT}, older ones are read and upgraded when written): {@code configs/<id>.json}, the
 * state (active, previous, startup, favourites) in {@code configs/_state.json}, the last applied state in
 * {@code configs/_baseline.json}; every write goes to a temporary file first and is then moved in place, so a crash
 * while saving never leaves half a file. Exported files go to {@code profile-files/} and hold no account name.
 */
public final class Configs {
    public static final int FORMAT = 2;
    public static final String FILE_FORMAT = "cobalmoon-profile";
    public static final String DEFAULT_ID = "default";
    public static final String MODE_PREFIX = "mode-";
    /** Startup choice: keep whatever was in use when the game closed. */
    public static final String LAST_USED = "";
    static final long MAX_FILE_BYTES = 4L * 1024 * 1024;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Gson PLAIN = new Gson();
    private static final Type MAP = new TypeToken<LinkedHashMap<String, Object>>() {}.getType();

    /**
     * One profile. {@code template} is {@link #DEFAULT_ID} for Default, a {@link ProfileTemplates} id for a mode, null
     * for your own. {@code stored} is false for a mode that was never saved (it follows Default). {@code initial} is
     * what your own profile started as (null when unknown).
     */
    public record Entry(String id, String name, long saved, String mc, String loader, String profile, Map<String, Object> modules,
                        Map<String, Object> ui, String template, boolean stored, Map<String, Object> initial) {
        public boolean builtin() { return template != null; }

        public boolean isDefault() { return DEFAULT_ID.equals(id); }
    }

    /** What an import would do, shown before anything changes. */
    public record Preview(String name, String mc, String loader, boolean otherVersion, List<String> modules,
                          List<String> unknownModules, int unknownSettings, int defaultedSettings, Map<String, Object> data) {}

    /** The menu preferences and theme, which a profile also carries. */
    public interface UiState {
        Map<String, Object> snapshot();

        void apply(Map<?, ?> state);

        /** The state with everything at its default (for resetting Default). */
        Map<String, Object> defaults();

        UiState NONE = new UiState() {
            @Override public Map<String, Object> snapshot() { return new LinkedHashMap<>(); }
            @Override public void apply(Map<?, ?> state) {}
            @Override public Map<String, Object> defaults() { return new LinkedHashMap<>(); }
        };
    }

    private final ModuleManager manager;
    private final Path dir;
    private final String mcVersion, loader;
    private final Supplier<String> profile;
    private final UiState ui;
    private final Function<String, String> tr;
    private List<Entry> stored;
    private List<Entry> builtinCache;
    private String builtinCacheLang;
    private boolean initialized;
    private String active, previous, startup = LAST_USED;
    private final Set<String> favorites = new LinkedHashSet<>();
    /** Built-in profiles the player renamed (the others show their name in the current language). */
    private final Set<String> renamedIds = new java.util.HashSet<>();
    private final Map<String, Object> stateExtra = new LinkedHashMap<>();
    private Map<String, Object> baseline;
    private long dirtyCheckedAt;
    private boolean dirty;

    public Configs(ModuleManager manager, Path dir, String mcVersion, String loader, Supplier<String> profile) {
        this(manager, dir, mcVersion, loader, profile, UiState.NONE, k -> k);
    }

    public Configs(ModuleManager manager, Path dir, String mcVersion, String loader, Supplier<String> profile,
                   UiState ui, Function<String, String> translate) {
        this.manager = manager;
        this.dir = dir;
        this.mcVersion = mcVersion;
        this.loader = loader;
        this.profile = profile;
        this.ui = ui;
        this.tr = translate;
    }

    public String mcVersion() { return mcVersion; }

    public String loader() { return loader; }

    // ---- start-up and migration -----------------------------------------------------------------------

    /**
     * Reads the profiles and, the first time, makes Default from the current settings (nothing live changes). Call
     * once every module is registered; any other call does it on first use.
     */
    public synchronized void init() {
        if (initialized) return;
        initialized = true;
        readState();
        reload();
        if (findStored(DEFAULT_ID) == null) {
            try {
                write(new Entry(DEFAULT_ID, tr.apply("cobalmoon.profile.default"), System.currentTimeMillis(), mcVersion, loader,
                        profile.get(), current(), ui.snapshot(), DEFAULT_ID, true, null), false);
                CobalmoonClient.LOG.info("Profiles: made 'Default' from the current settings");
            } catch (IOException e) {
                CobalmoonClient.LOG.warn("Could not create the Default profile", e);
            }
        }
        if (active == null || find(active) == null) active = DEFAULT_ID;
        if (previous != null && find(previous) == null) previous = null;
        if (!startup.isEmpty() && find(startup) == null) startup = LAST_USED;
        favorites.removeIf(id -> find(id) == null);
        baseline = readJson(dir.resolve("_baseline.json"));
        if (baseline == null || !(baseline.get("modules") instanceof Map)) {
            Entry e = find(active);
            baseline = e != null ? all(e.modules(), e.ui()) : currentAll();
        }
        try {
            writeState();
        } catch (IOException e) {
            CobalmoonClient.LOG.warn("Could not save the profile state", e);
        }
    }

    private void ensure() {
        if (!initialized) init();
    }

    /** Applies the profile chosen to load at start, if any (call when the game is ready). Returns its id or null. */
    public synchronized String applyStartup() throws IOException {
        ensure();
        if (startup.isEmpty() || find(startup) == null) return null;
        apply(startup);
        return startup;
    }

    // ---- listing --------------------------------------------------------------------------------------

    /** Default, then every mode, then your own profiles (newest save first). */
    public synchronized List<Entry> list() {
        ensure();
        List<Entry> out = new ArrayList<>(builtins());
        out.addAll(custom());
        return out;
    }

    /** Re-reads the files; the built-in list is rebuilt on its next use. */
    private void reload() {
        stored = load();
        builtinCache = null;
    }

    /**
     * Default and the mode profiles, in their fixed order. Kept until a profile file is written: the modes not saved
     * yet are Default plus their template, a copy of a whole configuration each, far too slow to rebuild every frame.
     */
    public synchronized List<Entry> builtins() {
        ensure();
        String lang = tr.apply("cobalmoon.profile.default"); // names follow the game's language
        if (builtinCache != null && lang.equals(builtinCacheLang)) return builtinCache;
        List<Entry> out = new ArrayList<>();
        Entry def = findStored(DEFAULT_ID);
        out.add(def != null ? named(def) : virtualDefault());
        for (ProfileTemplates.Template t : ProfileTemplates.ALL) {
            Entry s = findStored(t.profileId());
            out.add(s != null ? named(s) : virtual(t));
        }
        out = java.util.Collections.unmodifiableList(out);
        if (def != null) { // before Default exists the modes follow the live settings: nothing to keep
            builtinCache = out;
            builtinCacheLang = lang;
        }
        return out;
    }

    /** The profiles you made, imported or duplicated, newest save first. */
    public synchronized List<Entry> custom() {
        ensure();
        List<Entry> out = new ArrayList<>();
        for (Entry e : stored) if (!e.builtin()) out.add(e);
        out.sort(Comparator.comparingLong(Entry::saved).reversed());
        return out;
    }

    public synchronized String activeId() {
        ensure();
        return active;
    }

    /** The profile used before the active one (for "back"), or null. */
    public synchronized String previousId() {
        ensure();
        return previous != null && find(previous) != null ? previous : null;
    }

    /** The profile loaded when the game starts, or {@link #LAST_USED}. */
    public synchronized String startupId() {
        ensure();
        return startup;
    }

    public synchronized void setStartup(String id) throws IOException {
        ensure();
        startup = id == null || find(id) == null ? LAST_USED : id;
        writeState();
    }

    public synchronized boolean isFavorite(String id) {
        ensure();
        return favorites.contains(id);
    }

    public synchronized boolean toggleFavorite(String id) throws IOException {
        require(id);
        boolean now = !favorites.remove(id);
        if (now) favorites.add(id);
        writeState();
        return now;
    }

    public Entry find(String id) {
        if (id == null) return null;
        for (Entry e : list()) if (e.id().equals(id)) return e;
        return null;
    }

    /** Default and the mode profiles cannot be deleted. */
    public static boolean isProtected(String id) {
        return DEFAULT_ID.equals(id) || ProfileTemplates.ofProfile(id) != null;
    }

    private Entry findStored(String id) {
        for (Entry e : stored) if (e.id().equals(id)) return e;
        return null;
    }

    private Entry named(Entry e) {
        if (renamedIds.contains(e.id())) return e;
        return new Entry(e.id(), builtinName(e.id()), e.saved(), e.mc(), e.loader(), e.profile(), e.modules(), e.ui(), e.template(),
                e.stored(), e.initial());
    }

    private Entry virtualDefault() {
        return new Entry(DEFAULT_ID, tr.apply("cobalmoon.profile.default"), 0L, mcVersion, loader, "", current(), ui.snapshot(),
                DEFAULT_ID, false, null);
    }

    private Entry virtual(ProfileTemplates.Template t) {
        Entry def = findStored(DEFAULT_ID);
        Map<String, Object> base = def != null ? def.modules() : current();
        Map<String, Object> baseUi = def != null ? def.ui() : ui.snapshot();
        return new Entry(t.profileId(), tr.apply(t.nameKey()), 0L, mcVersion, loader, "", ProfileTemplates.over(base, t),
                copy(baseUi), t.id(), false, null);
    }

    // ---- unsaved changes ------------------------------------------------------------------------------

    /** True when the live settings differ from the active profile as applied or saved (checked at most twice a second). */
    public synchronized boolean activeHasChanges() {
        ensure();
        long now = System.currentTimeMillis();
        if (now - dirtyCheckedAt > 500) {
            dirtyCheckedAt = now;
            dirty = !same(baseline, currentAll());
        }
        return dirty;
    }

    /** Like {@link #activeHasChanges()}, checked right now. */
    public synchronized boolean hasChangesNow() {
        dirtyCheckedAt = 0;
        return activeHasChanges();
    }

    /** Modules whose live state differs from the active profile (for "unsaved changes in ..."). */
    public synchronized List<String> changedModules() {
        ensure();
        List<String> out = new ArrayList<>();
        Map<?, ?> base = baseline.get("modules") instanceof Map<?, ?> m ? m : Map.of();
        Map<String, Object> now = current();
        for (String id : now.keySet()) if (!same(now.get(id), base.get(id))) out.add(id);
        return out;
    }

    /** The live state of every module that belongs in a profile, in the share-code format. */
    @SuppressWarnings("unchecked")
    Map<String, Object> current() {
        return (Map<String, Object>) ConfigShare.collect(manager.all(), ConfigShare.Scope.ALL, ConfigShare.NOT_SHARED).get("modules");
    }

    private Map<String, Object> currentAll() {
        return all(current(), ui.snapshot());
    }

    private static Map<String, Object> all(Map<String, Object> modules, Map<String, Object> uiState) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("modules", modules);
        m.put("ui", uiState == null ? new LinkedHashMap<>() : uiState);
        return m;
    }

    private void rebase() throws IOException {
        baseline = currentAll();
        dirtyCheckedAt = 0;
        writeFile(dir.resolve("_baseline.json"), PLAIN.toJson(baseline));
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

    /** Saves the live settings as a new profile of your own and makes it the active one. */
    public synchronized Entry create(String name) throws IOException {
        ensure();
        Map<String, Object> mods = current(), uiNow = ui.snapshot();
        Entry e = new Entry(newId(), clean(name), System.currentTimeMillis(), mcVersion, loader, profile.get(), mods, uiNow,
                null, true, all(copy(mods), copy(uiNow)));
        write(e, false);
        switchMark(e.id());
        rebase();
        return e;
    }

    /**
     * Writes the live settings into a profile (the "save" button, shown for the active one). Data this version does
     * not know (modules not installed, settings from a newer version) is kept.
     */
    public synchronized void saveCurrent(String id) throws IOException {
        Entry old = require(id);
        Map<String, Object> mods = keepUnknown(old.modules(), current());
        write(new Entry(old.id(), old.name(), System.currentTimeMillis(), mcVersion, loader, profile.get(), mods, ui.snapshot(),
                old.template(), true, old.initial()), renamed(old));
        if (id.equals(active)) rebase();
    }

    /**
     * Switches to a profile: every module it has gets exactly its values; a setting it lacks (an older or other
     * version) and a module it does not mention go back to their defaults. The menu preferences and theme it carries
     * are applied too. The profile you leave keeps what it had saved.
     */
    public synchronized Entry apply(String id) throws IOException {
        Entry e = require(id);
        applyModules(e.modules());
        if (e.ui() != null && !e.ui().isEmpty()) ui.apply(e.ui());
        switchMark(id);
        rebase();
        return e;
    }

    /** Goes back to the profile used before (and that one becomes "previous"). Returns it, or null if none. */
    public synchronized Entry back() throws IOException {
        String p = previousId();
        return p == null ? null : apply(p);
    }

    private void switchMark(String id) throws IOException {
        if (!id.equals(active)) previous = active;
        active = id;
        writeState();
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
        write(new Entry(e.id(), clean(name), e.stored() ? e.saved() : System.currentTimeMillis(), e.mc(), e.loader(),
                e.profile(), e.modules(), e.ui(), e.template(), true, e.initial()), e.builtin());
    }

    /** An independent copy (your own profile, not active). */
    public synchronized Entry duplicate(String id, String copySuffix) throws IOException {
        Entry e = require(id);
        Map<String, Object> mods = copy(e.modules()), uiCopy = copy(e.ui());
        Entry copy = new Entry(newId(), clean(e.name() + " " + copySuffix), System.currentTimeMillis(), e.mc(), e.loader(),
                profile.get(), mods, uiCopy, null, true, all(copy(mods), copy(uiCopy)));
        write(copy, false);
        return copy;
    }

    /** Whether Reset can do anything: always for Default and modes, for your own when it knows how it started. */
    public synchronized boolean canReset(String id) {
        Entry e = find(id);
        if (e == null) return false;
        if (e.builtin()) return e.isDefault() || e.stored();
        return e.initial() != null && e.initial().get("modules") instanceof Map;
    }

    /**
     * Puts a profile back as it started: a mode becomes its template again (over the current Default), Default gets
     * every setting at its default, your own profile goes back to how it was created. If it is the active profile the
     * live settings follow; other profiles never change.
     */
    @SuppressWarnings("unchecked")
    public synchronized void reset(String id) throws IOException {
        Entry e = require(id);
        if (e.isDefault()) {
            Map<String, Object> factory = new LinkedHashMap<>();
            for (Module m : manager.all()) {
                if (!ConfigShare.NOT_SHARED.contains(m.id())) factory.put(m.id(), new LinkedHashMap<>(Map.of("enabled", m.enabledByDefault())));
            }
            write(new Entry(DEFAULT_ID, e.name(), System.currentTimeMillis(), mcVersion, loader, profile.get(), factory, ui.defaults(),
                    DEFAULT_ID, true, null), renamed(e));
        } else if (e.builtin()) {
            Files.deleteIfExists(file(id));
            reload();
        } else {
            if (!canReset(id)) throw new IllegalStateException("this profile does not know how it started");
            Map<String, Object> mods = copy((Map<String, Object>) e.initial().get("modules"));
            Map<String, Object> uiStart = e.initial().get("ui") instanceof Map<?, ?> u ? copy((Map<String, Object>) u) : copy(e.ui());
            write(new Entry(e.id(), e.name(), System.currentTimeMillis(), e.mc(), e.loader(), e.profile(), mods, uiStart, null, true,
                    e.initial()), false);
        }
        if (id.equals(active)) {
            String prev = previous;
            apply(id);
            previous = prev;
            writeState();
        }
    }

    /** Deletes one of your own profiles (the menu asks first). Default and the modes are protected. */
    public synchronized void delete(String id) throws IOException {
        require(id);
        if (isProtected(id)) throw new IllegalStateException("Default and the mode profiles cannot be deleted");
        Files.deleteIfExists(file(id));
        reload();
        favorites.remove(id);
        if (id.equals(startup)) startup = LAST_USED;
        if (id.equals(previous)) previous = null;
        if (id.equals(active)) {
            // the live settings stay as they are; they now show as unsaved changes over Default
            active = DEFAULT_ID;
            Entry def = find(DEFAULT_ID);
            baseline = all(def.modules(), def.ui());
            writeFile(dir.resolve("_baseline.json"), PLAIN.toJson(baseline));
            dirtyCheckedAt = 0;
        }
        writeState();
    }

    // ---- sharing: codes -------------------------------------------------------------------------------

    /** A share code of a profile: module settings, plus its name and the version it was made on. */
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
        return previewData(ConfigShare.decode(code));
    }

    // ---- sharing: files -------------------------------------------------------------------------------

    /** Where exported profile files go and importable ones are looked for. */
    public Path filesDir() {
        return dir.resolveSibling("profile-files");
    }

    /**
     * Writes a profile to {@code profile-files/<name>.json} (a new file; nothing is overwritten). Holds the modules,
     * menu preferences and theme, never the account name, and private chat macros are left out.
     */
    public synchronized Path exportFile(String id) throws IOException {
        Entry e = require(id);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("format", FILE_FORMAT);
        root.put("v", FORMAT);
        root.put("name", e.name());
        root.put("mc", e.mc());
        root.put("loader", e.loader());
        if (e.template() != null && !e.isDefault()) root.put("template", e.template());
        root.put("modules", e.modules());
        root.put("ui", e.ui());
        root = dev.cobalmoon.core.modules.ChatMacros.stripPrivate(root);
        Path out = filesDir();
        Files.createDirectories(out);
        String base = slug(e.name());
        Path f = out.resolve(base + ".json");
        for (int i = 2; Files.exists(f); i++) f = out.resolve(base + "-" + i + ".json");
        writeFile(f, GSON.toJson(root));
        return f;
    }

    /** The {@code .json} files in {@link #filesDir()}, newest first. */
    public List<Path> importableFiles() {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(filesDir())) return out;
        try (Stream<Path> s = Files.list(filesDir())) {
            s.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json")).forEach(out::add);
        } catch (IOException e) {
            CobalmoonClient.LOG.warn("Could not list profile files", e);
        }
        out.sort(Comparator.comparingLong((Path p) -> {
            try {
                return Files.getLastModifiedTime(p).toMillis();
            } catch (IOException e) {
                return 0L;
            }
        }).reversed());
        return out;
    }

    /**
     * Reads a profile file and says what importing it would do, changing nothing. Damaged, oversized, unrelated or
     * newer-format files are refused with a readable reason ({@link IllegalArgumentException}).
     */
    public Preview previewFile(Path f) {
        String text;
        try {
            if (Files.size(f) > MAX_FILE_BYTES) throw new IllegalArgumentException("file too large");
            text = Files.readString(f, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalArgumentException("cannot read the file");
        }
        Map<String, Object> data;
        try {
            data = PLAIN.fromJson(text, MAP);
        } catch (JsonParseException | ClassCastException e) {
            throw new IllegalArgumentException("not valid JSON");
        }
        if (data == null) throw new IllegalArgumentException("empty file");
        Object format = data.get("format");
        int v = data.get("v") instanceof Number n ? n.intValue() : -1;
        if (format != null && !FILE_FORMAT.equals(format)) throw new IllegalArgumentException("not a Cobalmoon profile");
        if (format == null && v != 1) throw new IllegalArgumentException("not a Cobalmoon profile");
        if (v < 1) throw new IllegalArgumentException("no format version");
        if (v > FORMAT) throw new IllegalArgumentException("made by a newer Cobalmoon (format " + v + ")");
        return previewData(data);
    }

    /** Checks the shape of imported data: modules is an object of objects with the right kinds of parts. */
    static Map<String, Object> validate(Map<String, Object> data) {
        if (!(data.get("modules") instanceof Map<?, ?> mods)) throw new IllegalArgumentException("no module data");
        if (mods.isEmpty()) throw new IllegalArgumentException("no modules");
        for (var e : mods.entrySet()) {
            String id = String.valueOf(e.getKey());
            if (!(e.getValue() instanceof Map<?, ?> state)) throw new IllegalArgumentException("module '" + id + "' is not an object");
            if (state.containsKey("enabled") && !(state.get("enabled") instanceof Boolean)) throw new IllegalArgumentException("module '" + id + "': bad 'enabled'");
            if (state.containsKey("settings") && !(state.get("settings") instanceof Map)) throw new IllegalArgumentException("module '" + id + "': bad 'settings'");
            if (state.containsKey("hud") && !(state.get("hud") instanceof Map)) throw new IllegalArgumentException("module '" + id + "': bad 'hud'");
        }
        if (data.containsKey("ui") && !(data.get("ui") instanceof Map)) throw new IllegalArgumentException("bad 'ui'");
        if (data.containsKey("name") && !(data.get("name") instanceof String)) throw new IllegalArgumentException("bad 'name'");
        return data;
    }

    /** Says what importing already-parsed data would do (checked first; see {@link #validate}). */
    public Preview previewData(Map<String, Object> data) {
        validate(data);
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

    /** Stores a previewed import as a new profile of your own (not applied). Modules this version lacks are dropped. */
    @SuppressWarnings("unchecked")
    public synchronized Entry importAsNew(Preview p) throws IOException {
        ensure();
        Map<?, ?> mods = (Map<?, ?>) p.data().get("modules");
        Map<String, Object> kept = new LinkedHashMap<>();
        for (Object k : mods.keySet()) {
            String id = String.valueOf(k);
            if (ConfigShare.NOT_SHARED.contains(id) || manager.get(id).isEmpty()) continue;
            kept.put(id, mods.get(k));
        }
        Map<String, Object> uiData = p.data().get("ui") instanceof Map<?, ?> u ? copy((Map<String, Object>) u) : new LinkedHashMap<>();
        Entry e = new Entry(newId(), p.name(), System.currentTimeMillis(), p.mc(), p.loader(), profile.get(), kept, uiData, null, true,
                all(copy(kept), copy(uiData)));
        write(e, false);
        return e;
    }

    // ---- files ----------------------------------------------------------------------------------------

    private Entry require(String id) {
        Entry e = find(id);
        if (e == null) throw new IllegalArgumentException("no such profile: " + id);
        return e;
    }

    private Path file(String id) { return dir.resolve(id + ".json"); }

    private String newId() {
        String base = "config-" + Long.toString(System.currentTimeMillis(), 36);
        String id = base;
        for (int i = 2; Files.exists(file(id)) || findStored(id) != null; i++) id = base + "-" + i;
        return id;
    }

    static String clean(String name) {
        String n = name == null ? "" : name.replaceAll("\\p{Cntrl}", "").trim();
        if (n.isEmpty()) n = "Profile";
        return n.length() > 32 ? n.substring(0, 32) : n;
    }

    /** A safe file name from a profile name. */
    static String slug(String name) {
        String s = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (s.isEmpty()) s = "profile";
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    private boolean renamed(Entry e) {
        return renamedIds.contains(e.id());
    }

    private String builtinName(String id) {
        if (DEFAULT_ID.equals(id)) return tr.apply("cobalmoon.profile.default");
        ProfileTemplates.Template t = ProfileTemplates.ofProfile(id);
        return t == null ? id : tr.apply(t.nameKey());
    }

    /** A deep copy of JSON-like data. */
    @SuppressWarnings("unchecked")
    static Map<String, Object> copy(Map<String, Object> m) {
        if (m == null) return new LinkedHashMap<>();
        Map<String, Object> c = PLAIN.fromJson(PLAIN.toJson(m), MAP);
        return c == null ? new LinkedHashMap<>() : c;
    }

    /**
     * The live modules, plus what the old data has that this version cannot know: modules that are not installed and
     * settings this version does not have. A setting the module has always takes its live value.
     */
    @SuppressWarnings("unchecked")
    Map<String, Object> keepUnknown(Map<String, Object> old, Map<String, Object> now) {
        Map<String, Object> out = new LinkedHashMap<>(now);
        for (var e : old.entrySet()) {
            String id = e.getKey();
            var module = manager.get(id);
            if (module.isEmpty()) {
                if (!ConfigShare.NOT_SHARED.contains(id)) out.put(id, e.getValue());
                continue;
            }
            if (!(e.getValue() instanceof Map<?, ?> oldState) || !(oldState.get("settings") instanceof Map<?, ?> oldSettings)) continue;
            if (!(out.get(id) instanceof Map<?, ?> nowState)) continue;
            Set<String> known = new java.util.HashSet<>();
            for (Setting<?> s : module.get().settings()) known.add(s.key());
            Map<String, Object> state = new LinkedHashMap<>((Map<String, Object>) nowState);
            Map<String, Object> settings = state.get("settings") instanceof Map<?, ?> s ? new LinkedHashMap<>((Map<String, Object>) s) : new LinkedHashMap<>();
            for (var se : oldSettings.entrySet()) {
                String k = String.valueOf(se.getKey());
                if (!known.contains(k)) settings.put(k, se.getValue());
            }
            state.put("settings", settings);
            out.put(id, state);
        }
        return out;
    }

    private void write(Entry e, boolean keepName) throws IOException {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("format", FILE_FORMAT);
        root.put("v", FORMAT);
        root.put("name", e.name());
        if (e.builtin()) {
            root.put("template", e.template());
            root.put("renamed", keepName);
        }
        root.put("saved", e.saved());
        root.put("mc", e.mc());
        root.put("loader", e.loader());
        root.put("profile", e.profile()); // local only: never part of a code or an exported file
        root.put("modules", e.modules());
        root.put("ui", e.ui() == null ? new LinkedHashMap<>() : e.ui());
        if (e.initial() != null) root.put("initial", e.initial());
        writeFile(file(e.id()), GSON.toJson(root));
        reload();
    }

    /** Temp file, then moved over the old one, so a crash mid-write never leaves a broken profile. */
    private void writeFile(Path f, String text) throws IOException {
        Files.createDirectories(f.getParent());
        Path tmp = f.resolveSibling("_" + f.getFileName() + ".tmp"); // "_" files are never listed
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicUnsupported) {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @SuppressWarnings("unchecked")
    private List<Entry> load() {
        List<Entry> out = new ArrayList<>();
        renamedIds.clear();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".json") && !p.getFileName().toString().startsWith("_")).toList()) {
                try {
                    Map<String, Object> m = PLAIN.fromJson(Files.readString(f, StandardCharsets.UTF_8), MAP);
                    if (m == null || !(m.get("modules") instanceof Map<?, ?> mods)) continue;
                    int v = m.get("v") instanceof Number n ? n.intValue() : 1;
                    if (v > FORMAT) {
                        CobalmoonClient.LOG.warn("Profile {} was saved by a newer Cobalmoon (format {}); it is left untouched", f.getFileName(), v);
                        continue;
                    }
                    String id = f.getFileName().toString().replaceFirst("\\.json$", "");
                    String template = DEFAULT_ID.equals(id) ? DEFAULT_ID : ProfileTemplates.ofProfile(id) != null ? ProfileTemplates.ofProfile(id).id() : null;
                    if (template != null && Boolean.TRUE.equals(m.get("renamed"))) renamedIds.add(id);
                    String name = clean(String.valueOf(m.getOrDefault("name", id)));
                    Map<String, Object> uiState = m.get("ui") instanceof Map<?, ?> u ? (Map<String, Object>) u : new LinkedHashMap<>();
                    Map<String, Object> initial = m.get("initial") instanceof Map<?, ?> i ? (Map<String, Object>) i : null;
                    // a config saved before profiles (format 1): it starts from what it holds now
                    if (initial == null && template == null) initial = all(copy((Map<String, Object>) mods), copy(uiState));
                    out.add(new Entry(id, name, m.get("saved") instanceof Number n ? n.longValue() : 0L,
                            String.valueOf(m.getOrDefault("mc", "?")), String.valueOf(m.getOrDefault("loader", "?")),
                            String.valueOf(m.getOrDefault("profile", "")), (Map<String, Object>) mods, uiState, template, true, initial));
                } catch (IOException | JsonParseException | ClassCastException ex) {
                    CobalmoonClient.LOG.warn("Skipping unreadable profile {}", f.getFileName(), ex);
                }
            }
        } catch (IOException e) {
            CobalmoonClient.LOG.warn("Could not list profiles", e);
        }
        return out;
    }

    private Map<String, Object> readJson(Path f) {
        try {
            if (!Files.isRegularFile(f)) return null;
            return PLAIN.fromJson(Files.readString(f, StandardCharsets.UTF_8), MAP);
        } catch (IOException | JsonParseException e) {
            return null;
        }
    }

    private void readState() {
        Map<String, Object> s = readJson(dir.resolve("_state.json"));
        if (s == null) s = readJson(dir.resolve("_active.json")); // before profiles: only the active config
        if (s == null) return;
        active = s.get("active") instanceof String a ? a : null;
        previous = s.get("previous") instanceof String p ? p : null;
        startup = s.get("startup") instanceof String st ? st : LAST_USED;
        if (s.get("favorites") instanceof List<?> l) for (Object o : l) if (o instanceof String id) favorites.add(id);
        for (var e : s.entrySet()) {
            if (!Set.of("v", "active", "previous", "startup", "favorites").contains(e.getKey())) stateExtra.put(e.getKey(), e.getValue());
        }
    }

    private void writeState() throws IOException {
        Map<String, Object> s = new LinkedHashMap<>(stateExtra);
        s.put("v", FORMAT);
        if (active != null) s.put("active", active);
        if (previous != null) s.put("previous", previous);
        s.put("startup", startup);
        s.put("favorites", new ArrayList<>(favorites));
        writeFile(dir.resolve("_state.json"), GSON.toJson(s));
    }

    /** A flag kept in the profile state (e.g. a one-time migration), or null. */
    public synchronized Object stateFlag(String key) {
        ensure();
        return stateExtra.get(key);
    }

    public synchronized void setStateFlag(String key, Object value) throws IOException {
        ensure();
        stateExtra.put(key, value);
        writeState();
    }

    /** Short date for the list ("19 nov 2026, 15:40"). */
    public static String date(long millis, Locale locale) {
        if (millis <= 0) return "-";
        return java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", locale)
                .format(java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()));
    }
}
