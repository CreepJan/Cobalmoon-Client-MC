/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.InfoSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.core.sound.CustomSounds;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Crit Sounds: a local sound when one of your hits is a critical hit the server confirmed. The server says so with
 * its "critical hit" animation on the target (the one that makes the crit particles); it counts only for the
 * entity you attacked a moment before, once per attack. Falling or jumping alone never counts. Cosmetic: damage,
 * attack speed, packets and combat are untouched.
 */
public final class CritSounds extends Module {
    /** Sounds that ship with the game. */
    public enum Builtin {
        CRIT(() -> SoundEvents.PLAYER_ATTACK_CRIT), STRONG(() -> SoundEvents.PLAYER_ATTACK_STRONG),
        BELL(() -> SoundEvents.NOTE_BLOCK_BELL.value()), CHIME(() -> SoundEvents.AMETHYST_BLOCK_CHIME),
        PLING(() -> SoundEvents.NOTE_BLOCK_PLING.value()), ORB(() -> SoundEvents.EXPERIENCE_ORB_PICKUP),
        ANVIL(() -> SoundEvents.ANVIL_LAND), BLAST(() -> SoundEvents.FIREWORK_ROCKET_BLAST);

        final Supplier<SoundEvent> event;

        Builtin(Supplier<SoundEvent> event) { this.event = event; }
    }

    /** Weapon categories that can each have their own sound. */
    public enum Weapon { SWORD, AXE, OTHER }

    static final String DEFAULT_SOUND = "builtin:CRIT";

    final StringSetting sound = setting(new StringSetting("sound", "cobalmoon.crit.sound", DEFAULT_SOUND, 200));
    final BooleanSetting perWeapon = setting(new BooleanSetting("per_weapon", "cobalmoon.crit.per_weapon", false));
    final StringSetting soundSword = setting(new StringSetting("sound_sword", "cobalmoon.crit.weapon.sword", DEFAULT_SOUND, 200));
    final StringSetting soundAxe = setting(new StringSetting("sound_axe", "cobalmoon.crit.weapon.axe", DEFAULT_SOUND, 200));
    final StringSetting soundOther = setting(new StringSetting("sound_other", "cobalmoon.crit.weapon.other", DEFAULT_SOUND, 200));
    final NumberSetting volume = setting(new NumberSetting("volume", "cobalmoon.crit.volume", 1, 0, 1, 0.05));
    final NumberSetting pitch = setting(new NumberSetting("pitch", "cobalmoon.crit.pitch", 1, 0.5, 2, 0.05));
    final BooleanSetting randomPitch = setting(new BooleanSetting("random_pitch", "cobalmoon.crit.random_pitch", false));
    final NumberSetting pitchMin = setting(new NumberSetting("pitch_min", "cobalmoon.crit.pitch_min", 0.9, 0.5, 2, 0.05));
    final NumberSetting pitchMax = setting(new NumberSetting("pitch_max", "cobalmoon.crit.pitch_max", 1.2, 0.5, 2, 0.05));
    final NumberSetting delay = setting(new NumberSetting("delay", "cobalmoon.crit.delay", 0, 0, 300, 10));
    final NumberSetting cooldown = setting(new NumberSetting("cooldown", "cobalmoon.crit.cooldown", 80, 0, 500, 10));

    private static volatile CritSounds instance;
    private static CustomSounds custom;
    private static final ScheduledExecutorService LATER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Cobalmoon crit sounds");
        t.setDaemon(true);
        return t;
    });

    // the attack the next crit animation may belong to
    private int lastTarget = Integer.MIN_VALUE;
    private long lastAttack, checkAfter, lastPlayed = Long.MIN_VALUE / 2; // "never"
    private boolean credited, conditionsMet;
    private int confirmed, unconfirmed;
    private static long played, animations;
    private static int lastAnimationEntity;

    /** Crit animations seen at all, and the last one's entity (diagnostics for the game tests). */
    public static String diagnostics() { return "animations=" + animations + " lastEntity=" + lastAnimationEntity + " target=" + (instance == null ? "?" : instance.lastTarget); }

    public CritSounds() {
        super("crit_sounds", "cobalmoon.module.crit_sounds", "cobalmoon.module.crit_sounds.desc", Category.COMBAT);
        setting(new InfoSetting("how", () -> Tr.of("cobalmoon.crit.how")));
        for (var s : new StringSetting[]{sound, soundSword, soundAxe, soundOther}) s.setHidden(true); // chosen in the panel
        randomPitch.onChange(v -> refresh());
        refresh();
        on(Events.Attack.class, e -> attacked(e.entityId(), System.nanoTime(), e.critical()));
        on(Events.HitConfirmed.class, e -> {
            // the hit landed and looked like a crit: if no crit animation follows, count it for the server notice
            if (e.critical() && e.entityId() == lastTarget && conditionsMet) checkAfter = System.nanoTime() + 600_000_000L;
        });
        on(Events.ClientTick.class, e -> {
            if (checkAfter != 0 && System.nanoTime() > checkAfter) {
                if (!credited) unconfirmed++;
                checkAfter = 0;
            }
        });
        on(Events.ServerLeave.class, e -> { confirmed = 0; unconfirmed = 0; });
        instance = this;
    }

    private void refresh() {
        pitch.setHidden(randomPitch.get());
        pitchMin.setHidden(!randomPitch.get());
        pitchMax.setHidden(!randomPitch.get());
    }

    public static CritSounds module() { return instance; }

    public static void init(CustomSounds sounds) { custom = sounds; }

    public static CustomSounds sounds() { return custom; }

    /** How many crit sounds were played (for the game tests). */
    public static long played() { return played; }

    /** True when this server keeps sending hits that look like crits without ever confirming one. */
    public boolean serverSeemsSilent() { return unconfirmed >= 4 && confirmed == 0; }

    public boolean perWeapon() { return perWeapon.get(); }

    public StringSetting soundFor(Weapon w) {
        if (!perWeapon.get()) return sound;
        return switch (w) {
            case SWORD -> soundSword;
            case AXE -> soundAxe;
            case OTHER -> soundOther;
        };
    }

    public StringSetting mainSound() { return sound; }

    // ---- the confirmation --------------------------------------------------------------------------

    /** The server played its critical-hit animation on {@code entityId} (game thread). */
    public static void criticalHitAnimation(int entityId) {
        animations++;
        lastAnimationEntity = entityId;
        CritSounds m = instance;
        if (m == null || !m.isEnabled()) return;
        m.onCrit(entityId, System.nanoTime());
    }

    /** You attacked {@code entityId} (the attack was sent): the next crit animation on it may be yours. */
    void attacked(int entityId, long now, boolean looksCritical) {
        lastTarget = entityId;
        lastAttack = now;
        credited = false;
        conditionsMet = looksCritical;
        checkAfter = 0;
    }

    /** Counts a crit only for the entity you attacked within the last second, once per attack. Tested. */
    boolean onCrit(int entityId, long now) {
        if (entityId != lastTarget || credited || now - lastAttack > 1_000_000_000L) return false;
        credited = true;
        confirmed++;
        if (now - lastPlayed < cooldown.get() * 1_000_000L) return false; // a duplicate right after the last one
        lastPlayed = now;
        long wait = Math.round(delay.get());
        Runnable go = () -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) mc.execute(() -> play(weaponOf(heldItem())));
        };
        if (wait <= 0) go.run();
        else LATER.schedule(go, wait, TimeUnit.MILLISECONDS);
        return true;
    }

    private static ItemStack heldItem() {
        var p = Minecraft.getInstance().player;
        return p == null ? ItemStack.EMPTY : p.getMainHandItem();
    }

    static Weapon weaponOf(ItemStack s) {
        if (s == null || s.isEmpty()) return Weapon.OTHER;
        String path = BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
        if (path.endsWith("_sword")) return Weapon.SWORD;
        if (path.endsWith("_axe")) return Weapon.AXE;
        return Weapon.OTHER;
    }

    // ---- playing (the Test button uses exactly this) ----------------------------------------------------

    /** The pitch for one play: fixed, or random between the two limits. Tested. */
    float pitchNow() {
        if (!randomPitch.get()) return pitch.get().floatValue();
        float a = pitchMin.get().floatValue(), b = pitchMax.get().floatValue();
        float lo = Math.min(a, b), hi = Math.max(a, b);
        return lo + ThreadLocalRandom.current().nextFloat() * (hi - lo);
    }

    /** Plays the sound chosen for a weapon category with the current volume and pitch. */
    public void play(Weapon w) {
        playChoice(soundFor(w).get());
    }

    public void playChoice(String choice) {
        float vol = volume.get().floatValue(), p = pitchNow();
        played++;
        if (choice.startsWith("file:") && custom != null) {
            float master = Minecraft.getInstance().options.getFinalSoundSourceVolume(SoundSource.MASTER);
            custom.play(choice.substring(5), vol * master, p);
            return;
        }
        Builtin b = builtin(choice);
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(b.event.get(), p, vol));
    }

    static Builtin builtin(String choice) {
        if (choice != null && choice.startsWith("builtin:")) {
            try {
                return Builtin.valueOf(choice.substring(8).toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // unknown: the default below
            }
        }
        return Builtin.CRIT;
    }
}
