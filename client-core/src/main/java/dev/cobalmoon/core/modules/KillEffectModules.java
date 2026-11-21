/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.TextHudElement;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LightningBolt;

import java.util.List;

/**
 * Effects when something you hit dies ({@link Events.Kill}). Everything is drawn and played on your client
 * only: the lightning is a visual bolt that cannot hurt or burn anything.
 */
public final class KillEffectModules {
    private KillEffectModules() {}

    /** Client-side entity ids for visual bolts, far from the server's (which count up from 0). */
    private static int nextBoltId = -1_000_000;
    private static int lastBoltId;

    /** Client id of the last visual bolt (for tests); 0 before the first. */
    public static int lastBoltId() { return lastBoltId; }

    /** A visual lightning bolt where the target fell, with vanilla thunder. */
    public static final class Lightning extends Module {
        private final BooleanSetting playersOnly = setting(new BooleanSetting("players_only", "cobalmoon.setting.kill.players_only", true));

        public Lightning() {
            super("kill_lightning", "cobalmoon.module.kill_lightning", "cobalmoon.module.kill_lightning.desc", Category.KILL_EFFECTS);
            on(Events.Kill.class, e -> {
                if (playersOnly.get() && !e.targetIsPlayer()) return;
                strike(e.x(), e.y(), e.z());
            });
        }

        static void strike(double x, double y, double z) {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null) return;
            LightningBolt bolt = dev.cobalmoon.core.compat.Platform.lightningBolt().create(level, EntitySpawnReason.TRIGGERED);
            if (bolt == null) return;
            bolt.setVisualOnly(true);
            bolt.setId(nextBoltId--);
            lastBoltId = bolt.getId();
            bolt.setPos(x, y, z);
            level.addEntity(bolt);
        }
    }

    /** A burst of particles where the target fell. */
    public static final class Burst extends Module {
        public enum Style { COBALT, SPARKS, TOTEM, SOUL, HEARTS }

        private final EnumSetting<Style> style = setting(new EnumSetting<>("style", "cobalmoon.setting.burst.style", Style.COBALT,
                s -> AtmosphereModules.key("cobalmoon.burst.", s)));
        private final NumberSetting amount = setting(new NumberSetting("amount", "cobalmoon.setting.burst.amount", 40, 10, 120, 5));
        private final BooleanSetting playersOnly = setting(new BooleanSetting("players_only", "cobalmoon.setting.kill.players_only", true));

        private static final DustParticleOptions COBALT = new DustParticleOptions(0x3D6BFF, 1.6f);
        private static final DustParticleOptions SKY = new DustParticleOptions(0x9DB6FF, 1.2f);

        public Burst() {
            super("kill_burst", "cobalmoon.module.kill_burst", "cobalmoon.module.kill_burst.desc", Category.KILL_EFFECTS);
            on(Events.Kill.class, e -> {
                if (playersOnly.get() && !e.targetIsPlayer()) return;
                burst(e.x(), e.y(), e.z());
            });
        }

        private void burst(double x, double y, double z) {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null) return;
            RandomSource rnd = level.getRandom();
            int n = amount.intValue();
            for (int i = 0; i < n; i++) {
                // points on a sphere, thrown outwards from the body's centre
                double u = rnd.nextDouble() * 2 - 1, a = rnd.nextDouble() * Math.PI * 2, s = Math.sqrt(1 - u * u);
                double dx = s * Math.cos(a), dy = u, dz = s * Math.sin(a);
                double speed = 0.12 + rnd.nextDouble() * 0.22;
                ParticleOptions opt = switch (style.get()) {
                    case COBALT -> i % 3 == 0 ? ParticleTypes.END_ROD : i % 3 == 1 ? COBALT : SKY;
                    case SPARKS -> i % 2 == 0 ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.FIREWORK;
                    case TOTEM -> ParticleTypes.TOTEM_OF_UNDYING;
                    case SOUL -> i % 2 == 0 ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.SOUL;
                    case HEARTS -> ParticleTypes.HEART;
                };
                level.addParticle(opt, x + dx * 0.3, y + 1.0 + dy * 0.5, z + dz * 0.3, dx * speed, dy * speed + 0.05, dz * speed);
            }
        }
    }

    /**
     * Kill Sounds: a sound of your choice when something you hit dies, one for players and one for mobs. A kill is what
     * {@link Events.Kill} reports: an entity you hit in melee (confirmed by the server's hurt animation) that is then
     * dying, so a critical hit never plays it and a crit sound (Crit Sounds) never stands in for it. Kills by bow, rod
     * or thrown items are not reported reliably and minigame wins (BedWars…) are not something the server announces in
     * a standard way, so there are no separate sounds for them. Sounds play only for you; nothing is sent.
     *
     * <p>A choice is {@code none}, a Cobalmoon sound ({@code kill:CRYSTAL}…), any sound of the game
     * ({@code game:minecraft:entity.player.levelup}, resource packs included) or one of your own files imported in Crit
     * Sounds ({@code file:name}, checked and kept in Cobalmoon's sounds folder). {@code legacy} keeps the old setting.
     */
    public static final class Sound extends Module {
        public enum Kind { CRYSTAL, LEVEL_UP, ORB, BELL, FIREWORK, CUSTOM }

        private final EnumSetting<Kind> kind = setting(new EnumSetting<>("sound", "cobalmoon.setting.killsound.sound", Kind.CRYSTAL,
                k -> AtmosphereModules.key("cobalmoon.killsound.", k)));
        final StringSetting playerSound = setting(new StringSetting("player_sound", "cobalmoon.killsound.player", "legacy", 200));
        final StringSetting mobSound = setting(new StringSetting("mob_sound", "cobalmoon.killsound.mob", "legacy", 200));
        private final NumberSetting volume = setting(new NumberSetting("volume", "cobalmoon.setting.hitsounds.volume", 0.8, 0.05, 1, 0.05));
        private final NumberSetting pitch = setting(new NumberSetting("pitch", "cobalmoon.setting.hitsounds.pitch", 1.0, 0.5, 2, 0.05));
        private final BooleanSetting playersOnly = setting(new BooleanSetting("players_only", "cobalmoon.setting.kill.players_only", true));
        /** What the game-sound list in the panel is filtered by (only for choosing). */
        public final StringSetting filter = setting(new StringSetting("sound_filter", "cobalmoon.killsound.filter", "", 48));

        private static Sound instance;

        public Sound() {
            super("kill_sound", "cobalmoon.module.kill_sound", "cobalmoon.module.kill_sound.desc", Category.KILL_EFFECTS);
            instance = this;
            // the old single setting stays for profiles that use it; the panel shows the two new choices
            kind.setHidden(true);
            playersOnly.setHidden(true);
            playerSound.setHidden(true);
            mobSound.setHidden(true);
            filter.setHidden(true);
            on(Events.Kill.class, e -> playChoice(choiceFor(e.targetIsPlayer())));
        }

        public static Sound module() { return instance; }

        public StringSetting target(boolean player) { return player ? playerSound : mobSound; }

        /** The sound to play for a kill, resolving {@code legacy} to the old setting. Tested. */
        String choiceFor(boolean player) {
            String c = target(player).get();
            if (!"legacy".equals(c)) return c;
            if (!player && playersOnly.get()) return "none";
            return "kill:" + kind.get().name();
        }

        /** What a choice is called in the panel. */
        public String label(boolean player) {
            String c = choiceFor(player);
            if (c.equals("none")) return Tr.of("cobalmoon.killsound.none");
            if (c.startsWith("kill:")) return Tr.of("cobalmoon.killsound." + c.substring(5).toLowerCase(java.util.Locale.ROOT));
            if (c.startsWith("game:")) return c.substring(5);
            if (c.startsWith("file:")) return "\u266a " + c.substring(5);
            return c;
        }

        /** Plays a choice with the current volume and pitch (also the panel's test button). */
        public void playChoice(String choice) {
            if (choice == null || choice.equals("none")) return;
            var sounds = Minecraft.getInstance().getSoundManager();
            float p = pitch.get().floatValue(), v = volume.get().floatValue();
            if (choice.startsWith("file:")) {
                var custom = CritSounds.sounds();
                if (custom == null) return;
                float master = Minecraft.getInstance().options.getFinalSoundSourceVolume(net.minecraft.sounds.SoundSource.MASTER);
                custom.play(choice.substring(5), v * master, p);
                return;
            }
            if (choice.startsWith("game:")) {
                Identifier id = Identifier.tryParse(choice.substring(5));
                if (id != null) sounds.play(SimpleSoundInstance.forUI(SoundEvent.createVariableRangeEvent(id), p, v));
                return;
            }
            Kind k;
            try {
                k = Kind.valueOf(choice.startsWith("kill:") ? choice.substring(5) : "CRYSTAL");
            } catch (IllegalArgumentException e) {
                k = Kind.CRYSTAL;
            }
            switch (k) {
                case CRYSTAL -> {
                    sounds.play(SimpleSoundInstance.forUI(event("cobalmoon", "ui.menu_click"), p * 1.1f, v));
                    sounds.play(SimpleSoundInstance.forUI(event("cobalmoon", "ui.menu_chime"), p, v));
                    sounds.play(SimpleSoundInstance.forUI(event("cobalmoon", "ui.hover_shimmer"), p * 1.2f, v));
                }
                case LEVEL_UP -> sounds.play(SimpleSoundInstance.forUI(event("minecraft", "entity.player.levelup"), p, v));
                case ORB -> sounds.play(SimpleSoundInstance.forUI(event("minecraft", "entity.experience_orb.pickup"), p, v));
                case BELL -> sounds.play(SimpleSoundInstance.forUI(event("minecraft", "block.bell.use"), p, v));
                case FIREWORK -> sounds.play(SimpleSoundInstance.forUI(event("minecraft", "entity.firework_rocket.twinkle"), p, v));
                // Resource packs can replace it: assets/cobalmoon/sounds.json → "killsound.custom"
                case CUSTOM -> sounds.play(SimpleSoundInstance.forUI(event("cobalmoon", "killsound.custom"), p, v));
            }
        }

        /** The game's sounds whose id contains {@code filter} (resource packs included), sorted, at most {@code max}. */
        public static List<String> gameSounds(String filter, int max) {
            String q = filter == null ? "" : filter.trim().toLowerCase(java.util.Locale.ROOT);
            List<String> out = new java.util.ArrayList<>();
            for (Identifier id : Minecraft.getInstance().getSoundManager().getAvailableSounds()) {
                String s = id.toString();
                if (q.isEmpty() || s.contains(q)) out.add(s);
            }
            java.util.Collections.sort(out);
            return out.size() > max ? out.subList(0, max) : out;
        }

        private static SoundEvent event(String ns, String path) {
            return SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(ns, path));
        }
    }

    /** A short notice on screen with the name of who you eliminated, and your streak. */
    public static final class Notice extends Module {
        private final NumberSetting seconds = setting(new NumberSetting("seconds", "cobalmoon.setting.notice.seconds", 3, 1, 8, 0.5));
        private final BooleanSetting streak = setting(new BooleanSetting("streak", "cobalmoon.setting.notice.streak", true));
        private final BooleanSetting playersOnly = setting(new BooleanSetting("players_only", "cobalmoon.setting.kill.players_only", true));

        private String name = "";
        private long shownAt = Long.MIN_VALUE;
        private int count;
        /** Kills within this time of each other add up to a streak. */
        private static final long STREAK_NANOS = 15_000_000_000L;

        public Notice() {
            super("kill_notice", "cobalmoon.module.kill_notice", "cobalmoon.module.kill_notice.desc", Category.KILL_EFFECTS);
            hud(new TextHudElement("kill_notice", "cobalmoon.module.kill_notice", Anchor.BOTTOM_CENTER, 0, 72) {
                @Override
                protected boolean shouldRender() {
                    return visible(System.nanoTime());
                }

                @Override
                protected List<String> lines(boolean preview) {
                    String who = preview && !visible(System.nanoTime()) ? "Steve" : name;
                    int n = preview && !visible(System.nanoTime()) ? 2 : count;
                    String value = streak.get() && n > 1 ? who + "  ×" + n : who;
                    return List.of(labeled(Tr.of("cobalmoon.notice.eliminated"), value));
                }
            });
            on(Events.Kill.class, e -> {
                if (playersOnly.get() && !e.targetIsPlayer()) return;
                long now = System.nanoTime();
                count = shownAt != Long.MIN_VALUE && now - shownAt < STREAK_NANOS ? count + 1 : 1;
                name = e.name();
                shownAt = now;
            });
            on(Events.ServerLeave.class, e -> count = 0);
        }

        boolean visible(long now) {
            return shownAt != Long.MIN_VALUE && now - shownAt < (long) (seconds.get() * 1_000_000_000L);
        }
    }
}
