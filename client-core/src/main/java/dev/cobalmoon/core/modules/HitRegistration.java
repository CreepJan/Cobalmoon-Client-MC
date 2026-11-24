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
import dev.cobalmoon.core.combat.HitStats;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Hit Registration: how long the server takes to confirm your hits (from your attack to the damage it sends back),
 * with an average, how much it varies, your ping beside it, how many attacks registered, how many landed in the
 * target's hurt immunity, how many clicks hit something, how charged your attacks were, and a small graph. For every
 * kind of PvP (1.8-style spam or charged 1.9+ hits). Only measures: it never clicks, aims or sends anything.
 */
public final class HitRegistration extends Module {
    private static HitRegistration instance;

    // lines
    final BooleanSetting showLast = setting(new BooleanSetting("show_last", "cobalmoon.hitreg.show_last", true));
    final BooleanSetting showAverage = setting(new BooleanSetting("show_average", "cobalmoon.hitreg.show_average", true));
    final BooleanSetting showSpread = setting(new BooleanSetting("show_spread", "cobalmoon.hitreg.show_spread", false));
    final BooleanSetting showPing = setting(new BooleanSetting("show_ping", "cobalmoon.hitreg.show_ping", true));
    final BooleanSetting showRegistered = setting(new BooleanSetting("show_registered", "cobalmoon.hitreg.show_registered", true));
    final BooleanSetting showImmune = setting(new BooleanSetting("show_immune", "cobalmoon.hitreg.show_immune", false));
    final BooleanSetting showAccuracy = setting(new BooleanSetting("show_accuracy", "cobalmoon.hitreg.show_accuracy", false));
    final BooleanSetting showCharge = setting(new BooleanSetting("show_charge", "cobalmoon.hitreg.show_charge", false));
    // graph
    final BooleanSetting graph = setting(new BooleanSetting("graph", "cobalmoon.hitreg.graph", true));
    final NumberSetting graphBars = setting(new NumberSetting("graph_bars", "cobalmoon.hitreg.graph_bars", 20, 8, 64, 1));
    final NumberSetting graphHeight = setting(new NumberSetting("graph_height", "cobalmoon.hitreg.graph_height", 14, 6, 40, 1));
    // measuring
    final NumberSetting samples = setting(new NumberSetting("samples", "cobalmoon.hitreg.samples", 10, 2, 64, 1));
    final NumberSetting goodMs = setting(new NumberSetting("good_ms", "cobalmoon.hitreg.good_ms", 80, 10, 300, 5));
    final NumberSetting okMs = setting(new NumberSetting("ok_ms", "cobalmoon.hitreg.ok_ms", 150, 20, 600, 5));
    final ColorSetting goodColor = setting(new ColorSetting("good_color", "cobalmoon.hitreg.good_color", 0xFF4ADE9B));
    final ColorSetting okColor = setting(new ColorSetting("ok_color", "cobalmoon.hitreg.ok_color", 0xFFFFC86B));
    final ColorSetting badColor = setting(new ColorSetting("bad_color", "cobalmoon.hitreg.bad_color", 0xFFFF6B6B));
    final BooleanSetting hideIdle = setting(new BooleanSetting("hide_idle", "cobalmoon.hitreg.hide_idle", false));
    final NumberSetting idleSeconds = setting(new NumberSetting("idle_seconds", "cobalmoon.hitreg.idle_seconds", 8, 2, 60, 1));
    final ActionSetting reset = setting(new ActionSetting("reset", "cobalmoon.hitreg.reset", this::resetStats));

    private final HitStats stats = new HitStats();
    private final float[] graphBuf = new float[HitStats.MAX_SAMPLES];
    private Object level;

    public HitRegistration() {
        super("hit_registration", "cobalmoon.module.hit_registration", "cobalmoon.module.hit_registration.desc", Category.COMBAT);
        instance = this;
        graph.onChange(v -> refresh());
        hideIdle.onChange(v -> refresh());
        refresh();
        hud(new Element(new HudLayout(Anchor.CENTER_RIGHT, 6, 0)));
        on(Events.Attack.class, e -> {
            Minecraft mc = Minecraft.getInstance();
            Entity t = mc.level == null ? null : mc.level.getEntity(e.entityId());
            boolean immune = t instanceof LivingEntity le && le.hurtTime > 0;
            float charge = mc.player == null ? 1f : mc.player.getAttackStrengthScale(0f);
            stats.attack(e.entityId(), System.nanoTime(), immune, charge);
        });
        on(Events.MouseButton.class, e -> {
            if (e.pressed() && e.inGame() && e.button() == Events.MouseButton.LEFT) stats.click();
        });
        on(Events.ClientTick.class, e -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != level) {
                level = mc.level;
                stats.reset();
            }
            stats.tick(System.nanoTime());
        });
    }

    private void refresh() {
        graphBars.setHidden(!graph.get());
        graphHeight.setHidden(!graph.get());
        idleSeconds.setHidden(!hideIdle.get());
    }

    public static HitRegistration module() { return instance; }

    public HitStats stats() { return stats; }

    public void resetStats() { stats.reset(); }

    /** The server's damage event for an entity arrived (from the mixin). */
    public static void damaged(LivingEntity e, long nanos) {
        HitRegistration m = instance;
        if (m == null || !m.isEnabled()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || e.level() != mc.level) return;
        m.stats.damaged(e.getId(), nanos);
    }

    public List<List<Setting<?>>> sections() {
        refresh();
        return List.of(List.of(showLast, showAverage, showSpread, showPing, showRegistered, showImmune, showAccuracy, showCharge),
                List.of(graph, graphBars, graphHeight),
                List.of(samples, goodMs, okMs, goodColor, okColor, badColor, hideIdle, idleSeconds, reset));
    }

    /** The colour for a delay: good, ok or bad by the thresholds. Tested. */
    static int rate(float ms, float good, float ok, int g, int o, int b) {
        if (Float.isNaN(ms)) return o;
        return ms <= good ? g : ms <= ok ? o : b;
    }

    private int rate(float ms) {
        return rate(ms, goodMs.get().floatValue(), okMs.get().floatValue(), goodColor.get(), okColor.get(), badColor.get());
    }

    private static int ping() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return -1;
        var info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
        return info == null ? -1 : info.getLatency();
    }

    private static String ms(float v) { return Float.isNaN(v) ? "-" : Math.round(v) + " ms"; }

    private static String pct(float v) { return Float.isNaN(v) ? "-" : Math.round(v * 100) + "%"; }

    /** One line: label, value, value colour (0 = the text colour). */
    private record Line(String label, String value, int color) {}

    private List<Line> lines(boolean preview) {
        List<Line> out = new ArrayList<>();
        boolean sample = preview && stats.attacks() == 0;
        float last = sample ? 46 : stats.lastDelay(), avg = sample ? 52 : stats.average(samples.intValue());
        if (showLast.get()) out.add(new Line(Tr.of("cobalmoon.hitreg.last"), ms(last), rate(last)));
        if (showAverage.get()) out.add(new Line(Tr.of("cobalmoon.hitreg.average"), ms(avg), rate(avg)));
        if (showSpread.get()) out.add(new Line(Tr.of("cobalmoon.hitreg.spread"), sample ? "± 9 ms" : Float.isNaN(stats.spread(samples.intValue())) ? "-"
                : "± " + Math.round(stats.spread(samples.intValue())) + " ms", 0));
        if (showPing.get()) {
            int p = ping();
            out.add(new Line(Tr.of("cobalmoon.hitreg.ping"), sample ? "40 ms" : p < 0 ? "-" : p + " ms", 0));
        }
        if (showRegistered.get()) out.add(new Line(Tr.of("cobalmoon.hitreg.registered"), sample ? "94%"
                : pct(stats.registeredShare()) + " (" + stats.registered() + "/" + (stats.registered() + stats.missed() + stats.immune()) + ")", 0));
        if (showImmune.get()) out.add(new Line(Tr.of("cobalmoon.hitreg.immune"), sample ? "2" : String.valueOf(stats.immune()), 0));
        if (showAccuracy.get()) out.add(new Line(Tr.of("cobalmoon.hitreg.accuracy"), sample ? "71%" : pct(stats.accuracy()), 0));
        if (showCharge.get()) out.add(new Line(Tr.of("cobalmoon.hitreg.charge"), sample ? "100%" : pct(stats.lastCharge()), 0));
        return out;
    }

    private final class Element extends HudElement {
        Element(HudLayout l) {
            super("hit_registration", "cobalmoon.module.hit_registration", l);
        }

        @Override
        protected boolean shouldRender() {
            if (!hideIdle.get()) return true;
            long last = stats.lastHitAt();
            return last != 0 && System.nanoTime() - last < idleSeconds.get() * 1e9;
        }

        private int graphH() { return graph.get() ? graphHeight.intValue() : 0; }

        @Override
        public int width(HudCanvas c, boolean preview) {
            int w = 0;
            for (Line l : lines(preview)) w = Math.max(w, c.styledWidth(l.label() + " " + l.value()));
            if (graph.get()) w = Math.max(w, graphBars.intValue() * 3);
            return w + c.style().padding() * 2;
        }

        @Override
        public int height(HudCanvas c, boolean preview) {
            int n = lines(preview).size();
            var s = c.style();
            int text = n == 0 ? 0 : n * c.lineHeight() + (n - 1) * s.lineSpacing();
            int g = graphH();
            return text + (g > 0 && n > 0 ? s.lineSpacing() + 2 : 0) + g + s.padding() * 2;
        }

        @Override
        public void render(HudCanvas c, boolean preview) {
            HudLayout l = layout();
            var s = c.style();
            int pad = s.padding(), y = pad;
            List<Line> ls = lines(preview);
            for (Line line : ls) {
                String label = line.label() + " ";
                c.styledText(label, pad, y, l.accentColor, l.shadow);
                c.styledText(line.value(), pad + c.styledWidth(label), y, line.color() == 0 ? l.textColor : line.color(), l.shadow);
                y += c.lineHeight() + s.lineSpacing();
            }
            if (!graph.get()) return;
            if (!ls.isEmpty()) y += 2;
            int n = graphBars.intValue(), gh = graphH(), w = width(c, preview) - pad * 2;
            int k;
            if (preview && stats.attacks() == 0) {
                k = n;
                for (int i = 0; i < n; i++) graphBuf[i] = 45 + 25 * (float) Math.sin(i * 0.9) + (i % 5 == 0 ? 90 : 0);
            } else {
                k = stats.recent(graphBuf, n);
            }
            c.fill(pad, y + gh - 1, pad + w, y + gh, (0x40 << 24) | (l.textColor & 0xFFFFFF));
            float top = okMs.get().floatValue() * 1.5f;
            for (int i = 0; i < k; i++) top = Math.max(top, graphBuf[i]);
            float bw = w / (float) n;
            for (int i = 0; i < k; i++) {
                int bh = Math.max(1, Math.round(graphBuf[i] / top * (gh - 1)));
                int x0 = pad + Math.round((n - k + i) * bw), x1 = pad + Math.round((n - k + i + 1) * bw) - 1;
                c.fill(x0, y + gh - 1 - bh, Math.max(x0 + 1, x1), y + gh - 1, rate(graphBuf[i]));
            }
        }
    }

    /** For the menu: the numbers so far, in one line. */
    public String summary() {
        return String.format(Locale.ROOT, "%d / %d", stats.registered(), stats.attacks());
    }
}
