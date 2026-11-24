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
import dev.cobalmoon.api.setting.ActionSetting;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.combat.InputTimeline;
import dev.cobalmoon.core.combat.InputTimeline.Kind;
import dev.cobalmoon.core.combat.InputTimeline.Lane;
import dev.cobalmoon.core.combat.InputTimeline.Technique;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Combat Inputs: your movement keys, sprint, jump and mouse buttons on a scrolling timeline, with your hits and the
 * hits you take marked on it, and the techniques they form (W-tap, S-tap, block-hit, jump reset) named with their
 * timing and counted. To practise any kind of PvP. It only reads your inputs: it never presses a key or clicks.
 */
public final class CombatInputs extends Module {
    private static CombatInputs instance;

    // timeline
    final BooleanSetting timeline = setting(new BooleanSetting("timeline", "cobalmoon.inputs.timeline", true));
    final NumberSetting seconds = setting(new NumberSetting("seconds", "cobalmoon.inputs.seconds", 1.5, 0.5, 4, 0.1));
    final NumberSetting width = setting(new NumberSetting("width", "cobalmoon.inputs.width", 120, 60, 260, 5));
    final NumberSetting laneHeight = setting(new NumberSetting("lane_height", "cobalmoon.inputs.lane_height", 5, 3, 12, 1));
    final BooleanSetting laneW = setting(new BooleanSetting("lane_w", "cobalmoon.inputs.lane_w", true));
    final BooleanSetting laneA = setting(new BooleanSetting("lane_a", "cobalmoon.inputs.lane_a", true));
    final BooleanSetting laneS = setting(new BooleanSetting("lane_s", "cobalmoon.inputs.lane_s", true));
    final BooleanSetting laneD = setting(new BooleanSetting("lane_d", "cobalmoon.inputs.lane_d", true));
    final BooleanSetting laneSprint = setting(new BooleanSetting("lane_sprint", "cobalmoon.inputs.lane_sprint", true));
    final BooleanSetting laneJump = setting(new BooleanSetting("lane_jump", "cobalmoon.inputs.lane_jump", true));
    final BooleanSetting laneLmb = setting(new BooleanSetting("lane_lmb", "cobalmoon.inputs.lane_lmb", true));
    final BooleanSetting laneRmb = setting(new BooleanSetting("lane_rmb", "cobalmoon.inputs.lane_rmb", true));
    // techniques
    final BooleanSetting showLast = setting(new BooleanSetting("show_last", "cobalmoon.inputs.show_last", true));
    final BooleanSetting showCounts = setting(new BooleanSetting("show_counts", "cobalmoon.inputs.show_counts", true));
    final BooleanSetting detectW = setting(new BooleanSetting("detect_w", "cobalmoon.inputs.detect_w", true));
    final BooleanSetting detectS = setting(new BooleanSetting("detect_s", "cobalmoon.inputs.detect_s", true));
    final BooleanSetting detectBlock = setting(new BooleanSetting("detect_block", "cobalmoon.inputs.detect_block", true));
    final BooleanSetting detectJump = setting(new BooleanSetting("detect_jump", "cobalmoon.inputs.detect_jump", true));
    final NumberSetting windowMs = setting(new NumberSetting("window_ms", "cobalmoon.inputs.window_ms", 350, 100, 800, 10));
    final NumberSetting maxOffMs = setting(new NumberSetting("max_off_ms", "cobalmoon.inputs.max_off_ms", 300, 50, 800, 10));
    final NumberSetting blockMs = setting(new NumberSetting("block_ms", "cobalmoon.inputs.block_ms", 250, 50, 600, 10));
    final NumberSetting jumpMs = setting(new NumberSetting("jump_ms", "cobalmoon.inputs.jump_ms", 120, 30, 400, 10));
    // colours
    final ColorSetting laneColor = setting(new ColorSetting("lane_color", "cobalmoon.inputs.lane_color", 0xFF8FAEFF));
    final ColorSetting attackColor = setting(new ColorSetting("attack_color", "cobalmoon.inputs.attack_color", 0xFF4ADE9B));
    final ColorSetting hurtColor = setting(new ColorSetting("hurt_color", "cobalmoon.inputs.hurt_color", 0xFFFF6B6B));
    final ColorSetting techniqueColor = setting(new ColorSetting("technique_color", "cobalmoon.inputs.technique_color", 0xFFFFD54A));
    final ActionSetting reset = setting(new ActionSetting("reset", "cobalmoon.inputs.reset", () -> resetCounts()));

    private final InputTimeline inputs = new InputTimeline();
    private Technique last;
    private long lastAt;
    private Object level;

    public CombatInputs() {
        super("combat_inputs", "cobalmoon.module.combat_inputs", "cobalmoon.module.combat_inputs.desc", Category.TRAINING);
        instance = this;
        timeline.onChange(v -> refresh());
        refresh();
        hud(new Element(new HudLayout(Anchor.BOTTOM_LEFT, 6, 60)));
        on(Events.Attack.class, e -> inputs.attack(System.nanoTime()));
        on(Events.PlayerHurt.class, e -> inputs.hurt(System.nanoTime()));
        on(Events.ClientTick.class, e -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != level) {
                level = mc.level;
                inputs.reset();
                last = null;
            }
        });
    }

    private void refresh() {
        for (Setting<?> s : List.of(seconds, width, laneHeight, laneW, laneA, laneS, laneD, laneSprint, laneJump, laneLmb, laneRmb)) {
            s.setHidden(!timeline.get());
        }
    }

    public static CombatInputs module() { return instance; }

    public InputTimeline inputs() { return inputs; }

    public void resetCounts() {
        inputs.reset();
        last = null;
    }

    public List<List<Setting<?>>> sections() {
        refresh();
        return List.of(List.of(timeline, seconds, width, laneHeight, laneW, laneA, laneS, laneD, laneSprint, laneJump, laneLmb, laneRmb),
                List.of(showLast, showCounts, detectW, detectS, detectBlock, detectJump, windowMs, maxOffMs, blockMs, jumpMs, reset),
                List.of(laneColor, attackColor, hurtColor, techniqueColor));
    }

    private boolean detects(Kind k) {
        return switch (k) {
            case W_TAP -> detectW.get();
            case S_TAP -> detectS.get();
            case BLOCK_HIT -> detectBlock.get();
            case JUMP_RESET -> detectJump.get();
        };
    }

    /** Reads the keys now (every frame) and decides the techniques whose windows closed. */
    private void sample(long now) {
        Minecraft mc = Minecraft.getInstance();
        Options o = mc.options;
        boolean game = mc.player != null && !dev.cobalmoon.core.compat.Platform.isScreenOpen();
        inputs.key(Lane.W, game && o.keyUp.isDown(), now);
        inputs.key(Lane.A, game && o.keyLeft.isDown(), now);
        inputs.key(Lane.S, game && o.keyDown.isDown(), now);
        inputs.key(Lane.D, game && o.keyRight.isDown(), now);
        inputs.key(Lane.SPRINT, game && (o.keySprint.isDown() || (mc.player != null && mc.player.isSprinting())), now);
        inputs.key(Lane.JUMP, game && o.keyJump.isDown(), now);
        inputs.key(Lane.LMB, game && o.keyAttack.isDown(), now);
        inputs.key(Lane.RMB, game && o.keyUse.isDown(), now);
        var lim = new InputTimeline.Limits(windowMs.get().floatValue(), maxOffMs.get().floatValue(), blockMs.get().floatValue(), jumpMs.get().floatValue());
        for (Technique t : inputs.poll(now, lim)) {
            if (!detects(t.kind())) continue;
            last = t;
            lastAt = now;
        }
    }

    private List<Lane> lanes() {
        List<Lane> out = new ArrayList<>(8);
        if (laneW.get()) out.add(Lane.W);
        if (laneA.get()) out.add(Lane.A);
        if (laneS.get()) out.add(Lane.S);
        if (laneD.get()) out.add(Lane.D);
        if (laneSprint.get()) out.add(Lane.SPRINT);
        if (laneJump.get()) out.add(Lane.JUMP);
        if (laneLmb.get()) out.add(Lane.LMB);
        if (laneRmb.get()) out.add(Lane.RMB);
        return out;
    }

    static String label(Lane l) {
        return switch (l) {
            case W, A, S, D -> l.name();
            case SPRINT -> "Spr";
            case JUMP -> "Jmp";
            case LMB -> "LMB";
            case RMB -> "RMB";
        };
    }

    /** "W-tap 42 ms · off 118 ms" (or the preview's sample). */
    static String describe(Technique t) {
        String name = Tr.of("cobalmoon.inputs.kind." + t.kind().name().toLowerCase(Locale.ROOT));
        String s = name + " " + Math.round(t.delayMs()) + " ms";
        if (!Float.isNaN(t.durationMs())) s += " · " + Math.round(t.durationMs()) + " ms";
        return s;
    }

    private String counts() {
        StringBuilder b = new StringBuilder();
        for (Kind k : Kind.values()) {
            if (!detects(k)) continue;
            if (!b.isEmpty()) b.append("  ");
            b.append(Tr.of("cobalmoon.inputs.short." + k.name().toLowerCase(Locale.ROOT))).append(' ').append(inputs.total(k));
        }
        return b.toString();
    }

    private final class Element extends HudElement {
        Element(HudLayout l) {
            super("combat_inputs", "cobalmoon.module.combat_inputs", l);
        }

        private int labelW(HudCanvas c) {
            float ls = Math.min(1f, (laneHeight.intValue() + 1) / (float) c.lineHeight());
            return Math.round(c.styledWidth("Spr") * ls) + 4;
        }

        private int timelineH(HudCanvas c) {
            if (!timeline.get()) return 0;
            int n = lanes().size();
            return n * laneHeight.intValue() + Math.max(0, n - 1);
        }

        private int textLines() { return (showLast.get() ? 1 : 0) + (showCounts.get() ? 1 : 0); }

        @Override
        public int width(HudCanvas c, boolean preview) {
            int w = timeline.get() ? labelW(c) + width.intValue() : 0;
            if (showLast.get()) w = Math.max(w, c.styledWidth(Tr.of("cobalmoon.inputs.kind.w_tap") + " 000 ms · 000 ms"));
            if (showCounts.get()) w = Math.max(w, c.styledWidth(counts()));
            return Math.max(40, w) + c.style().padding() * 2;
        }

        @Override
        public int height(HudCanvas c, boolean preview) {
            var s = c.style();
            int n = textLines();
            int text = n == 0 ? 0 : n * c.lineHeight() + (n - 1) * s.lineSpacing();
            int tl = timelineH(c);
            return tl + text + (tl > 0 && n > 0 ? s.lineSpacing() + 2 : 0) + s.padding() * 2;
        }

        @Override
        public void render(HudCanvas c, boolean preview) {
            long now = System.nanoTime();
            if (!preview) sample(now);
            HudLayout l = layout();
            var s = c.style();
            int pad = s.padding(), y = pad;
            if (timeline.get()) {
                int lw = labelW(c), tw = width.intValue(), lh = laneHeight.intValue();
                long span = (long) (seconds.get() * 1e9), from = now - span;
                List<Lane> ls = lanes();
                int top = y;
                for (Lane lane : ls) {
                    int ly = y;
                    // the label, shrunk to the lane's height when the lane is thinner than a line of text
                    float shrink = Math.min(1f, (lh + 1) / (float) c.lineHeight());
                    if (c instanceof dev.cobalmoon.core.render.GuiCanvas g) {
                        g.push(pad, ly + (lh - c.lineHeight() * shrink) / 2f, shrink);
                        try {
                            c.styledText(label(lane), 0, 0, l.accentColor, l.shadow && shrink >= 1f);
                        } finally {
                            g.pop();
                        }
                    } else {
                        c.styledText(label(lane), pad, ly, l.accentColor, l.shadow);
                    }
                    c.fill(pad + lw, ly, pad + lw + tw, ly + lh, (0x22 << 24) | (l.textColor & 0xFFFFFF));
                    int col = laneColor.get();
                    if (preview) {
                        double t0 = now / 1e9;
                        for (int k = 0; k < 3; k++) {
                            double a = ((t0 * 0.6 + lane.ordinal() * 0.13 + k * 0.33) % 1.0);
                            int x0 = pad + lw + (int) (a * tw), x1 = Math.min(pad + lw + tw, x0 + tw / 8 + lane.ordinal() * 2);
                            c.fill(x0, ly, x1, ly + lh, col);
                        }
                    } else {
                        final int fy = ly;
                        inputs.bars(lane, from, now, (b, e) -> {
                            int x0 = pad + lw + (int) ((b - from) * tw / span), x1 = pad + lw + (int) Math.ceil((e - from) * (double) tw / span);
                            c.fill(x0, fy, Math.max(x0 + 1, x1), fy + lh, col);
                        });
                    }
                    y += lh + 1;
                }
                int bottom = y - 1;
                if (!preview) {
                    inputs.marks(false, from, t -> {
                        int x = pad + lw + (int) ((t - from) * tw / span);
                        c.fill(x, top - 1, x + 1, bottom + 1, attackColor.get());
                    });
                    inputs.marks(true, from, t -> {
                        int x = pad + lw + (int) ((t - from) * tw / span);
                        c.fill(x, top - 1, x + 1, bottom + 1, hurtColor.get());
                    });
                } else {
                    int x = pad + lw + tw * 2 / 3;
                    c.fill(x, top - 1, x + 1, bottom + 1, attackColor.get());
                }
                y = bottom + (textLines() > 0 ? s.lineSpacing() + 3 : 0);
            }
            if (showLast.get()) {
                Technique t = preview && last == null ? new Technique(Kind.W_TAP, now, 42, 118) : last;
                boolean fresh = t != null && (preview || now - lastAt < 4_000_000_000L);
                String text = t == null ? Tr.of("cobalmoon.inputs.none") : describe(t);
                c.styledText(text, pad, y, fresh ? techniqueColor.get() : l.textColor, l.shadow);
                y += c.lineHeight() + s.lineSpacing();
            }
            if (showCounts.get()) c.styledText(counts(), pad, y, l.textColor, l.shadow);
        }
    }
}
