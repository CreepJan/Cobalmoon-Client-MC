/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.api.setting.StringSetting;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Performance: draws less of what you barely see. Far entities and block entities (chests, signs, banners...) are
 * skipped, particles are capped, rain and snow can be hidden, armour stands too. Only drawing changes: nothing is
 * removed from the world, the server's simulation, movement, combat and collisions are untouched, and the game's
 * own video options are only changed when you allow it (and "undo" puts them back), so turning the module off
 * brings everything else back exactly.
 *
 * <p>Profiles: Max FPS, Balanced and Quality set Cobalmoon's own limits; optionally also the game's video options
 * (render distance, entity distance, particles, clouds, shadows, biome blend) and the quality of Cobalmoon's custom
 * sky. A frame measurement (average FPS, 1 % low, slowest frame) compares them in the same scene with real numbers.
 */
public final class Performance extends Module {
    public enum Profile { MAX_FPS, BALANCED, QUALITY, CUSTOM }

    /**
     * Values a profile sets: entity and block entity distance, particles, no weather, hide armour stands; and, only when
     * allowed, the game's video options and the custom sky's quality.
     */
    record Preset(double entity, double blockEntity, double particles, boolean noWeather, boolean hideStands,
                  dev.cobalmoon.core.perf.VideoOptions video, String sky) {}

    static final Preset BALANCED = new Preset(64, 48, 4000, false, false, dev.cobalmoon.core.perf.VideoOptions.BALANCED, "BALANCED");
    static final Preset MAX_FPS = new Preset(40, 24, 1000, true, true, dev.cobalmoon.core.perf.VideoOptions.MAX_FPS, "LOW");
    /** No Cobalmoon limits (0 = the game's own), richer video and sky. */
    static final Preset QUALITY = new Preset(0, 0, 0, false, false, dev.cobalmoon.core.perf.VideoOptions.QUALITY, "HIGH");

    final EnumSetting<Profile> profile = setting(new EnumSetting<>("profile", "cobalmoon.perf.profile", Profile.BALANCED,
            p -> "cobalmoon.perf.profile." + p.name().toLowerCase(Locale.ROOT)));
    final NumberSetting entityDistance = setting(new NumberSetting("entity_distance", "cobalmoon.perf.entity_distance", BALANCED.entity(), 0, 128, 8));
    final NumberSetting blockEntityDistance = setting(new NumberSetting("block_entity_distance", "cobalmoon.perf.block_entity_distance", BALANCED.blockEntity(), 0, 128, 8));
    final NumberSetting maxParticles = setting(new NumberSetting("max_particles", "cobalmoon.perf.max_particles", BALANCED.particles(), 0, 16000, 250));
    final BooleanSetting noWeather = setting(new BooleanSetting("no_weather", "cobalmoon.perf.no_weather", BALANCED.noWeather()));
    final BooleanSetting hideArmorStands = setting(new BooleanSetting("hide_armor_stands", "cobalmoon.perf.hide_armor_stands", BALANCED.hideStands()));
    final BooleanSetting limitPlayers = setting(new BooleanSetting("limit_players", "cobalmoon.perf.limit_players", false));
    final StringSetting undo = setting(new StringSetting("undo", "cobalmoon.perf.undo", "", 2000));
    /** Opt-in: a profile also sets the game's video options (off: they are never touched). */
    final BooleanSetting applyVideo = setting(new BooleanSetting("apply_video", "cobalmoon.perf.apply_video", false));
    /** Opt-in: a profile also sets the custom sky's quality. */
    final BooleanSetting applySky = setting(new BooleanSetting("apply_sky", "cobalmoon.perf.apply_sky", false));

    /** Frame measurements (this session only), newest first. */
    private final dev.cobalmoon.core.perf.FrameStats bench = new dev.cobalmoon.core.perf.FrameStats();
    private final List<dev.cobalmoon.core.perf.FrameStats.Result> results = new ArrayList<>();

    private static volatile Performance instance;
    private boolean applying;
    private static long skippedEntities, skippedBlockEntities, skippedParticles;

    public Performance() {
        super("performance", "cobalmoon.module.performance", "cobalmoon.module.performance.desc", Category.VISUAL);
        undo.setHidden(true);
        for (Setting<?> st : valueSettings()) st.setHidden(true);
        limitPlayers.setHidden(true);
        applyVideo.setHidden(true);
        applySky.setHidden(true);
        profile.setHidden(true); // chosen with the profile cards in the panel
        profile.onChange(p -> {
            if (applying) return;
            Preset preset = presetOf(p);
            if (preset != null) applyPreset(preset);
        });
        for (Setting<?> s : valueSettings()) {
            s.onChange(v -> {
                // a value changed by hand: no longer one of the presets
                if (!applying && profile.get() != Profile.CUSTOM && !matches(presetOf(profile.get()))) {
                    applying = true;
                    profile.set(Profile.CUSTOM);
                    applying = false;
                }
            });
        }
        instance = this;
    }

    public static Performance module() { return instance; }

    private List<Setting<?>> valueSettings() {
        return List.of(entityDistance, blockEntityDistance, maxParticles, noWeather, hideArmorStands);
    }

    static Preset presetOf(Profile p) {
        return switch (p) {
            case MAX_FPS -> MAX_FPS;
            case BALANCED -> BALANCED;
            case QUALITY -> QUALITY;
            case CUSTOM -> null;
        };
    }

    boolean matches(Preset p) {
        return p != null && entityDistance.get() == p.entity() && blockEntityDistance.get() == p.blockEntity()
                && maxParticles.get() == p.particles() && noWeather.get() == p.noWeather() && hideArmorStands.get() == p.hideStands();
    }

    // ---- profiles and undo --------------------------------------------------------------------------

    /** Switches profile, remembering the values before so "undo" can bring them back. */
    public void chooseProfile(Profile p) {
        if (p == profile.get()) return;
        rememberForUndo();
        profile.set(p);
        applyExtras(presetOf(p)); // only here, from your choice: never when the config loads
    }

    /** The game's video options and the sky's quality of a profile, each only when allowed. */
    private void applyExtras(Preset p) {
        if (p == null) return;
        if (applyVideo.get()) p.video().apply();
        if (applySky.get()) setSkyQuality(p.sky());
    }

    private static void setSkyQuality(String name) {
        var a = dev.cobalmoon.core.atmosphere.Atmosphere.get();
        if (a == null || name == null) return;
        try {
            a.state().quality = dev.cobalmoon.core.atmosphere.AtmosphereState.Quality.valueOf(name);
            a.save();
        } catch (IllegalArgumentException ignored) {
            // not a quality: leave it
        }
    }

    public boolean appliesVideo() { return applyVideo.get(); }

    public boolean appliesSky() { return applySky.get(); }

    /** Allows (and applies now) or stops a profile setting the game's video options; undo can put the old ones back. */
    public void setAppliesVideo(boolean on) {
        applyVideo.set(on);
        Preset p = presetOf(profile.get());
        if (on && p != null) {
            rememberForUndo();
            p.video().apply();
        }
    }

    /** Allows (and applies now) or stops a profile setting the custom sky's quality. */
    public void setAppliesSky(boolean on) {
        applySky.set(on);
        Preset p = presetOf(profile.get());
        if (on && p != null) {
            rememberForUndo();
            setSkyQuality(p.sky());
        }
    }

    /** What a profile's video options would be (for the panel). */
    public static dev.cobalmoon.core.perf.VideoOptions videoOf(Profile p) {
        Preset preset = presetOf(p);
        return preset == null ? null : preset.video();
    }

    // ---- frame measurement -------------------------------------------------------------------------

    /** Starts measuring the next {@code seconds} of frames, named after the current profile and options. */
    public void startMeasure(String label, double seconds) {
        bench.start(label, seconds, System.nanoTime());
    }

    public boolean measuring() { return bench.running(); }

    public float measureProgress() { return bench.progress(System.nanoTime()); }

    public void cancelMeasure() { bench.cancel(); }

    public List<dev.cobalmoon.core.perf.FrameStats.Result> results() { return results; }

    public void clearResults() { results.clear(); }

    /** Once per drawn frame (from the HUD hook); works with the module on or off, so both can be compared. */
    public static void frame() {
        Performance m = instance;
        if (m == null || !m.bench.running()) return;
        var r = m.bench.frame(System.nanoTime());
        if (r != null) {
            m.results.add(0, r);
            while (m.results.size() > 8) m.results.remove(m.results.size() - 1);
        }
    }

    private void applyPreset(Preset p) {
        applying = true;
        try {
            entityDistance.set(p.entity());
            blockEntityDistance.set(p.blockEntity());
            maxParticles.set(p.particles());
            noWeather.set(p.noWeather());
            hideArmorStands.set(p.hideStands());
        } finally {
            applying = false;
        }
    }

    private static final Gson GSON = new Gson();

    void rememberForUndo() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("profile", profile.get().name());
        for (Setting<?> s : valueSettings()) m.put(s.key(), s.toJson());
        if (applyVideo.get()) {
            try {
                m.put("video", dev.cobalmoon.core.perf.VideoOptions.current().toJson());
            } catch (RuntimeException | LinkageError ignored) {
                // no game yet (unit tests)
            }
        }
        if (applySky.get() && dev.cobalmoon.core.atmosphere.Atmosphere.get() != null) {
            m.put("sky", dev.cobalmoon.core.atmosphere.Atmosphere.quality().name());
        }
        undo.set(GSON.toJson(m));
    }

    public boolean canUndo() { return !undo.get().isEmpty(); }

    /** Brings back the values from before the last profile change (or reset). */
    public void undo() {
        if (!canUndo()) return;
        Map<String, Object> m = GSON.fromJson(undo.get(), new TypeToken<LinkedHashMap<String, Object>>() {}.getType());
        applying = true;
        try {
            if (m.get("profile") instanceof String s) {
                try {
                    profile.set(Profile.valueOf(s));
                } catch (IllegalArgumentException ignored) {
                    profile.set(Profile.CUSTOM);
                }
            }
            for (Setting<?> s : valueSettings()) if (m.containsKey(s.key())) s.fromJson(m.get(s.key()));
            var video = dev.cobalmoon.core.perf.VideoOptions.fromJson(m.get("video"));
            if (video != null) video.apply();
            if (m.get("sky") instanceof String sky) setSkyQuality(sky);
        } finally {
            applying = false;
        }
        undo.set("");
    }

    /** One value back to the game's own behaviour (no limit / off), keeping the rest. */
    public void defaultValue(String key) {
        rememberForUndo();
        for (Setting<?> s : valueSettings()) {
            if (!s.key().equals(key)) continue;
            if (s instanceof NumberSetting n) n.set(0.0);
            else if (s instanceof BooleanSetting b) b.set(false);
        }
    }

    public Profile profile() { return profile.get(); }

    // ---- what is drawn (asked by the render hooks) ------------------------------------------------

    private static Performance active() {
        Performance m = instance;
        return m != null && m.isEnabled() ? m : null;
    }

    /** Whether to keep drawing this entity (already passed vanilla's checks). Never your own player or camera. */
    public static boolean keepEntity(Entity e) {
        Performance m = active();
        if (m == null) return true;
        Minecraft mc = Minecraft.getInstance();
        Entity cam = mc.getCameraEntity();
        if (e == cam || e == mc.player) return true;
        if (m.hideArmorStands.get() && e instanceof ArmorStand) {
            skippedEntities++;
            return false;
        }
        double limit = m.entityDistance.get();
        if (limit <= 0 || cam == null) return true;
        if (e instanceof Player && !m.limitPlayers.get()) return true; // other players stay visible unless asked
        if (e.distanceToSqr(cam) > limit * limit) {
            skippedEntities++;
            return false;
        }
        return true;
    }

    /** Whether to draw this block entity (chest, sign, banner, head...). */
    public static boolean keepBlockEntity(BlockEntity be) {
        Performance m = active();
        if (m == null) return true;
        double limit = m.blockEntityDistance.get();
        Entity cam = Minecraft.getInstance().getCameraEntity();
        if (limit <= 0 || cam == null) return true;
        var p = be.getBlockPos();
        double dx = p.getX() + 0.5 - cam.getX(), dy = p.getY() + 0.5 - cam.getY(), dz = p.getZ() + 0.5 - cam.getZ();
        if (dx * dx + dy * dy + dz * dz > limit * limit) {
            skippedBlockEntities++;
            return false;
        }
        return true;
    }

    /** The particle cap (0 = the game's own). */
    public static int particleCap() {
        Performance m = active();
        return m == null ? 0 : m.maxParticles.intValue();
    }

    public static void particleSkipped() { skippedParticles++; }

    /** Rain and snow hidden (the client's rain level reads as none; the server's weather is untouched). */
    public static boolean hidesWeather() {
        Performance m = active();
        return m != null && m.noWeather.get();
    }

    public static long[] skipped() { return new long[]{skippedEntities, skippedBlockEntities, skippedParticles}; }

    // ---- other performance mods -------------------------------------------------------------------

    /** Known performance mods installed alongside (their names), shown in the panel. */
    public static List<String> detectedMods() {
        List<String> out = new ArrayList<>();
        String[][] known = {{"sodium", "Sodium"}, {"iris", "Iris"}, {"lithium", "Lithium"}, {"immediatelyfast", "ImmediatelyFast"},
                {"entityculling", "EntityCulling"}, {"moreculling", "More Culling"}, {"ferritecore", "FerriteCore"},
                {"modernfix", "ModernFix"}, {"c2me", "C2ME"}, {"enhancedblockentities", "Enhanced Block Entities"},
                {"particlerain", "Particle Rain"}, {"dynamic_fps", "Dynamic FPS"}, {"badoptimizations", "BadOptimizations"}};
        FabricLoader l = FabricLoader.getInstance();
        for (String[] k : known) if (l.isModLoaded(k[0])) out.add(k[1]);
        return out;
    }

    /** True when Enhanced Block Entities is installed: its chests and signs are baked into terrain, out of reach here. */
    public static boolean blockEntitiesBaked() { return FabricLoader.getInstance().isModLoaded("enhancedblockentities"); }
}
