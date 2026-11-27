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
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Visual tweaks whose hooks live in version-specific mixins; the logic is shared here. */
public final class VisualModules {
    private VisualModules() {}

    /** Lowers the first-person fire overlay. */
    public static final class LowFire extends Module {
        private static volatile LowFire instance;
        private final NumberSetting height = setting(new NumberSetting("height", "cobalmoon.setting.low.height", 0.3, 0, 0.6, 0.05));

        public LowFire() {
            super("low_fire", "cobalmoon.module.low_fire", "cobalmoon.module.low_fire.desc", Category.VISUAL);
            instance = this;
        }

        /** Downward offset (in screen-space units) applied before the fire overlay is drawn. */
        public static float offset() {
            LowFire m = instance;
            return m != null && m.isEnabled() ? m.height.get().floatValue() : 0f;
        }
    }

    /** Lowers the shield in first person so it covers less of the screen. */
    public static final class LowShield extends Module {
        private static volatile LowShield instance;
        private final NumberSetting height = setting(new NumberSetting("height", "cobalmoon.setting.low.height", 0.2, 0, 0.6, 0.05));

        public LowShield() {
            super("low_shield", "cobalmoon.module.low_shield", "cobalmoon.module.low_shield.desc", Category.VISUAL);
            instance = this;
        }

        public static float offset() {
            LowShield m = instance;
            return m != null && m.isEnabled() ? m.height.get().floatValue() : 0f;
        }
    }

    /** Removes distance fog (the haze at the edge of the render distance). Fog under water, in lava,
     *  blindness and similar effects is left untouched. */
    public static final class NoFog extends Module {
        private static volatile NoFog instance;

        public NoFog() {
            super("no_fog", "cobalmoon.module.no_fog", "cobalmoon.module.no_fog.desc", Category.VISUAL);
            instance = this;
        }

        public static void apply(FogData fog) {
            NoFog m = instance;
            if (m == null || !m.isEnabled()) return;
            fog.renderDistanceStart = 100_000f;
            fog.renderDistanceEnd = 100_001f;
        }
    }

    /** Extra hit particles on confirmed hits. */
    public static final class Particles extends Module {
        private final NumberSetting multiplier = setting(new NumberSetting("multiplier", "cobalmoon.setting.particles.multiplier", 2, 1, 5, 1));
        private final BooleanSetting alwaysSharpness = setting(new BooleanSetting("always_sharpness", "cobalmoon.setting.particles.always_sharpness", false));
        private final BooleanSetting alwaysCrit = setting(new BooleanSetting("always_crit", "cobalmoon.setting.particles.always_crit", false));

        public Particles() {
            super("particles", "cobalmoon.module.particles", "cobalmoon.module.particles.desc", Category.VISUAL);
            on(Events.HitConfirmed.class, e -> {
                Minecraft mc = Minecraft.getInstance();
                if (mc.level == null) return;
                Entity target = mc.level.getEntity(e.entityId());
                if (target == null) return;
                // Vanilla already spawns one burst on a real critical hit; add the rest.
                int critBursts = e.critical() ? multiplier.intValue() - 1 : (alwaysCrit.get() ? multiplier.intValue() : 0);
                for (int i = 0; i < critBursts; i++) mc.particleEngine.createTrackingEmitter(target, ParticleTypes.CRIT);
                if (alwaysSharpness.get()) {
                    for (int i = 0; i < multiplier.intValue(); i++) mc.particleEngine.createTrackingEmitter(target, ParticleTypes.ENCHANTED_HIT);
                }
            });
        }
    }

    /** Plays a sound when one of your hits lands. */
    public static final class Hitsounds extends Module {
        /** Minecraft's sounds, then Cobalmoon's own (original, synthesised: tools/sounds/hitsounds.py), then a resource pack's. */
        public enum Sound { ORB, BELL, PLING, HAT, ARROW, TICK, DING, SHIELD, POP, PUNCH, CHIME, ZAP, FILE, CUSTOM }

        private final EnumSetting<Sound> sound = setting(new EnumSetting<>("sound", "cobalmoon.setting.hitsounds.sound", Sound.ORB,
                s -> "cobalmoon.hitsounds.sound." + s.name().toLowerCase(Locale.ROOT)));
        private final NumberSetting volume = setting(new NumberSetting("volume", "cobalmoon.setting.hitsounds.volume", 0.6, 0.05, 1, 0.05));
        private final NumberSetting pitch = setting(new NumberSetting("pitch", "cobalmoon.setting.hitsounds.pitch", 1.0, 0.5, 2, 0.05));
        /**
         * Off by default (it used to be on, so hits on mobs made no sound and only Minecraft's own crit sound was heard);
         * a new key, so the old "on" saved in configs does not keep hiding the sound.
         */
        private final BooleanSetting playersOnly = setting(new BooleanSetting("only_players", "cobalmoon.setting.hitsounds.players_only", false));
        private final BooleanSetting critPitch = setting(new BooleanSetting("crit_pitch", "cobalmoon.setting.hitsounds.crit_pitch", true));
        private final BooleanSetting comboPitch = setting(new BooleanSetting("combo_pitch", "cobalmoon.setting.hitsounds.combo_pitch", false));
        private final NumberSetting comboStep = setting(new NumberSetting("combo_step", "cobalmoon.setting.hitsounds.combo_step", 0.06, 0.01, 0.25, 0.01));
        private final NumberSetting comboMax = setting(new NumberSetting("combo_max", "cobalmoon.setting.hitsounds.combo_max", 2.0, 1.0, 2.0, 0.05));
        /** Same combo rule as the Combo HUD: hits in a row on one target, without being hit back. */
        private final CombatHudModules.ComboCounter combo = new CombatHudModules.ComboCounter();
        private static final long COMBO_TIMEOUT_NANOS = 3_000_000_000L;
        private static long played;

        /** How many hitsounds were played (for tests). */
        public static long played() { return played; }

        /** Resource packs can replace this sound (assets/cobalmoon/sounds.json → "hitsound.custom"). */
        static final SoundEvent CUSTOM = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("cobalmoon", "hitsound.custom"));

        /** Your attached file's name in Cobalmoon's sound folder (shared with Crit and Kill Sounds; saved with the config and profiles). */
        private final dev.cobalmoon.api.setting.StringSetting file = setting(new dev.cobalmoon.api.setting.StringSetting("file", "cobalmoon.setting.hitsounds.file", "", 200));
        static final SoundEvent USER = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("cobalmoon", "hitsound.user"));
        private String attachNote = "";

        /** Cobalmoon's sound folder (the one Crit Sounds and Kill Sounds import into). */
        static Path folder() {
            var s = CritSounds.sounds();
            return s != null ? s.folder() : net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("cobalmoon/sounds");
        }

        public Hitsounds() {
            super("hitsounds", "cobalmoon.module.hitsounds", "cobalmoon.module.hitsounds.desc", Category.COMBAT);
            file.setHidden(true);
            setting(new dev.cobalmoon.api.setting.ActionSetting("attach", "cobalmoon.setting.hitsounds.attach", this::attach));
            setting(new dev.cobalmoon.api.setting.InfoSetting("file_info", this::fileInfo));
            file.onChange(v -> loadFile());
            sound.onChange(v -> loadFile());
            setting(new dev.cobalmoon.api.setting.ActionSetting("test", "cobalmoon.setting.hitsounds.test", () -> play(pitch.get().floatValue())));
            comboStep.setHidden(!comboPitch.get());
            comboMax.setHidden(!comboPitch.get());
            comboPitch.onChange(v -> {
                comboStep.setHidden(!v);
                comboMax.setHidden(!v);
            });
            on(Events.PlayerHurt.class, e -> combo.reset());
            on(Events.ServerLeave.class, e -> combo.reset());
            on(Events.HitConfirmed.class, e -> {
                if (playersOnly.get() && !e.targetIsPlayer()) return;
                long now = System.nanoTime();
                combo.hit(e.entityId(), now, COMBO_TIMEOUT_NANOS);
                float p = pitch.get().floatValue() * (critPitch.get() && e.critical() ? 1.25f : 1f);
                if (comboPitch.get()) {
                    p = comboPitch(p, combo.value(now, COMBO_TIMEOUT_NANOS), comboStep.get().floatValue(), comboMax.get().floatValue());
                }
                play(p);
            });
        }

        /** Opens the file picker; the chosen MP3/WAV/OGG is copied into Cobalmoon's folder and chosen as the sound. */
        private void attach() {
            dev.cobalmoon.core.compat.Platform.pickAudioFile(dev.cobalmoon.core.ui.Tr.of("cobalmoon.setting.hitsounds.attach"), dev.cobalmoon.core.ui.Tr.of("cobalmoon.crit.filter"), path -> {
                if (path == null) return;
                try {
                    Path src = Path.of(path);
                    if (!dev.cobalmoon.core.sound.CustomSounds.supportedName(src.getFileName().toString())) {
                        attachNote = dev.cobalmoon.core.ui.Tr.of("cobalmoon.hitsounds.file.unsupported");
                        return;
                    }
                    if (CritSounds.sounds() == null) return;
                    String name = CritSounds.sounds().importFile(src); // checked: it really decodes
                    attachNote = "";
                    file.set(name);
                    sound.set(Sound.FILE);
                    loadFile();
                } catch (Exception e) {
                    attachNote = dev.cobalmoon.core.ui.Tr.of("cobalmoon.hitsounds.file.error", String.valueOf(e.getMessage()));
                }
            });
        }

        /** Loads the attached file when it is the chosen sound (decoded once, in the background). */
        private void loadFile() {
            String name = file.get();
            if (sound.get() != Sound.FILE || name.isBlank()) return;
            dev.cobalmoon.core.sound.UserSound.load(folder().resolve(name));
        }

        @Override
        protected void onEnable() { loadFile(); }

        /** The line under "Attach file": what is attached and whether it is ready. */
        private String fileInfo() {
            if (!attachNote.isEmpty()) return attachNote;
            String name = file.get();
            if (name.isBlank()) return dev.cobalmoon.core.ui.Tr.of("cobalmoon.hitsounds.file.none");
            if (sound.get() != Sound.FILE) return dev.cobalmoon.core.ui.Tr.of("cobalmoon.hitsounds.file.not_chosen", name);
            return switch (dev.cobalmoon.core.sound.UserSound.state()) {
                case READY -> dev.cobalmoon.core.ui.Tr.of("cobalmoon.hitsounds.file.ready", name,
                        String.format(Locale.ROOT, "%.2f", dev.cobalmoon.core.sound.UserSound.seconds()));
                case LOADING -> dev.cobalmoon.core.ui.Tr.of("cobalmoon.hitsounds.file.loading", name);
                case FAILED -> dev.cobalmoon.core.ui.Tr.of("cobalmoon.hitsounds.file.failed", name, dev.cobalmoon.core.sound.UserSound.error());
                case NONE -> dev.cobalmoon.core.ui.Tr.of("cobalmoon.hitsounds.file.none");
            };
        }

        private void play(float p) {
            if (sound.get() == Sound.FILE && dev.cobalmoon.core.sound.UserSound.buffer() == null) return; // not ready: silence, not the placeholder
            played++;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event(sound.get()), p, volume.get().floatValue()));
        }

        private static final java.util.Map<Sound, SoundEvent> OWN = new java.util.EnumMap<>(Sound.class);

        /** Cobalmoon's own sound for a choice (registered in assets/cobalmoon/sounds.json as hitsound.<name>). */
        private static SoundEvent own(Sound s) {
            return OWN.computeIfAbsent(s, k -> SoundEvent.createVariableRangeEvent(
                    Identifier.fromNamespaceAndPath("cobalmoon", "hitsound." + k.name().toLowerCase(Locale.ROOT))));
        }

        /**
         * Pitch for the {@code combo}-th hit in a row: the first hit plays at {@code base}, each next one
         * {@code step} higher, never above {@code max} (Minecraft plays at most 2.0) nor below the base. Pure; tested.
         */
        public static float comboPitch(float base, int combo, float step, float max) {
            float p = base + Math.max(0, combo - 1) * step;
            return Math.max(base, Math.min(Math.max(base, max), p));
        }

        static SoundEvent event(Sound s) {
            return switch (s) {
                case ORB -> SoundEvents.EXPERIENCE_ORB_PICKUP;
                case BELL -> SoundEvents.NOTE_BLOCK_BELL.value();
                case PLING -> SoundEvents.NOTE_BLOCK_PLING.value();
                case HAT -> SoundEvents.NOTE_BLOCK_HAT.value();
                case ARROW -> SoundEvents.ARROW_HIT_PLAYER;
                case TICK, DING, SHIELD, POP, PUNCH, CHIME, ZAP -> own(s);
                case FILE -> USER;
                case CUSTOM -> CUSTOM;
            };
        }
    }
}
