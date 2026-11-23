/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.skin3d;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/**
 * The 3D Skins models: the built-in ones (Verity) and the .bbmodel files the player imported into
 * {@code <Cobalmoon folder>/models3d}. Models are read and checked on a worker thread; their textures are uploaded on
 * the render thread, and released when another model replaces them. Nothing is ever downloaded.
 */
public final class SkinLibrary {
    public static final String BUILTIN_VERITY = "builtin:verity";

    /** A model in the list: its id ("builtin:verity", "file:name.bbmodel") and the name shown. */
    public record Entry(String id, String name, boolean builtin) {}

    /** A model ready to draw: its data and the texture ids registered for it. */
    public record Loaded(String id, BbModel model, Identifier[] textures) {}

    private final Path dir;
    private volatile Loaded current;
    private volatile String loadingId;
    private volatile String error;
    private int generation;

    public SkinLibrary(Path dir) { this.dir = dir; }

    public Path folder() { return dir; }

    public Loaded current() { return current; }

    public String error() { return error; }

    public boolean loading() { return loadingId != null; }

    public List<Entry> entries() {
        List<Entry> out = new ArrayList<>();
        out.add(new Entry(BUILTIN_VERITY, "Verity", true));
        try {
            Files.createDirectories(dir);
            try (Stream<Path> s = Files.list(dir)) {
                s.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".bbmodel")).sorted().forEach(p -> {
                    String f = p.getFileName().toString();
                    out.add(new Entry("file:" + f, f.substring(0, f.length() - ".bbmodel".length()), false));
                });
            }
        } catch (IOException ignored) {
            // no folder: only the built-in models
        }
        return out;
    }

    /** The name shown for an id. */
    public String nameOf(String id) {
        for (Entry e : entries()) if (e.id().equals(id)) return e.name();
        return id.startsWith("file:") ? id.substring(5) : id;
    }

    private BbModel read(String id) throws BbModel.InvalidModel {
        if (id.equals(BUILTIN_VERITY)) {
            try (InputStream in = SkinLibrary.class.getResourceAsStream("/assets/cobalmoon/skin3d/verity.bbmodel")) {
                if (in == null) throw new BbModel.InvalidModel("The built-in model is missing from the client");
                return BbModel.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), null);
            } catch (IOException e) {
                throw new BbModel.InvalidModel("Could not read the built-in model");
            }
        }
        if (id.startsWith("file:")) {
            Path p = dir.resolve(id.substring(5)).normalize();
            if (!p.startsWith(dir)) throw new BbModel.InvalidModel("Invalid model name");
            return BbModel.load(p);
        }
        throw new BbModel.InvalidModel("Unknown model: " + id);
    }

    /**
     * Loads a model (no-op if it is already the current one). Reading and checking happen off the render thread; the
     * old model keeps drawing until the new one is ready, and on any error the player is drawn normally.
     */
    public void load(String id) {
        Loaded c = current;
        if (c != null && c.id().equals(id) || id.equals(loadingId)) return;
        int gen = ++generation;
        loadingId = id;
        error = null;
        CompletableFuture.supplyAsync(() -> {
            try {
                return read(id);
            } catch (BbModel.InvalidModel e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        }).whenComplete((model, err) -> Minecraft.getInstance().execute(() -> {
            if (gen != generation) return; // a newer request won
            loadingId = null;
            if (err != null) {
                Throwable cause = err.getCause() != null ? err.getCause() : err;
                error = cause.getMessage();
                unload();
                return;
            }
            try {
                Loaded next = upload(id, model, gen);
                Loaded old = current;
                current = next;
                if (old != null) release(old);
            } catch (IOException | RuntimeException e) {
                error = "A texture could not be loaded: " + e.getMessage();
                unload();
            }
        }));
    }

    private Loaded upload(String id, BbModel model, int gen) throws IOException {
        Minecraft mc = Minecraft.getInstance();
        Identifier[] ids = new Identifier[model.textures.size()];
        for (int i = 0; i < ids.length; i++) {
            NativeImage img = NativeImage.read(model.textures.get(i).png());
            ids[i] = Identifier.fromNamespaceAndPath("cobalmoon", "dynamic/skin3d_" + gen + "_" + i);
            String label = "Cobalmoon 3D skin " + model.name;
            mc.getTextureManager().register(ids[i], new DynamicTexture(() -> label, img));
        }
        return new Loaded(id, model, ids);
    }

    private static void release(Loaded l) {
        for (Identifier t : l.textures()) Minecraft.getInstance().getTextureManager().release(t);
    }

    /** Stops drawing any model (the player is drawn normally) and frees its textures. */
    public void unload() {
        Loaded old = current;
        current = null;
        if (old != null) release(old);
    }

    /** Checks a file and copies it into the models folder; returns its new id. */
    public String importFile(Path source) throws BbModel.InvalidModel, IOException {
        BbModel model = BbModel.load(source); // refuse invalid files before copying anything
        Files.createDirectories(dir);
        String base = source.getFileName().toString().replaceAll("[^A-Za-z0-9._ -]", "_");
        if (!base.toLowerCase(Locale.ROOT).endsWith(".bbmodel")) base += ".bbmodel";
        String stem = base.substring(0, base.length() - ".bbmodel".length());
        Path target = dir.resolve(base);
        for (int n = 2; Files.exists(target); n++) target = dir.resolve(stem + " (" + n + ").bbmodel");
        // textures kept as PNG files next to the source are embedded, so the copy works on its own
        var json = com.google.gson.JsonParser.parseString(Files.readString(source, StandardCharsets.UTF_8)).getAsJsonObject();
        var texs = json.getAsJsonArray("textures");
        for (int i = 0; i < texs.size() && i < model.textures.size(); i++) {
            var t = texs.get(i).getAsJsonObject();
            t.addProperty("source", "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(model.textures.get(i).png()));
        }
        Files.writeString(target, json.toString(), StandardCharsets.UTF_8);
        return "file:" + target.getFileName();
    }

    /** Deletes an imported model file. */
    public void delete(String id) throws IOException {
        if (!id.startsWith("file:")) return;
        Path p = dir.resolve(id.substring(5)).normalize();
        if (p.startsWith(dir)) Files.deleteIfExists(p);
        Loaded c = current;
        if (c != null && c.id().equals(id)) unload();
    }

    public boolean exists(String id) {
        if (id.equals(BUILTIN_VERITY)) return true;
        if (!id.startsWith("file:")) return false;
        Path p = dir.resolve(id.substring(5)).normalize();
        return p.startsWith(dir) && Files.isRegularFile(p);
    }
}
