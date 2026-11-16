/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.editor;

import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.ActionSetting;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.InfoSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.core.ClientSettings;
import dev.cobalmoon.core.CobalmoonClient;
import dev.cobalmoon.core.module.ModuleManager;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.render.HudRenderer;
import dev.cobalmoon.core.render.HudRenderer.Bounds;
import dev.cobalmoon.core.share.ConfigShare;
import dev.cobalmoon.core.title.RoundRect;
import dev.cobalmoon.core.ui.ColorPicker;
import dev.cobalmoon.core.ui.Glass;
import dev.cobalmoon.core.ui.MenuSound;
import dev.cobalmoon.core.ui.Theme;
import dev.cobalmoon.core.ui.Tr;
import dev.cobalmoon.core.ui.UiFont;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import static dev.cobalmoon.core.ui.Glass.*;

/**
 * The Right Shift client menu in the "cobalt glass" style: a sidebar with the Cobalmoon brand and the sections,
 * a searchable, filterable grid of module cards in the centre and, only while a module is selected, a
 * contextual settings panel on the right.
 *
 * <p>It draws in real pixels (a {@code 1/guiScale} transform) so lines are one physical pixel and the Inter
 * text is crisp at any GUI scale; sizes follow the window through {@link #dp}. It is immediate-mode: every
 * frame records the clickable regions it drew, and input is matched against the last frame's regions.
 */
public final class ClientMenu {
    /** Sidebar sections. */
    public enum Page {
        MODULES, HUD, VISUAL, ATMOSPHERE, KILL_EFFECTS, COMBAT, MOVEMENT, SETTINGS;

        String title() { return Tr.of("cobalmoon.menu.page." + name().toLowerCase(Locale.ROOT)); }
        String subtitle() { return Tr.of("cobalmoon.menu.page." + name().toLowerCase(Locale.ROOT) + ".sub"); }

        /** Sections that are presented but have no features yet (no controls are shown for them). */
        boolean pending() { return this == ATMOSPHERE || this == KILL_EFFECTS; }

        boolean lists() { return !pending() && this != SETTINGS; }

        boolean has(Module m) {
            Category c = m.category();
            return switch (this) {
                case MODULES -> true;
                case HUD -> c == Category.HUD;
                case VISUAL -> c == Category.VISUAL;
                case COMBAT -> c == Category.COMBAT || c == Category.TRAINING;
                case MOVEMENT -> c == Category.MOVEMENT;
                default -> false;
            };
        }
    }

    private static final int KEY_ESCAPE = com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE,
            KEY_RETURN = com.mojang.blaze3d.platform.InputConstants.KEY_RETURN,
            KEY_BACKSPACE = com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE;

    private final HudEditor editor;
    private final ModuleManager modules;
    private final ClientSettings settings;

    // state
    private Page page = Page.MODULES;
    private String filter = "all";
    private final StringBuilder search = new StringBuilder();
    private boolean searchFocused;
    private StringSetting textFocus;
    private Module selected;
    private int elementIndex;
    private float panelT;

    // per-frame metrics (real pixels)
    private int gs = 1, W, H;
    private float dp = 1f;
    private int mpx, mpy;
    private long lastFrame = System.nanoTime();
    private float dt;

    // immediate-mode layout
    private boolean measuring;
    private int rx, rw, cy;
    private int[] clip;
    private Runnable rowChange = () -> {};

    private record Hit(int x, int y, int w, int h, Runnable click, DoubleConsumer slide) {
        boolean contains(double px, double py) { return px >= x && px < x + w && py >= y && py < y + h; }
    }

    private record Area(String id, int x, int y, int w, int h) {}

    private final List<Hit> hits = new ArrayList<>();
    private final List<Area> areas = new ArrayList<>();
    private final Map<String, Float> scroll = new HashMap<>();
    private final Map<String, Float> scrollTarget = new HashMap<>();
    private final Map<String, Integer> scrollMax = new HashMap<>();
    private final Map<Object, Float> anim = new HashMap<>();
    private Hit sliding;
    private Bounds editHudButton = new Bounds(0, 0, 0, 0);

    private static String mcVersion;

    public ClientMenu(HudEditor editor, ModuleManager modules, ClientSettings settings) {
        this.editor = editor;
        this.modules = modules;
        this.settings = settings;
    }

    // ---- public API -----------------------------------------------------------------------

    public Page page() { return page; }

    public void setPage(Page p) {
        if (page != p) {
            page = p;
            filter = "all";
            scrollTarget.put("grid", 0f);
            scroll.put("grid", 0f);
        }
        searchFocused = false;
        textFocus = null;
    }

    public Module selectedModule() { return selected; }

    public void select(Module m) {
        if (selected != m) elementIndex = 0;
        selected = m;
        textFocus = null;
        scrollTarget.put("panel", 0f);
        scroll.put("panel", 0f);
        if (m != null) editor.selectModule(m);
    }

    public String searchText() { return search.toString(); }

    /** "Edit HUD" button of the header, in GUI units (for tests and for the editor's mode switch). */
    public Bounds editHudButton() { return editHudButton; }

    // ---- metrics helpers ------------------------------------------------------------------

    private int d(float v) { return Math.round(v * dp); }

    private int fs(float v) { return UiFont.snap(Math.max(10f, v * dp)); }

    private boolean inClip(double px, double py) {
        return clip == null || (px >= clip[0] && px < clip[2] && py >= clip[1] && py < clip[3]);
    }

    private boolean hover(int x, int y, int w, int h) {
        return !measuring && inClip(mpx, mpy) && mpx >= x && mpx < x + w && mpy >= y && mpy < y + h;
    }

    private void hit(int x, int y, int w, int h, Runnable click) {
        if (measuring) return;
        hits.add(clipped(x, y, w, h, click, null));
    }

    private void slideHit(int x, int y, int w, int h, int trackX, int trackW, DoubleConsumer slide) {
        if (measuring) return;
        Hit hit = clipped(x, y, w, h, null, f -> slide.accept(f));
        // the slide callback receives the fraction along the track, not along the hit box
        hits.add(new Hit(hit.x, hit.y, hit.w, hit.h, null, px -> slide.accept(Math.max(0, Math.min(1, (px - trackX) / Math.max(1.0, trackW))))));
    }

    private Hit clipped(int x, int y, int w, int h, Runnable click, DoubleConsumer slide) {
        if (clip != null) {
            int x2 = Math.min(x + w, clip[2]), y2 = Math.min(y + h, clip[3]);
            x = Math.max(x, clip[0]);
            y = Math.max(y, clip[1]);
            w = Math.max(0, x2 - x);
            h = Math.max(0, y2 - y);
        }
        return new Hit(x, y, w, h, click, slide);
    }

    private void text(GuiCanvas c, String s, int x, int y, int size, boolean bold, int color) {
        if (!measuring) c.uiText(s, x, y, size, bold, color);
    }

    private float anim(Object key, boolean on) {
        float target = on ? 1f : 0f;
        Float v = anim.get(key);
        if (v == null || settings.reduceMotion.get()) v = target;
        else v += (target - v) * (1f - (float) Math.exp(-dt * 16f));
        if (Math.abs(target - v) < 0.002f) v = target;
        anim.put(key, v);
        return v;
    }

    // ---- rendering ------------------------------------------------------------------------

    public void render(GuiCanvas c, int mxGui, int myGui) {
        Minecraft mc = Minecraft.getInstance();
        gs = Math.max(1, mc.getWindow().getGuiScale());
        W = c.screenWidth() * gs;
        H = c.screenHeight() * gs;
        dp = Math.max(0.55f, Math.min(1.6f, Math.min(W / 1600f, H / 900f)));
        mpx = mxGui * gs + gs / 2;
        mpy = myGui * gs + gs / 2;
        long now = System.nanoTime();
        dt = Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        hits.clear();
        areas.clear();
        for (var e : scrollTarget.entrySet()) {
            float cur = scroll.getOrDefault(e.getKey(), 0f);
            float t = e.getValue();
            cur = settings.reduceMotion.get() ? t : cur + (t - cur) * (1f - (float) Math.exp(-dt * 18f));
            if (Math.abs(t - cur) < 0.5f) cur = t;
            scroll.put(e.getKey(), cur);
        }
        if (selected != null && !modules.all().contains(selected)) selected = null;
        panelT = anim("panel", selected != null);

        c.push(0, 0, 1f / gs);
        try {
            draw(c);
        } finally {
            clip = null;
            c.pop();
        }
        hoverSound();
    }

    // ---- sounds ----------------------------------------------------------------------------

    private long hoverKey = Long.MIN_VALUE;
    private int lastMx = Integer.MIN_VALUE, lastMy;
    /** Set by click handlers that switch something off or close, for a lower click. */
    private boolean soundPositive = true;

    /** A soft glass tap when the pointer moves onto a different control (not while content scrolls under it). */
    private void hoverSound() {
        Hit top = null;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (h.w > 0 && h.h > 0 && h.contains(mpx, mpy)) {
                top = h;
                break;
            }
        }
        long key = top == null ? Long.MIN_VALUE : ((long) top.x << 48) ^ ((long) top.y << 32) ^ ((long) top.w << 16) ^ top.h;
        boolean moved = mpx != lastMx || mpy != lastMy;
        boolean first = lastMx == Integer.MIN_VALUE;
        lastMx = mpx;
        lastMy = mpy;
        if (key == hoverKey) return;
        hoverKey = key;
        if (top != null && moved && !first && sliding == null && settings.menuSounds.get()) MenuSound.hover();
    }

    private void clickSound() {
        if (settings.menuSounds.get()) MenuSound.click(soundPositive);
    }

    private void draw(GuiCanvas c) {
        c.fill(0, 0, W, H, 0x590A1022); // a light night tint over the blurred world
        int m = Math.max(d(14), Math.round(Math.min(W, H) * 0.035f));
        int wx = m, wy = m, ww = W - 2 * m, wh = H - 2 * m, r = d(18);
        RoundRect.glow(c, wx, wy, ww, wh, r, COBALT, 0.45f, Math.max(4, d(9)));
        Glass.panel(c, wx, wy, ww, wh, r, WINDOW);

        int inset = d(9);
        int sbw = Math.max(Math.min(d(240), Math.round(ww * 0.24f)), Math.min(170, ww / 4));
        drawSidebar(c, wx + inset, wy + inset, sbw - inset, wh - 2 * inset);

        int pw = Math.max(Math.min(d(390), Math.round(ww * 0.34f)), Math.min(280, ww / 3));
        int panelSpace = Math.round(pw * panelT);
        int cx = wx + sbw + d(14), cw = ww - sbw - d(14) - d(14) - panelSpace;
        drawCenter(c, cx, wy + inset, cw, wh - 2 * inset);

        if (selected != null && panelT > 0.01f) {
            float prev = c.setAlpha(c.alpha() * panelT);
            try {
                int px = wx + ww - panelSpace;
                drawPanel(c, px, wy + inset, pw - inset, wh - 2 * inset, selected);
            } finally {
                c.setAlpha(prev);
            }
        }
    }

    // ---- sidebar --------------------------------------------------------------------------

    private void drawSidebar(GuiCanvas c, int x, int y, int w, int h) {
        Glass.panel(c, x, y, w, h, d(14), SIDEBAR);
        int p = d(16), ix = x + p, iw = w - 2 * p;
        int top = y + p + d(2);

        // brand
        int eh = d(40), ew = eh * 385 / 270;
        c.image("textures/gui/title_emblem.png", ix - d(4), top, ew, eh, 385, 270, 0xFFFFFFFF);
        int bx = ix - d(4) + ew + d(8);
        int big = fs(17), small = fs(10);
        int by = top + (eh - big - small - d(4)) / 2;
        text(c, Glass.ellipsize(c, "COBALMOON", x + w - p - bx, big, true), bx, by, big, true, TEXT);
        text(c, "CLIENT", bx, by + big + d(4), small, true, SKY);

        int ny = top + eh + d(24);
        text(c, Tr.of("cobalmoon.menu.nav_label").toUpperCase(Locale.ROOT), ix, ny, fs(10), true, FAINT);
        ny += fs(10) + d(10);
        int ih = d(38);
        for (Page pg : Page.values()) {
            if (pg == Page.SETTINGS) continue;
            navItem(c, pg, ix - d(6), ny, iw + d(12), ih);
            ny += ih + d(3);
        }
        ny += d(6);
        c.fill(ix, ny, ix + iw, ny + 1, BORDER);
        ny += d(9);
        navItem(c, Page.SETTINGS, ix - d(6), ny, iw + d(12), ih);

        // active profile card at the bottom (only when it fits)
        int ch = d(12) * 2 + fs(10) + d(8) + fs(13) + d(6) + fs(11) + d(5) + fs(11) + d(2);
        int cyCard = y + h - p - ch;
        if (cyCard > ny + ih + d(12)) profileCard(c, ix - d(4), cyCard, iw + d(8), ch);
    }

    private void navItem(GuiCanvas c, Page pg, int x, int y, int w, int h) {
        boolean act = page == pg, hov = hover(x, y, w, h);
        float t = anim("nav." + pg, act || hov);
        if (act) {
            RoundRect.fill(c, x, y, w, h, d(10), 0x663D6BFF);
            RoundRect.ring(c, x, y, w, h, d(10), withAlpha(COBALT_SOFT, 0x99));
            RoundRect.fill(c, x + d(3), y + d(10), d(3), h - d(20), d(1), SKY);
        } else if (t > 0.01f) {
            RoundRect.fill(c, x, y, w, h, d(10), withAlpha(0xFFA9C1FF, Math.round(0x22 * t)));
        }
        int is = d(16);
        int col = act ? 0xFFFFFFFF : lerp(MUTED, TEXT, t);
        icon(c, pg, x + d(14), y + (h - is) / 2, is, act ? SKY : col);
        int size = fs(14);
        int tx = x + d(14) + is + d(12);
        int right = x + w - d(10);
        if (pg.pending()) {
            String tag = Tr.of("cobalmoon.menu.soon");
            int tw = c.uiWidth(tag, fs(10), true) + Math.max(5, fs(10) / 2) * 2;
            Glass.tag(c, right - tw, y + (h - fs(10) - Math.max(4, fs(10) / 2)) / 2, tag, fs(10), WARN);
            right -= tw + d(6);
        } else if (pg != Page.SETTINGS) {
            int on = 0, all = 0;
            for (Module m : modules.all()) if (pg.has(m)) { all++; if (m.isEnabled()) on++; }
            String cnt = on + "/" + all;
            int cw = c.uiWidth(cnt, fs(11), true);
            text(c, cnt, right - cw, y + (h - fs(11)) / 2, fs(11), true, act ? SKY : FAINT);
            right -= cw + d(6);
        }
        text(c, Glass.ellipsize(c, pg.title(), right - tx, size, act), tx, y + (h - size) / 2, size, act, col);
        hit(x, y, w, h, () -> setPage(pg));
    }

    private void profileCard(GuiCanvas c, int x, int y, int w, int h) {
        Glass.panel(c, x, y, w, h, d(12), CARD);
        int p = d(12);
        Minecraft mc = Minecraft.getInstance();
        String where;
        if (mc.level == null) where = Tr.of("cobalmoon.menu.profile.menu");
        else if (mc.hasSingleplayerServer()) where = Tr.of("cobalmoon.menu.profile.singleplayer");
        else if (mc.getCurrentServer() != null) where = mc.getCurrentServer().name;
        else where = Tr.of("cobalmoon.menu.profile.online");
        int ty = y + p;
        text(c, Tr.of("cobalmoon.menu.profile.title").toUpperCase(Locale.ROOT), x + p, ty, fs(10), true, FAINT);
        ty += fs(10) + d(8);
        int dotR = Math.max(2, d(3));
        Glass.dot(c, x + p + dotR, ty + fs(13) / 2 + 1, dotR, mc.level != null ? OK : FAINT);
        text(c, Glass.ellipsize(c, where, w - 2 * p - dotR * 2 - d(8), fs(13), true), x + p + dotR * 2 + d(8), ty, fs(13), true, TEXT);
        ty += fs(13) + d(6);
        String line = "Minecraft " + mcVersion() + " · Fabric";
        text(c, Glass.ellipsize(c, line, w - 2 * p, fs(11), false), x + p, ty, fs(11), false, MUTED);
        ty += fs(11) + d(5);
        String name = mc.getUser() != null ? mc.getUser().getName() : "";
        text(c, Glass.ellipsize(c, name, w - 2 * p, fs(11), false), x + p, ty, fs(11), false, FAINT);
    }

    private static String mcVersion() {
        if (mcVersion == null) {
            mcVersion = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("minecraft")
                    .map(mc -> mc.getMetadata().getVersion().getFriendlyString()).orElse("?");
        }
        return mcVersion;
    }

    // ---- centre ---------------------------------------------------------------------------

    private void drawCenter(GuiCanvas c, int x, int y, int w, int h) {
        int p = d(20);
        int ix = x + p, iw = w - 2 * p;
        int ty = y + p;

        // header: title, subtitle, status pill and "Edit HUD"
        String btn = Tr.of("cobalmoon.menu.edit_hud");
        int bh = d(38), bw = c.uiWidth(btn, fs(13), true) + d(40);
        int bx = ix + iw - bw;
        boolean bhov = hover(bx, ty, bw, bh);
        Glass.button(c, bx, ty, bw, bh, btn, true, bhov, true, fs(13));
        editHudButton = new Bounds(bx / gs, ty / gs, Math.max(1, (bw + gs - 1) / gs), Math.max(1, (bh + gs - 1) / gs));
        hit(bx, ty, bw, bh, () -> editor.editLayout(selected));

        boolean inGame = Minecraft.getInstance().level != null;
        String status = Tr.of(inGame ? "cobalmoon.menu.status.game" : "cobalmoon.menu.status.menu");
        int sh = d(28), sw = c.uiWidth(status, fs(11), true) + d(34);
        int sx = bx - d(12) - sw;
        int titleW = sx - ix - d(10);
        if (titleW > d(160)) {
            int sy = ty + (bh - sh) / 2;
            RoundRect.fill(c, sx, sy, sw, sh, sh / 2, 0x40182A5E);
            RoundRect.ring(c, sx, sy, sw, sh, sh / 2, BORDER);
            Glass.dot(c, sx + d(14), sy + sh / 2, Math.max(2, d(3)), inGame ? OK : FAINT);
            text(c, status, sx + d(24), sy + (sh - fs(11)) / 2, fs(11), true, MUTED);
        } else {
            titleW = bx - ix - d(10);
        }
        text(c, Glass.ellipsize(c, page.title(), titleW, fs(26), true), ix, ty - d(2), fs(26), true, TEXT);
        text(c, Glass.ellipsize(c, page.subtitle(), titleW, fs(13), false), ix, ty + fs(26) + d(4), fs(13), false, MUTED);
        ty += Math.max(bh, fs(26) + fs(13) + d(6)) + d(18);

        if (page.pending()) {
            drawPending(c, ix, ty, iw, y + h - ty - p);
            return;
        }
        if (page == Page.SETTINGS) {
            drawSettingsPage(c, ix, ty, iw, y + h - ty - p + d(6));
            return;
        }

        // toolbar: search and count
        List<Module> pageModules = modules.all().stream().filter(page::has).toList();
        int fh = d(40), fw = Math.min(d(440), iw);
        drawSearch(c, ix, ty, fw, fh);
        long on = pageModules.stream().filter(Module::isEnabled).count();
        String count = Tr.of("cobalmoon.menu.count", on, pageModules.size());
        int cw = c.uiWidth(count, fs(12), false);
        if (ix + fw + d(16) + cw <= ix + iw) text(c, count, ix + iw - cw, ty + (fh - fs(12)) / 2, fs(12), false, MUTED);
        ty += fh + d(12);

        // filter chips (wrap to more lines on narrow windows)
        List<String[]> chips = new ArrayList<>();
        chips.add(new String[]{"all", Tr.of("cobalmoon.menu.filter.all")});
        if (page == Page.MODULES) {
            for (Category cat : Category.values()) {
                if (pageModules.stream().anyMatch(m -> m.category() == cat)) chips.add(new String[]{cat.name(), Tr.of(cat.translationKey())});
            }
        } else {
            chips.add(new String[]{"on", Tr.of("cobalmoon.menu.filter.on")});
            chips.add(new String[]{"off", Tr.of("cobalmoon.menu.filter.off")});
        }
        int chH = d(30), chX = ix;
        for (String[] chip : chips) {
            int cwid = c.uiWidth(chip[1], fs(12), chip[0].equals(filter)) + Math.max(10, chH / 2) * 2;
            if (chX + cwid > ix + iw && chX > ix) {
                chX = ix;
                ty += chH + d(6);
            }
            boolean hov = hover(chX, ty, cwid, chH);
            Glass.chip(c, chX, ty, chH, chip[1], chip[0].equals(filter), hov, fs(12));
            String id = chip[0];
            hit(chX, ty, cwid, chH, () -> {
                filter = id;
                scrollTarget.put("grid", 0f);
            });
            chX += cwid + d(6);
        }
        ty += chH + d(16);

        // module grid in a scroll area
        List<Module> shown = new ArrayList<>();
        String q = search.toString().trim().toLowerCase(Locale.ROOT);
        for (Module m : pageModules) {
            if (!passesFilter(m)) continue;
            if (!q.isEmpty() && !(Tr.of(m.name()).toLowerCase(Locale.ROOT).contains(q)
                    || Tr.of(m.description()).toLowerCase(Locale.ROOT).contains(q) || m.id().contains(q))) continue;
            shown.add(m);
        }
        int footer = fs(12) + d(10);
        int gy = ty, gh = y + h - p - footer - gy;
        if (gh < d(60)) return;
        float off = beginScroll(c, "grid", ix - d(8), gy - d(6), iw + d(16), gh + d(6));
        int yy = gy - Math.round(off);
        int start = yy;
        if (page == Page.HUD && q.isEmpty() && filter.equals("all")) {
            yy += hudPreviewCard(c, ix, yy, iw) + d(14);
        }
        int gap = d(12);
        int cols = Math.max(1, Math.min(3, (iw + gap) / (d(290) + gap)));
        int cardW = (iw - gap * (cols - 1)) / cols, cardH = cardHeight();
        for (int i = 0; i < shown.size(); i++) {
            int col = i % cols, row = i / cols;
            moduleCard(c, shown.get(i), ix + col * (cardW + gap), yy + row * (cardH + gap), cardW, cardH);
        }
        int rows = (shown.size() + cols - 1) / cols;
        yy += rows * (cardH + gap);
        if (shown.isEmpty()) {
            String empty = q.isEmpty() ? Tr.of("cobalmoon.menu.empty") : Tr.of("cobalmoon.menu.no_match", search.toString().trim());
            int ew = c.uiWidth(empty, fs(14), false);
            text(c, empty, ix + (iw - Math.min(ew, iw)) / 2, yy + d(30), fs(14), false, MUTED);
            yy += d(70);
            if (!q.isEmpty()) {
                String clear = Tr.of("cobalmoon.menu.clear_search");
                int cbw = c.uiWidth(clear, fs(12), true) + d(32), cbh = d(34);
                int cbx = ix + (iw - cbw) / 2;
                Glass.button(c, cbx, yy - d(24), cbw, cbh, clear, false, hover(cbx, yy - d(24), cbw, cbh), true, fs(12));
                hit(cbx, yy - d(24), cbw, cbh, () -> search.setLength(0));
                yy += cbh;
            }
        }
        endScroll(c, "grid", yy - start, gy - d(6), gh + d(6), ix + iw + d(4));
        String showing = Tr.of("cobalmoon.menu.showing", shown.size(), pageModules.size());
        text(c, showing, ix, y + h - p - fs(12) + d(2), fs(12), false, FAINT);
    }

    private boolean passesFilter(Module m) {
        return switch (filter) {
            case "all" -> true;
            case "on" -> m.isEnabled();
            case "off" -> !m.isEnabled();
            default -> m.category().name().equals(filter);
        };
    }

    private void drawSearch(GuiCanvas c, int x, int y, int w, int h) {
        boolean hov = hover(x, y, w, h);
        RoundRect.fill(c, x, y, w, h, d(10), FIELD);
        RoundRect.ring(c, x, y, w, h, d(10), searchFocused ? COBALT_SOFT : hov ? BORDER_STRONG : BORDER);
        if (searchFocused) RoundRect.glow(c, x, y, w, h, d(10), COBALT, 0.5f, 3);
        int is = d(15);
        Glass.searchIcon(c, x + d(14), y + (h - is) / 2, is, searchFocused ? SKY : FAINT);
        int tx = x + d(14) + is + d(10), size = fs(13);
        String s = search.toString();
        int maxW = w - (tx - x) - d(40);
        if (s.isEmpty()) {
            text(c, Glass.ellipsize(c, Tr.of("cobalmoon.menu.search"), maxW, size, false), tx, y + (h - size) / 2, size, false, FAINT);
        } else {
            while (c.uiWidth(s, size, false) > maxW && !s.isEmpty()) s = s.substring(1);
            text(c, s, tx, y + (h - size) / 2, size, false, TEXT);
            // clear button
            int xs = d(22), xx = x + w - d(10) - xs, xy = y + (h - xs) / 2;
            boolean xh = hover(xx, xy, xs, xs);
            if (xh) RoundRect.fill(c, xx, xy, xs, xs, xs / 2, 0x33A9C1FF);
            int xw = c.uiWidth("×", fs(16), false);
            text(c, "×", xx + (xs - xw) / 2, xy + (xs - fs(16)) / 2, fs(16), false, xh ? TEXT : MUTED);
        }
        if (searchFocused && (System.currentTimeMillis() / 530) % 2 == 0) {
            int cx = tx + (s.isEmpty() ? 0 : c.uiWidth(s, size, false)) + 1;
            if (!measuring) c.fill(cx, y + (h - size) / 2, cx + Math.max(1, d(1.5f)), y + (h + size) / 2 + d(2), SKY);
        }
        hit(x, y, w, h, () -> {
            searchFocused = true;
            textFocus = null;
        });
        if (!s.isEmpty()) {
            int xs = d(22);
            hit(x + w - d(10) - xs, y + (h - xs) / 2, xs, xs, () -> {
                search.setLength(0);
                searchFocused = true;
            });
        }
    }

    /** Icon (or name + category, whichever is taller) square size of a module card. */
    private int cardIcon() { return Math.max(d(38), fs(15) + fs(11) + d(5)); }

    /** Card height from the real text sizes, so small windows (where text stops shrinking) never overlap. */
    private int cardHeight() {
        return d(16) * 2 + cardIcon() + d(10) + 2 * (fs(12) + d(4)) + d(8) + fs(12) + d(2);
    }

    private void moduleCard(GuiCanvas c, Module m, int x, int y, int w, int h) {
        if (clip != null && (y > clip[3] || y + h < clip[1])) return;
        boolean sel = m == selected, hov = hover(x, y, w, h);
        float ht = anim("card." + m.id(), hov || sel);
        if (sel) RoundRect.glow(c, x, y, w, h, d(14), COBALT, 0.7f, Math.max(3, d(6)));
        RoundRect.fill(c, x, y, w, h, d(14), lerp(CARD, CARD_HOVER, ht));
        c.fill(x + d(14), y + 1, x + w - d(14), y + 2, HIGHLIGHT);
        RoundRect.ring(c, x, y, w, h, d(14), sel ? COBALT_SOFT : lerp(BORDER, BORDER_STRONG, ht));

        int p = d(16);
        boolean on = m.isEnabled();
        int is = cardIcon();
        int iconFill = on ? 0xFF2D55E0 : 0xFF233259;
        RoundRect.fill(c, x + p, y + p, is, is, d(10), iconFill);
        c.fill(x + p + d(10), y + p + 1, x + p + is - d(10), y + p + 2, 0x40FFFFFF);
        String name = Tr.of(m.name());
        String initial = name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT);
        int iw = c.uiWidth(initial, fs(17), true);
        text(c, initial, x + p + (is - iw) / 2, y + p + (is - fs(17)) / 2, fs(17), true, on ? 0xFFFFFFFF : MUTED);

        int tw = d(42), th = d(24);
        int tx = x + w - p - tw, tyy = y + p + (is - th) / 2;
        boolean thov = hover(tx - d(4), tyy - d(4), tw + d(8), th + d(8));
        Glass.toggle(c, tx, tyy, tw, th, anim("mod." + m.id(), on), thov, true);

        int nx = x + p + is + d(12), nmax = tx - d(10) - nx;
        text(c, Glass.ellipsize(c, name, nmax, fs(15), true), nx, y + p + d(1), fs(15), true, TEXT);
        String cat = Tr.of(m.category().translationKey());
        text(c, Glass.ellipsize(c, cat, nmax, fs(11), false), nx, y + p + fs(15) + d(5), fs(11), false, FAINT);

        int dy = y + p + is + d(10);
        int lines = 0;
        for (String l : Glass.wrap(c, Tr.of(m.description()), w - 2 * p, fs(12), false, 2)) {
            text(c, l, x + p, dy + lines * (fs(12) + d(4)), fs(12), false, MUTED);
            lines++;
        }

        int fy = y + h - p - fs(12) + d(2);
        int fx = x + p;
        String action = Tr.of(sel ? "cobalmoon.menu.settings_open" : "cobalmoon.menu.customize");
        int aw = c.uiWidth(action, fs(12), true);
        int ax = x + w - p - aw;
        int tagH = fs(10) + Math.max(4, fs(10) / 2);
        if (!m.hudElements().isEmpty()) fx += Glass.tag(c, fx, fy + (fs(12) - tagH) / 2, "HUD", fs(10), SKY) + d(8);
        String state = Tr.of(on ? "cobalmoon.menu.on" : "cobalmoon.menu.off");
        int dotR = Math.max(2, d(3));
        Glass.dot(c, fx + dotR, fy + fs(12) / 2, dotR, on ? OK : FAINT);
        // the state word only when it fits next to the action link; the dot alone says it otherwise
        if (fx + dotR * 2 + d(6) + c.uiWidth(state, fs(12), false) + d(10) <= ax) {
            text(c, state, fx + dotR * 2 + d(6), fy, fs(12), false, on ? TEXT : FAINT);
        }
        text(c, action, ax, fy, fs(12), true, sel ? SKY : lerp(COBALT_SOFT, SKY, ht));

        hit(x, y, w, h, () -> select(m));
        hit(tx - d(4), tyy - d(4), tw + d(8), th + d(8), () -> {
            m.toggle();
            editor.moduleToggled(m);
            soundPositive = m.isEnabled();
        });
    }

    /** A card with the live HUD drawn at a small scale and the "Edit HUD" call to action. */
    private int hudPreviewCard(GuiCanvas c, int x, int y, int w) {
        int p = d(18);
        int bh = Math.max(d(150), Math.min(d(210), Math.round(w * 0.22f)));
        int h = bh + 2 * p;
        Glass.panel(c, x, y, w, h, d(14), CARD);
        int sw = c.screenWidth(), sh = c.screenHeight();
        int boxW = Math.round(bh * (float) sw / sh);
        boolean side = boxW < w * 0.62f;
        if (!side) boxW = w - 2 * p;
        int boxX = x + w - p - boxW, boxY = y + p;
        // preview "screen"
        RoundRect.fill(c, boxX, boxY, boxW, bh, d(10), 0xE6070C1C);
        c.fill(boxX + d(10), boxY + bh / 2, boxX + boxW - d(10), boxY + bh / 2 + 1, 0x14A9C1FF);
        c.fill(boxX + boxW / 2, boxY + d(10), boxX + boxW / 2 + 1, boxY + bh - d(10), 0x14A9C1FF);
        RoundRect.ring(c, boxX, boxY, boxW, bh, d(10), BORDER_STRONG);
        if (!measuring) {
            float k = boxW / (float) sw;
            int[] prevClip = clip;
            int cx1 = boxX + 1, cy1 = boxY + 1, cx2 = boxX + boxW - 1, cy2 = boxY + bh - 1;
            if (clip != null) {
                cx1 = Math.max(cx1, clip[0]); cy1 = Math.max(cy1, clip[1]);
                cx2 = Math.min(cx2, clip[2]); cy2 = Math.min(cy2, clip[3]);
            }
            if (cx2 > cx1 && cy2 > cy1) {
                c.clip(cx1, cy1, cx2, cy2);
                c.push(boxX, boxY, k);
                try {
                    for (HudElement e : editor.editableElements()) {
                        HudRenderer.render(e, c, true, t -> CobalmoonClient.LOG.warn("HUD element {} failed to render", e.id(), t));
                    }
                } finally {
                    c.pop();
                    c.endClip();
                    if (prevClip != null) c.clip(prevClip[0], prevClip[1], prevClip[2], prevClip[3]);
                }
            }
        }
        if (side) {
            int tx = x + p, tw = boxX - d(18) - tx;
            int ty = y + p + d(4);
            text(c, Glass.ellipsize(c, Tr.of("cobalmoon.menu.hud_preview"), tw, fs(17), true), tx, ty, fs(17), true, TEXT);
            ty += fs(17) + d(8);
            for (String l : Glass.wrap(c, Tr.of("cobalmoon.menu.hud_preview.desc"), tw, fs(12), false, 4)) {
                text(c, l, tx, ty, fs(12), false, MUTED);
                ty += fs(12) + d(5);
            }
            long n = editor.editableElements().size();
            ty += d(4);
            text(c, Tr.of("cobalmoon.menu.hud_elements", n), tx, ty, fs(12), true, SKY);
            String btn = Tr.of("cobalmoon.menu.edit_hud");
            int bw = Math.min(tw, c.uiWidth(btn, fs(13), true) + d(40)), bH = d(38);
            int by = y + h - p - bH;
            Glass.button(c, tx, by, bw, bH, btn, true, hover(tx, by, bw, bH), true, fs(13));
            hit(tx, by, bw, bH, () -> editor.editLayout(null));
        }
        return h;
    }

    // ---- pending sections -----------------------------------------------------------------

    private void drawPending(GuiCanvas c, int x, int y, int w, int h) {
        String key = "cobalmoon.menu." + (page == Page.ATMOSPHERE ? "atmosphere" : "kill_effects");
        float off = beginScroll(c, "pending", x - d(8), y - d(6), w + d(16), h + d(6));
        int yy = y - Math.round(off), start = yy;
        int p = d(22);
        // hero card
        List<String> body = Glass.wrap(c, Tr.of(key + ".body"), w - 2 * p, fs(13), false, 6);
        int heroH = p * 2 + fs(20) + d(12) + body.size() * (fs(13) + d(6)) + d(4);
        RoundRect.glow(c, x, yy, w, heroH, d(16), COBALT, 0.35f, Math.max(3, d(6)));
        Glass.panel(c, x, yy, w, heroH, d(16), 0x80203A7C);
        int ty = yy + p;
        int is = d(22);
        icon(c, page, x + p, ty, is, SKY);
        int hx = x + p + is + d(12);
        text(c, page.title(), hx, ty + (is - fs(20)) / 2, fs(20), true, TEXT);
        Glass.tag(c, hx + c.uiWidth(page.title(), fs(20), true) + d(12), ty + (is - fs(11) - Math.max(4, fs(11) / 2)) / 2,
                Tr.of("cobalmoon.menu.pending"), fs(11), WARN);
        ty += Math.max(is, fs(20)) + d(12);
        for (String l : body) {
            text(c, l, x + p, ty, fs(13), false, MUTED);
            ty += fs(13) + d(6);
        }
        yy += heroH + d(18);

        text(c, Tr.of("cobalmoon.menu.planned").toUpperCase(Locale.ROOT), x, yy, fs(10), true, FAINT);
        yy += fs(10) + d(10);
        int gap = d(12);
        int cols = Math.max(1, Math.min(2, (w + gap) / (d(320) + gap)));
        int cw = (w - gap * (cols - 1)) / cols, ch = d(96);
        for (int i = 0; i < 4; i++) {
            int cx = x + (i % cols) * (cw + gap), cy0 = yy + (i / cols) * (ch + gap);
            Glass.panel(c, cx, cy0, cw, ch, d(12), 0x50182A5E, BORDER);
            int q = d(16);
            String name = Tr.of(key + ".f" + (i + 1));
            String tag = Tr.of("cobalmoon.menu.pending");
            int tagW = c.uiWidth(tag, fs(10), true) + Math.max(5, fs(10) / 2) * 2;
            text(c, Glass.ellipsize(c, name, cw - 2 * q - tagW - d(8), fs(14), true), cx + q, cy0 + q, fs(14), true, TEXT);
            Glass.tag(c, cx + cw - q - tagW, cy0 + q, tag, fs(10), WARN);
            int ly = cy0 + q + fs(14) + d(8);
            for (String l : Glass.wrap(c, Tr.of(key + ".f" + (i + 1) + ".desc"), cw - 2 * q, fs(12), false, 2)) {
                text(c, l, cx + q, ly, fs(12), false, MUTED);
                ly += fs(12) + d(4);
            }
        }
        yy += ((4 + cols - 1) / cols) * (ch + gap);
        endScroll(c, "pending", yy - start, y - d(6), h + d(6), x + w + d(4));
    }

    // ---- settings page --------------------------------------------------------------------

    private void drawSettingsPage(GuiCanvas c, int x, int y, int w, int h) {
        float off = beginScroll(c, "settings", x - d(8), y - d(6), w + d(16), h);
        int top = y - Math.round(off);
        int gap = d(14);
        boolean two = w >= d(720);
        int colW = two ? (w - gap) / 2 : w;
        int ya = top, yb = two ? top : 0;

        ya += card(c, x, ya, colW, Tr.of("cobalmoon.menu.settings.client"), Tr.of("cobalmoon.menu.settings.client.sub"), () -> {
            for (Setting<?> s : settings.all()) if (!s.isHidden()) settingRow(c, s, null);
        }) + gap;
        Runnable share = () -> {
            buttonPair(c, Tr.of("cobalmoon.share.copy_all"), true, () -> editor.copyCode(ConfigShare.Scope.ALL),
                    Tr.of("cobalmoon.share.copy_hud"), false, () -> editor.copyCode(ConfigShare.Scope.HUD));
            buttonPair(c, Tr.of("cobalmoon.share.paste"), false, editor::pasteCode,
                    Tr.of("cobalmoon.share.save_file"), false, editor::saveCodeFile);
            if (!editor.shareStatus().isEmpty()) infoRow(c, editor.shareStatus(), SKY);
        };
        Runnable theme = () -> {
            boolean ok = Theme.contrastWarnings().isEmpty();
            infoRow(c, editor.contrastText(), ok ? OK : WARN);
            for (String key : Theme.EDITABLE) {
                colorRow(c, Tr.of("cobalmoon.theme." + key), () -> Theme.get(key), v -> Theme.set(key, v));
            }
            buttonPair(c, Tr.of("cobalmoon.theme.copy"), false, editor::copyTheme, Tr.of("cobalmoon.theme.paste"), false, editor::pasteTheme);
            buttonRow(c, Tr.of("cobalmoon.theme.reset"), false, Theme::reset);
        };
        Runnable keys = () -> {
            shortcut(c, Tr.of("cobalmoon.menu.key.rshift"), Tr.of("cobalmoon.menu.key.rshift.desc"));
            shortcut(c, "Tab", Tr.of("cobalmoon.menu.key.tab.desc"));
            shortcut(c, Tr.of("cobalmoon.menu.key.type"), Tr.of("cobalmoon.menu.key.type.desc"));
            shortcut(c, Tr.of("cobalmoon.menu.key.arrows"), Tr.of("cobalmoon.menu.key.arrows.desc"));
            shortcut(c, "R", Tr.of("cobalmoon.menu.key.r.desc"));
            shortcut(c, Tr.of("cobalmoon.menu.key.wheel"), Tr.of("cobalmoon.menu.key.wheel.desc"));
            shortcut(c, "Esc", Tr.of("cobalmoon.menu.key.esc.desc"));
        };
        if (two) {
            ya += card(c, x, ya, colW, Tr.of("cobalmoon.menu.settings.keys"), null, keys) + gap;
            int bx = x + colW + gap;
            yb += card(c, bx, yb, colW, Tr.of("cobalmoon.share.title"), Tr.of("cobalmoon.menu.settings.share.sub"), share) + gap;
            yb += card(c, bx, yb, colW, Tr.of("cobalmoon.theme.title"), Tr.of("cobalmoon.menu.settings.theme.sub"), theme) + gap;
        } else {
            ya += card(c, x, ya, colW, Tr.of("cobalmoon.share.title"), Tr.of("cobalmoon.menu.settings.share.sub"), share) + gap;
            ya += card(c, x, ya, colW, Tr.of("cobalmoon.theme.title"), Tr.of("cobalmoon.menu.settings.theme.sub"), theme) + gap;
            ya += card(c, x, ya, colW, Tr.of("cobalmoon.menu.settings.keys"), null, keys) + gap;
        }
        endScroll(c, "settings", Math.max(ya, yb) - top, y - d(6), h, x + w + d(4));
    }

    /** A glass card with a title, optional subtitle and rows; measures itself first so the background fits. */
    private int card(GuiCanvas c, int x, int y, int w, String title, String sub, Runnable body) {
        if (clip != null && measuring) return cardBody(c, x, y, w, title, sub, body);
        boolean was = measuring;
        measuring = true;
        int h = cardBody(c, x, y, w, title, sub, body);
        measuring = was;
        if (clip != null && (y > clip[3] || y + h < clip[1])) return h;
        Glass.panel(c, x, y, w, h, d(14), CARD);
        cardBody(c, x, y, w, title, sub, body);
        return h;
    }

    private int cardBody(GuiCanvas c, int x, int y, int w, String title, String sub, Runnable body) {
        int pad = d(18);
        rx = x + pad;
        rw = w - 2 * pad;
        cy = y + pad;
        text(c, Glass.ellipsize(c, title, rw, fs(16), true), rx, cy, fs(16), true, TEXT);
        cy += fs(16) + d(6);
        if (sub != null) {
            for (String l : Glass.wrap(c, sub, rw, fs(12), false, 3)) {
                text(c, l, rx, cy, fs(12), false, MUTED);
                cy += fs(12) + d(4);
            }
        }
        cy += d(10);
        rowChange = () -> {};
        body.run();
        return cy - y + pad - d(4);
    }

    private void shortcut(GuiCanvas c, String key, String desc) {
        int h = d(34);
        int kw = c.uiWidth(key, fs(11), true) + d(16), kh = d(24);
        int kwBox = Math.max(d(96), fs(11) * 7);
        if (!measuring) {
            RoundRect.fill(c, rx, cy + (h - kh) / 2, kw, kh, d(6), 0x80223563);
            RoundRect.ring(c, rx, cy + (h - kh) / 2, kw, kh, d(6), BORDER_STRONG);
        }
        text(c, key, rx + d(8), cy + (h - fs(11)) / 2, fs(11), true, TEXT);
        int dx = rx + Math.min(kwBox, rw / 2) + d(12);
        text(c, Glass.ellipsize(c, desc, rx + rw - dx, fs(12), false), dx, cy + (h - fs(12)) / 2, fs(12), false, MUTED);
        cy += h;
    }

    // ---- contextual settings panel --------------------------------------------------------

    private void drawPanel(GuiCanvas c, int x, int y, int w, int h, Module m) {
        int slide = Math.round((1f - panelT) * d(24));
        x += slide;
        Glass.panel(c, x, y, w, h, d(14), 0xB00A1430, BORDER_STRONG);
        int p = d(18);
        int ix = x + p, iw = w - 2 * p;

        // header
        int ty = y + p;
        int is = d(42);
        boolean on = m.isEnabled();
        RoundRect.fill(c, ix, ty, is, is, d(11), on ? 0xFF2D55E0 : 0xFF233259);
        String name = Tr.of(m.name());
        String initial = name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT);
        text(c, initial, ix + (is - c.uiWidth(initial, fs(18), true)) / 2, ty + (is - fs(18)) / 2, fs(18), true, 0xFFFFFFFF);
        int xs = d(30), xx = ix + iw - xs;
        boolean xh = hover(xx, ty, xs, xs);
        if (xh) RoundRect.fill(c, xx, ty, xs, xs, d(8), 0x33A9C1FF);
        RoundRect.ring(c, xx, ty, xs, xs, d(8), xh ? BORDER_STRONG : BORDER);
        int xw = c.uiWidth("×", fs(18), false);
        text(c, "×", xx + (xs - xw) / 2, ty + (xs - fs(18)) / 2 - d(1), fs(18), false, xh ? TEXT : MUTED);
        hit(xx, ty, xs, xs, () -> {
            select(null);
            soundPositive = false;
        });
        int nx = ix + is + d(12), nw = xx - d(8) - nx;
        text(c, Glass.ellipsize(c, name, nw, fs(18), true), nx, ty + d(1), fs(18), true, TEXT);
        text(c, Glass.ellipsize(c, Tr.of(m.category().translationKey()), nw, fs(12), false), nx, ty + fs(18) + d(6), fs(12), false, SKY);
        ty += is + d(14);

        // footer (fixed)
        int fbh = d(36);
        int footH = fbh + fs(11) + d(26);
        int fy = y + h - p - footH;

        // scrolling body
        float off = beginScroll(c, "panel", x + 1, ty, w - 2, fy - ty - d(6));
        rx = ix;
        rw = iw;
        cy = ty - Math.round(off);
        int start = cy;
        rowChange = () -> modules.markDirty(m);

        for (String l : Glass.wrap(c, Tr.of(m.description()), rw, fs(12), false, 6)) {
            text(c, l, rx, cy, fs(12), false, MUTED);
            cy += fs(12) + d(5);
        }
        cy += d(8);
        toggleRow(c, Tr.of("cobalmoon.menu.enabled"), on, () -> {
            m.toggle();
            editor.moduleToggled(m);
        }, "mod." + m.id());

        if (!on) {
            int nh = d(12) * 2 + fs(12) * 2 + d(4);
            List<String> lines = Glass.wrap(c, Tr.of("cobalmoon.menu.module_off"), rw - d(24), fs(12), false, 3);
            nh = d(12) * 2 + lines.size() * (fs(12) + d(4));
            if (!measuring) {
                RoundRect.fill(c, rx, cy + d(4), rw, nh, d(10), 0x26FFC86B);
                RoundRect.ring(c, rx, cy + d(4), rw, nh, d(10), withAlpha(WARN, 0x66));
            }
            int ly = cy + d(4) + d(12);
            for (String l : lines) {
                text(c, l, rx + d(12), ly, fs(12), false, WARN);
                ly += fs(12) + d(4);
            }
            cy += nh + d(12);
        }

        List<HudElement> els = m.hudElements();
        if (!els.isEmpty()) {
            if (elementIndex >= els.size()) elementIndex = 0;
            HudElement el = els.get(elementIndex);
            section(c, Tr.of("cobalmoon.menu.preview"));
            elementPreview(c, el, on);
            if (els.size() > 1) {
                int chH = d(28), chX = rx;
                for (int i = 0; i < els.size(); i++) {
                    String label = Tr.of(els.get(i).name());
                    int cwid = c.uiWidth(label, fs(11), i == elementIndex) + Math.max(10, chH / 2) * 2;
                    if (chX + cwid > rx + rw && chX > rx) {
                        chX = rx;
                        cy += chH + d(6);
                    }
                    if (!measuring) Glass.chip(c, chX, cy, chH, label, i == elementIndex, hover(chX, cy, cwid, chH), fs(11));
                    int idx = i;
                    hit(chX, cy, cwid, chH, () -> elementIndex = idx);
                    chX += cwid + d(6);
                }
                cy += chH + d(10);
            }
            section(c, Tr.of("cobalmoon.menu.appearance"));
            HudLayout l = el.layout();
            Runnable dirty = () -> modules.markDirty(m);
            sliderRow(c, Tr.of("cobalmoon.editor.scale"), String.format(Locale.ROOT, "%.2fx", l.scale),
                    (l.scale - HudLayout.MIN_SCALE) / (HudLayout.MAX_SCALE - HudLayout.MIN_SCALE),
                    f -> { l.setScale((float) (HudLayout.MIN_SCALE + f * (HudLayout.MAX_SCALE - HudLayout.MIN_SCALE))); dirty.run(); });
            sliderRow(c, Tr.of("cobalmoon.editor.opacity"), Math.round(l.opacity * 100) + "%", (l.opacity - 0.1) / 0.9,
                    f -> { l.setOpacity((float) (0.1 + f * 0.9)); dirty.run(); });
            if (el.supportsBackground()) {
                toggleRow(c, Tr.of("cobalmoon.editor.background"), l.background, () -> { l.background = !l.background; dirty.run(); }, el);
                colorRow(c, Tr.of("cobalmoon.editor.background_color"), () -> l.backgroundColor, v -> { l.backgroundColor = v; dirty.run(); });
            }
            colorRow(c, Tr.of("cobalmoon.editor.text_color"), () -> l.textColor, v -> { l.textColor = v; dirty.run(); });
            colorRow(c, Tr.of("cobalmoon.editor.accent_color"), () -> l.accentColor, v -> { l.accentColor = v; dirty.run(); });
            toggleRow(c, Tr.of("cobalmoon.editor.shadow"), l.shadow, () -> { l.shadow = !l.shadow; dirty.run(); }, el.id() + ".shadow");
        }

        List<Setting<?>> visible = m.settings().stream().filter(s -> !s.isHidden()).toList();
        if (!visible.isEmpty()) {
            section(c, Tr.of("cobalmoon.menu.options"));
            for (Setting<?> s : visible) settingRow(c, s, m);
        } else if (els.isEmpty()) {
            infoRow(c, Tr.of("cobalmoon.editor.no_settings"), FAINT);
        }
        cy += d(6);
        endScroll(c, "panel", cy - start, ty, fy - ty - d(6), x + w - d(6));

        // footer
        c.fill(ix, fy, ix + iw, fy + 1, BORDER);
        text(c, Glass.ellipsize(c, Tr.of("cobalmoon.menu.live"), iw, fs(11), false), ix, fy + d(10), fs(11), false, FAINT);
        int by = fy + d(16) + fs(11);
        int half = (iw - d(10)) / 2;
        String reset = Tr.of("cobalmoon.menu.reset");
        Glass.button(c, ix, by, half, fbh, Glass.ellipsize(c, reset, half - d(12), fs(13), true), false, hover(ix, by, half, fbh), true, fs(13));
        hit(ix, by, half, fbh, () -> resetModule(m));
        String edit = Tr.of("cobalmoon.menu.edit_hud");
        boolean canEdit = on && !els.isEmpty();
        Glass.button(c, ix + half + d(10), by, iw - half - d(10), fbh, Glass.ellipsize(c, edit, half - d(12), fs(13), true),
                true, hover(ix + half + d(10), by, iw - half - d(10), fbh), canEdit, fs(13));
        if (canEdit) hit(ix + half + d(10), by, iw - half - d(10), fbh, () -> editor.editLayout(m));
    }

    private void resetModule(Module m) {
        for (Setting<?> s : m.settings()) s.reset();
        for (HudElement e : m.hudElements()) e.resetLayout();
        modules.markDirty(m);
    }

    /** The element alone, centred and enlarged in a dark box. */
    private void elementPreview(GuiCanvas c, HudElement e, boolean on) {
        int bh = d(110);
        if (!measuring) {
            RoundRect.fill(c, rx, cy, rw, bh, d(10), 0xE6070C1C);
            RoundRect.ring(c, rx, cy, rw, bh, d(10), BORDER);
            if (on) {
                Bounds b = HudRenderer.bounds(e, c, true);
                float k = Math.min(gs * 1.5f, Math.min((rw - d(24)) / (float) Math.max(1, b.w()), (bh - d(24)) / (float) Math.max(1, b.h())));
                float tx = rx + rw / 2f - (b.x() + b.w() / 2f) * k, ty = cy + bh / 2f - (b.y() + b.h() / 2f) * k;
                int[] prevClip = clip;
                int x1 = rx + 1, y1 = cy + 1, x2 = rx + rw - 1, y2 = cy + bh - 1;
                if (clip != null) {
                    x1 = Math.max(x1, clip[0]); y1 = Math.max(y1, clip[1]);
                    x2 = Math.min(x2, clip[2]); y2 = Math.min(y2, clip[3]);
                }
                if (x2 > x1 && y2 > y1) {
                    c.clip(x1, y1, x2, y2);
                    c.push(tx, ty, k);
                    try {
                        HudRenderer.render(e, c, true, t -> CobalmoonClient.LOG.warn("HUD element {} failed to render", e.id(), t));
                    } finally {
                        c.pop();
                        c.endClip();
                        if (prevClip != null) c.clip(prevClip[0], prevClip[1], prevClip[2], prevClip[3]);
                    }
                }
            } else {
                String s = Tr.of("cobalmoon.menu.preview_off");
                int sw = Math.min(rw - d(20), c.uiWidth(s, fs(12), false));
                c.uiText(Glass.ellipsize(c, s, rw - d(20), fs(12), false), rx + (rw - sw) / 2, cy + (bh - fs(12)) / 2, fs(12), false, FAINT);
            }
        }
        cy += bh + d(10);
    }

    // ---- rows ------------------------------------------------------------------------------

    private void section(GuiCanvas c, String label) {
        cy += d(10);
        text(c, label.toUpperCase(Locale.ROOT), rx, cy, fs(10), true, FAINT);
        cy += fs(10) + d(8);
    }

    private void settingRow(GuiCanvas c, Setting<?> s, Module owner) {
        Runnable changed = owner != null ? () -> modules.markDirty(owner) : () -> {};
        String label = Tr.of(s.name());
        if (s instanceof ActionSetting a) {
            buttonRow(c, label, false, () -> { a.run(); changed.run(); });
        } else if (s instanceof InfoSetting info) {
            infoRow(c, info.text(), MUTED);
        } else if (s instanceof BooleanSetting b) {
            toggleRow(c, label, b.get(), () -> { b.toggle(); changed.run(); }, b);
        } else if (s instanceof NumberSetting n) {
            sliderRow(c, label, formatNumber(n), n.fraction(), f -> { n.setFraction(f); changed.run(); });
        } else if (s instanceof ColorSetting col) {
            colorRow(c, label, col::get, v -> { col.set(v); changed.run(); });
        } else if (s instanceof EnumSetting<?> e) {
            enumRow(c, label, enumLabel(e), dir -> { e.cycle(dir); changed.run(); });
        } else if (s instanceof StringSetting str) {
            textRow(c, label, str, changed);
        } else {
            infoRow(c, label + ": " + s.toJson(), MUTED);
        }
    }

    private static <E extends Enum<E>> String enumLabel(EnumSetting<E> e) {
        return Tr.of(e.label(e.get()));
    }

    private static String formatNumber(NumberSetting n) {
        if (n.step() >= 1) return String.valueOf(n.intValue());
        if (n.step() >= 0.1) return String.format(Locale.ROOT, "%.1f", n.get());
        return String.format(Locale.ROOT, "%.2f", n.get());
    }

    private void toggleRow(GuiCanvas c, String label, boolean on, Runnable flip, Object key) {
        int h = d(40);
        int tw = d(40), th = d(22);
        boolean hov = hover(rx - d(6), cy, rw + d(12), h);
        if (hov && !measuring) RoundRect.fill(c, rx - d(6), cy, rw + d(12), h, d(8), 0x14FFFFFF);
        text(c, Glass.ellipsize(c, label, rw - tw - d(12), fs(13), false), rx, cy + (h - fs(13)) / 2, fs(13), false, TEXT);
        if (!measuring) Glass.toggle(c, rx + rw - tw, cy + (h - th) / 2, tw, th, anim(key, on), hov, true);
        hit(rx - d(6), cy, rw + d(12), h, () -> {
            flip.run();
            soundPositive = !on;
        });
        cy += h;
    }

    private void sliderRow(GuiCanvas c, String label, String value, double fraction, DoubleConsumer set) {
        int h = d(54);
        int vw = c.uiWidth(value, fs(12), true);
        text(c, Glass.ellipsize(c, label, rw - vw - d(12), fs(13), false), rx, cy + d(6), fs(13), false, TEXT);
        text(c, value, rx + rw - vw, cy + d(6) + (fs(13) - fs(12)) / 2, fs(12), true, SKY);
        int sy = cy + d(26), sh = d(20);
        int kx = d(8);
        boolean hov = hover(rx, sy - d(4), rw, sh + d(8));
        if (!measuring) Glass.slider(c, rx + kx, sy, rw - 2 * kx, sh, fraction, hov || (sliding != null && sliding.y == clippedY(sy - d(4))));
        slideHit(rx, sy - d(4), rw, sh + d(8), rx + kx, rw - 2 * kx, set);
        cy += h;
    }

    private int clippedY(int y) {
        return clip == null ? y : Math.max(y, clip[1]);
    }

    private void colorRow(GuiCanvas c, String label, IntSupplier get, IntConsumer set) {
        int h = d(40);
        int sw = d(38), sh = d(24);
        int argb = get.getAsInt();
        String hex = String.format(Locale.ROOT, "#%06X", argb & 0xFFFFFF);
        int hw = c.uiWidth(hex, fs(11), false);
        boolean hov = hover(rx - d(6), cy, rw + d(12), h);
        if (hov && !measuring) RoundRect.fill(c, rx - d(6), cy, rw + d(12), h, d(8), 0x14FFFFFF);
        text(c, Glass.ellipsize(c, label, rw - sw - hw - d(24), fs(13), false), rx, cy + (h - fs(13)) / 2, fs(13), false, TEXT);
        text(c, hex, rx + rw - sw - d(10) - hw, cy + (h - fs(11)) / 2, fs(11), false, FAINT);
        int sx = rx + rw - sw, sy = cy + (h - sh) / 2;
        if (!measuring) {
            // checkerboard under translucent colours
            if ((argb >>> 24) < 0xF0) {
                RoundRect.fill(c, sx, sy, sw, sh, d(6), 0xFFDDE3F0);
                int q = Math.max(3, sh / 4);
                for (int yy = 0; yy < sh; yy += q) for (int xx = ((yy / q) % 2) * q; xx < sw; xx += 2 * q)
                    c.fill(sx + xx, sy + yy, Math.min(sx + sw, sx + xx + q), Math.min(sy + sh, sy + yy + q), 0xFF9AA4BC);
            }
            RoundRect.fill(c, sx, sy, sw, sh, d(6), argb);
            RoundRect.ring(c, sx, sy, sw, sh, d(6), hov ? 0xFFFFFFFF : BORDER_STRONG);
        }
        int rowY = cy;
        Runnable changed = rowChange;
        hit(rx - d(6), cy, rw + d(12), h, () -> {
            int guiX = Math.max(4, (sx - d(14)) / gs - ColorPicker.WIDTH);
            int guiY = Math.max(4, Math.min(H / gs - ColorPicker.HEIGHT - 4, rowY / gs - ColorPicker.HEIGHT / 3));
            editor.openPickerAt(label, get, v -> { set.accept(v); changed.run(); }, guiX, guiY);
        });
        cy += h;
    }

    private void enumRow(GuiCanvas c, String label, String value, IntConsumer cycle) {
        int h = d(40);
        int pw = c.uiWidth(value, fs(12), true) + d(52), ph = d(28);
        pw = Math.min(pw, rw / 2 + d(20));
        int px = rx + rw - pw, py = cy + (h - ph) / 2;
        text(c, Glass.ellipsize(c, label, rw - pw - d(12), fs(13), false), rx, cy + (h - fs(13)) / 2, fs(13), false, TEXT);
        boolean lh = hover(px, py, pw / 2, ph), rh = hover(px + pw / 2, py, pw - pw / 2, ph);
        if (!measuring) {
            RoundRect.fill(c, px, py, pw, ph, d(8), FIELD);
            RoundRect.ring(c, px, py, pw, ph, d(8), lh || rh ? BORDER_STRONG : BORDER);
            int a = fs(14);
            c.uiText("‹", px + d(10), py + (ph - a) / 2 - d(1), a, true, lh ? SKY : MUTED);
            int aw = c.uiWidth("›", a, true);
            c.uiText("›", px + pw - d(10) - aw, py + (ph - a) / 2 - d(1), a, true, rh ? SKY : MUTED);
            String v = Glass.ellipsize(c, value, pw - d(48), fs(12), true);
            int vw = c.uiWidth(v, fs(12), true);
            c.uiText(v, px + (pw - vw) / 2, py + (ph - fs(12)) / 2, fs(12), true, TEXT);
        }
        hit(px, py, pw / 2, ph, () -> cycle.accept(-1));
        hit(px + pw / 2, py, pw - pw / 2, ph, () -> cycle.accept(1));
        cy += h;
    }

    private void textRow(GuiCanvas c, String label, StringSetting s, Runnable changed) {
        text(c, Glass.ellipsize(c, label, rw, fs(13), false), rx, cy + d(6), fs(13), false, TEXT);
        int fy = cy + d(28), fh = d(34);
        boolean f = textFocus == s, hov = hover(rx, fy, rw, fh);
        if (!measuring) {
            RoundRect.fill(c, rx, fy, rw, fh, d(8), FIELD);
            RoundRect.ring(c, rx, fy, rw, fh, d(8), f ? COBALT_SOFT : hov ? BORDER_STRONG : BORDER);
            String v = s.get();
            int max = rw - d(24);
            while (c.uiWidth(v, fs(12), false) > max && !v.isEmpty()) v = v.substring(1);
            c.uiText(v, rx + d(12), fy + (fh - fs(12)) / 2, fs(12), false, TEXT);
            if (f && (System.currentTimeMillis() / 530) % 2 == 0) {
                int cx = rx + d(12) + c.uiWidth(v, fs(12), false) + 1;
                c.fill(cx, fy + (fh - fs(12)) / 2, cx + Math.max(1, d(1.5f)), fy + (fh + fs(12)) / 2 + d(2), SKY);
            }
        }
        hit(rx, fy, rw, fh, () -> {
            textFocus = s;
            textChanged = changed;
            searchFocused = false;
        });
        cy += d(28) + fh + d(10);
    }

    private Runnable textChanged = () -> {};

    private void buttonRow(GuiCanvas c, String label, boolean primary, Runnable action) {
        int h = d(36);
        cy += d(4);
        if (!measuring) Glass.button(c, rx, cy, rw, h, Glass.ellipsize(c, label, rw - d(16), fs(13), true), primary, hover(rx, cy, rw, h), true, fs(13));
        hit(rx, cy, rw, h, action);
        cy += h + d(6);
    }

    private void buttonPair(GuiCanvas c, String l1, boolean p1, Runnable a1, String l2, boolean p2, Runnable a2) {
        int h = d(36), g = d(8), w1 = (rw - g) / 2, w2 = rw - g - w1;
        cy += d(4);
        if (!measuring) {
            Glass.button(c, rx, cy, w1, h, Glass.ellipsize(c, l1, w1 - d(14), fs(12), true), p1, hover(rx, cy, w1, h), true, fs(12));
            Glass.button(c, rx + w1 + g, cy, w2, h, Glass.ellipsize(c, l2, w2 - d(14), fs(12), true), p2, hover(rx + w1 + g, cy, w2, h), true, fs(12));
        }
        hit(rx, cy, w1, h, a1);
        hit(rx + w1 + g, cy, w2, h, a2);
        cy += h + d(6);
    }

    private void infoRow(GuiCanvas c, String s, int color) {
        cy += d(4);
        for (String l : Glass.wrap(c, s, rw, fs(12), false, 8)) {
            text(c, l, rx, cy, fs(12), false, color);
            cy += fs(12) + d(5);
        }
        cy += d(6);
    }

    // ---- scrolling -------------------------------------------------------------------------

    private float beginScroll(GuiCanvas c, String id, int x, int y, int w, int h) {
        areas.add(new Area(id, x, y, w, h));
        scrollTarget.putIfAbsent(id, 0f);
        if (!measuring) c.clip(x, y, x + w, y + h);
        clip = new int[]{x, y, x + w, y + h};
        return scroll.getOrDefault(id, 0f);
    }

    private void endScroll(GuiCanvas c, String id, int contentH, int y, int h, int barX) {
        if (!measuring) c.endClip();
        clip = null;
        int max = Math.max(0, contentH - h + d(8));
        scrollMax.put(id, max);
        float t = scrollTarget.getOrDefault(id, 0f);
        if (t > max) scrollTarget.put(id, (float) max);
        if (max > 0 && !measuring) {
            float s = scroll.getOrDefault(id, 0f);
            int track = h - d(12);
            int bar = Math.max(d(30), Math.round(track * h / (float) (h + max)));
            int by = y + d(6) + Math.round((track - bar) * Math.min(1f, s / max));
            RoundRect.fill(c, barX, by, Math.max(2, d(3)), bar, d(2), 0x66A9C1FF);
        }
    }

    // ---- input -----------------------------------------------------------------------------

    public boolean mouseClicked(double mxGui, double myGui, int button) {
        double px = mxGui * gs, py = myGui * gs;
        boolean wasSearch = searchFocused;
        StringSetting wasText = textFocus;
        searchFocused = false;
        textFocus = null;
        if (button != 0) return true;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (h.w > 0 && h.h > 0 && h.contains(px, py)) {
                soundPositive = true;
                if (h.slide != null) {
                    sliding = h;
                    h.slide.accept(px);
                } else if (h.click != null) {
                    h.click.run();
                }
                clickSound();
                return true;
            }
        }
        if (wasText != null) textChanged.run();
        if (wasSearch && search.isEmpty()) searchFocused = false;
        return true;
    }

    public boolean mouseDragged(double mxGui, double myGui) {
        if (sliding == null) return false;
        sliding.slide.accept(mxGui * gs);
        return true;
    }

    public void mouseReleased() {
        sliding = null;
    }

    public boolean mouseScrolled(double mxGui, double myGui, double amount) {
        double px = mxGui * gs, py = myGui * gs;
        for (Area a : areas) {
            if (px >= a.x && px < a.x + a.w && py >= a.y && py < a.y + a.h) {
                float max = scrollMax.getOrDefault(a.id, 0);
                float t = scrollTarget.getOrDefault(a.id, 0f) - (float) amount * d(56);
                scrollTarget.put(a.id, Math.max(0, Math.min(max, t)));
                return true;
            }
        }
        return false;
    }

    /** True while a text input (search or a text setting) has the keyboard. */
    public boolean typing() { return searchFocused || textFocus != null; }

    public boolean keyPressed(int key) {
        if (textFocus != null) {
            if (key == KEY_BACKSPACE) {
                String v = textFocus.get();
                if (!v.isEmpty()) {
                    textFocus.set(v.substring(0, v.offsetByCodePoints(v.length(), -1)));
                    textChanged.run();
                }
            } else if (key == KEY_ESCAPE || key == KEY_RETURN) {
                textFocus = null;
            }
            return true;
        }
        if (searchFocused) {
            if (key == KEY_BACKSPACE) {
                if (!search.isEmpty()) search.setLength(search.toString().offsetByCodePoints(search.length(), -1));
                scrollTarget.put("grid", 0f);
            } else if (key == KEY_ESCAPE) {
                if (!search.isEmpty()) search.setLength(0);
                else searchFocused = false;
            } else if (key == KEY_RETURN) {
                searchFocused = false;
            }
            return true;
        }
        if (key == KEY_ESCAPE) {
            if (!search.isEmpty()) {
                search.setLength(0);
                return true;
            }
            if (selected != null) {
                select(null);
                return true;
            }
        }
        return false;
    }

    public boolean charTyped(String s) {
        if (s.isEmpty() || s.chars().anyMatch(ch -> ch < 32 || ch == 127)) return false;
        if (textFocus != null) {
            String v = textFocus.get() + s;
            if (v.length() <= textFocus.maxLength()) {
                textFocus.set(v);
                textChanged.run();
            }
            return true;
        }
        if (!page.lists()) return false;
        if (!searchFocused && s.isBlank()) return false;
        searchFocused = true;
        if (search.length() < 48) search.append(s);
        scrollTarget.put("grid", 0f);
        return true;
    }

    // ---- icons -----------------------------------------------------------------------------

    private void stroke(GuiCanvas c, int x, int y, int w, int h, int r, int t, int col) {
        for (int i = 0; i < t; i++) RoundRect.ring(c, x + i, y + i, w - 2 * i, h - 2 * i, Math.max(0, r - i), col);
    }

    private void diag(GuiCanvas c, int x0, int y0, int len, int dirY, int t, int col) {
        for (int i = 0; i < len; i++) c.fill(x0 + i, y0 + dirY * i, x0 + i + t, y0 + dirY * i + t, col);
    }

    /** Simple line icons for the sections, drawn with fills so they stay sharp at any size. */
    private void icon(GuiCanvas c, Page p, int x, int y, int s, int col) {
        if (measuring) return;
        int t = Math.max(1, Math.round(s / 10f));
        switch (p) {
            case MODULES -> {
                int g = Math.max(2, s / 7), q = (s - g) / 2;
                RoundRect.fill(c, x, y, q, q, t, col);
                RoundRect.fill(c, x + q + g, y, q, q, t, col);
                RoundRect.fill(c, x, y + q + g, q, q, t, col);
                stroke(c, x + q + g, y + q + g, q, q, t, t, col);
            }
            case HUD -> {
                int h = s * 11 / 16;
                stroke(c, x, y + s / 16, s, h, Math.max(2, s / 6), t, col);
                c.fill(x + s / 2 - t, y + s / 16 + h, x + s / 2 + t, y + s - t, col);
                c.fill(x + s / 4, y + s - t, x + s * 3 / 4, y + s, col);
                c.fill(x + t * 3, y + s / 16 + t * 3, x + s / 2, y + s / 16 + t * 3 + t, col);
            }
            case VISUAL -> {
                stroke(c, x, y + s / 5, s, s * 3 / 5, s * 3 / 10, t, col);
                Glass.dot(c, x + s / 2, y + s / 2, Math.max(2, s / 6), col);
            }
            case ATMOSPHERE -> {
                int cx = x + s / 2, cyy = y + s / 2, r = Math.max(2, s / 5);
                Glass.dot(c, cx, cyy, r, col);
                int a = s * 7 / 20, b = s / 2;
                c.fill(cx - t / 2 - (t > 1 ? 0 : 0), y, cx + (t + 1) / 2 + (t == 1 ? 1 : 0), y + b - a, col);
                c.fill(cx - t / 2, y + s - (b - a), cx + (t + 1) / 2 + (t == 1 ? 1 : 0), y + s, col);
                c.fill(x, cyy - t / 2, x + b - a, cyy + (t + 1) / 2 + (t == 1 ? 1 : 0), col);
                c.fill(x + s - (b - a), cyy - t / 2, x + s, cyy + (t + 1) / 2 + (t == 1 ? 1 : 0), col);
                int dd = Math.round(s * 0.32f);
                int ds = Math.max(2, t + 1);
                c.fill(cx - dd - ds / 2, cyy - dd - ds / 2, cx - dd + ds / 2 + 1, cyy - dd + ds / 2 + 1, col);
                c.fill(cx + dd - ds / 2, cyy - dd - ds / 2, cx + dd + ds / 2 + 1, cyy - dd + ds / 2 + 1, col);
                c.fill(cx - dd - ds / 2, cyy + dd - ds / 2, cx - dd + ds / 2 + 1, cyy + dd + ds / 2 + 1, col);
                c.fill(cx + dd - ds / 2, cyy + dd - ds / 2, cx + dd + ds / 2 + 1, cyy + dd + ds / 2 + 1, col);
            }
            case KILL_EFFECTS -> {
                int cx = x + s / 2, cyy = y + s / 2;
                // four-point sparkle: thin tapered arms
                for (int i = 0; i < s / 2; i++) {
                    int half = Math.max(0, (s / 2 - i) / 4);
                    c.fill(cx - half, cyy - i - 1, cx + half + 1, cyy - i, col);
                    c.fill(cx - half, cyy + i, cx + half + 1, cyy + i + 1, col);
                    c.fill(cx - i - 1, cyy - half, cx - i, cyy + half + 1, col);
                    c.fill(cx + i, cyy - half, cx + i + 1, cyy + half + 1, col);
                }
                Glass.dot(c, x + s - s / 8, y + s / 8, Math.max(1, s / 12), col);
            }
            case COMBAT -> {
                int tt = Math.max(2, t + 1);
                diag(c, x + s / 4, y + s * 3 / 4 - tt, s * 3 / 4 - 1, -1, tt, col);
                diag(c, x + 1, y + s / 2, s / 2 - 1, 1, tt, col);
                c.fill(x, y + s - tt - 1, x + tt + 1, y + s, col);
            }
            case MOVEMENT -> {
                int tt = Math.max(2, t + 1), h = s / 2 - 1;
                for (int k = 0; k < 2; k++) {
                    int ox = x + k * (s / 2) - (k == 0 ? 0 : 1);
                    diag(c, ox, y + 1, h, 1, tt, col);
                    diag(c, ox, y + s - tt - 1, h, -1, tt, col);
                }
            }
            case SETTINGS -> {
                int cx = x + s / 2, cyy = y + s / 2;
                int d = Math.round(s * 0.56f);
                stroke(c, cx - d / 2, cyy - d / 2, d, d, d / 2, Math.max(2, t + 1), col);
                int tw = Math.max(2, s / 5), tl = Math.max(2, s / 6);
                c.fill(cx - tw / 2, y, cx - tw / 2 + tw, y + tl, col);
                c.fill(cx - tw / 2, y + s - tl, cx - tw / 2 + tw, y + s, col);
                c.fill(x, cyy - tw / 2, x + tl, cyy - tw / 2 + tw, col);
                c.fill(x + s - tl, cyy - tw / 2, x + s, cyy - tw / 2 + tw, col);
                int o = Math.round(s * 0.36f);
                int q = Math.max(2, tw - 1);
                c.fill(cx - o - q / 2, cyy - o - q / 2, cx - o + q / 2 + 1, cyy - o + q / 2 + 1, col);
                c.fill(cx + o - q / 2, cyy - o - q / 2, cx + o + q / 2 + 1, cyy - o + q / 2 + 1, col);
                c.fill(cx - o - q / 2, cyy + o - q / 2, cx - o + q / 2 + 1, cyy + o + q / 2 + 1, col);
                c.fill(cx + o - q / 2, cyy + o - q / 2, cx + o + q / 2 + 1, cyy + o + q / 2 + 1, col);
            }
        }
    }
}
