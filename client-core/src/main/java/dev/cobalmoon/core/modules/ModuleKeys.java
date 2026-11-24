/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.mojang.blaze3d.platform.InputConstants;
import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudCanvas;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.core.CobalmoonClient;
import dev.cobalmoon.core.keys.KeyCombo;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.render.Panels;
import dev.cobalmoon.core.ui.MenuSound;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Module Shortcuts: a key (with Ctrl, Shift or Alt if you like) for any module, set in that module's panel. A press
 * switches it on or off, only on, only off, or turns it the other way while you hold the key. Each change shows a
 * notice with the module's name on the HUD (position, look, time on screen, animation, colours and sound are yours),
 * unless the shortcut is silent. Keys only act in game (no screen open) and never change what Minecraft does with the
 * same key; the panel warns when a key is already used.
 */
public final class ModuleKeys extends Module {
    /** What a press does. */
    public enum Mode { TOGGLE, HOLD, ON, OFF }

    public enum Layout { COMPACT, DETAILED }

    public enum Animation { SLIDE, POP, FADE, NONE }

    public enum Sound { CRYSTAL, NONE }

    /** One shortcut. */
    public record Bind(String module, KeyCombo combo, Mode mode, boolean silent) {}

    private static volatile ModuleKeys instance;

    final StringSetting binds = setting(new StringSetting("binds", "cobalmoon.keys.binds", "", 8000));
    final BooleanSetting toast = setting(new BooleanSetting("toast", "cobalmoon.keys.toast", true));
    final EnumSetting<Layout> layout = setting(new EnumSetting<>("layout", "cobalmoon.keys.layout", Layout.COMPACT,
            v -> "cobalmoon.keys.layout." + v.name().toLowerCase(Locale.ROOT)));
    final NumberSetting duration = setting(new NumberSetting("duration", "cobalmoon.keys.duration", 1.6, 0.5, 6, 0.1));
    final EnumSetting<Animation> animation = setting(new EnumSetting<>("animation", "cobalmoon.keys.animation", Animation.SLIDE,
            v -> "cobalmoon.keys.animation." + v.name().toLowerCase(Locale.ROOT)));
    final NumberSetting stack = setting(new NumberSetting("stack", "cobalmoon.keys.stack", 3, 1, 5, 1));
    final BooleanSetting showState = setting(new BooleanSetting("show_state", "cobalmoon.keys.show_state", true));
    final BooleanSetting showKey = setting(new BooleanSetting("show_key", "cobalmoon.keys.show_key", true));
    final BooleanSetting showBar = setting(new BooleanSetting("show_bar", "cobalmoon.keys.show_bar", true));
    final BooleanSetting showDot = setting(new BooleanSetting("show_dot", "cobalmoon.keys.show_dot", true));
    final ColorSetting onColor = setting(new ColorSetting("on_color", "cobalmoon.keys.on_color", 0xFF4ADE9B));
    final ColorSetting offColor = setting(new ColorSetting("off_color", "cobalmoon.keys.off_color", 0xFFFF6B81));
    final EnumSetting<Sound> sound = setting(new EnumSetting<>("sound", "cobalmoon.keys.sound", Sound.CRYSTAL,
            v -> "cobalmoon.keys.sound." + v.name().toLowerCase(Locale.ROOT)));

    /** A notice on screen. */
    record Toast(String module, String title, boolean on, String key, long born) {}

    private final List<Toast> toasts = new ArrayList<>();
    /** HOLD shortcuts being held: module id → its state before the press. */
    private final Map<String, Boolean> held = new LinkedHashMap<>();
    private List<Bind> parsed = List.of();

    public ModuleKeys() {
        super("module_keys", "cobalmoon.module.module_keys", "cobalmoon.module.module_keys.desc", Category.OTHER);
        instance = this;
        binds.setHidden(true);
        binds.onChange(v -> parsed = parse(v));
        parsed = parse(binds.get());
        toast.onChange(v -> refresh());
        refresh();
        hud(new Notice(new HudLayout(Anchor.TOP_CENTER, 0, 26)));
    }

    private void refresh() {
        for (Setting<?> s : List.of(layout, duration, animation, stack, showState, showKey, showBar, showDot, onColor, offColor)) {
            s.setHidden(!toast.get());
        }
    }

    public static ModuleKeys module() { return instance; }

    @Override
    public boolean enabledByDefault() { return true; }

    public List<List<Setting<?>>> sections() {
        refresh();
        return List.of(List.of(toast, layout, duration, animation, stack),
                List.of(showState, showKey, showBar, showDot, onColor, offColor), List.of(sound));
    }

    // ---- shortcuts ------------------------------------------------------------------------------------------

    /** Parses the saved list ("id=combo|MODE|s;…"); broken entries are skipped. Tested. */
    public static List<Bind> parse(String saved) {
        List<Bind> out = new ArrayList<>();
        if (saved == null) return out;
        for (String entry : saved.split(";")) {
            int eq = entry.indexOf('=');
            if (eq <= 0) continue;
            String id = entry.substring(0, eq).trim();
            String[] parts = entry.substring(eq + 1).split("\\|");
            KeyCombo combo = KeyCombo.parse(parts[0]);
            if (combo == null || id.isEmpty()) continue;
            Mode mode = Mode.TOGGLE;
            if (parts.length > 1) {
                try {
                    mode = Mode.valueOf(parts[1].trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ignored) {
                    // unknown mode: toggle
                }
            }
            boolean silent = parts.length > 2 && parts[2].trim().equals("s");
            out.removeIf(b -> b.module().equals(id)); // one shortcut per module, the last one wins
            out.add(new Bind(id, combo, mode, silent));
        }
        return out;
    }

    /** The saved form of a list. Tested. */
    public static String format(List<Bind> list) {
        StringBuilder b = new StringBuilder();
        for (Bind x : list) {
            if (!b.isEmpty()) b.append(';');
            b.append(x.module()).append('=').append(x.combo().serialize()).append('|').append(x.mode().name());
            if (x.silent()) b.append("|s");
        }
        return b.toString();
    }

    public List<Bind> all() { return parsed; }

    public Bind bindOf(String moduleId) {
        for (Bind b : parsed) if (b.module().equals(moduleId)) return b;
        return null;
    }

    /** Sets (or with a null combo removes) a module's shortcut. */
    public void set(String moduleId, KeyCombo combo, Mode mode, boolean silent) {
        List<Bind> next = new ArrayList<>(parsed);
        next.removeIf(b -> b.module().equals(moduleId));
        if (combo != null) next.add(new Bind(moduleId, combo, mode, silent));
        binds.set(format(next));
    }

    /** Removes every shortcut. */
    public void clearAll() { binds.reset(); }

    public void setCombo(String moduleId, KeyCombo combo) {
        Bind b = bindOf(moduleId);
        set(moduleId, combo, b == null ? Mode.TOGGLE : b.mode(), b != null && b.silent());
    }

    /** Other modules with the same shortcut (they all react to it). Tested. */
    public static List<String> sharedWith(List<Bind> all, Bind bind) {
        List<String> out = new ArrayList<>();
        if (bind == null) return out;
        for (Bind o : all) if (!o.module().equals(bind.module()) && o.combo().equals(bind.combo())) out.add(o.module());
        return out;
    }

    /** Minecraft key bindings on the same key (only for shortcuts without modifiers): their names. */
    public static List<String> gameConflicts(KeyCombo combo) {
        List<String> out = new ArrayList<>();
        if (combo == null || combo.ctrl() || combo.alt()) return out;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null) return out;
        for (KeyMapping k : mc.options.keyMappings) {
            if (!k.isUnbound() && combo.key().equals(k.saveString())) out.add(Tr.of(k.getName()));
        }
        return out;
    }

    public static String keyLabel(KeyCombo combo) {
        if (combo == null) return Tr.of("cobalmoon.keys.none");
        return combo.display(ChatMacros::keyLabel);
    }

    /**
     * A key went down ({@code action} 1) or up (0), from the keyboard mixin. Presses count only in game; releases
     * always end a held shortcut.
     */
    public static void keyEvent(InputConstants.Key key, int action, boolean ctrl, boolean shift, boolean alt) {
        ModuleKeys m = instance;
        if (m == null || key == null) return;
        String name = key.getName();
        if (action == 0) {
            m.release(name);
            return;
        }
        if (action != 1 || !m.isEnabled() || dev.cobalmoon.core.compat.Platform.isScreenOpen()) return;
        var manager = CobalmoonClient.modules();
        if (manager == null) return;
        for (Bind b : m.parsed) {
            if (!b.combo().matches(name, ctrl, shift, alt)) continue;
            Module target = manager.get(b.module()).orElse(null);
            if (target == null || target.alwaysOn()) continue;
            boolean before = target.isEnabled();
            switch (b.mode()) {
                case TOGGLE -> target.toggle();
                case ON -> target.setEnabled(true);
                case OFF -> target.setEnabled(false);
                case HOLD -> {
                    if (m.held.containsKey(target.id())) continue;
                    m.held.put(target.id(), before);
                    target.setEnabled(!before);
                }
            }
            if (!b.silent()) m.announce(target, b);
        }
    }

    private void release(String keyName) {
        if (held.isEmpty()) return;
        var manager = CobalmoonClient.modules();
        for (Bind b : parsed) {
            if (b.mode() != Mode.HOLD || !b.combo().key().equals(keyName) || !held.containsKey(b.module())) continue;
            boolean before = held.remove(b.module());
            Module target = manager == null ? null : manager.get(b.module()).orElse(null);
            if (target != null && target.isEnabled() != before) {
                target.setEnabled(before);
                if (!b.silent()) announce(target, b);
            }
        }
    }

    @Override
    protected void onDisable() {
        // anything still held goes back to how it was
        var manager = CobalmoonClient.modules();
        for (var e : held.entrySet()) {
            if (manager != null) manager.get(e.getKey()).ifPresent(t -> t.setEnabled(e.getValue()));
        }
        held.clear();
        toasts.clear();
    }

    /** Shows the notice for a module (also used by the panel's "Try" button). */
    public void announce(Module target, Bind b) {
        if (sound.get() == Sound.CRYSTAL) {
            try {
                MenuSound.click(target.isEnabled());
            } catch (RuntimeException ignored) {
                // no sound system (tests)
            }
        }
        if (!toast.get()) return;
        long now = System.nanoTime();
        toasts.removeIf(t -> t.module().equals(target.id()));
        toasts.add(0, new Toast(target.id(), Tr.of(target.name()), target.isEnabled(), b == null ? "" : keyLabel(b.combo()), now));
        while (toasts.size() > stack.intValue()) toasts.remove(toasts.size() - 1);
    }

    private long durationNanos() { return (long) (duration.get() * 1e9); }

    private List<Toast> live() {
        long now = System.nanoTime();
        toasts.removeIf(t -> now - t.born() > durationNanos());
        return toasts;
    }

    // ---- the notice -----------------------------------------------------------------------------------------

    /** Fade and motion of a notice at {@code age} of {@code total} nanoseconds: 0 hidden … 1 fully shown. Tested. */
    static float presence(long age, long total) {
        float in = Math.min(1f, age / 180e6f), out = Math.min(1f, Math.max(0f, (total - age) / 240e6f));
        float t = Math.min(in, out);
        return t * t * (3 - 2 * t);
    }

    private final class Notice extends HudElement {
        Notice(HudLayout l) {
            super("module_toast", "cobalmoon.keys.notice", l);
        }

        @Override
        public boolean supportsBackground() { return false; }

        @Override
        protected boolean shouldRender() { return toast.get() && !live().isEmpty(); }

        private List<Toast> shown(boolean preview) {
            if (preview && live().isEmpty()) {
                long now = System.nanoTime();
                return List.of(new Toast("zoom", Tr.of("cobalmoon.module.zoom"), true, "Ctrl + Z", now - 400_000_000L),
                        new Toast("trails", Tr.of("cobalmoon.module.trails"), false, "T", now - 400_000_000L)
                ).subList(0, Math.min(2, stack.intValue()));
            }
            return live();
        }

        private int rowHeight(HudCanvas c) {
            int pad = c.style().padding();
            return layout.get() == Layout.DETAILED ? c.lineHeight() * 2 + 2 + pad * 2 : c.lineHeight() + pad * 2;
        }

        private String state(Toast t) { return Tr.of(t.on() ? "cobalmoon.keys.state_on" : "cobalmoon.keys.state_off"); }

        private int rowWidth(HudCanvas c, Toast t) {
            int pad = c.style().padding(), dot = showDot.get() ? c.lineHeight() / 2 + 4 : 0;
            String st = showState.get() ? state(t) : "";
            String key = showKey.get() && !t.key().isEmpty() ? t.key() : "";
            int inner;
            if (layout.get() == Layout.DETAILED) {
                String second = st + (!st.isEmpty() && !key.isEmpty() ? "  ·  " : "") + key;
                inner = Math.max(c.styledWidth(t.title()), c.styledWidth(second));
            } else {
                inner = c.styledWidth(t.title()) + (st.isEmpty() ? 0 : 6 + c.styledWidth(st)) + (key.isEmpty() ? 0 : 8 + c.styledWidth(key) + 6);
            }
            return pad * 2 + 3 + dot + inner;
        }

        @Override
        public int width(HudCanvas c, boolean preview) {
            int w = 40;
            for (Toast t : shown(preview)) w = Math.max(w, rowWidth(c, t));
            return w;
        }

        @Override
        public int height(HudCanvas c, boolean preview) {
            int n = Math.max(1, shown(preview).size());
            return n * rowHeight(c) + (n - 1) * 3;
        }

        @Override
        public void render(HudCanvas c, boolean preview) {
            List<Toast> list = new ArrayList<>(shown(preview));
            long now = System.nanoTime(), total = durationNanos();
            int rh = rowHeight(c), w = width(c, preview), y = 0;
            for (Toast t : list) {
                float p = preview ? 1f : presence(now - t.born(), total);
                if (CobalmoonClient.reduceMotion()) p = p > 0.01f ? 1f : 0f;
                if (p > 0.01f) drawRow(c, t, y, w, rh, p, preview ? 0.6f : 1f - (now - t.born()) / (float) total);
                y += rh + 3;
            }
        }

        private void drawRow(HudCanvas c, Toast t, int y, int w, int h, float p, float left) {
            var s = c.style();
            int pad = s.padding();
            int rw = rowWidth(c, t);
            int x = Math.round((w - rw) * layout().anchor.ax);
            GuiCanvas g = c instanceof GuiCanvas gc ? gc : null;
            float prevAlpha = 1f;
            int dy = 0;
            if (g != null) {
                prevAlpha = g.setAlpha(g.alpha() * (animation.get() == Animation.NONE ? 1f : p));
                if (animation.get() == Animation.SLIDE) dy = Math.round((1 - p) * -8);
                if (animation.get() == Animation.POP) {
                    float k = 0.82f + 0.18f * p;
                    g.push(x + rw / 2f * (1 - k), y + h / 2f * (1 - k), k);
                } else {
                    g.push(0, dy, 1f);
                }
            }
            try {
                int ox = animation.get() == Animation.POP && g != null ? 0 : x, oy = animation.get() == Animation.POP && g != null ? 0 : y;
                int color = t.on() ? onColor.get() : offColor.get();
                if (g != null) Panels.box(g, ox, oy, rw, h, s, s.background());
                else c.fill(ox, oy, ox + rw, oy + h, s.background());
                c.fill(ox + 1, oy + 2, ox + 3, oy + h - 2, color); // state strip
                int tx = ox + pad + 3;
                if (showDot.get()) {
                    int d = Math.max(3, c.lineHeight() / 2), cy = oy + pad + (c.lineHeight() - d) / 2;
                    c.fill(tx, cy, tx + d, cy + d, color);
                    tx += d + 4;
                }
                String st = showState.get() ? state(t) : "";
                String key = showKey.get() && !t.key().isEmpty() ? t.key() : "";
                int text = s.text(), muted = (text & 0x00FFFFFF) | (Math.round(((text >>> 24) & 0xFF) * 0.65f) << 24);
                c.styledText(t.title(), tx, oy + pad, text, true);
                if (layout.get() == Layout.DETAILED) {
                    String second = st + (!st.isEmpty() && !key.isEmpty() ? "  ·  " : "") + key;
                    int y2 = oy + pad + c.lineHeight() + 2;
                    if (!st.isEmpty()) {
                        c.styledText(st, tx, y2, color, true);
                        if (!key.isEmpty()) c.styledText(second.substring(st.length()), tx + c.styledWidth(st), y2, muted, true);
                    } else {
                        c.styledText(key, tx, y2, muted, true);
                    }
                } else {
                    int kx = tx + c.styledWidth(t.title());
                    if (!st.isEmpty()) {
                        c.styledText(st, kx + 6, oy + pad, color, true);
                        kx += 6 + c.styledWidth(st);
                    }
                    if (!key.isEmpty()) {
                        int kw = c.styledWidth(key) + 6;
                        c.fill(kx + 8, oy + pad - 1, kx + 8 + kw, oy + pad + c.lineHeight(), 0x40FFFFFF & (s.accent() | 0x40000000));
                        c.styledText(key, kx + 11, oy + pad, muted, false);
                    }
                }
                if (showBar.get()) {
                    int bw = Math.round((rw - 6) * Math.max(0f, Math.min(1f, left)));
                    c.fill(ox + 3, oy + h - 2, ox + 3 + bw, oy + h - 1, (color & 0x00FFFFFF) | 0xA0000000);
                }
            } finally {
                if (g != null) {
                    g.pop();
                    g.setAlpha(prevAlpha);
                }
            }
        }
    }
}
