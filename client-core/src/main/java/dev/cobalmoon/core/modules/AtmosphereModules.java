/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Locale;

/**
 * Client-only look of the world. Nothing here is sent to the server or changes the game for anyone else:
 * the version mixins ask these modules for an override while the world is drawn.
 */
public final class AtmosphereModules {
    private AtmosphereModules() {}

    static String key(String prefix, Enum<?> e) {
        return prefix + e.name().toLowerCase(Locale.ROOT);
    }

    /** Locks the time of day on your screen (sun, moon, stars, sky and light). */
    public static final class TimeOfDay extends Module {
        public enum Preset {
            DAWN(23_200), MORNING(1_000), NOON(6_000), SUNSET(12_300), NIGHT(14_500), MIDNIGHT(18_000), CUSTOM(-1);

            final int ticks;

            Preset(int ticks) { this.ticks = ticks; }
        }

        private static volatile TimeOfDay instance;
        private final EnumSetting<Preset> preset = setting(new EnumSetting<>("preset", "cobalmoon.setting.time.preset", Preset.NOON,
                p -> key("cobalmoon.time.", p)));
        private final NumberSetting hour = setting(new NumberSetting("hour", "cobalmoon.setting.time.hour", 12, 0, 23.75, 0.25));

        public TimeOfDay() {
            super("time_of_day", "cobalmoon.module.time_of_day", "cobalmoon.module.time_of_day.desc", Category.ATMOSPHERE);
            instance = this;
            hour.setHidden(preset.get() != Preset.CUSTOM);
            preset.onChange(p -> hour.setHidden(p != Preset.CUSTOM));
        }

        /** Time within the day (0..23999) to show, or -1 to keep the server's. */
        public static int target() {
            TimeOfDay m = instance;
            if (m == null || !m.isEnabled()) return -1;
            if (m.preset.get() != Preset.CUSTOM) return m.preset.get().ticks;
            // Minecraft's day starts at 06:00 (tick 0)
            return (int) Math.floorMod(Math.round((m.hour.get() - 6) * 1000), 24_000L);
        }

        /** Replaces the time of day in {@code serverTicks}, keeping the day count (so the moon phase stays). */
        public static long apply(long serverTicks) {
            int t = target();
            return t < 0 ? serverTicks : Math.floorDiv(serverTicks, 24_000L) * 24_000L + t;
        }
    }

    /** Shows clear skies, rain or a storm on your screen whatever the real weather is. */
    public static final class Weather extends Module {
        public enum Mode { CLEAR, RAIN, STORM }

        private static volatile Weather instance;
        private final EnumSetting<Mode> mode = setting(new EnumSetting<>("mode", "cobalmoon.setting.weather.mode", Mode.CLEAR,
                m -> key("cobalmoon.weather.", m)));

        public Weather() {
            super("visual_weather", "cobalmoon.module.visual_weather", "cobalmoon.module.visual_weather.desc", Category.ATMOSPHERE);
            instance = this;
        }

        /** Rain level to use instead of the real one, or NaN to keep it. */
        public static float rain() {
            Weather m = instance;
            if (m == null || !m.isEnabled()) return Float.NaN;
            return m.mode.get() == Mode.CLEAR ? 0f : 1f;
        }

        public static float thunder() {
            Weather m = instance;
            if (m == null || !m.isEnabled()) return Float.NaN;
            return m.mode.get() == Mode.STORM ? 1f : 0f;
        }
    }

    /**
     * Soft particles drifting around you (only you see them), spread over the 3 × 3 chunks around you (48 × 48 blocks,
     * centred on you) with a soft edge, so no chunk-sized patch with particles next to an empty one. Each one sits on
     * the ground of its own column (or around you underground), only in air. The work per tick is a fixed, small number
     * of tries, whatever the terrain.
     */
    public static final class AmbientParticles extends Module {
        public enum Style { STARDUST, COBALT, FIREFLIES, SNOW, SPARKS }

        /** Half the side of the area: 1.5 chunks, so the area is 3 × 3 chunks. */
        static final double HALF = 24;
        /** Distance from you (blocks) where the edge starts to thin out, and how thin it gets at the very edge. */
        static final double FADE_FROM = 15, EDGE_WEIGHT = 0.25;
        /** Tries per tick for each step of "amount": more area, but a bounded cost (at most 48 tries a tick). */
        static final int TRIES_PER_DENSITY = 4;

        private final EnumSetting<Style> style = setting(new EnumSetting<>("style", "cobalmoon.setting.ambient.style", Style.STARDUST,
                s -> key("cobalmoon.ambient.", s)));
        private final NumberSetting density = setting(new NumberSetting("density", "cobalmoon.setting.ambient.density", 4, 1, 12, 1));

        private static final DustParticleOptions COBALT_DUST = new DustParticleOptions(0x5B86FF, 0.9f);

        /** Longest and shortest stretch of the past a fill stands in for (ticks), whatever the particles' lifetime. */
        static final int MIN_FILL_TICKS = 20, MAX_FILL_TICKS = 120;

        /** Set when the area must be filled at once: turned on, new world, teleport, other style or amount. */
        private boolean needFill = true;
        private Object lastLevel;
        private double lastX, lastZ;

        public AmbientParticles() {
            super("ambient_particles", "cobalmoon.module.ambient_particles", "cobalmoon.module.ambient_particles.desc", Category.ATMOSPHERE);
            style.onChange(v -> needFill = true);
            density.onChange(v -> needFill = true);
            on(Events.ClientTick.class, e -> tick());
        }

        @Override
        protected void onEnable() { needFill = true; }

        /** How long a fill reaches back (ticks): the particles' own lifetime, within limits. Tested. */
        static int fillTicks(int lifetime) {
            return Math.max(MIN_FILL_TICKS, Math.min(MAX_FILL_TICKS, lifetime));
        }

        /** Share of a fill kept for Minecraft's particle setting (all, decreased, minimal), like its own spawning. */
        static double fillShare(ParticleStatus status) {
            return switch (status) {
                case ALL -> 1.0;
                case DECREASED -> 0.35;
                case MINIMAL -> 0.1;
            };
        }

        /** How likely a particle is kept at (dx, dz) from you: 1 near you, thinning smoothly to the edge. Tested. */
        static double weight(double dx, double dz) {
            double d = Math.max(Math.abs(dx), Math.abs(dz));
            if (d >= HALF) return 0;
            if (d <= FADE_FROM) return 1;
            double t = (d - FADE_FROM) / (HALF - FADE_FROM);
            double s = t * t * (3 - 2 * t); // smoothstep: no visible line where the thinning starts
            return 1 - s * (1 - EDGE_WEIGHT);
        }

        /** Tries this tick. Tested. */
        static int tries(int density) {
            return Math.max(1, Math.min(12, density)) * TRIES_PER_DENSITY;
        }

        private ParticleOptions options() {
            return switch (style.get()) {
                case STARDUST -> ParticleTypes.END_ROD;
                case COBALT -> COBALT_DUST;
                case FIREFLIES -> ParticleTypes.FIREFLY;
                case SNOW -> ParticleTypes.SNOWFLAKE;
                case SPARKS -> ParticleTypes.ELECTRIC_SPARK;
            };
        }

        /** A spot for one try (x, y, z), or null when this try is skipped (edge thinning, inside a block). */
        private static double[] spot(ClientLevel level, Player p, RandomSource rnd, BlockPos.MutableBlockPos pos) {
            double dx = (rnd.nextDouble() * 2 - 1) * HALF, dz = (rnd.nextDouble() * 2 - 1) * HALF;
            if (rnd.nextDouble() >= weight(dx, dz)) return null;
            double x = p.getX() + dx, z = p.getZ() + dz, py = p.getY();
            // on the ground of that column when it is near your height (hills, valleys); around you otherwise (caves)
            int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
            double base = Math.abs(ground - py) <= 12 ? ground : py - 1;
            double y = base + rnd.nextDouble() * 6;
            pos.set(x, y, z);
            if (!level.getBlockState(pos).isAir()) return null; // never inside blocks or water
            return new double[]{x, y, z};
        }

        private double[] velocity(RandomSource rnd) {
            double vx = (rnd.nextDouble() - 0.5) * 0.02, vz = (rnd.nextDouble() - 0.5) * 0.02;
            double vy = style.get() == Style.SNOW ? -0.03 : (rnd.nextDouble() - 0.3) * 0.015;
            return new double[]{vx, vy, vz};
        }

        private void tick() {
            Minecraft mc = Minecraft.getInstance();
            ClientLevel level = mc.level;
            Player p = mc.player;
            if (level == null || p == null) {
                needFill = true;
                return;
            }
            if (mc.isPaused()) return;
            // a new world or a jump (teleport, respawn): the area around you is filled again at once
            if (level != lastLevel || Math.abs(p.getX() - lastX) > HALF / 2 || Math.abs(p.getZ() - lastZ) > HALF / 2) needFill = true;
            lastLevel = level;
            lastX = p.getX();
            lastZ = p.getZ();
            RandomSource rnd = level.getRandom();
            ParticleOptions opt = options();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            if (needFill) {
                needFill = false;
                fill(mc, level, p, rnd, opt, pos);
            }
            int n = tries(density.intValue());
            for (int i = 0; i < n; i++) {
                double[] at = spot(level, p, rnd, pos);
                if (at == null) continue;
                double[] v = velocity(rnd);
                level.addParticle(opt, at[0], at[1], at[2], v[0], v[1], v[2]);
            }
        }

        /**
         * Fills the area at once with as many particles as steady spawning would have left there, each with a random
         * part of its life still to go, so they fade out one by one instead of all together. One burst, then nothing
         * more than the usual few tries a tick.
         */
        private void fill(Minecraft mc, ClientLevel level, Player p, RandomSource rnd, ParticleOptions opt, BlockPos.MutableBlockPos pos) {
            var engine = mc.particleEngine;
            int lifetime = -1;
            double share = fillShare(mc.options.particles().get());
            int total = Integer.MAX_VALUE;
            for (int i = 0; i < total; i++) {
                if (lifetime < 0 && i > 512) return; // nothing could be placed or made: give up, no endless loop
                if (rnd.nextDouble() >= share) continue;
                double[] at = spot(level, p, rnd, pos);
                if (at == null) continue;
                double[] v = velocity(rnd);
                Particle part = engine.createParticle(opt, at[0], at[1], at[2], v[0], v[1], v[2]);
                if (part == null) continue;
                int life = part.getLifetime();
                if (lifetime < 0) {
                    lifetime = life;
                    total = tries(density.intValue()) * fillTicks(life); // the tries steady spawning makes in a lifetime
                }
                part.setLifetime(1 + rnd.nextInt(Math.max(1, life))); // already partway through its life
            }
        }
    }
}
