/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.skin3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A Blockbench model (.bbmodel, cube based): bones with pivots and rotations, cubes with per-face UVs, textures (embedded
 * as data URIs or as PNG files next to the model) and, if present, the first frame of its first animation used as a
 * resting pose. Pure Java: no game classes, so it is parsed off the render thread and tested without the game.
 *
 * <p>Coordinates stay in Blockbench's space: pixels, Y up, the model facing north (-Z). Cube element rotations and
 * "inflate" are baked into the quads here. Mesh elements (free polygons) are not supported and are counted as skipped;
 * animations beyond the resting pose are not played.
 */
public final class BbModel {
    public static final long MAX_FILE_BYTES = 8L * 1024 * 1024;
    public static final int MAX_CUBES = 4096, MAX_TEXTURES = 8, MAX_TEXTURE_SIDE = 2048, MAX_BONES = 512;

    /** A model that cannot be used, with a message for the player. */
    public static final class InvalidModel extends Exception {
        public InvalidModel(String message) { super(message); }
    }

    /** One textured quad: 4 corners (x,y,z), their UVs (0..1) and the face normal, in Blockbench space. */
    public record Quad(float[][] pos, float[][] uv, float[] normal, int texture) {}

    public static final class Bone {
        public final String name;
        public final float[] pivot;
        /** Resting rotation in degrees (bone rotation plus the pose's first frame), applied Z then Y then X. */
        public final float[] rotation;
        /** Resting offset in pixels (from the pose). */
        public final float[] offset;
        public final List<Quad> quads = new ArrayList<>();
        public final List<Bone> children = new ArrayList<>();

        Bone(String name, float[] pivot, float[] rotation) {
            this.name = name;
            this.pivot = pivot;
            this.rotation = rotation;
            this.offset = new float[3];
        }
    }

    public record Texture(String name, byte[] png, int width, int height) {}

    public final String name;
    public final Bone root;
    public final List<Texture> textures;
    public final float minY, maxY;
    public final int cubes, skippedMeshes, bones;
    public final boolean hasPose;
    public final int animations;

    private BbModel(String name, Bone root, List<Texture> textures, float minY, float maxY, int cubes, int skippedMeshes,
                    int bones, boolean hasPose, int animations) {
        this.name = name;
        this.root = root;
        this.textures = textures;
        this.minY = minY;
        this.maxY = maxY;
        this.cubes = cubes;
        this.skippedMeshes = skippedMeshes;
        this.bones = bones;
        this.hasPose = hasPose;
        this.animations = animations;
    }

    public float heightPixels() { return Math.max(1f, maxY - minY); }

    // ---- loading --------------------------------------------------------------------------------------------

    public static BbModel load(Path file) throws InvalidModel {
        try {
            if (!Files.isRegularFile(file)) throw new InvalidModel("File not found: " + file.getFileName());
            if (Files.size(file) > MAX_FILE_BYTES) throw new InvalidModel("File too large (over 8 MB)");
            String json = Files.readString(file, StandardCharsets.UTF_8);
            return parse(json, file.getParent());
        } catch (InvalidModel e) {
            throw e;
        } catch (java.io.IOException e) {
            throw new InvalidModel("Could not read the file: " + e.getMessage());
        }
    }

    /** Parses a model; {@code folder} is where PNGs named by the model are looked for (null: embedded only). */
    public static BbModel parse(String json, Path folder) throws InvalidModel {
        JsonObject o;
        try {
            JsonElement e = JsonParser.parseString(json);
            if (!e.isJsonObject()) throw new InvalidModel("Not a Blockbench model");
            o = e.getAsJsonObject();
        } catch (RuntimeException e) {
            throw new InvalidModel("Not a valid .bbmodel (JSON could not be read)");
        }
        if (!o.has("meta") || !o.has("elements")) throw new InvalidModel("Not a Blockbench model (no meta or elements)");
        String name = o.has("name") ? o.get("name").getAsString() : "model";
        float resW = 16, resH = 16;
        if (o.has("resolution")) {
            resW = o.getAsJsonObject("resolution").get("width").getAsFloat();
            resH = o.getAsJsonObject("resolution").get("height").getAsFloat();
        }

        // textures
        List<Texture> textures = new ArrayList<>();
        JsonArray texs = o.has("textures") ? o.getAsJsonArray("textures") : new JsonArray();
        if (texs.size() > MAX_TEXTURES) throw new InvalidModel("Too many textures (" + texs.size() + ", at most " + MAX_TEXTURES + ")");
        List<float[]> uvSizes = new ArrayList<>();
        for (JsonElement te : texs) {
            JsonObject t = te.getAsJsonObject();
            byte[] png = textureBytes(t, folder);
            int[] wh = pngSize(png);
            if (wh[0] > MAX_TEXTURE_SIDE || wh[1] > MAX_TEXTURE_SIDE) throw new InvalidModel("Texture too large (" + wh[0] + "x" + wh[1] + ")");
            textures.add(new Texture(t.has("name") ? t.get("name").getAsString() : "texture", png, wh[0], wh[1]));
            float uw = t.has("uv_width") ? t.get("uv_width").getAsFloat() : resW, uh = t.has("uv_height") ? t.get("uv_height").getAsFloat() : resH;
            uvSizes.add(new float[]{uw, uh});
        }
        if (textures.isEmpty()) throw new InvalidModel("The model has no texture");

        // groups (bones) by uuid
        Map<String, JsonObject> groups = new HashMap<>();
        if (o.has("groups")) for (JsonElement g : o.getAsJsonArray("groups")) groups.put(g.getAsJsonObject().get("uuid").getAsString(), g.getAsJsonObject());

        // cubes by uuid
        Map<String, List<Quad>> cubeQuads = new HashMap<>();
        int cubes = 0, meshes = 0;
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (JsonElement ee : o.getAsJsonArray("elements")) {
            JsonObject e = ee.getAsJsonObject();
            String type = e.has("type") ? e.get("type").getAsString() : "cube";
            if (!type.equals("cube")) {
                meshes++;
                continue;
            }
            if (e.has("visibility") && !e.get("visibility").getAsBoolean()) continue;
            if (++cubes > MAX_CUBES) throw new InvalidModel("Too many cubes (more than " + MAX_CUBES + ")");
            List<Quad> qs = cube(e, uvSizes, textures.size());
            cubeQuads.put(e.get("uuid").getAsString(), qs);
            for (Quad q : qs) for (float[] p : q.pos()) {
                minY = Math.min(minY, p[1]);
                maxY = Math.max(maxY, p[1]);
            }
        }
        if (cubes == 0) throw new InvalidModel(meshes > 0 ? "Only mesh elements: this model needs cubes" : "The model is empty");

        // hierarchy from the outliner
        Bone root = new Bone("root", new float[3], new float[3]);
        int[] boneCount = {0};
        JsonArray outliner = o.has("outliner") ? o.getAsJsonArray("outliner") : new JsonArray();
        for (JsonElement n : outliner) attach(root, n, groups, cubeQuads, boneCount);
        // cubes not in the outliner still show, on the root
        if (outliner.isEmpty()) for (List<Quad> qs : cubeQuads.values()) root.quads.addAll(qs);

        int anims = o.has("animations") ? o.getAsJsonArray("animations").size() : 0;
        boolean pose = anims > 0 && applyPose(root, o.getAsJsonArray("animations").get(0).getAsJsonObject(), groups);
        return new BbModel(name, root, List.copyOf(textures), minY, maxY, cubes, meshes, boneCount[0], pose, anims);
    }

    private static void attach(Bone parent, JsonElement node, Map<String, JsonObject> groups, Map<String, List<Quad>> cubes, int[] count)
            throws InvalidModel {
        if (node.isJsonPrimitive()) { // a cube uuid
            List<Quad> qs = cubes.get(node.getAsString());
            if (qs != null) parent.quads.addAll(qs);
            return;
        }
        JsonObject n = node.getAsJsonObject();
        JsonObject g = groups.getOrDefault(n.get("uuid").getAsString(), n); // older files keep the group data in the outliner
        if (++count[0] > MAX_BONES) throw new InvalidModel("Too many bones (more than " + MAX_BONES + ")");
        if (g.has("visibility") && !g.get("visibility").getAsBoolean()) return;
        Bone b = new Bone(g.has("name") ? g.get("name").getAsString() : "bone", vec(g, "origin"), vec(g, "rotation"));
        parent.children.add(b);
        if (n.has("children")) for (JsonElement c : n.getAsJsonArray("children")) attach(b, c, groups, cubes, count);
    }

    /** The first frame (time 0) of an animation added to the bones' resting rotation and offset, as Blockbench shows it. */
    private static boolean applyPose(Bone root, JsonObject anim, Map<String, JsonObject> groups) {
        if (!anim.has("animators")) return false;
        Map<String, Bone> byName = new HashMap<>();
        collect(root, byName);
        boolean any = false;
        for (var a : anim.getAsJsonObject("animators").entrySet()) {
            JsonObject an = a.getValue().getAsJsonObject();
            String boneName = an.has("name") ? an.get("name").getAsString() : null;
            Bone b = boneName == null ? null : byName.get(boneName.toLowerCase(Locale.ROOT));
            if (b == null || !an.has("keyframes")) continue;
            for (JsonElement ke : an.getAsJsonArray("keyframes")) {
                JsonObject k = ke.getAsJsonObject();
                if (k.has("time") && k.get("time").getAsFloat() != 0f) continue;
                JsonObject dp = k.getAsJsonArray("data_points").get(0).getAsJsonObject();
                float x = num(dp, "x"), y = num(dp, "y"), z = num(dp, "z");
                switch (k.get("channel").getAsString()) {
                    // Blockbench plays bedrock-style keyframes with X and Y rotation (and X position) reversed
                    case "rotation" -> {
                        b.rotation[0] -= x;
                        b.rotation[1] -= y;
                        b.rotation[2] += z;
                        any = true;
                    }
                    case "position" -> {
                        b.offset[0] -= x;
                        b.offset[1] += y;
                        b.offset[2] += z;
                        any = true;
                    }
                    default -> { }
                }
            }
        }
        return any;
    }

    private static void collect(Bone b, Map<String, Bone> out) {
        out.putIfAbsent(b.name.toLowerCase(Locale.ROOT), b);
        for (Bone c : b.children) collect(c, out);
    }

    /** Finds a bone by name (any case), or null. */
    public Bone bone(String name) {
        Map<String, Bone> m = new HashMap<>();
        collect(root, m);
        return m.get(name.toLowerCase(Locale.ROOT));
    }

    private static float num(JsonObject o, String k) {
        if (!o.has(k)) return 0;
        try {
            return o.get(k).getAsFloat();
        } catch (RuntimeException e) {
            return 0; // molang expressions are not evaluated
        }
    }

    private static float[] vec(JsonObject o, String k) {
        float[] v = new float[3];
        if (o.has(k) && o.get(k).isJsonArray()) for (int i = 0; i < 3; i++) v[i] = o.getAsJsonArray(k).get(i).getAsFloat();
        return v;
    }

    // ---- cubes ---------------------------------------------------------------------------------------------

    private static final String[] FACES = {"north", "south", "east", "west", "up", "down"};

    static List<Quad> cube(JsonObject e, List<float[]> uvSizes, int textureCount) {
        float[] from = vec(e, "from"), to = vec(e, "to");
        float inf = e.has("inflate") ? e.get("inflate").getAsFloat() : 0f;
        float x1 = from[0] - inf, y1 = from[1] - inf, z1 = from[2] - inf, x2 = to[0] + inf, y2 = to[1] + inf, z2 = to[2] + inf;
        Matrix4f rot = null;
        float[] r = vec(e, "rotation");
        if (r[0] != 0 || r[1] != 0 || r[2] != 0) {
            float[] origin = vec(e, "origin");
            rot = new Matrix4f().translate(origin[0], origin[1], origin[2]).mul(rotationZYX(r)).translate(-origin[0], -origin[1], -origin[2]);
        }
        List<Quad> out = new ArrayList<>();
        JsonObject faces = e.has("faces") ? e.getAsJsonObject("faces") : new JsonObject();
        for (String f : FACES) {
            if (!faces.has(f)) continue;
            JsonObject fo = faces.getAsJsonObject(f);
            if (!fo.has("texture") || fo.get("texture").isJsonNull()) continue;
            int tex;
            try {
                tex = fo.get("texture").getAsInt();
            } catch (RuntimeException ex) {
                continue;
            }
            if (tex < 0 || tex >= textureCount || !fo.has("uv")) continue;
            float[][] p = corners(f, x1, y1, z1, x2, y2, z2);
            float[] n = normal(f);
            if (rot != null) {
                for (float[] c : p) {
                    Vector3f v = rot.transformPosition(new Vector3f(c[0], c[1], c[2]));
                    c[0] = v.x;
                    c[1] = v.y;
                    c[2] = v.z;
                }
                Vector3f nv = rot.transformDirection(new Vector3f(n[0], n[1], n[2])).normalize();
                n = new float[]{nv.x, nv.y, nv.z};
            }
            JsonArray uv = fo.getAsJsonArray("uv");
            float[] size = uvSizes.get(tex);
            float u1 = uv.get(0).getAsFloat() / size[0], v1 = uv.get(1).getAsFloat() / size[1];
            float u2 = uv.get(2).getAsFloat() / size[0], v2 = uv.get(3).getAsFloat() / size[1];
            float[][] uvs = {{u1, v1}, {u2, v1}, {u2, v2}, {u1, v2}};
            int turns = fo.has("rotation") ? Math.floorMod(fo.get("rotation").getAsInt() / 90, 4) : 0;
            for (int t = 0; t < turns; t++) uvs = new float[][]{uvs[3], uvs[0], uvs[1], uvs[2]};
            out.add(new Quad(p, uvs, n, tex));
        }
        return out;
    }

    /** Corners top-left, top-right, bottom-right, bottom-left as Blockbench maps a face's UV onto them. Tested. */
    static float[][] corners(String face, float x1, float y1, float z1, float x2, float y2, float z2) {
        return switch (face) {
            case "north" -> new float[][]{{x2, y2, z1}, {x1, y2, z1}, {x1, y1, z1}, {x2, y1, z1}};
            case "south" -> new float[][]{{x1, y2, z2}, {x2, y2, z2}, {x2, y1, z2}, {x1, y1, z2}};
            case "east" -> new float[][]{{x2, y2, z2}, {x2, y2, z1}, {x2, y1, z1}, {x2, y1, z2}};
            case "west" -> new float[][]{{x1, y2, z1}, {x1, y2, z2}, {x1, y1, z2}, {x1, y1, z1}};
            case "up" -> new float[][]{{x1, y2, z1}, {x2, y2, z1}, {x2, y2, z2}, {x1, y2, z2}};
            default -> new float[][]{{x1, y1, z2}, {x2, y1, z2}, {x2, y1, z1}, {x1, y1, z1}};
        };
    }

    static float[] normal(String face) {
        return switch (face) {
            case "north" -> new float[]{0, 0, -1};
            case "south" -> new float[]{0, 0, 1};
            case "east" -> new float[]{1, 0, 0};
            case "west" -> new float[]{-1, 0, 0};
            case "up" -> new float[]{0, 1, 0};
            default -> new float[]{0, -1, 0};
        };
    }

    /** Blockbench's Euler order: rotate about X, then Y, then Z (matrix Rz·Ry·Rx), angles in degrees. */
    public static Matrix4f rotationZYX(float[] deg) {
        return new Matrix4f().rotateZ((float) Math.toRadians(deg[2])).rotateY((float) Math.toRadians(deg[1]))
                .rotateX((float) Math.toRadians(deg[0]));
    }

    // ---- textures ------------------------------------------------------------------------------------------

    private static byte[] textureBytes(JsonObject t, Path folder) throws InvalidModel {
        String name = t.has("name") ? t.get("name").getAsString() : "texture";
        if (t.has("source") && t.get("source").getAsString().startsWith("data:image/png;base64,")) {
            try {
                return Base64.getDecoder().decode(t.get("source").getAsString().substring("data:image/png;base64,".length()));
            } catch (IllegalArgumentException e) {
                throw new InvalidModel("Texture \"" + name + "\" is damaged");
            }
        }
        // a PNG next to the model, by its file name (never an absolute path from the author's computer)
        if (folder != null) {
            String file = t.has("path") && !t.get("path").getAsString().isBlank() ? Path.of(t.get("path").getAsString()).getFileName().toString()
                    : name.endsWith(".png") ? name : name + ".png";
            Path p = folder.resolve(file).normalize();
            if (p.startsWith(folder) && Files.isRegularFile(p)) {
                try {
                    if (Files.size(p) > MAX_FILE_BYTES) throw new InvalidModel("Texture \"" + file + "\" is too large");
                    return Files.readAllBytes(p);
                } catch (java.io.IOException e) {
                    throw new InvalidModel("Could not read texture \"" + file + "\"");
                }
            }
        }
        throw new InvalidModel("Texture \"" + name + "\" is missing (not embedded and no PNG next to the model)");
    }

    /** Width and height from a PNG header. Tested. */
    static int[] pngSize(byte[] png) throws InvalidModel {
        if (png.length < 24 || (png[0] & 0xFF) != 0x89 || png[1] != 'P' || png[2] != 'N' || png[3] != 'G') {
            throw new InvalidModel("A texture is not a PNG image");
        }
        int w = ((png[16] & 0xFF) << 24) | ((png[17] & 0xFF) << 16) | ((png[18] & 0xFF) << 8) | (png[19] & 0xFF);
        int h = ((png[20] & 0xFF) << 24) | ((png[21] & 0xFF) << 16) | ((png[22] & 0xFF) << 8) | (png[23] & 0xFF);
        if (w <= 0 || h <= 0) throw new InvalidModel("A texture has no size");
        return new int[]{w, h};
    }
}
