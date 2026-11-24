/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudCanvas;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.combat.HealthWatch;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Waila ("What am I looking at?"): a HUD label with the block or entity under the crosshair. It uses the game's own
 * pick ({@code Minecraft.hitResult}), so it only ever describes what you can see and reach, never through walls, and
 * skips entities invisible to you. Everything shown is worked out locally from what the client already has, the same
 * data as F3 or the item tooltips: the translated name, the mod it comes from, and optionally the coordinates, the
 * right tool, the break time with what you hold, the light level and a living entity's health (when the server sends
 * it). Nothing is asked of the server and no hidden state (inventories, contents, effects of others) is read.
 */
public final class Waila extends Module {
    private static Waila instance;

    final BooleanSetting blocks = setting(new BooleanSetting("blocks", "cobalmoon.waila.blocks", true));
    final BooleanSetting entities = setting(new BooleanSetting("entities", "cobalmoon.waila.entities", true));
    final BooleanSetting skipTargetHud = setting(new BooleanSetting("skip_target_hud", "cobalmoon.waila.skip_target_hud", true));

    final BooleanSetting icon = setting(new BooleanSetting("icon", "cobalmoon.waila.icon", true));
    final BooleanSetting mod = setting(new BooleanSetting("mod", "cobalmoon.waila.mod", true));
    final BooleanSetting coords = setting(new BooleanSetting("coords", "cobalmoon.waila.coords", false));
    final BooleanSetting tool = setting(new BooleanSetting("tool", "cobalmoon.waila.tool", true));
    final BooleanSetting breakTime = setting(new BooleanSetting("break_time", "cobalmoon.waila.break_time", false));
    final BooleanSetting light = setting(new BooleanSetting("light", "cobalmoon.waila.light", false));
    final BooleanSetting health = setting(new BooleanSetting("health", "cobalmoon.waila.health", true));

    final BooleanSetting border = setting(new BooleanSetting("border", "cobalmoon.waila.border", true));
    final ColorSetting borderColor = setting(new ColorSetting("border_color", "cobalmoon.waila.border_color", 0x803D6BFF));
    final ColorSetting extraColor = setting(new ColorSetting("extra_color", "cobalmoon.waila.extra_color", 0xFFAFBCDD));

    /** What the label shows now: the icon, the name and the extra lines. Null when nothing is looked at. */
    public record Info(ItemStack icon, String name, List<String> lines) {}

    private volatile Info shown;

    public Waila() {
        super("waila", "cobalmoon.module.waila", "cobalmoon.module.waila.desc", Category.HUD);
        instance = this;
        border.onChange(v -> borderColor.setHidden(!v));
        borderColor.setHidden(!border.get());
        HudLayout l = new HudLayout(Anchor.TOP_CENTER, 0, 4);
        hud(new Label(l));
        on(Events.ClientTick.class, e -> shown = isEnabled() ? look() : null);
    }

    public static Waila module() { return instance; }

    /** The panel's sections: what is described, which details, how the label looks. */
    public List<List<Setting<?>>> sections() {
        return List.of(List.of(blocks, entities, skipTargetHud),
                List.of(icon, mod, coords, tool, breakTime, light, health),
                List.of(border, borderColor, extraColor));
    }

    /** For tests: what the label shows now. */
    public Info shown() { return shown; }

    // ---- what is looked at (once per tick) -----------------------------------------------------------------

    private Info look() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer me = mc.player;
        if (me == null || mc.level == null || dev.cobalmoon.core.compat.Platform.screen() != null) return null;
        HitResult hit = mc.hitResult;
        if (hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK && blocks.get()) return block(mc, me, b);
        if (hit instanceof EntityHitResult eh && entities.get()) return entity(me, eh.getEntity());
        return null;
    }

    private Info block(Minecraft mc, LocalPlayer me, BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir()) return null;
        List<String> lines = new ArrayList<>();
        var key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (mod.get()) lines.add(modName(key.getNamespace()));
        if (coords.get() && !StreamerMode.hidesWailaCoords()) lines.add(Tr.of("cobalmoon.waila.at", pos.getX(), pos.getY(), pos.getZ()));
        if (tool.get()) {
            String kind = toolKind(state);
            if (state.requiresCorrectToolForDrops()) {
                lines.add(Tr.of(me.hasCorrectToolForDrops(state) ? "cobalmoon.waila.tool_ok" : "cobalmoon.waila.tool_missing",
                        kind == null ? Tr.of("cobalmoon.waila.tool.any") : Tr.of(kind)));
            } else if (kind != null) {
                lines.add(Tr.of("cobalmoon.waila.tool_best", Tr.of(kind)));
            }
        }
        if (breakTime.get()) {
            float hardness = state.getDestroySpeed(mc.level, pos);
            float perTick = hardness < 0 ? 0 : state.getDestroyProgress(me, mc.level, pos);
            lines.add(breakText(hardness, perTick, me.getAbilities().instabuild));
        }
        if (light.get()) {
            BlockPos p = pos.relative(hit.getDirection()); // the light on the face you look at, as F3 measures it
            lines.add(Tr.of("cobalmoon.waila.light_value", mc.level.getBrightness(LightLayer.BLOCK, p), mc.level.getBrightness(LightLayer.SKY, p)));
        }
        ItemStack stack = icon.get() ? new ItemStack(state.getBlock().asItem()) : ItemStack.EMPTY;
        return new Info(stack, state.getBlock().getName().getString(), lines);
    }

    private Info entity(LocalPlayer me, Entity e) {
        if (e.isInvisibleTo(me)) return null; // never describe what you cannot see
        if (skipTargetHud.get() && e instanceof LivingEntity && TargetHud.showing()) return null; // the card already shows it
        List<String> lines = new ArrayList<>();
        if (mod.get()) lines.add(modName(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getNamespace()));
        if (coords.get() && !StreamerMode.hidesWailaCoords()) lines.add(Tr.of("cobalmoon.waila.at", e.getBlockX(), e.getBlockY(), e.getBlockZ()));
        if (health.get() && e instanceof LivingEntity le) {
            HealthWatch.see(le);
            lines.add(HealthWatch.reliable(le) ? Tr.of("cobalmoon.waila.health_value", HealthIndicators.numberText(le.getHealth(), 0)
                    .replace(" ❤", ""), Math.round(le.getMaxHealth())) : Tr.of("cobalmoon.waila.health_unknown"));
        }
        ItemStack stack = ItemStack.EMPTY;
        if (icon.get()) {
            if (e instanceof ItemEntity item) stack = item.getItem().copy();
            else if (!(e instanceof Player)) stack = dev.cobalmoon.core.compat.Platform.spawnEgg(e.getType());
        }
        return new Info(stack, e.getDisplayName().getString(), lines);
    }

    /** The tool a block is mined with, from Minecraft's own block tags (null when none is better). */
    static String toolKind(BlockState state) {
        if (state.is(BlockTags.MINEABLE_WITH_PICKAXE)) return "cobalmoon.waila.tool.pickaxe";
        if (state.is(BlockTags.MINEABLE_WITH_AXE)) return "cobalmoon.waila.tool.axe";
        if (state.is(BlockTags.MINEABLE_WITH_SHOVEL)) return "cobalmoon.waila.tool.shovel";
        if (state.is(BlockTags.MINEABLE_WITH_HOE)) return "cobalmoon.waila.tool.hoe";
        return null;
    }

    /** "2.35 s", "Instantáneo" or "Irrompible": what breaking it takes with what you hold. Tested. */
    static String breakText(float hardness, float perTick, boolean creative) {
        if (creative) return Tr.of("cobalmoon.waila.break_instant");
        if (hardness < 0 || perTick <= 0) return Tr.of("cobalmoon.waila.break_never");
        if (perTick >= 1f) return Tr.of("cobalmoon.waila.break_instant");
        return Tr.of("cobalmoon.waila.break_time_value", String.format(Locale.ROOT, "%.2f", breakTicks(perTick) / 20f));
    }

    /** Ticks to break a block that progresses {@code perTick} each tick (Minecraft stops at 100 %). Tested. */
    static int breakTicks(float perTick) {
        return (int) Math.ceil(1f / perTick);
    }

    /** The name of the mod a namespace belongs to ("Minecraft" for vanilla). */
    static String modName(String namespace) {
        if ("minecraft".equals(namespace)) return "Minecraft";
        try {
            return net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(namespace)
                    .map(c -> c.getMetadata().getName()).orElse(namespace);
        } catch (RuntimeException | LinkageError e) {
            return namespace;
        }
    }

    // ---- the label -----------------------------------------------------------------------------------------

    private Info sample() {
        return new Info(new ItemStack(net.minecraft.world.item.Items.GRASS_BLOCK), Tr.of("cobalmoon.waila.sample_name"),
                List.of("Minecraft", Tr.of("cobalmoon.waila.tool_best", Tr.of("cobalmoon.waila.tool.shovel"))));
    }

    private static final int PAD = 4, ICON = 16, GAP = 4, LINE = 2;

    private final class Label extends HudElement {
        Label(HudLayout l) {
            super("waila", "cobalmoon.module.waila", l);
        }

        private Info info(boolean preview) {
            Info i = shown;
            return preview && i == null ? sample() : i;
        }

        @Override
        protected boolean shouldRender() { return shown != null; }

        private boolean hasIcon(Info i) { return i != null && !i.icon().isEmpty(); }

        private int pad(HudCanvas c) { return c.style().padding(); }

        private int icon(HudCanvas c) { return c.style().iconSize(); }

        @Override
        public int width(HudCanvas c, boolean preview) {
            Info i = info(preview);
            if (i == null) return 40;
            int w = c.styledWidth(i.name());
            for (String l : i.lines()) w = Math.max(w, c.styledWidth(l));
            return w + pad(c) * 2 + (hasIcon(i) ? icon(c) + GAP : 0);
        }

        @Override
        public int height(HudCanvas c, boolean preview) {
            Info i = info(preview);
            int n = i == null ? 1 : 1 + i.lines().size();
            int text = n * c.lineHeight() + (n - 1) * c.style().lineSpacing();
            return Math.max(text, hasIcon(i) ? icon(c) : 0) + pad(c) * 2;
        }

        @Override
        public void render(HudCanvas c, boolean preview) {
            Info i = info(preview);
            if (i == null) return;
            HudLayout l = layout();
            int w = width(c, preview), h = height(c, preview);
            int pad = pad(c), ic = icon(c), gapLines = c.style().lineSpacing();
            if (border.get()) { // its own edge colour, following the panel's corners
                if (c instanceof GuiCanvas g) dev.cobalmoon.core.render.Panels.ring(g, 0, 0, w, h, c.style(), borderColor.get(), 1);
                else c.outline(0, 0, w, h, borderColor.get());
            }
            int x = pad;
            if (hasIcon(i) && c instanceof GuiCanvas g) {
                g.push(pad, (h - ic) / 2f, ic / 16f);
                try {
                    g.item(i.icon(), 0, 0);
                } finally {
                    g.pop();
                }
                x += ic + GAP;
            } else if (hasIcon(i)) {
                x += ic + GAP;
            }
            int n = 1 + i.lines().size();
            int text = n * c.lineHeight() + (n - 1) * gapLines;
            int y = (h - text) / 2;
            c.styledText(i.name(), x, y, l.textColor, l.shadow);
            for (String line : i.lines()) {
                y += c.lineHeight() + gapLines;
                c.styledText(line, x, y, extraColor.get(), l.shadow);
            }
        }
    }
}
