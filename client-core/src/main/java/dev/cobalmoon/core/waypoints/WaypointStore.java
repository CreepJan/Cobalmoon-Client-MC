/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.waypoints;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The points of every world, kept on this computer only ({@code config/cobalmoon/waypoints.json}), separate from
 * profiles and shared codes so they never travel. Worlds are told apart by their server address or single player
 * world name. A file that cannot be read is kept as {@code .bak} and the client starts with no points.
 */
public final class WaypointStore {
    public static final int MAX_PER_WORLD = 200;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private final Map<String, List<Waypoint>> worlds = new LinkedHashMap<>();

    public WaypointStore(Path file) {
        this.file = file;
        load();
    }

    private void load() {
        if (file == null || !Files.isRegularFile(file)) return;
        try {
            Map<String, Object> root = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                    new TypeToken<LinkedHashMap<String, Object>>() {}.getType());
            if (root != null && root.get("worlds") instanceof Map<?, ?> w) readWorlds(w);
        } catch (IOException | JsonParseException | ClassCastException e) {
            try {
                Files.copy(file, file.resolveSibling(file.getFileName() + ".bak"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // nothing more to do: start empty
            }
            worlds.clear();
        }
    }

    void readWorlds(Map<?, ?> w) {
        for (var e : w.entrySet()) {
            if (!(e.getValue() instanceof List<?> list)) continue;
            List<Waypoint> out = new ArrayList<>();
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) {
                    Waypoint p = Waypoint.fromJson(m);
                    if (p != null && out.size() < MAX_PER_WORLD) out.add(p);
                }
            }
            if (!out.isEmpty()) worlds.put(String.valueOf(e.getKey()), out);
        }
    }

    public synchronized void save() {
        if (file == null) return;
        Map<String, Object> w = new LinkedHashMap<>();
        for (var e : worlds.entrySet()) w.put(e.getKey(), e.getValue().stream().map(Waypoint::toJson).toList());
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("v", 1);
        root.put("worlds", w);
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            dev.cobalmoon.core.CobalmoonClient.LOG.warn("Could not save waypoints", e);
        }
    }

    /** The points of a world (a copy). */
    public synchronized List<Waypoint> of(String world) {
        return new ArrayList<>(worlds.getOrDefault(world, List.of()));
    }

    public synchronized int worldCount() { return worlds.size(); }

    public synchronized int total() {
        int n = 0;
        for (var l : worlds.values()) n += l.size();
        return n;
    }

    /** Adds a point; false when the world is full. */
    public synchronized boolean add(String world, Waypoint p) {
        List<Waypoint> l = worlds.computeIfAbsent(world, k -> new ArrayList<>());
        if (l.size() >= MAX_PER_WORLD) return false;
        l.add(p);
        save();
        return true;
    }

    /** Replaces the point with the same id. */
    public synchronized void update(String world, Waypoint p) {
        List<Waypoint> l = worlds.get(world);
        if (l == null) return;
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i).id().equals(p.id())) {
                l.set(i, p);
                save();
                return;
            }
        }
    }

    public synchronized void remove(String world, String id) {
        List<Waypoint> l = worlds.get(world);
        if (l == null || !l.removeIf(p -> p.id().equals(id))) return;
        if (l.isEmpty()) worlds.remove(world);
        save();
    }

    /** Keeps only the newest {@code keep} death points of a world. Tested. */
    public synchronized void trimDeaths(String world, int keep) {
        List<Waypoint> l = worlds.get(world);
        if (l == null) return;
        List<Waypoint> deaths = l.stream().filter(p -> p.kind() == Waypoint.Kind.DEATH)
                .sorted((a, b) -> Long.compare(b.created(), a.created())).toList();
        if (deaths.size() <= keep) return;
        for (Waypoint d : deaths.subList(keep, deaths.size())) l.removeIf(p -> p.id().equals(d.id()));
        save();
    }

    public synchronized void removeDeaths(String world) {
        List<Waypoint> l = worlds.get(world);
        if (l != null && l.removeIf(p -> p.kind() == Waypoint.Kind.DEATH)) save();
    }

    public synchronized void setAllVisible(String world, boolean visible) {
        List<Waypoint> l = worlds.get(world);
        if (l == null) return;
        l.replaceAll(p -> p.withVisible(visible));
        save();
    }
}
