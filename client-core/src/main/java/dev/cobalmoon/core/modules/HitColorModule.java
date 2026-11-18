/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;

/**
 * Hit Colour: the colour entities flash when they take damage (vanilla: a faint red), with a real 0..100 %
 * opacity, its own duration and a fade-out. Drawing only: damage, health, invulnerability and combat timing are
 * untouched; the hurt flash simply lasts and fades as chosen.
 *
 * <p>How it is drawn: entities sample a small "overlay" texture whose hurt rows hold the flash colour, and the
 * entity shader does {@code mix(overlay.rgb, entity.rgb, overlay.a)}. So the texture's alpha is how much of the
 * entity's own colour stays, i.e. the opposite of the effect's opacity. Each of the 8 hurt rows is painted with
 * a step of the chosen opacity (row 7 = the full value, written as alpha = 1 - opacity, so 100 % is alpha 0 and
 * the colour fully covers the entity), and every entity picks the row for how far its flash has faded.
 */
public final class HitColorModule extends Module {
    /** Vanilla hurt overlay colour (ARGB): alpha 0xB2 keeps 70 % of the entity, so about 30 % red. */
    public static final int VANILLA = 0xB2FF0000;
    /** Hurt rows in the overlay texture (v = 0..7). */
    public static final int ROWS = 8;
    /** Returned by {@link #overlayRow} to leave vanilla in charge, or to draw no flash at all. */
    public static final int VANILLA_ROW = -1, NO_FLASH = -2;

    /** Implemented on the overlay texture by a mixin. */
    public interface Target {
        void cobalmoon$paintHurt(int[] argbPerRow);
    }

    /** Implemented on the living entity render state by a mixin: the hurt row this entity draws with. */
    public interface State {
        int cobalmoon$hitRow();

        void cobalmoon$setHitRow(int row);
    }

    private final ColorSetting color = setting(new ColorSetting("color", "cobalmoon.setting.hitcolor.color", 0xFF52E0D0));
    private final NumberSetting opacity = setting(new NumberSetting("opacity", "cobalmoon.hitcolor.opacity", 60, 0, 100, 1));
    private final NumberSetting duration = setting(new NumberSetting("duration", "cobalmoon.hitcolor.duration", 0.5, 0.1, 2, 0.05));
    private final NumberSetting fade = setting(new NumberSetting("fade", "cobalmoon.hitcolor.fade", 0.15, 0, 1, 0.05));
    private boolean dirty = true;

    private static volatile HitColorModule instance;

    public HitColorModule() {
        super("hit_color", "cobalmoon.module.hit_color", "cobalmoon.module.hit_color.desc", Category.COMBAT);
        color.onChange(c -> dirty = true);
        opacity.onChange(c -> dirty = true);
        on(Events.ClientTick.class, e -> applyIfNeeded());
        instance = this;
    }

    public static HitColorModule module() { return instance; }

    public ColorSetting colorSetting() { return color; }

    /** Effect opacity 0..1 (the slider's percentage, exactly). */
    public float opacity() { return (float) (opacity.get() / 100.0); }

    @Override
    protected void onEnable() {
        dirty = true;
    }

    @Override
    protected void onDisable() {
        paint(vanillaRows());
        starts.clear();
    }

    private void applyIfNeeded() {
        if (dirty && paint(rows(color.get(), opacity()))) dirty = false;
        if (starts.size() > 512) starts.clear(); // stale entities (long gone): cheap to forget
    }

    /**
     * The hurt rows' pixels for a colour (RGB) and opacity: row r carries (r + 1) / 8 of it, written as the
     * alpha the shader expects (how much of the entity stays). Row 7 at 100 % is alpha 0: fully covered. Tested.
     */
    public static int[] rows(int rgb, float opacity) {
        int[] out = new int[ROWS];
        float o = Math.max(0f, Math.min(1f, opacity));
        for (int r = 0; r < ROWS; r++) {
            float effect = o * (r + 1) / ROWS;
            int keep = Math.round((1f - effect) * 255);
            out[r] = (keep << 24) | (rgb & 0xFFFFFF);
        }
        return out;
    }

    static int[] vanillaRows() {
        int[] out = new int[ROWS];
        java.util.Arrays.fill(out, VANILLA);
        return out;
    }

    /** The effect actually drawn for a row (0..1), as the shader blends it: 1 - alpha. */
    public static float effectOf(int argb) { return 1f - (argb >>> 24) / 255f; }

    /** Repaints the overlay texture; false if the renderer does not exist yet. */
    private static boolean paint(int[] rows) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameRenderer == null) return false;
        if (mc.gameRenderer.overlayTexture() instanceof Target t) {
            t.cobalmoon$paintHurt(rows);
            return true;
        }
        return false;
    }

    // ---- per entity: how far its flash has faded -------------------------------------------------------

    private final Int2LongOpenHashMap starts = new Int2LongOpenHashMap();
    private final Int2IntOpenHashMap lastHurt = new Int2IntOpenHashMap();

    /**
     * Which hurt row an entity draws with this frame: {@link #VANILLA_ROW} when the module is off, a row
     * 0..7 while its flash shows (fading through the rows), {@link #NO_FLASH} once it is over.
     */
    public static int overlayRow(LivingEntity e) {
        HitColorModule m = instance;
        if (m == null || !m.isEnabled()) return VANILLA_ROW;
        return m.row(e, System.currentTimeMillis());
    }

    private int row(LivingEntity e, long now) {
        if (e.deathTime > 0) return ROWS - 1; // dying: full colour, as vanilla keeps its red
        int id = e.getId(), prev = lastHurt.getOrDefault(id, 0);
        if (e.hurtTime > prev) starts.put(id, now); // a new hit just arrived
        lastHurt.put(id, e.hurtTime);
        if (!starts.containsKey(id)) return NO_FLASH;
        float level = level(now - starts.get(id), duration.get(), fade.get());
        if (level <= 0f) {
            starts.remove(id);
            return NO_FLASH;
        }
        return rowFor(level);
    }

    /** Flash strength 0..1, {@code ms} after the hit: full for the duration, then a linear fade. Tested. */
    public static float level(long ms, double durationS, double fadeS) {
        double t = ms / 1000.0;
        if (t < durationS) return 1f;
        if (fadeS <= 0 || t >= durationS + fadeS) return 0f;
        return (float) (1 - (t - durationS) / fadeS);
    }

    /** The row for a strength: 1 = row 7 (the full opacity). Tested. */
    public static int rowFor(float level) {
        return Math.max(0, Math.min(ROWS - 1, (int) Math.ceil(level * ROWS) - 1));
    }
}
