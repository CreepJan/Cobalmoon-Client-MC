/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;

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
     * Tints the sky and the fog towards your colours. The tint keeps the brightness of the real sky, so
     * nights stay dark and sunsets keep their glow.
     */
    public static final class SkyColor extends Module {
        private static volatile SkyColor instance;
        private final ColorSetting sky = setting(new ColorSetting("sky", "cobalmoon.setting.sky.sky", 0xFF3D6BFF));
        private final ColorSetting fog = setting(new ColorSetting("fog", "cobalmoon.setting.sky.fog", 0xFF9DB6FF));
        private final NumberSetting strength = setting(new NumberSetting("strength", "cobalmoon.setting.sky.strength", 0.6, 0, 1, 0.05));
        private final BooleanSetting tintFog = setting(new BooleanSetting("tint_fog", "cobalmoon.setting.sky.tint_fog", true));

        public SkyColor() {
            super("sky_color", "cobalmoon.module.sky_color", "cobalmoon.module.sky_color.desc", Category.ATMOSPHERE);
            instance = this;
        }

        /** Sky colour (RGB, no alpha) after the tint. */
        public static int sky(int rgb) {
            SkyColor m = instance;
            if (m == null || !m.isEnabled()) return rgb;
            return tint(rgb, m.sky.get(), m.strength.get().floatValue());
        }

        /** Fog colour (RGB) after the tint. */
        public static int fog(int rgb) {
            SkyColor m = instance;
            if (m == null || !m.isEnabled() || !m.tintFog.get()) return rgb;
            return tint(rgb, m.fog.get(), m.strength.get().floatValue());
        }

        public static boolean active() {
            SkyColor m = instance;
            return m != null && m.isEnabled();
        }

        /** Moves {@code rgb} towards {@code color} scaled to {@code rgb}'s brightness. Pure; tested. */
        public static int tint(int rgb, int color, float strength) {
            float r = (rgb >> 16 & 0xFF) / 255f, g = (rgb >> 8 & 0xFF) / 255f, b = (rgb & 0xFF) / 255f;
            float cr = (color >> 16 & 0xFF) / 255f, cg = (color >> 8 & 0xFF) / 255f, cb = (color & 0xFF) / 255f;
            float lum = 0.2126f * r + 0.7152f * g + 0.0722f * b;
            float clum = Math.max(0.02f, 0.2126f * cr + 0.7152f * cg + 0.0722f * cb);
            float k = lum / clum;
            float tr = Math.min(1f, cr * k), tg = Math.min(1f, cg * k), tb = Math.min(1f, cb * k);
            // A saturated colour cannot reach a bright sky's luminance without clipping: lighten it towards
            // white just enough to get there, so day skies stay as bright as they were.
            float clipped = 0.2126f * tr + 0.7152f * tg + 0.0722f * tb;
            if (clipped < lum && clipped < 1f) {
                float w = (lum - clipped) / (1f - clipped);
                tr += (1f - tr) * w;
                tg += (1f - tg) * w;
                tb += (1f - tb) * w;
            }
            float s = Math.max(0f, Math.min(1f, strength));
            int or = Math.round((r + (tr - r) * s) * 255), og = Math.round((g + (tg - g) * s) * 255), ob = Math.round((b + (tb - b) * s) * 255);
            return (or << 16) | (og << 8) | ob;
        }
    }

    /** Soft particles drifting around you (only you see them). */
    public static final class AmbientParticles extends Module {
        public enum Style { STARDUST, COBALT, FIREFLIES, SNOW, SPARKS }

        private final EnumSetting<Style> style = setting(new EnumSetting<>("style", "cobalmoon.setting.ambient.style", Style.STARDUST,
                s -> key("cobalmoon.ambient.", s)));
        private final NumberSetting density = setting(new NumberSetting("density", "cobalmoon.setting.ambient.density", 4, 1, 12, 1));
        private final NumberSetting radius = setting(new NumberSetting("radius", "cobalmoon.setting.ambient.radius", 10, 4, 24, 1));

        private static final DustParticleOptions COBALT_DUST = new DustParticleOptions(0x5B86FF, 0.9f);

        public AmbientParticles() {
            super("ambient_particles", "cobalmoon.module.ambient_particles", "cobalmoon.module.ambient_particles.desc", Category.ATMOSPHERE);
            on(Events.ClientTick.class, e -> tick());
        }

        private void tick() {
            Minecraft mc = Minecraft.getInstance();
            ClientLevel level = mc.level;
            Player p = mc.player;
            if (level == null || p == null || mc.isPaused()) return;
            RandomSource rnd = level.getRandom();
            double r = radius.get();
            for (int i = 0; i < density.intValue(); i++) {
                double x = p.getX() + (rnd.nextDouble() * 2 - 1) * r;
                double y = p.getY() + rnd.nextDouble() * r * 0.6 - 1;
                double z = p.getZ() + (rnd.nextDouble() * 2 - 1) * r;
                ParticleOptions opt = switch (style.get()) {
                    case STARDUST -> ParticleTypes.END_ROD;
                    case COBALT -> COBALT_DUST;
                    case FIREFLIES -> ParticleTypes.FIREFLY;
                    case SNOW -> ParticleTypes.SNOWFLAKE;
                    case SPARKS -> ParticleTypes.ELECTRIC_SPARK;
                };
                double vx = (rnd.nextDouble() - 0.5) * 0.02, vz = (rnd.nextDouble() - 0.5) * 0.02;
                double vy = style.get() == Style.SNOW ? -0.03 : (rnd.nextDouble() - 0.3) * 0.015;
                level.addParticle(opt, x, y, z, vx, vy, vz);
            }
        }
    }
}
