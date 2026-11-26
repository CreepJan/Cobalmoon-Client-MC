/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.perf;

import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.server.level.ParticleStatus;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The game's own video options a Performance profile may set, only when you allow it: render distance, entity
 * distance, particles, clouds, entity shadows and biome blend. They are the same options as in Options → Video, set
 * through the game itself (so Sodium, Iris and resource packs see normal values), and the values from before are kept
 * so "undo" puts them back.
 */
public record VideoOptions(int renderDistance, double entityScale, String particles, String clouds, boolean entityShadows, int biomeBlend) {
    public static final VideoOptions MAX_FPS = new VideoOptions(8, 0.75, "MINIMAL", "OFF", false, 0);
    public static final VideoOptions BALANCED = new VideoOptions(12, 1.0, "DECREASED", "FAST", true, 1);
    public static final VideoOptions QUALITY = new VideoOptions(16, 1.0, "ALL", "FANCY", true, 2);

    /** The values set now. */
    public static VideoOptions current() {
        Options o = Minecraft.getInstance().options;
        return new VideoOptions(o.renderDistance().get(), o.entityDistanceScaling().get(), o.particles().get().name(),
                o.cloudStatus().get().name(), o.entityShadows().get(), o.biomeBlendRadius().get());
    }

    /** Sets them through the game's options (a value the game does not allow is left as it is) and saves options.txt. */
    public void apply() {
        Minecraft mc = Minecraft.getInstance();
        Options o = mc.options;
        if (o.renderDistance().get() != renderDistance) o.renderDistance().set(renderDistance);
        if (o.entityDistanceScaling().get() != entityScale) o.entityDistanceScaling().set(entityScale);
        try {
            o.particles().set(ParticleStatus.valueOf(particles));
        } catch (IllegalArgumentException ignored) {
            // not a value of this version: keep yours
        }
        try {
            o.cloudStatus().set(CloudStatus.valueOf(clouds));
        } catch (IllegalArgumentException ignored) {
            // not a value of this version: keep yours
        }
        o.entityShadows().set(entityShadows);
        if (o.biomeBlendRadius().get() != biomeBlend) o.biomeBlendRadius().set(biomeBlend);
        o.save();
    }

    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("render", renderDistance);
        m.put("entity_scale", entityScale);
        m.put("particles", particles);
        m.put("clouds", clouds);
        m.put("shadows", entityShadows);
        m.put("biome_blend", biomeBlend);
        return m;
    }

    /** From {@link #toJson()} (numbers come back as doubles from Gson); null when it is not one. Tested. */
    public static VideoOptions fromJson(Object json) {
        if (!(json instanceof Map<?, ?> m)) return null;
        try {
            return new VideoOptions(((Number) m.get("render")).intValue(), ((Number) m.get("entity_scale")).doubleValue(),
                    (String) m.get("particles"), (String) m.get("clouds"), (Boolean) m.get("shadows"), ((Number) m.get("biome_blend")).intValue());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
