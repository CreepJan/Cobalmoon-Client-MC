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
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.combat.HealthWatch;
import dev.cobalmoon.core.compat.Platform;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.render.HeartSprites;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Health Indicators: hearts or a number over mobs and players.
 *
 * <p>It shows only what the client already has: an entity's health as the server sent it ({@code getHealth()}) and,
 * for players, the absorption the server sends with them. Many servers send other players' health as a fake value;
 * {@link HealthWatch} notices that from hits that never change it, and then the indicator shows "?" instead of a
 * number. Nothing is asked from the server. An indicator is drawn only when you can see the entity (a line of sight
 * through blocks and not invisible to you), never through walls. The list of entities is chosen once per tick
 * (nearest first, at most {@link #MAX_SHOWN}); each frame only places and draws them. Same in 1.21.11 and 26.3.
 */
public final class HealthIndicators extends Module {
    public enum Style { HEARTS, NUMBERS }

    static final int MAX_SHOWN = 30;
    private static HealthIndicators instance;

    final BooleanSetting passive = setting(new BooleanSetting("passive", "cobalmoon.health.passive", true));
    final BooleanSetting hostile = setting(new BooleanSetting("hostile", "cobalmoon.health.hostile", true));
    final BooleanSetting players = setting(new BooleanSetting("players", "cobalmoon.health.players", true));
    final BooleanSetting self = setting(new BooleanSetting("self", "cobalmoon.health.self", false));
    final NumberSetting range = setting(new NumberSetting("range", "cobalmoon.health.range", 24, 4, 64, 1));
    final BooleanSetting onlyRecent = setting(new BooleanSetting("only_recent", "cobalmoon.health.only_recent", false));
    final NumberSetting recentSeconds = setting(new NumberSetting("recent_seconds", "cobalmoon.health.recent_seconds", 5, 1, 30, 1));
    final BooleanSetting onlyDamaged = setting(new BooleanSetting("only_damaged", "cobalmoon.health.only_damaged", false));
    final BooleanSetting onlyAimed = setting(new BooleanSetting("only_aimed", "cobalmoon.health.only_aimed", false));
    final NumberSetting aimRange = setting(new NumberSetting("aim_range", "cobalmoon.health.aim_range", 16, 3, 64, 1));

    final EnumSetting<Style> style = setting(new EnumSetting<>("style", "cobalmoon.health.style", Style.HEARTS,
            v -> "cobalmoon.health.style." + v.name().toLowerCase(Locale.ROOT)));
    final NumberSetting perRow = setting(new NumberSetting("per_row", "cobalmoon.health.per_row", 10, 3, 20, 1));
    final ColorSetting textColor = setting(new ColorSetting("text_color", "cobalmoon.health.text_color", 0xFFFF6B7A));
    final BooleanSetting shadow = setting(new BooleanSetting("shadow", "cobalmoon.health.shadow", true));
    final BooleanSetting background = setting(new BooleanSetting("background", "cobalmoon.health.background", true));
    final ColorSetting backgroundColor = setting(new ColorSetting("background_color", "cobalmoon.health.background_color", 0x800A1226));
    final NumberSetting height = setting(new NumberSetting("height", "cobalmoon.health.height", 0.5, -1, 2, 0.05));
    final NumberSetting playerHeight = setting(new NumberSetting("player_height", "cobalmoon.health.player_height", 0.75, -1, 2, 0.05));
    final NumberSetting scale = setting(new NumberSetting("scale", "cobalmoon.health.scale", 1, 0.5, 2, 0.05));
    final NumberSetting opacity = setting(new NumberSetting("opacity", "cobalmoon.health.opacity", 1, 0.1, 1, 0.05));
    final BooleanSetting unknown = setting(new BooleanSetting("unknown", "cobalmoon.health.unknown", true));
    final BooleanSetting customColor = setting(new BooleanSetting("custom_color", "cobalmoon.health.custom_color", false));
    final ColorSetting heartColor = setting(new ColorSetting("heart_color", "cobalmoon.health.heart_color", 0xFF5B86FF));
    final NumberSetting heartSize = setting(new NumberSetting("heart_size", "cobalmoon.health.heart_size", 1, 0.5, 3, 0.05));
    final NumberSetting spacing = setting(new NumberSetting("spacing", "cobalmoon.health.spacing", -1, -2, 4, 1));
    final NumberSetting offsetX = setting(new NumberSetting("offset_x", "cobalmoon.health.offset_x", 0, -40, 40, 1));

    private KeyMapping showAllKey;
    private final List<LivingEntity> shown = new ArrayList<>();
    private final Int2LongOpenHashMap lastHurt = new Int2LongOpenHashMap();

    private static final Matrix4f VIEW = new Matrix4f(), PROJECTION = new Matrix4f(), VP = new Matrix4f();
    private static final Vector4f POINT = new Vector4f();
    private static volatile Vec3 camera;

    public HealthIndicators() {
        super("health_indicators", "cobalmoon.module.health_indicators", "cobalmoon.module.health_indicators.desc", Category.COMBAT);
        instance = this;
        on(Events.ClientTick.class, e -> tick());
        on(Events.ServerLeave.class, e -> { shown.clear(); lastHurt.clear(); });
        for (var s : List.of(onlyRecent, onlyAimed, style, background, customColor)) s.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        recentSeconds.setHidden(!onlyRecent.get());
        aimRange.setHidden(!onlyAimed.get());
        boolean hearts = style.get() == Style.HEARTS;
        perRow.setHidden(!hearts);
        heartSize.setHidden(!hearts);
        spacing.setHidden(!hearts);
        customColor.setHidden(!hearts);
        heartColor.setHidden(!hearts || !customColor.get());
        textColor.setHidden(hearts);
        shadow.setHidden(hearts);
        background.setHidden(hearts);
        backgroundColor.setHidden(hearts || !background.get());
    }

    public static HealthIndicators module() { return instance; }

    @Override
    protected void onEnable() {
        HeartSprites.reload(); // picks up the resource packs in use now
    }

    public void bindKey(KeyMapping k) { showAllKey = k; }

    public KeyMapping key() { return showAllKey; }

    /** The panel's sections: which entities, when, and how it looks. */
    public List<List<Setting<?>>> sections() {
        return List.of(List.of(passive, hostile, players, self, range),
                List.of(onlyRecent, recentSeconds, onlyDamaged, onlyAimed, aimRange),
                List.of(style, perRow, heartSize, spacing, customColor, heartColor, textColor, shadow, background, backgroundColor,
                        height, playerHeight, offsetX, scale, opacity, unknown));
    }

    /** The world render hands over this frame's camera so indicators can be placed on screen. */
    public static void captureCamera(Vec3 pos, Matrix4f viewRotation, Matrix4f projection) {
        HealthIndicators m = instance;
        if (m == null || !m.isEnabled()) return;
        synchronized (VIEW) {
            VIEW.set(viewRotation);
            PROJECTION.set(projection);
            camera = pos;
        }
    }

    // ---- choosing entities (once per tick) ----------------------------------------------------------------

    /** Which kind an entity is for the filters; null when it never gets an indicator (armour stands). Tested. */
    enum Kind { PASSIVE, HOSTILE, PLAYER, SELF }

    static Kind kind(LivingEntity e, Entity me) {
        if (e instanceof ArmorStand) return null;
        if (e == me) return Kind.SELF;
        if (e instanceof Player) return Kind.PLAYER;
        return e instanceof Enemy ? Kind.HOSTILE : Kind.PASSIVE;
    }

    private boolean allowed(Kind k) {
        return switch (k) {
            case PASSIVE -> passive.get();
            case HOSTILE -> hostile.get();
            case PLAYER -> players.get();
            case SELF -> self.get() && !Platform.firstPerson(); // your own, only where you can see yourself
        };
    }

    private void tick() {
        shown.clear();
        Minecraft mc = Minecraft.getInstance();
        if (!isEnabled() || mc.level == null || mc.player == null) return;
        long now = System.currentTimeMillis();
        boolean all = showAllKey != null && !showAllKey.isUnbound() && showAllKey.isDown();
        double r = range.get(), r2 = r * r;
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getViewVector(1f);
        for (Entity en : mc.level.entitiesForRendering()) {
            if (!(en instanceof LivingEntity e) || !e.isAlive()) continue;
            Kind k = kind(e, mc.player);
            if (k == null || !allowed(k)) continue;
            if (e.distanceToSqr(mc.player) > r2) continue;
            HealthWatch.see(e);
            if (e.hurtTime > 0) lastHurt.put(e.getId(), now);
            if (k != Kind.SELF && (e.isInvisibleTo(mc.player) || !mc.player.hasLineOfSight(e))) continue; // never through walls
            if (!all) {
                if (onlyRecent.get() && now - lastHurt.getOrDefault(e.getId(), Long.MIN_VALUE / 2) > recentSeconds.get() * 1000) continue;
                if (onlyDamaged.get() && e.getHealth() >= e.getMaxHealth() && HealthWatch.reliable(e)) continue;
                if (onlyAimed.get() && !aimed(eye, look, e, aimRange.get())) continue;
            }
            shown.add(e);
        }
        shown.sort(Comparator.comparingDouble(e -> e.distanceToSqr(mc.player)));
        while (shown.size() > MAX_SHOWN) shown.remove(shown.size() - 1);
        if (lastHurt.size() > 512) lastHurt.clear();
    }

    /** Whether the line of sight from {@code eye} along {@code look} passes through the entity within {@code range}. Tested. */
    static boolean aimed(Vec3 eye, Vec3 look, LivingEntity e, double range) {
        AABB box = e.getBoundingBox().inflate(0.3);
        return box.contains(eye) || box.clip(eye, eye.add(look.scale(range))).isPresent();
    }

    // ---- drawing (every frame) -------------------------------------------------------------------------------

    /** Indicators over the world, drawn with the HUD (under its elements). */
    public void drawHud(GuiCanvas c) {
        Vec3 cam = camera;
        if (!isEnabled() || cam == null || shown.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        float gs = (float) Math.max(1, mc.getWindow().getGuiScale());
        int sw = c.screenWidth(), sh = c.screenHeight();
        synchronized (VIEW) {
            VP.set(PROJECTION).mul(VIEW);
        }
        c.push(0, 0, 1f / gs); // real pixels
        try {
            for (LivingEntity e : shown) {
                if (e.isRemoved()) continue;
                double x = net.minecraft.util.Mth.lerp(pt, e.xo, e.getX()), y = net.minecraft.util.Mth.lerp(pt, e.yo, e.getY()),
                        z = net.minecraft.util.Mth.lerp(pt, e.zo, e.getZ());
                double up = e.getBbHeight() + (e instanceof Player ? playerHeight.get() : height.get())
                        + (e.shouldShowName() && !(e instanceof Player) ? 0.3 : 0);
                POINT.set((float) (x - cam.x), (float) (y + up - cam.y), (float) (z - cam.z), 1f);
                VP.transform(POINT);
                if (POINT.w <= 0.05f) continue; // behind the camera
                float sx = (POINT.x / POINT.w * 0.5f + 0.5f) * sw * gs, sy = (0.5f - POINT.y / POINT.w * 0.5f) * sh * gs;
                float near = Math.min(1.4f, 6f / Math.max(2.5f, POINT.w) + 0.55f);
                float k = gs * scale.get().floatValue() * near;
                drawIndicator(c, e, sx + offsetX.intValue() * gs * scale.get().floatValue(), sy, k, opacity.get().floatValue());
            }
        } finally {
            c.pop();
        }
    }

    /** Health and absorption known for an entity; health NaN when it cannot be shown. */
    static float[] values(LivingEntity e) {
        float health = HealthWatch.reliable(e) ? e.getHealth() : Float.NaN;
        float absorption = e instanceof Player ? Math.max(0, e.getAbsorptionAmount()) : 0; // mobs: not sent to clients
        return new float[]{health, e.getMaxHealth(), absorption};
    }

    void drawIndicator(GuiCanvas c, LivingEntity e, float cx, float cy, float k, float alpha) {
        float[] v = values(e);
        if (Float.isNaN(v[0])) {
            if (unknown.get()) drawText(c, "? ❤", cx, cy, k, alpha, 0xFF9AA4BC);
            return;
        }
        boolean hearts = style.get() == Style.HEARTS && Math.ceil(v[1] / 2) <= perRow.intValue() * 3;
        if (hearts) drawHearts(c, e, v[0], v[1], v[2], cx, cy, k, alpha);
        else drawText(c, numberText(v[0], v[2]), cx, cy, k, alpha, textColor.get());
    }

    /** "15.5 ❤" with "+4" absorption. Tested. */
    static String numberText(float health, float absorption) {
        String h = Math.abs(health - Math.round(health)) < 0.05 ? String.valueOf(Math.round(health)) : String.format(Locale.ROOT, "%.1f", health);
        return absorption > 0.05 ? h + " ❤ +" + Math.round(absorption) : h + " ❤";
    }

    private void drawText(GuiCanvas c, String s, float cx, float cy, float k, float alpha, int color) {
        int size = Math.max(6, Math.round(8 * k));
        int w = c.uiWidth(s, size, true);
        int x = Math.round(cx - w / 2f), y = Math.round(cy - size);
        if (background.get() && style.get() == Style.NUMBERS || style.get() == Style.HEARTS) {
            int pad = Math.max(1, size / 4);
            int bg = background.get() ? backgroundColor.get() : 0x800A1226;
            c.fill(x - pad, y - pad, x + w + pad, y + size + pad, GuiCanvas.mulAlpha(bg, alpha));
        }
        if (shadow.get()) c.uiText(s, x + Math.max(1, size / 10), y + Math.max(1, size / 10), size, true, GuiCanvas.mulAlpha(0xCC05080F, alpha));
        c.uiText(s, x, y, size, true, GuiCanvas.mulAlpha(color, alpha));
    }

    /** Which heart sprites an entity uses: frozen for anyone fully frozen; poison and wither only for you (only your own effects are known). */
    static HeartSprites.Kind[] heartKinds(LivingEntity e) {
        var me = Minecraft.getInstance().player;
        if (e.isFullyFrozen()) return new HeartSprites.Kind[]{HeartSprites.Kind.FROZEN_FULL, HeartSprites.Kind.FROZEN_HALF};
        if (e == me && me.hasEffect(net.minecraft.world.effect.MobEffects.WITHER))
            return new HeartSprites.Kind[]{HeartSprites.Kind.WITHERED_FULL, HeartSprites.Kind.WITHERED_HALF};
        if (e == me && me.hasEffect(net.minecraft.world.effect.MobEffects.POISON))
            return new HeartSprites.Kind[]{HeartSprites.Kind.POISONED_FULL, HeartSprites.Kind.POISONED_HALF};
        return new HeartSprites.Kind[]{HeartSprites.Kind.FULL, HeartSprites.Kind.HALF};
    }

    /**
     * Hearts laid out like the HUD's: the dark container behind each one, full and half hearts for health, then golden
     * absorption hearts; rows of {@code per row} going up, centred over the entity. Drawn with Minecraft's own sprites
     * at whole multiples of their pixels, so they stay sharp.
     */
    private void drawHearts(GuiCanvas c, LivingEntity e, float health, float max, float absorption, float cx, float cy, float k, float alpha) {
        int full = (int) Math.ceil(max / 2), gold = (int) Math.ceil(absorption / 2), total = full + gold;
        int row = perRow.intValue(), rows = (total + row - 1) / row;
        HeartSprites.Sprite container = HeartSprites.sprite(HeartSprites.Kind.CONTAINER, 0);
        if (container == null) return;
        int px = Math.max(1, Math.round(k * heartSize.get().floatValue())); // one sprite pixel on screen
        int size = 9 * px, step = Math.max(px, size + spacing.intValue() * px), rowStep = size + px;
        int perLine = Math.min(row, total);
        int left = Math.round(cx - (perLine * step - (step - size)) / 2f), top = Math.round(cy - rows * rowStep);
        HeartSprites.Kind[] kinds = heartKinds(e);
        int tint = customColor.get() && kinds[0] == HeartSprites.Kind.FULL ? (heartColor.get() | 0xFF000000) : 0;
        int white = GuiCanvas.mulAlpha(0xFFFFFFFF, alpha);
        for (int i = 0; i < total; i++) {
            int col = i % row, line = rows - 1 - i / row; // first hearts on the bottom row, like the HUD
            int hx = left + col * step, hy = top + line * rowStep;
            draw(c, container, hx, hy, size, white);
            HeartSprites.Sprite heart = null;
            if (i < full) {
                float leftHp = health - i * 2;
                if (leftHp >= 2) heart = HeartSprites.sprite(kinds[0], tint);
                else if (leftHp > 0) heart = HeartSprites.sprite(kinds[1], tint);
            } else {
                float leftAbs = absorption - (i - full) * 2;
                if (leftAbs >= 2) heart = HeartSprites.sprite(HeartSprites.Kind.ABSORBING_FULL, 0);
                else if (leftAbs > 0) heart = HeartSprites.sprite(HeartSprites.Kind.ABSORBING_HALF, 0);
            }
            if (heart != null) draw(c, heart, hx, hy, size, white);
        }
    }

    private static void draw(GuiCanvas c, HeartSprites.Sprite s, int x, int y, int size, int argb) {
        c.image(s.path(), x, y, size, size, s.w(), s.h(), argb);
    }

    /** For tests: how many entities have an indicator now. */
    public int shownCount() { return shown.size(); }
}
