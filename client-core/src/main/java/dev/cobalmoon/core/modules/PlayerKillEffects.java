/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.combat.DeathMessages;
import dev.cobalmoon.core.killfx.DroneHit;
import dev.cobalmoon.core.killfx.KillCanvas;
import dev.cobalmoon.core.killfx.KillInstance;
import dev.cobalmoon.core.killfx.KillSnapshot;
import dev.cobalmoon.core.killfx.PlayerKillEffect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Player kill effects: an animation at the place where you eliminated another player, chosen from a list of effects
 * (see {@link PlayerKillEffect}, the extension point). Separate from the other Kill Effects modules, which also work on
 * mobs and are untouched.
 *
 * <p>When it fires: the client sees a player you hit in melee dying ({@link Events.Kill}); the server's death message
 * then has to name you as the killer. Without such a message (servers can turn them off or replace them) it only fires
 * if you allow "your last hit" as enough. Mobs, your own death, disconnections and dimension changes never fire it (none
 * of them is a player you hit that dies). Each kill fires once.
 *
 * <p>Only drawing: no entity, item, drop, particle, explosion or packet of the game is created or changed.
 */
public final class PlayerKillEffects extends Module {
    /** The available effects (add new ones here). */
    public enum Effect { DRONE_HIT, DISINTEGRATION, PORTAL, METEOR, CAPSULE, CHECKMATE, LIGHT_CUT, SINGULARITY, BLOOM, EMBLEM }

    /** How sure a kill has to be. */
    public enum Confirm { SERVER_MESSAGE, MESSAGE_OR_LAST_HIT }

    /** Creates a setting in this module (so an effect's settings are saved with the config and profiles). */
    public interface SettingFactory {
        <S extends Setting<?>> S add(S setting);
    }

    final EnumSetting<Effect> effect;
    final EnumSetting<Confirm> confirm;
    final NumberSetting maxActive;
    /** Every effect, made once with its settings (the extension point: one line per effect). */
    private final java.util.Map<Effect, PlayerKillEffect> effects = new java.util.EnumMap<>(Effect.class);

    /** How long a kill waits for the server's death message. */
    static final long CONFIRM_WAIT_MS = 1500;
    /** Two kills of the same player closer than this are one. */
    static final long DUPLICATE_MS = 5000;

    private record Pending(KillSnapshot snapshot, long seenAt) {}

    private final List<Pending> pending = new ArrayList<>();
    private final List<KillInstance> running = new ArrayList<>();
    private final java.util.Map<String, Long> recentVictims = new java.util.HashMap<>();
    private static volatile PlayerKillEffects instance;
    private static long started;

    public PlayerKillEffects() {
        super("player_kill_effects", "cobalmoon.module.player_kill_effects", "cobalmoon.module.player_kill_effects.desc", Category.KILL_EFFECTS);
        effect = setting(new EnumSetting<>("effect", "cobalmoon.pkfx.effect", Effect.DRONE_HIT, e -> "cobalmoon.pkfx.effect." + e.name().toLowerCase(Locale.ROOT)));
        confirm = setting(new EnumSetting<>("confirm", "cobalmoon.pkfx.confirm", Confirm.SERVER_MESSAGE,
                e -> "cobalmoon.pkfx.confirm." + e.name().toLowerCase(Locale.ROOT)));
        maxActive = setting(new NumberSetting("max_active", "cobalmoon.pkfx.max_active", 2, 1, 3, 1));
        effects.put(Effect.DRONE_HIT, new DroneHit(this::setting));
        effects.put(Effect.DISINTEGRATION, new dev.cobalmoon.core.killfx.effects.Disintegration(this::setting));
        effects.put(Effect.PORTAL, new dev.cobalmoon.core.killfx.effects.AbsorptionPortal(this::setting));
        effects.put(Effect.METEOR, new dev.cobalmoon.core.killfx.effects.MeteorImpact(this::setting));
        effects.put(Effect.CAPSULE, new dev.cobalmoon.core.killfx.effects.ExtractionCapsule(this::setting));
        effects.put(Effect.CHECKMATE, new dev.cobalmoon.core.killfx.effects.Checkmate(this::setting));
        effects.put(Effect.LIGHT_CUT, new dev.cobalmoon.core.killfx.effects.LightCut(this::setting));
        effects.put(Effect.SINGULARITY, new dev.cobalmoon.core.killfx.effects.Singularity(this::setting));
        effects.put(Effect.BLOOM, new dev.cobalmoon.core.killfx.effects.StellarBloom(this::setting));
        effects.put(Effect.EMBLEM, new dev.cobalmoon.core.killfx.effects.VictoryEmblem(this::setting));
        for (Setting<?> s : settings()) s.setHidden(true); // the panel draws them, per effect
        effect.onChange(v -> clear());

        on(Events.Kill.class, this::onKill);
        on(Events.ClientTick.class, e -> tick());
        on(Events.ServerLeave.class, e -> {
            clear();
            DeathMessages.clear();
        });
        instance = this;
    }

    public static PlayerKillEffects module() { return instance; }

    /** Instances started so far (for tests). */
    public static long started() { return started; }

    public Effect chosenEffect() { return effect.get(); }

    public void choose(Effect e) { effect.set(e); }

    PlayerKillEffect current() {
        return effects.get(effect.get());
    }

    /** The settings of an effect (shown only for it). */
    public List<Setting<?>> effectSettings(Effect e) {
        return effects.get(e).settings();
    }

    public List<Setting<?>> commonSettings() { return List.of(confirm, maxActive); }

    /** The chosen effect's settings in groups (for the panel). */
    public List<List<Setting<?>>> effectSections() { return current().sections(); }

    public String effectId() { return current().id(); }

    public String sectionTitle(int i) { return current().sectionTitle(i); }

    /** Restores the chosen effect's defaults, or everything. */
    public void resetEffect() {
        for (Setting<?> s : current().settings()) s.reset();
    }

    public void resetAll() {
        for (Setting<?> s : settings()) s.reset();
    }

    public int runningCount() { return running.size(); }

    /** The chosen effect's length in seconds. */
    public float currentDuration() { return current().duration(); }

    @Override
    protected void onDisable() { clear(); }

    /** Ends everything at once (module off, world left, effect changed). */
    public void clear() {
        pending.clear();
        running.clear();
    }

    // ---- detection ---------------------------------------------------------------------------------------

    private void onKill(Events.Kill e) {
        if (!e.targetIsPlayer()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        Entity ent = mc.level.getEntity(e.entityId());
        if (!(ent instanceof AbstractClientPlayer p) || p == mc.player) return;
        long now = System.currentTimeMillis();
        Long last = recentVictims.get(p.getName().getString());
        if (last != null && now - last < DUPLICATE_MS) return; // the same kill seen twice
        recentVictims.put(p.getName().getString(), now);
        pending.add(new Pending(KillSnapshot.of(p, mc.level), now)); // captured now, before the entity goes
    }

    private void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            if (!pending.isEmpty() || !running.isEmpty()) clear();
            return;
        }
        long now = System.currentTimeMillis();
        recentVictims.values().removeIf(t -> now - t > DUPLICATE_MS * 2);
        String you = mc.player.getName().getString(), display = mc.player.getDisplayName().getString();
        for (var it = pending.iterator(); it.hasNext(); ) {
            Pending p = it.next();
            if (p.snapshot().level() != mc.level) { // changed world meanwhile
                it.remove();
                continue;
            }
            var verdict = DeathMessages.verdict(p.snapshot().name(), you, display, now, CONFIRM_WAIT_MS + 3000);
            boolean waited = now - p.seenAt() > CONFIRM_WAIT_MS;
            if (verdict == DeathMessages.Verdict.BY_YOU || (verdict == DeathMessages.Verdict.UNKNOWN && waited && confirm.get() == Confirm.MESSAGE_OR_LAST_HIT)) {
                startEffect(p.snapshot());
                it.remove();
            } else if (verdict == DeathMessages.Verdict.BY_OTHER || waited) {
                it.remove(); // someone else's kill, or no confirmation
            }
        }
    }

    /** Starts the chosen effect for a snapshot; past the limit the oldest one fades out quickly. */
    public void startEffect(KillSnapshot s) {
        long now = System.nanoTime();
        int max = Math.max(1, maxActive.intValue());
        int live = 0;
        for (KillInstance k : running) if (!cancelling(k)) live++;
        for (KillInstance k : running) {
            if (live < max) break;
            if (!cancelling(k)) {
                cancel(k, now);
                live--;
            }
        }
        running.add(new KillInstance(s, current(), now, now ^ s.entityId() * 31L));
        started++;
    }

    /** A preview in front of you: a neutral figure facing you (so it runs away), holding a sword. */
    public void previewInWorld() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        var look = mc.player.getLookAngle();
        double len = Math.max(1e-4, Math.hypot(look.x, look.z));
        double x = mc.player.getX() + look.x / len * 6, z = mc.player.getZ() + look.z / len * 6;
        float yaw = mc.player.getYRot() + 180f; // facing you
        startEffect(KillSnapshot.neutral(x, mc.player.getY(), z, yaw, new ItemStack(Items.DIAMOND_SWORD), mc.level));
    }

    // ---- drawing -----------------------------------------------------------------------------------------

    private static final float CANCEL_SECONDS = 0.35f;

    private static boolean cancelling(KillInstance k) { return Access.cancelledAt(k) != 0; }

    private static void cancel(KillInstance k, long now) { Access.cancel(k, now); }

    /** Whether anything is running (the version hooks skip all work otherwise). */
    public boolean busy() { return !running.isEmpty(); }

    /** Once per frame from the world render. */
    public void draw(KillCanvas c) {
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        for (var it = running.iterator(); it.hasNext(); ) {
            KillInstance k = it.next();
            if (k.snapshot.level() != mc.level) {
                it.remove();
                continue;
            }
            float t = k.time(now);
            float fade = 1f;
            long cancelled = Access.cancelledAt(k);
            if (cancelled != 0) fade = 1f - Math.min(1f, (now - cancelled) / 1e9f / CANCEL_SECONDS);
            if (t > k.effect.duration() || fade <= 0f) {
                it.remove();
                continue;
            }
            Access.startOnce(k);
            k.effect.draw(k, t, fade, c);
        }
    }

    /** Package bridge to the instance's private bookkeeping. */
    private static final class Access {
        static long cancelledAt(KillInstance k) { return dev.cobalmoon.core.killfx.KillInstances.cancelledAt(k); }

        static void cancel(KillInstance k, long now) { dev.cobalmoon.core.killfx.KillInstances.cancel(k, now); }

        static void startOnce(KillInstance k) { dev.cobalmoon.core.killfx.KillInstances.startOnce(k); }
    }
}
