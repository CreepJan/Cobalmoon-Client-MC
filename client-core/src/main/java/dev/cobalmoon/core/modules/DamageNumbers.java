/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.InfoSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.ui.Tr;
import it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Damage Numbers: when an entity's health goes down (or up, with "show heals"), a number floats up from near it
 * and fades. The number is the change in the health the client is told about (the entity's synced health),
 * never an estimate: if a server hides or rounds other entities' health, the numbers follow what it sends,
 * and the module notices when hits land without any health change and says so in its settings.
 * Read-only: health, damage, attacks, packets and entities are never touched.
 */
public final class DamageNumbers extends Module {
    public enum Targets { PLAYERS, MOBS, BOTH }

    /** Health is watched this far away (blocks). */
    static final double RANGE = 32;
    private static final int MAX_NUMBERS = 48;

    final BooleanSetting showHeals = setting(new BooleanSetting("show_heals", "cobalmoon.dmg.show_heals", false));
    final EnumSetting<Targets> targets = setting(new EnumSetting<>("targets", "cobalmoon.ring.targets", Targets.BOTH,
            t -> "cobalmoon.ring.targets." + t.name().toLowerCase(Locale.ROOT)));
    final ColorSetting damageColor = setting(new ColorSetting("damage_color", "cobalmoon.dmg.damage_color", 0xFFFF6B7A));
    final ColorSetting healColor = setting(new ColorSetting("heal_color", "cobalmoon.dmg.heal_color", 0xFF4ADE9B));
    final NumberSetting size = setting(new NumberSetting("size", "cobalmoon.dmg.size", 1, 0.5, 3, 0.05));
    final NumberSetting duration = setting(new NumberSetting("duration", "cobalmoon.dmg.duration", 1.2, 0.4, 4, 0.1));
    final NumberSetting rise = setting(new NumberSetting("rise", "cobalmoon.dmg.rise", 0.8, 0, 3, 0.05));
    final NumberSetting opacity = setting(new NumberSetting("opacity", "cobalmoon.glint.opacity", 1, 0.1, 1, 0.05));
    final NumberSetting decimals = setting(new NumberSetting("decimals", "cobalmoon.dmg.decimals", 1, 0, 2, 1));
    final BooleanSetting group = setting(new BooleanSetting("group", "cobalmoon.dmg.group", true));
    final NumberSetting groupWindow = setting(new NumberSetting("group_window", "cobalmoon.dmg.group_window", 300, 50, 1000, 50));

    private static volatile DamageNumbers instance;

    public DamageNumbers() {
        super("damage_numbers", "cobalmoon.module.damage_numbers", "cobalmoon.module.damage_numbers.desc", Category.VISUAL);
        setting(new InfoSetting("accuracy", () -> Tr.of("cobalmoon.dmg.accuracy")));
        showHeals.onChange(v -> healColor.setHidden(!v));
        group.onChange(v -> groupWindow.setHidden(!v));
        healColor.setHidden(!showHeals.get());
        groupWindow.setHidden(!group.get());
        instance = this;
    }

    public static DamageNumbers module() { return instance; }

    public ColorSetting damageColorSetting() { return damageColor; }

    public ColorSetting healColorSetting() { return healColor; }

    public boolean showsHeals() { return showHeals.get(); }

    // ---- watching health --------------------------------------------------------------------------------

    /** A floating number: where it started (world), its value and sign, and when it was (last) updated. */
    public static final class Floating {
        final int entity;
        public final double x, y, z;
        public float amount;
        public final boolean heal;
        public long born, updated;

        Floating(int entity, double x, double y, double z, float amount, boolean heal, long now) {
            this.entity = entity;
            this.x = x;
            this.y = y;
            this.z = z;
            this.amount = amount;
            this.heal = heal;
            born = updated = now;
        }
    }

    private final Int2FloatOpenHashMap lastHealth = new Int2FloatOpenHashMap();
    private final List<Floating> numbers = new ArrayList<>();
    private final Random random = new Random();
    private ClientLevel lastLevel;
    private static long spawned;

    /** Numbers created so far (lets the game tests see it ran). */
    public static long spawned() { return spawned; }

    private static volatile String lastShown = "";

    /** The text of the last number created (for the game tests). */
    public static String lastShown() { return lastShown; }

    /** Called every client tick: compares each nearby entity's health with last tick's. */
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer me = mc.player;
        if (level != lastLevel) {
            lastHealth.clear();
            numbers.clear();
            lastLevel = level;
        }
        if (!isEnabled() || level == null || me == null) return;
        long now = System.currentTimeMillis();
        Int2FloatOpenHashMap seen = new Int2FloatOpenHashMap();
        double r2 = RANGE * RANGE;
        for (Entity e : level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity le) || e instanceof ArmorStand || e.distanceToSqr(me) > r2) continue;
            boolean player = e instanceof Player;
            if (e == me || !accepts(player)) continue;
            float health = le.getHealth();
            seen.put(e.getId(), health);
            if (!lastHealth.containsKey(e.getId())) continue; // first sight: nothing to compare yet
            float before = lastHealth.get(e.getId());
            float delta = health - before;
            dev.cobalmoon.core.combat.HealthWatch.see(le);
            if (Math.abs(delta) < 0.01f || !Float.isFinite(delta)) continue;
            if (delta > 0 && !showHeals.get()) continue;
            if (!me.hasLineOfSight(e)) continue; // never reveal anything behind walls
            add(e, Math.abs(delta), delta > 0, now);
        }
        lastHealth.clear();
        lastHealth.putAll(seen);
        numbers.removeIf(n -> now - n.updated > durationMs());
    }

    boolean accepts(boolean player) {
        return switch (targets.get()) {
            case PLAYERS -> player;
            case MOBS -> !player;
            case BOTH -> true;
        };
    }

    /** True when most hits on players (or mobs) here came with no health change: the server hides it. */
    public boolean playersHidden() { return dev.cobalmoon.core.combat.HealthWatch.playersHidden(); }

    public boolean mobsHidden() { return dev.cobalmoon.core.combat.HealthWatch.mobsHidden(); }

    private void add(Entity e, float amount, boolean heal, long now) {
        if (group.get()) {
            for (Floating n : numbers) {
                if (n.entity == e.getId() && n.heal == heal && now - n.updated <= groupWindow.get()) {
                    n.amount += amount; // a quick series of hits reads as one number
                    n.updated = now;
                    return;
                }
            }
        }
        // a different spot each time, around the top of the entity
        double a = random.nextDouble() * Math.PI * 2, d = 0.25 + random.nextDouble() * 0.35;
        double x = e.getX() + Math.cos(a) * d * Math.max(0.6, e.getBbWidth());
        double z = e.getZ() + Math.sin(a) * d * Math.max(0.6, e.getBbWidth());
        double y = e.getY() + e.getBbHeight() * (0.75 + random.nextDouble() * 0.3);
        numbers.add(new Floating(e.getId(), x, y, z, amount, heal, now));
        lastShown = format(amount, heal);
        if (numbers.size() > MAX_NUMBERS) numbers.remove(0);
        spawned++;
    }

    long durationMs() { return Math.round(duration.get() * 1000); }

    /** The text of a number: the change in health points, with the chosen decimals (heals with a plus). */
    public String format(float amount, boolean heal) {
        int dec = decimals.intValue();
        String s = String.format(Locale.ROOT, "%." + dec + "f", amount);
        return heal ? "+" + s : s;
    }

    // ---- drawing ----------------------------------------------------------------------------------------

    private static final Matrix4f VIEW = new Matrix4f(), PROJECTION = new Matrix4f();
    private static volatile Vec3 camera;

    /** The world render hands over this frame's camera so numbers can be placed on screen. */
    public static void captureCamera(Vec3 pos, Matrix4f viewRotation, Matrix4f projection) {
        synchronized (VIEW) {
            VIEW.set(viewRotation);
            PROJECTION.set(projection);
            camera = pos;
        }
    }

    /** Draws the floating numbers over the world (called with the HUD, before its elements). */
    public void drawHud(GuiCanvas c) {
        Vec3 cam = camera;
        if (!isEnabled() || cam == null || numbers.isEmpty()) return;
        long now = System.currentTimeMillis();
        float gs = (float) Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
        int sw = c.screenWidth(), sh = c.screenHeight();
        Matrix4f m;
        synchronized (VIEW) {
            m = new Matrix4f(PROJECTION).mul(VIEW);
        }
        c.push(0, 0, 1f / gs); // real pixels: the font stays sharp
        try {
            for (Iterator<Floating> it = numbers.iterator(); it.hasNext(); ) {
                Floating n = it.next();
                float t = (now - n.born) / (float) durationMs();
                if (t >= 1f) continue;
                double up = rise.get() * (now - n.born) / 1000.0;
                Vector4f p = m.transform(new Vector4f((float) (n.x - cam.x), (float) (n.y + up - cam.y), (float) (n.z - cam.z), 1f));
                if (p.w <= 0.05f) continue; // behind the camera
                float sx = (p.x / p.w * 0.5f + 0.5f) * sw * gs, sy = (0.5f - p.y / p.w * 0.5f) * sh * gs;
                // never parked over the crosshair: fade out within a small circle around it
                float dx = sx - sw * gs / 2f, dy = sy - sh * gs / 2f, dist = (float) Math.sqrt(dx * dx + dy * dy);
                float clear = Math.max(0f, Math.min(1f, (dist - 18 * gs) / (22 * gs)));
                float alpha = fade(t) * opacity.get().floatValue() * (0.25f + 0.75f * clear);
                int px = Math.round(13 * gs * size.get().floatValue() * Math.min(1.6f, 6f / Math.max(2.5f, p.w) + 0.55f));
                drawNumber(c, format(n.amount, n.heal), sx, sy, px, n.heal ? healColor.get() : damageColor.get(), alpha, popScale(now - n.updated));
            }
        } finally {
            c.pop();
        }
    }

    /** A number for the menu preview: offset from the figure's head (blocks), text, colour, alpha and pop. */
    public record PreviewNumber(float x, float y, String text, int argb, float alpha, float scale) {}

    /**
     * The preview: a hit every 0.7 s at a new spot around the head (larger every third one, and a heal now and
     * then with "show heals"), aged, risen and faded exactly like in game.
     */
    public List<PreviewNumber> preview(long now) {
        List<PreviewNumber> out = new ArrayList<>();
        long every = 700, dur = durationMs();
        long first = (now - dur) / every;
        for (long k = Math.max(0, first); k <= now / every; k++) {
            long born = k * every, age = now - born;
            if (age < 0 || age >= dur) continue;
            Random r = new Random(k * 7919);
            boolean heal = showHeals.get() && k % 4 == 3;
            float amount = heal ? 2f : (k % 3 == 0 ? 7f : 3.5f + r.nextInt(4) * 0.5f);
            double a = r.nextDouble() * Math.PI * 2, d = 0.25 + r.nextDouble() * 0.35;
            float x = (float) (Math.cos(a) * d), y = (float) (-0.1 + r.nextDouble() * 0.3 + rise.get() * age / 1000.0);
            float t = age / (float) dur;
            out.add(new PreviewNumber(x, y, format(amount, heal), heal ? healColor.get() : damageColor.get(),
                    fade(t) * opacity.get().floatValue(), popScale(age)));
        }
        return out;
    }

    public float sizeFactor() { return size.get().floatValue(); }

    /** Fade: quickly in, steady, then out over the last third. */
    static float fade(float t) {
        if (t < 0.08f) return t / 0.08f;
        if (t > 0.66f) return Math.max(0f, (1f - t) / 0.34f);
        return 1f;
    }

    /** A small "pop" when a number appears or a grouped hit is added. */
    static float popScale(long sinceUpdate) {
        float u = Math.min(1f, sinceUpdate / 160f);
        return 1f + 0.25f * (1f - u) * (1f - u);
    }

    /** One number, centred on (x, y), with a soft dark outline so it reads on any background. Shared with the preview. */
    public static void drawNumber(GuiCanvas c, String text, float x, float y, int sizePx, int argb, float alpha, float scale) {
        int s = Math.max(6, Math.round(sizePx * scale));
        int w = c.uiWidth(text, s, true);
        int tx = Math.round(x - w / 2f), ty = Math.round(y - s / 2f);
        int a = Math.round(Math.max(0f, Math.min(1f, alpha)) * ((argb >>> 24) / 255f) * 255);
        if (a <= 2) return;
        int shadow = (Math.round(a * 0.55f) << 24) | 0x05080F;
        int o = Math.max(1, s / 12);
        c.uiText(text, tx + o, ty + o, s, true, shadow);
        c.uiText(text, tx - o / 2, ty + o, s, true, (Math.round(a * 0.35f) << 24) | 0x05080F);
        c.uiText(text, tx, ty, s, true, (a << 24) | (argb & 0xFFFFFF));
    }
}
