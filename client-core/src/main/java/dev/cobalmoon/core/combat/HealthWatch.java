/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.combat;

import it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Whether this server sends real health for other players and for mobs. A hurt animation starts when the server
 * says an entity was hit; if its synced health never moves within a few ticks around that, the server is hiding
 * (or faking) it. Damage Numbers and Target HUD both ask here, so they always agree. Read-only, per world.
 */
public final class HealthWatch {
    private static final Int2FloatOpenHashMap lastHealth = new Int2FloatOpenHashMap();
    private static Int2IntOpenHashMap lastHurt = new Int2IntOpenHashMap(), hurtNow = new Int2IntOpenHashMap();
    private static final Int2IntOpenHashMap pending = new Int2IntOpenHashMap(), lastChange = new Int2IntOpenHashMap(),
            seenTick = new Int2IntOpenHashMap();
    private static int tick;
    private static ClientLevel level;
    private static int playerHits, playerHitsHidden, mobHits, mobHitsHidden;

    private HealthWatch() {}

    /** Once per client tick, before any {@link #see}: starts a new tick (and forgets everything on a new world). */
    public static void nextTick() {
        ClientLevel now = Minecraft.getInstance().level;
        if (now != level) {
            level = now;
            lastHealth.clear();
            lastHurt.clear();
            hurtNow.clear();
            pending.clear();
            lastChange.clear();
            seenTick.clear();
            playerHits = playerHitsHidden = mobHits = mobHitsHidden = 0;
        }
        tick++;
        lastHurt = hurtNow;
        hurtNow = new Int2IntOpenHashMap();
    }

    /** Looks at one entity this tick (repeated calls in the same tick are ignored). */
    public static void see(LivingEntity e) {
        int id = e.getId();
        if (seenTick.getOrDefault(id, -1) == tick) return;
        seenTick.put(id, tick);
        float health = e.getHealth();
        boolean known = lastHealth.containsKey(id);
        float delta = known ? health - lastHealth.get(id) : 0f;
        lastHealth.put(id, health);
        boolean player = e instanceof Player;
        boolean changed = Math.abs(delta) >= 0.01f;
        if (changed) lastChange.put(id, tick);
        int prevHurt = lastHurt.getOrDefault(id, 0);
        hurtNow.put(id, e.hurtTime);
        if (!known) return;
        if (e.hurtTime > prevHurt) {
            if (player) playerHits++;
            else mobHits++;
            if (tick - lastChange.getOrDefault(id, Integer.MIN_VALUE / 2) > 2) pending.put(id, 0);
        } else if (pending.containsKey(id)) {
            if (changed) {
                pending.remove(id); // it came, a little late: fine
            } else if (pending.get(id) >= 6) {
                pending.remove(id);
                if (e.isAlive()) {
                    if (player) playerHitsHidden++;
                    else mobHitsHidden++;
                }
            } else {
                pending.put(id, pending.get(id) + 1);
            }
        }
    }

    /** True when most hits on other players here came with no health change: their health is not sent. */
    public static boolean playersHidden() { return hidden(playerHits, playerHitsHidden); }

    public static boolean mobsHidden() { return hidden(mobHits, mobHitsHidden); }

    /** The verdict: at least three hits seen, and most of them without any health change. Tested. */
    public static boolean hidden(int hits, int hiddenHits) { return hits >= 3 && hiddenHits * 2 > hits; }

    /**
     * Whether a health value can be shown as it is: the server sends real health for this kind of entity, and the
     * value itself is plausible (a number, within 0..max). Otherwise it must read "not available".
     */
    public static boolean reliable(LivingEntity e) {
        float h = e.getHealth(), max = e.getMaxHealth();
        if (!Float.isFinite(h) || h < 0 || max <= 0 || h > max + 0.01f) return false;
        return e instanceof Player ? !playersHidden() : !mobsHidden();
    }
}
