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
import dev.cobalmoon.core.atmosphere.Atmosphere;
import dev.cobalmoon.core.atmosphere.AtmosphereState;
import dev.cobalmoon.core.atmosphere.SkyConfig;
import dev.cobalmoon.core.atmosphere.SkyPreset;
import dev.cobalmoon.core.atmosphere.SkyTextures;
import dev.cobalmoon.core.modules.ChatMacros;
import dev.cobalmoon.core.modules.SwingAnimations;
import dev.cobalmoon.core.modules.ViewModel;
import net.minecraft.world.InteractionHand;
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
        MODULES, HUD, VISUAL, ATMOSPHERE, KILL_EFFECTS, COMBAT, MOVEMENT, CONFIGS, SETTINGS;

        String title() { return Tr.of("cobalmoon.menu.page." + name().toLowerCase(Locale.ROOT)); }
        String subtitle() { return Tr.of("cobalmoon.menu.page." + name().toLowerCase(Locale.ROOT) + ".sub"); }

        boolean lists() { return this != SETTINGS && this != CONFIGS; }

        boolean has(Module m) {
            Category c = m.category();
            return switch (this) {
                case MODULES -> true;
                case HUD -> c == Category.HUD;
                case VISUAL -> c == Category.VISUAL || m.id().equals("sky"); // Custom Skies: edited in Atmosphere
                case COMBAT -> c == Category.COMBAT || c == Category.TRAINING;
                case MOVEMENT -> c == Category.MOVEMENT;
                case ATMOSPHERE -> c == Category.ATMOSPHERE && !m.id().equals("sky"); // the sky has its own tabs
                case KILL_EFFECTS -> c == Category.KILL_EFFECTS;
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
    /** A setting opened from the search: highlighted for a moment, and the panel scrolls to it once. */
    private Setting<?> focusSetting;
    private long focusSince;
    private boolean focusPending;
    /** The scroll area being drawn, where it starts on screen and how far it is scrolled (for jumping to a row). */
    private String scrollId;
    private int scrollAreaY;
    private float scrollOff;
    /** The module whose shortcut is being assigned (waiting for a key). */
    private Module bindingModule;
    private String searchCacheQuery;
    private List<SettingSearch.Entry> searchCache = List.of();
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
    private final Map<String, Float> scrollVelocity = new HashMap<>();
    /** Spring that moves the content towards its target: critically damped, so it eases in and out without bouncing. */
    private static final float SCROLL_STIFFNESS = 110f, SCROLL_DAMPING = 2f * (float) Math.sqrt(SCROLL_STIFFNESS);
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
            jumpScroll("grid");
        }
        searchFocused = false;
        textFocus = null;
    }

    public Module selectedModule() { return selected; }

    public void select(Module m) {
        if (m instanceof Atmosphere) { // Custom Skies has its own editor (gallery, preview, panel) in Atmosphere
            setPage(Page.ATMOSPHERE);
            setAtmosphereTab("sky");
            selected = null;
            skyPanel = true;
            jumpScroll("panel");
            return;
        }
        if (m != null) skyPanel = false;
        if (selected != m) elementIndex = 0;
        selected = m;
        textFocus = null;
        jumpScroll("panel");
        if (m != null) editor.selectModule(m);
    }

    public String searchText() { return search.toString(); }

    /** "Edit HUD" button of the header, in GUI units (for tests and for the editor's mode switch). */
    public Bounds editHudButton() { return editHudButton; }

    /** Puts a scroll area back at the top at once (new page or panel), with no motion left over. */
    private void jumpScroll(String id) {
        scrollTarget.put(id, 0f);
        scroll.put(id, 0f);
        scrollVelocity.put(id, 0f);
    }

    /** Advances one scroll area towards its target with the spring, in small steps so any frame rate looks the same. */
    private void stepScroll(String id, float target) {
        float cur = scroll.getOrDefault(id, 0f), v = scrollVelocity.getOrDefault(id, 0f);
        if (settings.reduceMotion.get()) {
            cur = target;
            v = 0f;
        } else {
            float left = dt;
            while (left > 0f) {
                float h = Math.min(left, 1f / 240f);
                v += (SCROLL_STIFFNESS * (target - cur) - SCROLL_DAMPING * v) * h;
                cur += v * h;
                left -= h;
            }
            if (Math.abs(target - cur) < 0.3f && Math.abs(v) < 4f) {
                cur = target;
                v = 0f;
            }
        }
        scroll.put(id, cur);
        scrollVelocity.put(id, v);
    }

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
        paints.clear();
        zooms.clear();
        areas.clear();
        for (var e : scrollTarget.entrySet()) stepScroll(e.getKey(), e.getValue());
        if (selected != null && !modules.all().contains(selected)) selected = null;
        if (page != Page.ATMOSPHERE) skyPanel = false;
        panelT = anim("panel", selected != null || skyPanel);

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
        if (vmLive) {
            ViewModel vm = ViewModel.module();
            if (vm != null) {
                drawViewModelDock(c, vm);
                return;
            }
            setViewModelLive(false);
        }
        if (glintLive) {
            var cg = dev.cobalmoon.core.modules.CustomGlint.module();
            if (cg != null) {
                drawGlintDock(c, cg);
                return;
            }
            setGlintLive(false);
        }
        boolean seeThrough = page == Page.ATMOSPHERE // the sky must stay visible while you change it
                || selected instanceof dev.cobalmoon.core.modules.Saturation; // as must the colours
        if (!seeThrough) c.fill(0, 0, W, H, dev.cobalmoon.core.modules.MenuBlur.color(dev.cobalmoon.core.modules.MenuBlur.Kind.CLIENT_MENU)); // a light night tint over the blurred world
        int m = Math.max(d(14), Math.round(Math.min(W, H) * 0.035f));
        int wx = m, wy = m, ww = W - 2 * m, wh = H - 2 * m, r = d(18);
        RoundRect.glow(c, wx, wy, ww, wh, r, COBALT, 0.45f, Math.max(4, d(9)));
        Glass.panel(c, wx, wy, ww, wh, r, seeThrough ? 0x700C1530 : WINDOW);

        int inset = d(9);
        int sbw = Math.max(Math.min(d(240), Math.round(ww * 0.24f)), Math.min(170, ww / 4));
        drawSidebar(c, wx + inset, wy + inset, sbw - inset, wh - 2 * inset);

        int pw = Math.max(Math.min(d(390), Math.round(ww * 0.34f)), Math.min(280, ww / 3));
        int panelSpace = Math.round(pw * panelT);
        int cx = wx + sbw + d(14), cw = ww - sbw - d(14) - d(14) - panelSpace;
        drawCenter(c, cx, wy + inset, cw, wh - 2 * inset);

        if ((selected != null || skyPanel) && panelT > 0.01f) {
            float prev = c.setAlpha(c.alpha() * panelT);
            try {
                int px = wx + ww - panelSpace;
                if (selected != null) drawPanel(c, px, wy + inset, pw - inset, wh - 2 * inset, selected);
                else drawSkyPanel(c, px, wy + inset, pw - inset, wh - 2 * inset);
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
        if (pg != Page.SETTINGS) {
            int on = 0, all = 0;
            for (Module m : modules.all()) if (pg.has(m)) { all++; if (m.isEnabled()) on++; }
            var cfgs = CobalmoonClient.configs();
            String cnt = pg == Page.CONFIGS ? String.valueOf(cfgs == null ? 0 : cfgs.list().size()) : on + "/" + all;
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
        else if (mc.getCurrentServer() != null) where = dev.cobalmoon.core.modules.StreamerMode.menuServer(mc.getCurrentServer().name, mc.getCurrentServer());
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
        String name = dev.cobalmoon.core.modules.StreamerMode.account(mc.getUser() != null ? mc.getUser().getName() : "");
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

        if (page == Page.SETTINGS) {
            drawSettingsPage(c, ix, ty, iw, y + h - ty - p + d(6));
            return;
        }
        if (page == Page.CONFIGS) {
            drawConfigsPage(c, ix, ty, iw, y + h - ty - p + d(6));
            return;
        }
        if (page == Page.ATMOSPHERE) {
            ty = drawAtmoTabs(c, ix, ty, iw);
            if (!"more".equals(atmoTab)) {
                drawAtmosphere(c, ix, ty, iw, y + h - ty - p + d(6));
                return;
            }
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
        List<SettingSearch.Entry> found = q.isEmpty() || !settings.searchSettings.get() ? List.of() : searchSettings(search.toString());
        if (!found.isEmpty()) yy = settingResults(c, found, ix, yy, iw);
        if (shown.isEmpty() && found.isEmpty()) {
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

    /** Every setting that can be found, rebuilt only when the query changes. */
    private List<SettingSearch.Entry> searchSettings(String query) {
        if (query.equals(searchCacheQuery)) return searchCache;
        List<SettingSearch.Entry> all = new ArrayList<>();
        for (Module m : modules.all()) {
            String mn = Tr.of(m.name());
            for (Setting<?> s : m.settings()) {
                if (s.isHidden() || s instanceof InfoSetting) continue;
                all.add(new SettingSearch.Entry(m, s, Tr.of(s.name()), mn));
            }
        }
        String client = Tr.of("cobalmoon.menu.page.settings");
        for (Setting<?> s : settings.all()) all.add(new SettingSearch.Entry(null, s, Tr.of(s.name()), client));
        searchCacheQuery = query;
        searchCache = SettingSearch.find(all, query, 40);
        return searchCache;
    }

    /** The settings that match the search, under the module cards; a click opens the module at that setting. */
    private int settingResults(GuiCanvas c, List<SettingSearch.Entry> found, int x, int y, int w) {
        y += d(6);
        text(c, Tr.of("cobalmoon.search.settings_title", found.size()).toUpperCase(Locale.ROOT), x, y, fs(10), true, FAINT);
        y += fs(10) + d(10);
        int gap = d(8);
        int cols = w >= d(760) ? 2 : 1;
        int colW = (w - gap * (cols - 1)) / cols, rh = d(14) * 2 + fs(13) + d(4) + fs(11);
        for (int i = 0; i < found.size(); i++) {
            SettingSearch.Entry e = found.get(i);
            int rx0 = x + (i % cols) * (colW + gap), ry0 = y + (i / cols) * (rh + gap);
            if (clip != null && (ry0 > clip[3] || ry0 + rh < clip[1])) continue;
            boolean hov = hover(rx0, ry0, colW, rh);
            float ht = anim("found." + i, hov);
            RoundRect.fill(c, rx0, ry0, colW, rh, d(10), lerp(CARD, CARD_HOVER, ht));
            RoundRect.ring(c, rx0, ry0, colW, rh, d(10), lerp(BORDER, BORDER_STRONG, ht));
            String value = valueText(e.setting());
            int vw = value.isEmpty() ? 0 : Math.min(colW / 3, c.uiWidth(value, fs(12), true));
            int sw = e.setting() instanceof ColorSetting ? d(22) : 0;
            int tx = rx0 + d(14), tw = colW - d(28) - vw - sw - d(10);
            text(c, Glass.ellipsize(c, e.label(), tw, fs(13), true), tx, ry0 + d(14), fs(13), true, TEXT);
            String where = e.moduleName() + (e.module() != null ? "  ›  " + Tr.of(e.module().category().translationKey()) : "");
            text(c, Glass.ellipsize(c, where, tw, fs(11), false), tx, ry0 + d(14) + fs(13) + d(4), fs(11), false, MUTED);
            int right = rx0 + colW - d(14);
            if (sw > 0 && !measuring) {
                int sh = d(16);
                RoundRect.fill(c, right - sw, ry0 + (rh - sh) / 2, sw, sh, d(4), ((ColorSetting) e.setting()).get());
                RoundRect.ring(c, right - sw, ry0 + (rh - sh) / 2, sw, sh, d(4), BORDER_STRONG);
                right -= sw + d(8);
            }
            if (!value.isEmpty()) text(c, Glass.ellipsize(c, value, colW / 3, fs(12), true), right - vw, ry0 + (rh - fs(12)) / 2, fs(12), true, SKY);
            hit(rx0, ry0, colW, rh, () -> openSetting(e));
        }
        return y + ((found.size() + cols - 1) / cols) * (rh + gap) + d(6);
    }

    private static String valueText(Setting<?> s) {
        if (s instanceof BooleanSetting b) return Tr.of(b.get() ? "cobalmoon.menu.on" : "cobalmoon.menu.off");
        if (s instanceof NumberSetting n) return formatNumber(n);
        if (s instanceof EnumSetting<?> e) return enumLabel(e);
        if (s instanceof StringSetting str) return str.get().isEmpty() ? "" : "\u201C" + str.get() + "\u201D";
        if (s instanceof ColorSetting col) return String.format(Locale.ROOT, "#%06X", col.get() & 0xFFFFFF);
        return "";
    }

    /** Opens the module of a found setting (or the client settings) and brings that setting into view. */
    public void openSetting(SettingSearch.Entry e) {
        searchFocused = false;
        if (e.module() == null) {
            setPage(Page.SETTINGS);
        } else {
            select(e.module());
        }
        focusSetting = e.setting();
        focusSince = System.currentTimeMillis();
        focusPending = true;
    }

    /** For tests: the settings the search finds now. */
    public List<SettingSearch.Entry> foundSettings() {
        String q = search.toString().trim();
        return q.isEmpty() ? List.of() : searchSettings(search.toString());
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
        boolean fixed = m.alwaysOn();
        boolean thov = !fixed && hover(tx - d(4), tyy - d(4), tw + d(8), th + d(8));
        if (!fixed) Glass.toggle(c, tx, tyy, tw, th, anim("mod." + m.id(), on), thov, true);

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
        if (!fixed) hit(tx - d(4), tyy - d(4), tw + d(8), th + d(8), () -> {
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
                    c.endClip(); // the scissor is a stack: this already brings back the enclosing clip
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

    // ---- atmosphere page -------------------------------------------------------------------

    private boolean skyPanel;
    private String atmoTab = "sky";
    private AtmosphereState.Dim atmoDim;
    private String atmoStatus = "";

    /** The dimension being edited (the one you are in, until you pick another). */
    private AtmosphereState.Dim atmoDim() { return atmoDim != null ? atmoDim : AtmosphereState.current(); }

    public void setAtmosphereTab(String tab) {
        atmoTab = tab;
        skyPanel = false;
        jumpScroll("atmo");
    }

    public String atmosphereTab() { return atmoTab; }

    public boolean skyPanelOpen() { return skyPanel; }

    /** Picks a built-in sky for the dimension being edited and opens its controls (as a click on its card). */
    public void selectSky(SkyPreset p) {
        Atmosphere atmo = Atmosphere.get();
        if (atmo == null) return;
        SkyConfig cfg = atmo.state().of(atmoDim());
        p.applyTo(cfg);
        cfg.custom = "";
        atmo.save();
        select(null);
        skyPanel = true;
        jumpScroll("panel");
    }

    /** Segmented control Sky / World colours / More. Returns the y below it. */
    private int drawAtmoTabs(GuiCanvas c, int x, int y, int w) {
        String[][] tabs = {{"sky", Tr.of("cobalmoon.sky.tab.sky")}, {"colors", Tr.of("cobalmoon.sky.tab.colors")}, {"more", Tr.of("cobalmoon.sky.tab.more")}};
        int h = d(38), tw = Math.min(w, d(500)), seg = tw / tabs.length;
        RoundRect.fill(c, x, y, tw, h, d(11), FIELD);
        RoundRect.ring(c, x, y, tw, h, d(11), BORDER);
        for (int i = 0; i < tabs.length; i++) {
            int sx = x + i * seg + d(3), sw = seg - d(6), sy = y + d(3), sh = h - d(6);
            boolean act = tabs[i][0].equals(atmoTab), hov = hover(sx, sy, sw, sh);
            if (act) RoundRect.fill(c, sx, sy, sw, sh, d(8), COBALT);
            else if (hov) RoundRect.fill(c, sx, sy, sw, sh, d(8), 0x33A9C1FF);
            String l = Glass.ellipsize(c, tabs[i][1], sw - d(12), fs(13), act);
            int lw = c.uiWidth(l, fs(13), act);
            text(c, l, sx + (sw - lw) / 2, sy + (sh - fs(13)) / 2, fs(13), act, act ? 0xFFFFFFFF : MUTED);
            String id = tabs[i][0];
            hit(sx, sy, sw, sh, () -> setAtmosphereTab(id));
        }
        return y + h + d(12);
    }

    private void drawAtmosphere(GuiCanvas c, int x, int y, int w, int h) {
        int y0 = y;
        Atmosphere atmo = Atmosphere.get();
        if (atmo == null) return;
        AtmosphereState st = atmo.state();
        AtmosphereState.Dim dim = atmoDim();
        SkyConfig cfg = st.of(dim);

        // dimension chips (left), quality chips (right, sky tab only)
        int chH = d(30), chX = x;
        for (AtmosphereState.Dim dd : AtmosphereState.Dim.values()) {
            String label = Tr.of(dd.key()) + (dd == AtmosphereState.current() && Minecraft.getInstance().level != null ? " •" : "");
            int cw = c.uiWidth(label, fs(12), dd == dim) + Math.max(10, chH / 2) * 2;
            Glass.chip(c, chX, y, chH, label, dd == dim, hover(chX, y, cw, chH), fs(12));
            hit(chX, y, cw, chH, () -> {
                atmoDim = dd;
                skyPanel = false;
            });
            chX += cw + d(6);
        }
        if ("sky".equals(atmoTab)) {
            int qx = x + w;
            AtmosphereState.Quality[] qs = AtmosphereState.Quality.values();
            for (int i = qs.length - 1; i >= 0; i--) {
                AtmosphereState.Quality q = qs[i];
                String label = Tr.of(q.key());
                int cw = c.uiWidth(label, fs(12), q == st.quality) + Math.max(10, chH / 2) * 2;
                qx -= cw;
                if (qx < chX + d(10)) break;
                Glass.chip(c, qx, y, chH, label, q == st.quality, hover(qx, y, cw, chH), fs(12));
                hit(qx, y, cw, chH, () -> {
                    st.quality = q;
                    atmo.save();
                });
                qx -= d(6);
            }
        }
        y += chH + d(14);

        int viewH = h - (y - y0);
        float off = beginScroll(c, "atmo", x - d(8), y - d(6), w + d(16), viewH + d(6));
        int top = y - Math.round(off);
        int yy = top;
        if ("colors".equals(atmoTab)) {
            yy += card(c, x, yy, w, Tr.of("cobalmoon.sky.colors.title"), Tr.of("cobalmoon.sky.colors.sub", Tr.of(dim.key())), () -> {
                rowChange = atmo::save;
                sliderRow(c, Tr.of("cobalmoon.sky.colors.brightness"), signed(cfg.brightness * 2, " EV"), cfg.brightness + 0.5,
                        f -> { cfg.brightness = (float) f - 0.5f; atmo.save(); });
                sliderRow(c, Tr.of("cobalmoon.sky.colors.contrast"), Math.round(cfg.contrast * 100) + "%", (cfg.contrast - 0.6) / 0.8,
                        f -> { cfg.contrast = 0.6f + (float) f * 0.8f; atmo.save(); });
                sliderRow(c, Tr.of("cobalmoon.sky.colors.saturation"), Math.round(cfg.saturation * 100) + "%", cfg.saturation / 2.0,
                        f -> { cfg.saturation = (float) f * 2f; atmo.save(); });
                String temp = Math.abs(cfg.temperature) < 0.02f ? Tr.of("cobalmoon.sky.colors.neutral")
                        : Tr.of(cfg.temperature > 0 ? "cobalmoon.sky.colors.warm" : "cobalmoon.sky.colors.cool") + " " + Math.round(Math.abs(cfg.temperature) * 100) + "%";
                sliderRow(c, Tr.of("cobalmoon.sky.colors.temperature"), temp, (cfg.temperature + 1) / 2.0,
                        f -> { cfg.temperature = (float) f * 2f - 1f; atmo.save(); });
                buttonRow(c, Tr.of("cobalmoon.sky.colors.reset"), false, () -> { cfg.resetGrade(); atmo.save(); soundPositive = false; });
                infoRow(c, Tr.of("cobalmoon.sky.colors.perf"), FAINT);
            }) + d(14);
        } else {
            // switches: the whole atmosphere, 3D depth, animations
            yy += card(c, x, yy, w, Tr.of("cobalmoon.sky.switches"), null, () -> {
                rowChange = atmo::save;
                toggleRow(c, Tr.of("cobalmoon.sky.enabled"), atmo.isEnabled(), () -> { atmo.toggle(); modules.markDirty(atmo); }, "sky.enabled");
                toggleRow(c, Tr.of("cobalmoon.sky.depth3d"), st.depth3d, () -> { st.depth3d = !st.depth3d; atmo.save(); }, "sky.depth3d");
                toggleRow(c, Tr.of("cobalmoon.sky.animations"), st.animations, () -> { st.animations = !st.animations; atmo.save(); }, "sky.animations");
                if (st.quality == AtmosphereState.Quality.HIGH) infoRow(c, Tr.of("cobalmoon.sky.quality.high.note"), WARN);
            }) + d(14);
            if (dim == AtmosphereState.Dim.NETHER) {
                yy += card(c, x, yy, w, Tr.of("cobalmoon.sky.nether.title"), Tr.of("cobalmoon.sky.nether.sub"), () -> {
                    rowChange = atmo::save;
                    toggleRow(c, Tr.of("cobalmoon.sky.layer.fog"), cfg.fog, () -> { cfg.fog = !cfg.fog; atmo.save(); }, "sky.fog.nether");
                    if (cfg.fog) sliderRow(c, Tr.of("cobalmoon.sky.fog_density"), String.format(Locale.ROOT, "x%.2f", cfg.fogDensity),
                            (cfg.fogDensity - 0.25) / 2.25, f -> { cfg.fogDensity = 0.25f + (float) f * 2.25f; atmo.save(); });
                }) + d(14);
            } else {
                text(c, Tr.of("cobalmoon.sky.gallery").toUpperCase(Locale.ROOT), x, yy, fs(10), true, FAINT);
                yy += fs(10) + d(10);
                int gap = d(12);
                int cols = Math.max(1, Math.min(3, (w + gap) / (d(240) + gap)));
                int cardW = (w - gap * (cols - 1)) / cols, ph = Math.round(cardW * 0.42f), cardH = ph + d(16) + fs(14) + fs(11) * 2 + d(14);
                java.util.List<Object> items = new java.util.ArrayList<>(java.util.List.of((Object[]) SkyPreset.values()));
                items.addAll(st.customs);
                for (int i = 0; i < items.size(); i++) {
                    int cxp = x + (i % cols) * (cardW + gap), cyp = yy + (i / cols) * (cardH + gap);
                    skyCard(c, items.get(i), cfg, cxp, cyp, cardW, cardH, ph);
                }
                yy += ((items.size() + cols - 1) / cols) * (cardH + gap);
                if (dim == AtmosphereState.Dim.END) {
                    text(c, Glass.ellipsize(c, Tr.of("cobalmoon.sky.end.note"), w, fs(12), false), x, yy, fs(12), false, MUTED);
                    yy += fs(12) + d(10);
                }
                if (!atmoStatus.isEmpty()) {
                    text(c, Glass.ellipsize(c, atmoStatus, w, fs(12), false), x, yy, fs(12), false, SKY);
                    yy += fs(12) + d(10);
                }
            }
        }
        endScroll(c, "atmo", yy - top, y - d(6), viewH + d(6), x + w + d(4));
    }

    private static String signed(float v, String unit) {
        return (v >= 0 ? "+" : "") + String.format(Locale.ROOT, "%.2f", v) + unit;
    }

    /** One gallery card: a live preview of the sky, its name and a short description. */
    private void skyCard(GuiCanvas c, Object item, SkyConfig cfg, int x, int y, int w, int h, int ph) {
        if (clip != null && (y > clip[3] || y + h < clip[1])) return;
        boolean custom = item instanceof AtmosphereState.Custom;
        SkyPreset preset = custom ? ((AtmosphereState.Custom) item).sky().base() : (SkyPreset) item;
        SkyConfig look = custom ? ((AtmosphereState.Custom) item).sky() : null;
        boolean sel = custom ? cfg.custom.equals(((AtmosphereState.Custom) item).name())
                : cfg.custom.isEmpty() && cfg.preset.equals(preset.id);
        boolean hov = hover(x, y, w, h);
        float ht = anim("skycard." + (custom ? ((AtmosphereState.Custom) item).name() : preset.id), hov || sel);
        if (sel) RoundRect.glow(c, x, y, w, h, d(14), COBALT, 0.7f, Math.max(3, d(6)));
        RoundRect.fill(c, x, y, w, h, d(14), lerp(CARD, CARD_HOVER, ht));
        RoundRect.ring(c, x, y, w, h, d(14), sel ? COBALT_SOFT : lerp(BORDER, BORDER_STRONG, ht));
        int p = d(8);
        skyPreview(c, x + p, y + p, w - 2 * p, ph, preset, look);
        int ty = y + p + ph + d(10);
        String name = custom ? ((AtmosphereState.Custom) item).name() : Tr.of(preset.nameKey());
        int tagW = 0;
        if (sel || custom) {
            String tag = Tr.of(sel ? "cobalmoon.sky.active" : "cobalmoon.sky.yours");
            tagW = c.uiWidth(tag, fs(10), true) + Math.max(5, fs(10) / 2) * 2;
            Glass.tag(c, x + w - p - tagW, ty, tag, fs(10), sel ? OK : SKY);
        }
        text(c, Glass.ellipsize(c, name, w - 2 * p - tagW - d(8), fs(14), true), x + p + d(2), ty, fs(14), true, TEXT);
        ty += fs(14) + d(6);
        String desc = custom ? Tr.of("cobalmoon.sky.custom.desc", Tr.of(preset.nameKey())) : Tr.of(preset.descKey());
        for (String l : Glass.wrap(c, desc, w - 2 * p - d(4), fs(11), false, 2)) {
            text(c, l, x + p + d(2), ty, fs(11), false, MUTED);
            ty += fs(11) + d(3);
        }
        hit(x, y, w, h, () -> {
            Atmosphere atmo = Atmosphere.get();
            if (custom) {
                cfg.copySky(((AtmosphereState.Custom) item).sky());
                cfg.custom = ((AtmosphereState.Custom) item).name();
                atmo.save();
                select(null);
                skyPanel = true;
                jumpScroll("panel");
            } else {
                selectSky(preset);
            }
            atmoStatus = "";
        });
    }

    /**
     * A small picture of a sky drawn with the same textures as the real one: the sky-to-horizon gradient and
     * the preset's layers. {@code look} gives the colours of a saved preset (null: the preset's own).
     */
    private void skyPreview(GuiCanvas c, int x, int y, int w, int h, SkyPreset p, SkyConfig look) {
        int r = d(9);
        SkyConfig cfg = new SkyConfig();
        p.applyTo(cfg);
        if (look != null) cfg.copySky(look);
        // the same picture the game draws, computed in the background at this size (the gradient meanwhile)
        String slot = (look == null ? "preset:" + p.id : "look:" + (look.custom.isEmpty() ? p.id : look.custom)) + ":" + w;
        String tex = measuring ? null : dev.cobalmoon.core.atmosphere.SkyThumbnails.get(slot, cfg, w, h, r);
        if (tex == null) {
            RoundRect.gradient(c, x, y, w, h, r, 0xFF000000 | cfg.skyColor, 0xFF000000 | cfg.horizonColor);
        } else if (!measuring) {
            int[] sz = dev.cobalmoon.core.atmosphere.SkyThumbnails.size(tex);
            int x1 = x, y1 = y, x2 = x + w, y2 = y + h;
            if (clip != null) {
                x1 = Math.max(x1, clip[0]); y1 = Math.max(y1, clip[1]);
                x2 = Math.min(x2, clip[2]); y2 = Math.min(y2, clip[3]);
            }
            if (x2 > x1 && y2 > y1) {
                c.clip(x1, y1, x2, y2);
                c.image(tex, x, y, w, h, sz[0], sz[1], 0xFFFFFFFF);
                c.endClip();
            }
        }
        if (!measuring) RoundRect.ring(c, x, y, w, h, r, 0x33FFFFFF);
    }

    /** The contextual panel of the selected sky: layers, colours, motion and the preset actions. */
    private void drawSkyPanel(GuiCanvas c, int x, int y, int w, int h) {
        Atmosphere atmo = Atmosphere.get();
        if (atmo == null) return;
        AtmosphereState st = atmo.state();
        AtmosphereState.Dim dim = atmoDim();
        SkyConfig cfg = st.of(dim);
        SkyPreset base = cfg.base();
        boolean vanilla = cfg.isVanilla(), end = dim == AtmosphereState.Dim.END;

        int slide = Math.round((1f - panelT) * d(24));
        x += slide;
        Glass.panel(c, x, y, w, h, d(14), 0xB00A1430, BORDER_STRONG);
        int p = d(18), ix = x + p, iw = w - 2 * p;
        int ty = y + p;

        // header: mini preview, name, dimension, close
        int is = d(46);
        skyPreview(c, ix, ty, is, is, base, cfg);
        int xs = d(30), xx = ix + iw - xs;
        boolean xh = hover(xx, ty, xs, xs);
        if (xh) RoundRect.fill(c, xx, ty, xs, xs, d(8), 0x33A9C1FF);
        RoundRect.ring(c, xx, ty, xs, xs, d(8), xh ? BORDER_STRONG : BORDER);
        int xw = c.uiWidth("×", fs(18), false);
        text(c, "×", xx + (xs - xw) / 2, ty + (xs - fs(18)) / 2 - d(1), fs(18), false, xh ? TEXT : MUTED);
        hit(xx, ty, xs, xs, () -> { skyPanel = false; soundPositive = false; });
        int nx = ix + is + d(12), nw = xx - d(8) - nx;
        String name = cfg.custom.isEmpty() ? Tr.of(base.nameKey()) : cfg.custom;
        text(c, Glass.ellipsize(c, name, nw, fs(18), true), nx, ty + d(3), fs(18), true, TEXT);
        text(c, Glass.ellipsize(c, Tr.of(dim.key()), nw, fs(12), false), nx, ty + fs(18) + d(8), fs(12), false, SKY);
        ty += is + d(14);

        // fixed footer: reset + vanilla, save as preset
        int fbh = d(36);
        int footH = fbh * 2 + d(10) + fs(11) + d(26);
        int fy = y + h - p - footH;

        float off = beginScroll(c, "panel", x + 1, ty, w - 2, fy - ty - d(6));
        rx = ix;
        rw = iw;
        cy = ty - Math.round(off);
        int start = cy;
        rowChange = atmo::save;

        for (String l : Glass.wrap(c, Tr.of(base.descKey()), rw, fs(12), false, 4)) {
            text(c, l, rx, cy, fs(12), false, MUTED);
            cy += fs(12) + d(5);
        }
        cy += d(4);

        skyPanelBody(c, atmo, st, cfg, base, vanilla, end);
        infoRow(c, Tr.of("cobalmoon.sky.quality.now", Tr.of(st.quality.key())), FAINT);
        cy += d(6);
        endScroll(c, "panel", cy - start, ty, fy - ty - d(6), x + w - d(6));

        // footer
        c.fill(ix, fy, ix + iw, fy + 1, BORDER);
        text(c, Glass.ellipsize(c, Tr.of("cobalmoon.menu.live"), iw, fs(11), false), ix, fy + d(10), fs(11), false, FAINT);
        int by = fy + d(16) + fs(11);
        int half = (iw - d(10)) / 2;
        Glass.button(c, ix, by, half, fbh, Glass.ellipsize(c, Tr.of("cobalmoon.menu.reset"), half - d(12), fs(13), true), false,
                hover(ix, by, half, fbh), true, fs(13));
        hit(ix, by, half, fbh, () -> {
            var saved = cfg.custom.isEmpty() ? null : st.findCustom(cfg.custom);
            if (saved != null) cfg.copySky(saved.sky());
            else base.applyTo(cfg);
            atmo.save();
            soundPositive = false;
        });
        int vx = ix + half + d(10), vw = iw - half - d(10);
        Glass.button(c, vx, by, vw, fbh, Glass.ellipsize(c, Tr.of("cobalmoon.sky.to_vanilla"), vw - d(12), fs(13), true), false,
                hover(vx, by, vw, fbh), !vanilla, fs(13));
        if (!vanilla) hit(vx, by, vw, fbh, () -> {
            SkyPreset.VANILLA.applyTo(cfg);
            cfg.custom = "";
            atmo.save();
            soundPositive = false;
        });
        int sy = by + fbh + d(10);
        Glass.button(c, ix, sy, iw, fbh, Glass.ellipsize(c, Tr.of("cobalmoon.sky.save_preset"), iw - d(12), fs(13), true), true,
                hover(ix, sy, iw, fbh), true, fs(13));
        hit(ix, sy, iw, fbh, () -> {
            var saved = st.saveCustom(cfg, Tr.of("cobalmoon.sky.my_sky"));
            atmo.save();
            atmoStatus = Tr.of("cobalmoon.sky.saved", saved.name());
        });
    }

    /** A slider for a float of the sky: label, shown value, range and how to store it. */
    private void skySlider(GuiCanvas c, Atmosphere atmo, String key, String value, float v, float min, float max,
                           java.util.function.Consumer<Float> set) {
        sliderRow(c, Tr.of(key), value, (v - min) / (max - min), f -> {
            set.accept(min + (float) f * (max - min));
            atmo.save();
        });
    }

    private static String pct(float v) { return Math.round(v * 100) + "%"; }

    private static String hour(float h) {
        int m = Math.round(h * 60) % (24 * 60);
        return String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60);
    }

    /**
     * Custom Skies' controls for the selected sky. Only what changes it is shown: a preset's own elements, the moon
     * when it has one, the filaments in Electric Web and Amber Plasma, and so on.
     */
    private void skyPanelBody(GuiCanvas c, Atmosphere atmo, AtmosphereState st, SkyConfig cfg, SkyPreset base, boolean vanilla, boolean end) {
        if (Atmosphere.pausedByShaders()) noteBox(c, Tr.of("cobalmoon.sky.shaders_paused"), WARN);

        // when
        if (!vanilla) {
            section(c, Tr.of("cobalmoon.sky.section.when"));
            var whens = SkyConfig.When.values();
            enumRow(c, Tr.of("cobalmoon.sky.when"), Tr.of("cobalmoon.sky.when." + cfg.when.name().toLowerCase(Locale.ROOT)), dir -> {
                cfg.when = whens[Math.floorMod(cfg.when.ordinal() + dir, whens.length)];
                atmo.save();
            });
            if (cfg.when == SkyConfig.When.HOURS) {
                skySlider(c, atmo, "cobalmoon.sky.from_hour", hour(cfg.fromHour), cfg.fromHour, 0, 24, v -> cfg.fromHour = Math.round(v * 2) / 2f);
                skySlider(c, atmo, "cobalmoon.sky.to_hour", hour(cfg.toHour), cfg.toHour, 0, 24, v -> cfg.toHour = Math.round(v * 2) / 2f);
            }
            if (cfg.when != SkyConfig.When.ALWAYS) infoRow(c, Tr.of("cobalmoon.sky.when.note"), FAINT);
        }

        // elements: only this sky's own
        section(c, Tr.of("cobalmoon.sky.layers"));
        for (SkyPreset.Element el : SkyPreset.Element.values()) {
            if (!base.uses(el)) continue;
            if (end && (el == SkyPreset.Element.MOON || el == SkyPreset.Element.CLOUDS || el == SkyPreset.Element.HAZE)) continue;
            toggleRow(c, Tr.of(el.key()), elementOn(cfg, el), () -> { setElement(cfg, el, !elementOn(cfg, el)); atmo.save(); }, "sky.el." + el);
        }
        if (end) infoRow(c, Tr.of("cobalmoon.sky.end.no_moon_clouds"), FAINT);
        if (Atmosphere.fogOwnedByCustomFog() && !end) {
            infoRow(c, Tr.of("cobalmoon.sky.fog_by_custom_fog"), FAINT);
        } else {
            toggleRow(c, Tr.of("cobalmoon.sky.layer.fog"), cfg.fog, () -> { cfg.fog = !cfg.fog; atmo.save(); }, "sky.fog");
        }

        // colours
        section(c, Tr.of("cobalmoon.sky.colors"));
        if (vanilla) {
            infoRow(c, Tr.of("cobalmoon.sky.vanilla.colors"), FAINT);
        } else {
            if (!end && !base.keepsVanillaSky()) {
                colorRow(c, Tr.of("cobalmoon.sky.color.sky"), () -> 0xFF000000 | cfg.skyColor, v -> cfg.skyColor = v & 0xFFFFFF);
                colorRow(c, Tr.of("cobalmoon.sky.color.horizon"), () -> 0xFF000000 | cfg.horizonColor, v -> cfg.horizonColor = v & 0xFFFFFF);
            }
            if (base.usesEffectColors()) {
                colorRow(c, Tr.of("cobalmoon.sky.color.primary"), () -> 0xFF000000 | cfg.primary, v -> cfg.primary = v & 0xFFFFFF);
                toggleRow(c, Tr.of("cobalmoon.sky.gradient"), cfg.gradient, () -> { cfg.gradient = !cfg.gradient; atmo.save(); }, "sky.gradient");
                if (cfg.gradient) colorRow(c, Tr.of("cobalmoon.sky.color.secondary"), () -> 0xFF000000 | cfg.secondary, v -> cfg.secondary = v & 0xFFFFFF);
            }
        }

        if (!vanilla) {
            // the look of the effects
            section(c, Tr.of("cobalmoon.sky.section.effect"));
            skySlider(c, atmo, "cobalmoon.sky.intensity", pct(cfg.intensity), cfg.intensity, 0, 1.5f, v -> cfg.intensity = v);
            skySlider(c, atmo, "cobalmoon.sky.glow", pct(cfg.glow), cfg.glow, 0, 2, v -> cfg.glow = v);
            skySlider(c, atmo, "cobalmoon.sky.opacity", pct(cfg.opacity), cfg.opacity, 0.1f, 1, v -> cfg.opacity = v);
            if (!end && !base.keepsVanillaSky()) {
                skySlider(c, atmo, "cobalmoon.sky.light", pct(cfg.skyLight), cfg.skyLight, 0.05f, 1, v -> cfg.skyLight = v);
                if (dev.cobalmoon.core.modules.CustomBrightness.module() != null && dev.cobalmoon.core.modules.CustomBrightness.module().isEnabled()) {
                    infoRow(c, Tr.of("cobalmoon.sky.light.brightness_note"), FAINT);
                }
            }
            if ((cfg.particles && base.uses(SkyPreset.Element.PARTICLES)) || (cfg.meteors && base.uses(SkyPreset.Element.METEORS))) {
                skySlider(c, atmo, base.uses(SkyPreset.Element.METEORS) && !base.uses(SkyPreset.Element.PARTICLES)
                                ? "cobalmoon.sky.meteor_rate" : "cobalmoon.sky.particle_density",
                        pct(cfg.particleDensity), cfg.particleDensity, 0, 2, v -> cfg.particleDensity = v);
            }

            // motion
            section(c, Tr.of("cobalmoon.sky.section.motion"));
            skySlider(c, atmo, "cobalmoon.sky.speed", String.format(Locale.ROOT, "x%.1f", cfg.animationSpeed), cfg.animationSpeed, 0, 3, v -> cfg.animationSpeed = v);
            if (!st.animations) infoRow(c, Tr.of("cobalmoon.sky.speed.off"), FAINT);
            skySlider(c, atmo, "cobalmoon.sky.rotation", String.format(Locale.ROOT, "x%.1f", cfg.rotation), cfg.rotation, 0, 3, v -> cfg.rotation = v);
            skySlider(c, atmo, "cobalmoon.sky.depth", pct(cfg.depth), cfg.depth, 0, 1, v -> cfg.depth = v);
            if (!st.depth3d) infoRow(c, Tr.of("cobalmoon.sky.depth.off"), FAINT);

            if (cfg.stars && base.uses(SkyPreset.Element.STARS)) {
                section(c, Tr.of("cobalmoon.sky.section.stars"));
                skySlider(c, atmo, "cobalmoon.sky.star_count", pct(cfg.starCount), cfg.starCount, 0, 2, v -> cfg.starCount = v);
                if (!base.keepsVanillaSky()) skySlider(c, atmo, "cobalmoon.sky.star_size", String.format(Locale.ROOT, "x%.1f", cfg.starSize), cfg.starSize, 0.5f, 2, v -> cfg.starSize = v);
                skySlider(c, atmo, "cobalmoon.sky.star_brightness", pct(cfg.starBrightness), cfg.starBrightness, 0, 2, v -> cfg.starBrightness = v);
            }
            boolean ownMoon = base.featuredMoon() && !end;
            if (ownMoon && (cfg.moon || cfg.halo)) {
                section(c, Tr.of("cobalmoon.sky.section.moon"));
                if (cfg.moon) {
                    var styles = SkyPreset.MoonStyle.values();
                    enumRow(c, Tr.of("cobalmoon.sky.moon_style"), Tr.of(cfg.moonStyle.key()), dir -> {
                        cfg.moonStyle = styles[Math.floorMod(cfg.moonStyle.ordinal() + dir, styles.length)];
                        atmo.save();
                    });
                    colorRow(c, Tr.of("cobalmoon.sky.moon_color"), () -> 0xFF000000 | cfg.moonColor, v -> cfg.moonColor = v & 0xFFFFFF);
                }
                skySlider(c, atmo, "cobalmoon.sky.moon_size", String.format(Locale.ROOT, "x%.2f", cfg.moonSize), cfg.moonSize, 0.5f, 2.5f, v -> cfg.moonSize = v);
                skySlider(c, atmo, "cobalmoon.sky.moon_azimuth", Math.round(cfg.moonAzimuth) + "°", cfg.moonAzimuth, -180, 180, v -> cfg.moonAzimuth = Math.round(v));
                skySlider(c, atmo, "cobalmoon.sky.moon_elevation", Math.round(cfg.moonElevation) + "°", cfg.moonElevation, 8, 85, v -> cfg.moonElevation = Math.round(v));
            }
            if (cfg.halo && base.uses(SkyPreset.Element.HALO)) {
                if (!ownMoon) section(c, Tr.of("cobalmoon.sky.layer.halo"));
                skySlider(c, atmo, "cobalmoon.sky.halo_size", String.format(Locale.ROOT, "x%.2f", cfg.haloSize), cfg.haloSize, 0.5f, 2, v -> cfg.haloSize = v);
            }
            if (cfg.filaments && base.uses(SkyPreset.Element.FILAMENTS)) {
                section(c, Tr.of("cobalmoon.sky.section.filaments"));
                skySlider(c, atmo, "cobalmoon.sky.filament_density", pct(cfg.filamentDensity), cfg.filamentDensity, 0.4f, 2, v -> cfg.filamentDensity = v);
                skySlider(c, atmo, "cobalmoon.sky.filament_brightness", pct(cfg.filamentBrightness), cfg.filamentBrightness, 0, 2, v -> cfg.filamentBrightness = v);
            }
        }
        if (cfg.fog && !(Atmosphere.fogOwnedByCustomFog() && !end)) {
            section(c, Tr.of("cobalmoon.sky.layer.fog"));
            skySlider(c, atmo, "cobalmoon.sky.fog_density", String.format(Locale.ROOT, "x%.2f", cfg.fogDensity), cfg.fogDensity, 0.25f, 2.5f, v -> cfg.fogDensity = v);
        }
    }

    private static boolean elementOn(SkyConfig c, SkyPreset.Element e) {
        return switch (e) {
            case STARS -> c.stars; case MOON -> c.moon; case CLOUDS -> c.clouds; case AURORA -> c.aurora; case NEBULA -> c.nebula;
            case CORONA -> c.corona; case PARTICLES -> c.particles; case HALO -> c.halo; case FILAMENTS -> c.filaments;
            case METEORS -> c.meteors; case HAZE -> c.haze;
        };
    }

    private static void setElement(SkyConfig c, SkyPreset.Element e, boolean v) {
        switch (e) {
            case STARS -> c.stars = v; case MOON -> c.moon = v; case CLOUDS -> c.clouds = v; case AURORA -> c.aurora = v; case NEBULA -> c.nebula = v;
            case CORONA -> c.corona = v; case PARTICLES -> c.particles = v; case HALO -> c.halo = v; case FILAMENTS -> c.filaments = v;
            case METEORS -> c.meteors = v; case HAZE -> c.haze = v;
        }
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
        if (m.alwaysOn()) infoRow(c, Tr.of("cobalmoon.menu.always_on"), OK);
        else toggleRow(c, Tr.of("cobalmoon.menu.enabled"), on, () -> {
            m.toggle();
            editor.moduleToggled(m);
        }, "mod." + m.id());
        shortcutRows(c, m);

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
            if (m instanceof dev.cobalmoon.core.modules.BrandHud bh) brandEditor(c, bh);
            else {
            section(c, Tr.of("cobalmoon.menu.appearance"));
            HudLayout l = el.layout();
            Runnable dirty = () -> modules.markDirty(m);
            sliderRow(c, Tr.of("cobalmoon.editor.scale"), String.format(Locale.ROOT, "%.2fx", l.scale),
                    (l.scale - HudLayout.MIN_SCALE) / (HudLayout.MAX_SCALE - HudLayout.MIN_SCALE),
                    f -> { l.setScale((float) (HudLayout.MIN_SCALE + f * (HudLayout.MAX_SCALE - HudLayout.MIN_SCALE))); dirty.run(); });
            sliderRow(c, Tr.of("cobalmoon.editor.opacity"), Math.round(l.opacity * 100) + "%", (l.opacity - 0.1) / 0.9,
                    f -> { l.setOpacity((float) (0.1 + f * 0.9)); dirty.run(); });
            if (m instanceof dev.cobalmoon.core.modules.AttackIndicator || m instanceof dev.cobalmoon.core.modules.ScoreboardModule) {
                // its colours are its own settings below; here only where it sits
                int lim = m instanceof dev.cobalmoon.core.modules.ScoreboardModule ? 400 : dev.cobalmoon.core.modules.AttackIndicator.OFFSET_LIMIT;
                sliderRow(c, Tr.of("cobalmoon.attack.pos_x"), String.valueOf(l.offsetX), (l.offsetX + lim) / (2.0 * lim),
                        f -> { l.offsetX = (int) Math.round(f * 2 * lim) - lim; dirty.run(); });
                sliderRow(c, Tr.of("cobalmoon.attack.pos_y"), String.valueOf(l.offsetY), (l.offsetY + lim) / (2.0 * lim),
                        f -> { l.offsetY = (int) Math.round(f * 2 * lim) - lim; dirty.run(); });
            } else {
            hudStyleRows(c, el, l, dirty);
            toggleRow(c, Tr.of("cobalmoon.setting.rgb"), l.rgb, () -> { l.rgb = !l.rgb; dirty.run(); }, el.id() + ".rgb");
            if (l.rgb) {
                toggleRow(c, Tr.of("cobalmoon.setting.rgb_text"), l.rgbText, () -> { l.rgbText = !l.rgbText; dirty.run(); }, el.id() + ".rgb_text");
                sliderRow(c, Tr.of("cobalmoon.setting.rgb_speed"), String.format(Locale.ROOT, "%.1f s", l.rgbSpeed),
                        (l.rgbSpeed - HudLayout.MIN_RGB_SECONDS) / (HudLayout.MAX_RGB_SECONDS - HudLayout.MIN_RGB_SECONDS),
                        f -> { l.setRgbSpeed((float) (HudLayout.MIN_RGB_SECONDS + f * (HudLayout.MAX_RGB_SECONDS - HudLayout.MIN_RGB_SECONDS))); dirty.run(); });
            }
            if (m instanceof dev.cobalmoon.core.modules.TargetHud) {
                // where it sits, from the centre of the screen (also movable in the HUD editor)
                int lim = 220;
                sliderRow(c, Tr.of("cobalmoon.attack.pos_x"), String.valueOf(l.offsetX), (l.offsetX + lim) / (2.0 * lim),
                        f -> { l.offsetX = (int) Math.round(f * 2 * lim) - lim; dirty.run(); });
                sliderRow(c, Tr.of("cobalmoon.attack.pos_y"), String.valueOf(l.offsetY), (l.offsetY + lim) / (2.0 * lim),
                        f -> { l.offsetY = (int) Math.round(f * 2 * lim) - lim; dirty.run(); });
            }
            }
            }
        }

        if (m instanceof dev.cobalmoon.core.modules.SwingAnimations sw) swingPreview(c, sw);
        if (m instanceof dev.cobalmoon.core.modules.BlockOverlay bo) overlayEditor(c, bo);
        if (m instanceof dev.cobalmoon.core.modules.CustomGlint cg) glintEditor(c, cg);
        if (m instanceof dev.cobalmoon.core.modules.TargetRing tr) ringEditor(c, tr);
        if (m instanceof dev.cobalmoon.core.modules.TargetEffects te) targetEffectsEditor(c, te);
        if (m instanceof dev.cobalmoon.core.modules.PlayerKillEffects pk) playerKillEditor(c, pk);
        if (m instanceof dev.cobalmoon.core.modules.HitColorModule hc) hitColorEditor(c, hc);
        if (m instanceof dev.cobalmoon.core.modules.FreeLook fl) freeLookEditor(c, fl);
        if (m instanceof ChatMacros cm) chatMacrosEditor(c, cm);
        if (m instanceof dev.cobalmoon.core.modules.FireworkFixed ff) fireworkEditor(c, ff);
        if (m instanceof dev.cobalmoon.core.modules.MouseTweaks mt) mouseTweaksEditor(c, mt);
        if (m instanceof dev.cobalmoon.core.modules.VisualRatio vr) visualRatioEditor(c, vr);
        if (m instanceof dev.cobalmoon.core.modules.GammaUtils gu) gammaEditor(c, gu);
        if (m instanceof dev.cobalmoon.core.modules.ShulkerTooltips st) shulkerEditor(c, st);
        if (m instanceof dev.cobalmoon.core.modules.FoodSaturation fs) foodEditor(c, fs);
        if (m instanceof dev.cobalmoon.core.modules.CustomBrightness cb) brightnessEditor(c, cb);
        if (m instanceof dev.cobalmoon.core.modules.TotemFeatures tf) totemEditor(c, tf);
        if (m instanceof dev.cobalmoon.core.modules.ChunkBorders cb) chunkEditor(c, cb);
        if (m instanceof dev.cobalmoon.core.modules.MenuBlur mbl) menuBlurEditor(c, mbl);
        if (m instanceof dev.cobalmoon.core.modules.Waila wl) wailaEditor(c, wl);
        if (m instanceof dev.cobalmoon.core.modules.TwoDItems ti) items2dEditor(c, ti);
        if (m instanceof dev.cobalmoon.core.modules.MobSize ms) mobSizeEditor(c, ms);
        if (m instanceof dev.cobalmoon.core.modules.Shields sh) shieldsEditor(c, sh);
        if (m instanceof dev.cobalmoon.core.modules.InventoryTweaks itw) inventoryEditor(c, itw);
        if (m instanceof dev.cobalmoon.core.modules.F3Display f3) f3Editor(c, f3);
        if (m instanceof dev.cobalmoon.core.modules.FovChanger fc) fovEditor(c, fc);
        if (m instanceof dev.cobalmoon.core.modules.Skins3D s3) skins3dEditor(c, s3);
        if (m instanceof dev.cobalmoon.core.modules.NameTags nt) nameTagsEditor(c, nt);
        if (m instanceof dev.cobalmoon.core.modules.LandingFx lf) landingEditor(c, lf);
        if (m instanceof dev.cobalmoon.core.modules.Trails tr) trailsEditor(c, tr);
        if (m instanceof dev.cobalmoon.core.modules.HudAppearance ha) appearanceEditor(c, ha);
        if (m instanceof dev.cobalmoon.core.modules.CrosshairModule ch) crosshairEditor(c, ch);
        if (m instanceof dev.cobalmoon.core.modules.ZoomModule zm) sectioned(c, zm, zm.sections(), "cobalmoon.zoom.section.zoom", "cobalmoon.zoom.section.wheel", "cobalmoon.zoom.section.aim", "cobalmoon.zoom.section.look");
        if (m instanceof dev.cobalmoon.core.modules.HitRegistration hr) sectioned(c, hr, hr.sections(), "cobalmoon.hitreg.section.lines", "cobalmoon.hitreg.section.graph", "cobalmoon.hitreg.section.measure");
        if (m instanceof dev.cobalmoon.core.modules.CombatInputs ci) sectioned(c, ci, ci.sections(), "cobalmoon.inputs.section.timeline", "cobalmoon.inputs.section.techniques", "cobalmoon.inputs.section.colours");
        if (m instanceof dev.cobalmoon.core.modules.PvpItems pi) sectioned(c, pi, pi.sections(), "cobalmoon.pvpitems.section.items", "cobalmoon.pvpitems.section.hotbar", "cobalmoon.pvpitems.section.counter");
        if (m instanceof dev.cobalmoon.core.modules.ExtraHudModules.Music mu) musicLyricsEditor(c, mu);
        if (m instanceof dev.cobalmoon.core.modules.ModuleKeys mk) moduleKeysEditor(c, mk);
        if (m instanceof dev.cobalmoon.core.modules.StreamerMode sm) streamerEditor(c, sm);
        if (m instanceof dev.cobalmoon.core.modules.Waypoints wp) waypointsEditor(c, wp);
        if (m instanceof dev.cobalmoon.core.modules.TierTagger tt) {
            infoRow(c, Tr.of("cobalmoon.tiers.source"), WARN);
            String[] titles = {"cobalmoon.tiers.section.network", "cobalmoon.tiers.section.tags", "cobalmoon.tiers.section.colors"};
            var sections = tt.sections();
            for (int i = 0; i < sections.size(); i++) {
                section(c, Tr.of(titles[i]));
                for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, tt);
                if (i == 0) {
                    infoRow(c, tt.status(), MUTED);
                    buttonRow(c, Tr.of("cobalmoon.tiers.clear"), false, tt::clearCache);
                }
                if (i == 1) {
                    var modes = tt.modeTitles();
                    infoRow(c, Tr.of("cobalmoon.tiers.modes", modes.isEmpty() ? Tr.of("cobalmoon.tiers.modes_unknown")
                            : String.join(", ", new java.util.TreeSet<>(modes.keySet()))), FAINT);
                }
            }
            buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
                for (var s : tt.settings()) s.reset();
                modules.markDirty(tt);
            });
            infoRow(c, Tr.of("cobalmoon.tiers.help"), FAINT);
        }
        if (m instanceof dev.cobalmoon.core.modules.NickHider nh) {
            infoRow(c, Tr.of("cobalmoon.nick.local"), WARN);
            String[] titles = {"cobalmoon.nick.section.own", "cobalmoon.nick.section.others", "cobalmoon.nick.section.skins", "cobalmoon.nick.section.exceptions"};
            var sections = nh.sections();
            for (int i = 0; i < sections.size(); i++) {
                section(c, Tr.of(titles[i]));
                for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, nh);
            }
            buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
                for (var s : nh.settings()) s.reset();
                modules.markDirty(nh);
            });
            infoRow(c, Tr.of("cobalmoon.nick.help"), FAINT);
        }
        if (m instanceof dev.cobalmoon.core.modules.ChatPlus cp) {
            infoRow(c, Tr.of("cobalmoon.chat.vanilla"), MUTED);
            String[] titles = {"cobalmoon.chat.section.name", "cobalmoon.chat.section.time", "cobalmoon.chat.section.history", "cobalmoon.chat.section.filter"};
            var sections = cp.sections();
            for (int i = 0; i < sections.size(); i++) {
                section(c, Tr.of(titles[i]));
                for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, cp);
                if (i == 3) infoRow(c, Tr.of("cobalmoon.chat.filter_count", cp.hiddenCount()), FAINT);
            }
            buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
                for (var s : cp.settings()) s.reset();
                modules.markDirty(cp);
            });
            infoRow(c, Tr.of("cobalmoon.chat.help"), FAINT);
        }
        if (m instanceof dev.cobalmoon.core.modules.Cosmetics cm) {
            String[] titles = {"cobalmoon.cosmetics.section.capes", "cobalmoon.cosmetics.section.armor"};
            var sections = cm.sections();
            for (int i = 0; i < sections.size(); i++) {
                section(c, Tr.of(titles[i]));
                for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, cm);
            }
            buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
                for (var s : cm.settings()) s.reset();
                modules.markDirty(cm);
            });
            infoRow(c, Tr.of("cobalmoon.cosmetics.help"), FAINT);
        }
        if (m instanceof dev.cobalmoon.core.modules.KillEffectModules.Sound ks) killSoundEditor(c, ks);
        if (m instanceof dev.cobalmoon.core.modules.AudioSubtitles as) subtitlesEditor(c, as);
        if (m instanceof dev.cobalmoon.core.modules.HurtCam hc) {
            buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
                for (var s : hc.settings()) s.reset();
                modules.markDirty(hc);
            });
            infoRow(c, Tr.of("cobalmoon.hurtcam.help"), FAINT);
        }
        if (m instanceof dev.cobalmoon.core.modules.ServerAddress sa) {
            buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
                for (var s : sa.settings()) s.reset();
                for (var el : sa.hudElements()) el.resetLayout();
                modules.markDirty(sa);
            });
            infoRow(c, Tr.of("cobalmoon.server.help"), FAINT);
        }
        if (m instanceof dev.cobalmoon.core.modules.CustomFog cf) fogEditor(c, cf);
        if (m instanceof dev.cobalmoon.core.modules.HealthIndicators hi) healthEditor(c, hi);
        if (m instanceof dev.cobalmoon.core.modules.ReplayModule rm) replayEditor(c, rm);
        if (m instanceof dev.cobalmoon.core.modules.PlayerModel pm) {
            infoRow(c, Tr.of("cobalmoon.model.how"), MUTED);
            buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
                for (var s : pm.settings()) s.reset();
                for (var el : pm.hudElements()) el.resetLayout();
                modules.markDirty(pm);
            });
        }
        if (m instanceof dev.cobalmoon.core.modules.ItemPhysics ip) itemPhysicsEditor(c, ip);
        if (m instanceof dev.cobalmoon.core.modules.MotionBlur mb) motionBlurEditor(c, mb);
        if (m instanceof dev.cobalmoon.core.modules.ScoreboardModule sb) scoreboardEditor(c, sb);
        if (m instanceof dev.cobalmoon.core.modules.CritSounds cs) critSoundsEditor(c, cs);
        if (m instanceof dev.cobalmoon.core.modules.Performance pf) performanceEditor(c, pf);
        if (m instanceof dev.cobalmoon.core.modules.Hitbox hb) hitboxEditor(c, hb);
        if (m instanceof dev.cobalmoon.core.modules.Saturation sat) saturationEditor(c, sat);
        if (m instanceof dev.cobalmoon.core.modules.DamageNumbers dn) damageEditor(c, dn);
        if (m instanceof ViewModel vmm) {
            vmActions(c, vmm, true);
            vmBody(c, vmm);
        }

        List<Setting<?>> visible = m instanceof dev.cobalmoon.core.modules.TotemFeatures
                || m instanceof dev.cobalmoon.core.modules.ChunkBorders
                || m instanceof dev.cobalmoon.core.modules.MenuBlur
                || m instanceof dev.cobalmoon.core.modules.Waila
                || m instanceof dev.cobalmoon.core.modules.TwoDItems
                || m instanceof dev.cobalmoon.core.modules.MobSize
                || m instanceof dev.cobalmoon.core.modules.Shields
                || m instanceof dev.cobalmoon.core.modules.InventoryTweaks
                || m instanceof dev.cobalmoon.core.modules.F3Display
                || m instanceof dev.cobalmoon.core.modules.FovChanger
                || m instanceof dev.cobalmoon.core.modules.ChatPlus
                || m instanceof dev.cobalmoon.core.modules.NickHider
                || m instanceof dev.cobalmoon.core.modules.TierTagger
                || m instanceof dev.cobalmoon.core.modules.Skins3D
                || m instanceof dev.cobalmoon.core.modules.NameTags
                || m instanceof dev.cobalmoon.core.modules.BrandHud
                || m instanceof dev.cobalmoon.core.modules.LandingFx
                || m instanceof dev.cobalmoon.core.modules.Trails
                || m instanceof dev.cobalmoon.core.modules.HudAppearance
                || m instanceof dev.cobalmoon.core.modules.CrosshairModule
                || m instanceof dev.cobalmoon.core.modules.ZoomModule
                || m instanceof dev.cobalmoon.core.modules.HitRegistration
                || m instanceof dev.cobalmoon.core.modules.CombatInputs
                || m instanceof dev.cobalmoon.core.modules.PvpItems
                || m instanceof dev.cobalmoon.core.modules.ModuleKeys
                || m instanceof dev.cobalmoon.core.modules.StreamerMode
                || m instanceof dev.cobalmoon.core.modules.Waypoints
                || m instanceof dev.cobalmoon.core.modules.Cosmetics
                || m instanceof dev.cobalmoon.core.modules.AudioSubtitles
                || m instanceof dev.cobalmoon.core.modules.HealthIndicators ? List.of() // their own sections
                : m.settings().stream().filter(s -> !s.isHidden()).toList();
        if (!visible.isEmpty()) {
            section(c, Tr.of("cobalmoon.menu.options"));
            for (Setting<?> s : visible) settingRow(c, s, m);
        } else if (els.isEmpty() && m.settings().stream().allMatch(Setting::isHidden) && !(m instanceof ViewModel) && !(m instanceof dev.cobalmoon.core.modules.Saturation)
                && !(m instanceof dev.cobalmoon.core.modules.MotionBlur) && !(m instanceof dev.cobalmoon.core.modules.Performance)
                && !(m instanceof dev.cobalmoon.core.modules.MouseTweaks) && !(m instanceof dev.cobalmoon.core.modules.VisualRatio)
                && !(m instanceof dev.cobalmoon.core.modules.GammaUtils) && !(m instanceof dev.cobalmoon.core.modules.TargetEffects)
                && !(m instanceof dev.cobalmoon.core.modules.PlayerKillEffects)) {
            infoRow(c, Tr.of("cobalmoon.editor.no_settings"), FAINT);
        }
        shareRows(c, m);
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

    // ---- Floating Lyrics (Music HUD) --------------------------------------------------------------------------

    private String lyricsSay = "";

    /** Music HUD: whether the card shows, then the Floating Lyrics section with its status, files and look. */
    private void musicLyricsEditor(GuiCanvas c, dev.cobalmoon.core.modules.ExtraHudModules.Music mu) {
        settingRow(c, mu.showCard, mu);
        section(c, Tr.of("cobalmoon.lyrics.title"));
        var fl = mu.floating();
        var track = dev.cobalmoon.core.music.NowPlaying.get().track();
        toggleRow(c, Tr.of("cobalmoon.lyrics.enabled"), mu.lyrics.get(), () -> { mu.lyrics.toggle(); modules.markDirty(mu); }, "lyrics.on");
        infoRow(c, Tr.of("cobalmoon.lyrics.source_info"), MUTED);
        if (mu.lyrics.get()) {
            toggleRow(c, Tr.of("cobalmoon.lyrics.online"), mu.lyricsOnline.get(), () -> { mu.lyricsOnline.toggle(); modules.markDirty(mu); }, "lyrics.online");
            infoRow(c, Tr.of("cobalmoon.lyrics.online_info"), mu.lyricsOnline.get() ? WARN : FAINT);
            String status;
            int col;
            if (!mu.isEnabled()) {
                status = Tr.of("cobalmoon.lyrics.status.module_off");
                col = WARN;
            } else if (track == null || track.title().isBlank()) {
                status = Tr.of("cobalmoon.lyrics.status.no_track");
                col = MUTED;
            } else {
                String song = (track.artist().isBlank() ? "" : track.artist() + " - ") + track.title();
                switch (fl.status()) {
                    case OK -> {
                        status = Tr.of("cobalmoon.lyrics.status.ok", song, fl.file() == null ? "" : fl.file().getFileName().toString());
                        col = OK;
                    }
                    case UNSYNCED -> {
                        status = Tr.of("cobalmoon.lyrics.status.unsynced", song);
                        col = WARN;
                    }
                    case SEARCHING -> {
                        status = Tr.of("cobalmoon.lyrics.status.searching", song);
                        col = SKY;
                    }
                    default -> {
                        var online = fl.onlineResult();
                        String why = online == null ? "" : " " + Tr.of("cobalmoon.lyrics.online." + online.name().toLowerCase(java.util.Locale.ROOT));
                        status = Tr.of("cobalmoon.lyrics.status.missing", song, dev.cobalmoon.core.music.Lyrics.fileName(track.artist(), track.title())) + why;
                        col = online == dev.cobalmoon.core.music.LrcLib.Result.INSTRUMENTAL ? MUTED : WARN;
                    }
                }
            }
            noteBox(c, status, col);
            String[] now = fl.preview(track, Math.round(mu.lyricsOffset.get()));
            if (now != null) {
                if (!now[1].isBlank()) infoRow(c, "♪ " + now[1], SKY);
                if (!now[2].isBlank()) infoRow(c, "   " + now[2], FAINT);
            }
            buttonPair(c, Tr.of("cobalmoon.lyrics.open_folder"), false, () -> {
                try {
                    java.nio.file.Files.createDirectories(fl.folder());
                    dev.cobalmoon.core.compat.Platform.openFolder(fl.folder());
                } catch (java.io.IOException e) {
                    lyricsSay = Tr.of("cobalmoon.lyrics.error", e.getMessage());
                }
            }, Tr.of("cobalmoon.lyrics.import"), true, () -> lyricsImport(fl, track));
            buttonRow(c, Tr.of("cobalmoon.lyrics.reload"), false, () -> {
                fl.reload();
                lyricsSay = Tr.of("cobalmoon.lyrics.reloaded");
            });
            if (!lyricsSay.isEmpty()) infoRow(c, lyricsSay, SKY);

            String[] titles = {"cobalmoon.lyrics.section.stack", "cobalmoon.lyrics.section.place", "cobalmoon.lyrics.section.text",
                    "cobalmoon.lyrics.section.motion"};
            java.util.List<java.util.List<Setting<?>>> groups = java.util.List.of(
                    java.util.List.of(mu.lyricsStack, mu.lyricsMode, mu.lyricsSpread, mu.lyricsMax, mu.lyricsFadeOld, mu.lyricsHighlight),
                    java.util.List.of(mu.lyricsPlace, mu.lyricsDistance, mu.lyricsHeight, mu.lyricsSide, mu.lyricsFollow, mu.lyricsGap,
                            mu.lyricsPrevious, mu.lyricsNext),
                    java.util.List.of(mu.lyricsSize, mu.lyricsColor, mu.lyricsOpacity, mu.lyricsShadow, mu.lyricsGlow, mu.lyricsGlowColor,
                            mu.lyricsBackground, mu.lyricsBackgroundOpacity, mu.lyricsMissing),
                    java.util.List.of(mu.lyricsSpeed, mu.lyricsOffset));
            for (int i = 0; i < groups.size(); i++) {
                section(c, Tr.of(titles[i]));
                for (Setting<?> s : groups.get(i)) if (!s.isHidden()) settingRow(c, s, mu);
                if (i == 0 && mu.lyricsStack.get()) {
                    infoRow(c, Tr.of("cobalmoon.lyrics.mode_help." + mu.lyricsMode.get().name().toLowerCase(java.util.Locale.ROOT)), FAINT);
                    if (mu.lyricsMode.get() == dev.cobalmoon.core.music.FloatingLyrics.Mode.CUSTOM) lyricsOrderEditor(c, mu);
                }
            }
            infoRow(c, Tr.of("cobalmoon.lyrics.offset_help"), FAINT);
            buttonRow(c, Tr.of("cobalmoon.lyrics.reset"), false, () -> {
                mu.resetLyrics();
                mu.lyrics.set(true);
                modules.markDirty(mu);
            });
        }
        infoRow(c, Tr.of("cobalmoon.lyrics.help"), FAINT);
    }

    /** The custom order of places: each place with buttons to move it up or down or take it out, and buttons to add more. */
    private void lyricsOrderEditor(GuiCanvas c, dev.cobalmoon.core.modules.ExtraHudModules.Music mu) {
        var order = new java.util.ArrayList<>(dev.cobalmoon.core.music.FloatingLyrics.parseOrder(mu.lyricsOrder.get()));
        java.util.function.Consumer<java.util.List<dev.cobalmoon.core.music.FloatingLyrics.Slot>> save = o -> {
            mu.lyricsOrder.set(dev.cobalmoon.core.music.FloatingLyrics.formatOrder(o));
            modules.markDirty(mu);
        };
        section(c, Tr.of("cobalmoon.lyrics.order"));
        if (order.isEmpty()) infoRow(c, Tr.of("cobalmoon.lyrics.order_empty"), WARN);
        for (int i = 0; i < order.size(); i++) {
            final int at = i;
            String label = (i + 1) + ".  " + Tr.of("cobalmoon.lyrics.slot." + order.get(i).name().toLowerCase(java.util.Locale.ROOT));
            int h = d(34), bw = d(30), g = d(6);
            text(c, Glass.ellipsize(c, label, rw - 3 * (bw + g), fs(13), false), rx, cy + (h - fs(13)) / 2, fs(13), false, TEXT);
            String[] icons = {"\u2191", "\u2193", "\u00D7"};
            Runnable[] acts = {
                    () -> { if (at > 0) { java.util.Collections.swap(order, at, at - 1); save.accept(order); } },
                    () -> { if (at < order.size() - 1) { java.util.Collections.swap(order, at, at + 1); save.accept(order); } },
                    () -> { order.remove(at); save.accept(order); }};
            for (int b = 0; b < 3; b++) {
                int bx = rx + rw - (3 - b) * bw - (2 - b) * g, by = cy + d(3), bh = h - d(6);
                if (!measuring) Glass.button(c, bx, by, bw, bh, icons[b], b == 2, hover(bx, by, bw, bh), true, fs(12));
                hit(bx, by, bw, bh, acts[b]);
            }
            cy += h;
        }
        if (order.size() < 12) {
            infoRow(c, Tr.of("cobalmoon.lyrics.order_add"), MUTED);
            var all = dev.cobalmoon.core.music.FloatingLyrics.Slot.values();
            for (int i = 0; i < all.length; i += 2) {
                var a = all[i];
                var b = all[i + 1];
                buttonPair(c, "+ " + Tr.of("cobalmoon.lyrics.slot." + a.name().toLowerCase(java.util.Locale.ROOT)), false, () -> { order.add(a); save.accept(order); },
                        "+ " + Tr.of("cobalmoon.lyrics.slot." + b.name().toLowerCase(java.util.Locale.ROOT)), false, () -> { order.add(b); save.accept(order); });
            }
        }
    }

    /** Copies a .lrc you pick into the lyrics folder, named after the song playing now (or as it was). */
    private void lyricsImport(dev.cobalmoon.core.music.FloatingLyrics fl, dev.cobalmoon.core.music.NowPlaying.Track track) {
        dev.cobalmoon.core.compat.Platform.pickFile(Tr.of("cobalmoon.lyrics.import"), "LRC", "lrc", path -> {
            if (path == null) return;
            try {
                java.nio.file.Path src = java.nio.file.Path.of(path);
                dev.cobalmoon.core.music.Lyrics.Sheet sheet = dev.cobalmoon.core.music.Lyrics.parse(
                        java.nio.file.Files.readString(src, java.nio.charset.StandardCharsets.UTF_8));
                if (!sheet.synced()) {
                    lyricsSay = Tr.of("cobalmoon.lyrics.import_unsynced");
                    return;
                }
                java.nio.file.Files.createDirectories(fl.folder());
                String name = track != null && !track.title().isBlank()
                        ? dev.cobalmoon.core.music.Lyrics.fileName(track.artist(), track.title()) : src.getFileName().toString();
                java.nio.file.Files.copy(src, fl.folder().resolve(name), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                fl.reload();
                lyricsSay = Tr.of("cobalmoon.lyrics.imported", name);
            } catch (java.io.IOException | RuntimeException e) {
                lyricsSay = Tr.of("cobalmoon.lyrics.error", e.getMessage());
            }
        });
    }

    // ---- module shortcuts and module codes ------------------------------------------------------------------

    /** The shortcut of a module: its key (with modifiers), what a press does, whether it shows a notice. */
    private void shortcutRows(GuiCanvas c, Module m) {
        var mk = dev.cobalmoon.core.modules.ModuleKeys.module();
        if (mk == null || m.alwaysOn() || m == mk) return;
        var bind = mk.bindOf(m.id());
        boolean binding = bindingModule == m;
        String label = binding ? Tr.of("cobalmoon.keys.press") : bind == null ? Tr.of("cobalmoon.keys.assign")
                : dev.cobalmoon.core.modules.ModuleKeys.keyLabel(bind.combo());
        int h = d(32), cw = d(32), bw = Math.min(d(170), rw / 2 + d(10));
        text(c, Glass.ellipsize(c, Tr.of("cobalmoon.keys.shortcut"), rw - bw - cw - d(16), fs(13), false), rx, cy + (h - fs(13)) / 2, fs(13), false, TEXT);
        int bx = rx + rw - bw - cw - d(6);
        if (!measuring) {
            Glass.button(c, bx, cy, bw, h, Glass.ellipsize(c, label, bw - d(12), fs(12), true), binding, hover(bx, cy, bw, h), true, fs(12));
            if (binding) RoundRect.glow(c, bx, cy, bw, h, d(8), COBALT, 0.6f, Math.max(3, d(5)));
        }
        hit(bx, cy, bw, h, () -> {
            commitNumber();
            bindingModule = binding ? null : m;
        });
        int xx = rx + rw - cw;
        if (!measuring) Glass.button(c, xx, cy, cw, h, "\u00D7", false, hover(xx, cy, cw, h), bind != null, fs(13));
        hit(xx, cy, cw, h, () -> {
            if (bind == null) return;
            mk.setCombo(m.id(), null);
            modules.markDirty(mk);
            soundPositive = false;
        });
        cy += h + d(6);
        if (binding) {
            infoRow(c, Tr.of("cobalmoon.keys.press_help"), SKY);
            return;
        }
        if (bind == null) return;
        var modes = dev.cobalmoon.core.modules.ModuleKeys.Mode.values();
        enumRow(c, Tr.of("cobalmoon.keys.mode"), Tr.of("cobalmoon.keys.mode." + bind.mode().name().toLowerCase(Locale.ROOT)), dir -> {
            int i = Math.floorMod(bind.mode().ordinal() + dir, modes.length);
            mk.set(m.id(), bind.combo(), modes[i], bind.silent());
            modules.markDirty(mk);
        });
        toggleRow(c, Tr.of("cobalmoon.keys.silent"), bind.silent(), () -> {
            mk.set(m.id(), bind.combo(), bind.mode(), !bind.silent());
            modules.markDirty(mk);
        }, "keys.silent." + m.id());
        List<String> clash = new ArrayList<>(dev.cobalmoon.core.modules.ModuleKeys.gameConflicts(bind.combo()));
        for (String id : dev.cobalmoon.core.modules.ModuleKeys.sharedWith(mk.all(), bind)) {
            clash.add(modules.get(id).map(o -> Tr.of(o.name())).orElse(id));
        }
        if (!clash.isEmpty()) noteBox(c, Tr.of("cobalmoon.keys.conflict", String.join(", ", clash)), WARN);
        if (!mk.isEnabled()) noteBox(c, Tr.of("cobalmoon.keys.module_off"), WARN);
    }

    /** "Share this module": copy, paste or save a code with only this module. */
    private void shareRows(GuiCanvas c, Module m) {
        section(c, Tr.of("cobalmoon.share.module_title"));
        if (dev.cobalmoon.core.share.ConfigShare.NOT_SHARED.contains(m.id())) {
            infoRow(c, Tr.of("cobalmoon.share.module_personal"), FAINT);
            return;
        }
        if (!m.hudElements().isEmpty()) settingRow(c, settings.sharePosition, null);
        if (!m.alwaysOn()) settingRow(c, settings.shareEnabled, null);
        buttonPair(c, Tr.of("cobalmoon.share.module_copy"), true, () -> editor.copyModuleCode(m),
                Tr.of("cobalmoon.share.module_paste"), false, () -> {
                    Module target = editor.pasteModuleCode(m);
                    if (target != null && target != m) select(target);
                });
        buttonRow(c, Tr.of("cobalmoon.share.module_save"), false, () -> editor.saveModuleFile(m));
        String status = editor.moduleShareStatus(m);
        if (!status.isEmpty()) infoRow(c, status, SKY);
        else infoRow(c, Tr.of("cobalmoon.share.module_help"), FAINT);
    }

    /** Module Shortcuts: every shortcut you set (a click opens that module), then the notice's look. */
    private void moduleKeysEditor(GuiCanvas c, dev.cobalmoon.core.modules.ModuleKeys mk) {
        infoRow(c, Tr.of("cobalmoon.keys.help"), MUTED);
        var all = mk.all();
        section(c, Tr.of("cobalmoon.keys.section.list", all.size()));
        if (all.isEmpty()) infoRow(c, Tr.of("cobalmoon.keys.empty"), FAINT);
        for (var b : all) {
            Module target = modules.get(b.module()).orElse(null);
            String name = target == null ? b.module() : Tr.of(target.name());
            String key = dev.cobalmoon.core.modules.ModuleKeys.keyLabel(b.combo());
            String mode = Tr.of("cobalmoon.keys.mode." + b.mode().name().toLowerCase(Locale.ROOT));
            int h = d(44);
            boolean hov = hover(rx - d(6), cy, rw + d(12), h);
            if (!measuring) {
                if (hov) RoundRect.fill(c, rx - d(6), cy, rw + d(12), h, d(8), 0x14FFFFFF);
                int kw = Math.min(rw / 2, c.uiWidth(key, fs(11), true) + d(16)), kh = d(24);
                RoundRect.fill(c, rx + rw - kw, cy + (h - kh) / 2, kw, kh, d(6), 0x80223563);
                RoundRect.ring(c, rx + rw - kw, cy + (h - kh) / 2, kw, kh, d(6), BORDER_STRONG);
                c.uiText(Glass.ellipsize(c, key, kw - d(12), fs(11), true), rx + rw - kw + d(8), cy + (h - fs(11)) / 2, fs(11), true, TEXT);
                int tw = rw - kw - d(12);
                c.uiText(Glass.ellipsize(c, name, tw, fs(13), true), rx, cy + d(6), fs(13), true, target != null && target.isEnabled() ? TEXT : MUTED);
                c.uiText(Glass.ellipsize(c, mode + (b.silent() ? "  ·  " + Tr.of("cobalmoon.keys.silent_short") : ""), tw, fs(11), false),
                        rx, cy + d(8) + fs(13), fs(11), false, FAINT);
            }
            if (target != null) hit(rx - d(6), cy, rw + d(12), h, () -> select(target));
            cy += h;
        }
        if (!all.isEmpty()) buttonRow(c, Tr.of(keysClearArmed ? "cobalmoon.keys.clear_confirm" : "cobalmoon.keys.clear"), false, () -> {
            if (!keysClearArmed) {
                keysClearArmed = true;
                return;
            }
            keysClearArmed = false;
            mk.clearAll();
            modules.markDirty(mk);
        });
        sectioned(c, mk, mk.sections(), "cobalmoon.keys.section.notice", "cobalmoon.keys.section.content", "cobalmoon.keys.section.sound");
    }

    private boolean keysClearArmed;

    /** Streamer Mode: whether it is hiding now, then what it hides. */
    private void streamerEditor(GuiCanvas c, dev.cobalmoon.core.modules.StreamerMode sm) {
        boolean active = dev.cobalmoon.core.modules.StreamerMode.active();
        noteBox(c, sm.status(), active ? OK : sm.isEnabled() ? WARN : MUTED);
        infoRow(c, Tr.of("cobalmoon.streamer.local"), MUTED);
        sectioned(c, sm, sm.sections(), "cobalmoon.streamer.section.when", "cobalmoon.streamer.section.coords",
                "cobalmoon.streamer.section.server", "cobalmoon.streamer.section.names");
        infoRow(c, Tr.of("cobalmoon.streamer.help"), FAINT);
    }

    // ---- waypoints -------------------------------------------------------------------------------------------

    private String wpSelected;
    private boolean wpDeleteArmed;
    private StringSetting wpName, wpNote, wpX, wpY, wpZ;
    private String wpEditing;

    /** Text fields for the selected point (made again when another point is selected). */
    private void wpFields(dev.cobalmoon.core.modules.Waypoints wp, dev.cobalmoon.core.waypoints.Waypoint p) {
        if (p.id().equals(wpEditing)) return;
        wpEditing = p.id();
        wpName = new StringSetting("wp_name", "cobalmoon.waypoints.name", p.name(), dev.cobalmoon.core.waypoints.Waypoint.MAX_NAME);
        wpNote = new StringSetting("wp_note", "cobalmoon.waypoints.note", p.note(), dev.cobalmoon.core.waypoints.Waypoint.MAX_NOTE);
        wpX = new StringSetting("wp_x", "X", String.valueOf(p.x()), 9);
        wpY = new StringSetting("wp_y", "Y", String.valueOf(p.y()), 9);
        wpZ = new StringSetting("wp_z", "Z", String.valueOf(p.z()), 9);
        String id = p.id();
        wpName.onChange(v -> wpEdit(wp, id, x -> x.withName(v)));
        wpNote.onChange(v -> wpEdit(wp, id, x -> x.withNote(v)));
        wpX.onChange(v -> wpCoord(wp, id, v, 0));
        wpY.onChange(v -> wpCoord(wp, id, v, 1));
        wpZ.onChange(v -> wpCoord(wp, id, v, 2));
    }

    private void wpEdit(dev.cobalmoon.core.modules.Waypoints wp, String id, java.util.function.UnaryOperator<dev.cobalmoon.core.waypoints.Waypoint> f) {
        for (var p : wp.here()) if (p.id().equals(id)) wp.update(f.apply(p));
    }

    private void wpCoord(dev.cobalmoon.core.modules.Waypoints wp, String id, String text, int axis) {
        int v;
        try {
            v = Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            return; // half typed ("-"): keep the last good value
        }
        wpEdit(wp, id, p -> p.withPos(axis == 0 ? v : p.x(), axis == 1 ? v : p.y(), axis == 2 ? v : p.z(), p.dim()));
    }

    private void waypointsEditor(GuiCanvas c, dev.cobalmoon.core.modules.Waypoints wp) {
        infoRow(c, Tr.of("cobalmoon.waypoints.local"), MUTED);
        Minecraft mc = Minecraft.getInstance();
        boolean inWorld = mc.level != null && mc.player != null;
        section(c, Tr.of("cobalmoon.waypoints.section.points"));
        if (!inWorld) {
            infoRow(c, Tr.of("cobalmoon.waypoints.no_world", wp.store().total(), wp.store().worldCount()), FAINT);
        } else {
            var list = new ArrayList<>(wp.here());
            String dim = dev.cobalmoon.core.modules.Waypoints.dimension();
            var pl = mc.player;
            list.sort(java.util.Comparator.comparingDouble(p -> {
                double[] at = p.seenFrom(dim, true);
                return at == null ? Double.MAX_VALUE : pl.position().distanceTo(new net.minecraft.world.phys.Vec3(at[0], at[1], at[2]));
            }));
            buttonPair(c, Tr.of("cobalmoon.waypoints.add_here"), true, () -> {
                var added = wp.addHere();
                if (added != null) wpSelected = added.id();
            }, Tr.of(list.stream().anyMatch(dev.cobalmoon.core.waypoints.Waypoint::visible) ? "cobalmoon.waypoints.hide_all" : "cobalmoon.waypoints.show_all"), false,
                    () -> wp.setAllVisible(list.stream().noneMatch(dev.cobalmoon.core.waypoints.Waypoint::visible)));
            if (list.isEmpty()) infoRow(c, Tr.of("cobalmoon.waypoints.empty"), FAINT);
            boolean hideCoords = dev.cobalmoon.core.modules.StreamerMode.hidesWaypointCoords();
            dev.cobalmoon.core.waypoints.Waypoint sel = null;
            for (var p : list) {
                if (p.id().equals(wpSelected)) sel = p;
                double[] at = p.seenFrom(dim, true);
                String dist = at == null ? Tr.of("cobalmoon.waypoints.other_dim")
                        : dev.cobalmoon.core.modules.Waypoints.distanceText(pl.position().distanceTo(new net.minecraft.world.phys.Vec3(at[0], at[1], at[2])));
                int h = d(44);
                boolean isSel = p.id().equals(wpSelected), hov = hover(rx - d(6), cy, rw + d(12), h);
                int ex = rx + rw - d(30);
                if (!measuring) {
                    if (isSel) RoundRect.fill(c, rx - d(6), cy, rw + d(12), h, d(8), 0x333D6BFF);
                    else if (hov) RoundRect.fill(c, rx - d(6), cy, rw + d(12), h, d(8), 0x14FFFFFF);
                    if (isSel) RoundRect.ring(c, rx - d(6), cy, rw + d(12), h, d(8), withAlpha(COBALT_SOFT, 0x99));
                    float is = d(9);
                    dev.cobalmoon.core.waypoints.Shapes.fill(c, dev.cobalmoon.core.waypoints.Shapes.icon(p.icon()), rx + is, cy + h / 2f, is,
                            0, p.visible() ? p.color() : withAlpha(p.color(), 0x55));
                    int tx = rx + Math.round(is * 2) + d(10), dw = c.uiWidth(dist, fs(11), true);
                    int tw = ex - d(10) - tx - dw - d(8);
                    c.uiText(Glass.ellipsize(c, p.name(), tw, fs(13), true), tx, cy + d(6), fs(13), true, p.visible() ? TEXT : MUTED);
                    String sub = hideCoords ? dev.cobalmoon.core.modules.StreamerMode.maskText() : p.x() + " " + p.y() + " " + p.z();
                    if (!p.note().isBlank()) sub += "  ·  " + p.note();
                    c.uiText(Glass.ellipsize(c, sub, tw + dw, fs(11), false), tx, cy + d(8) + fs(13), fs(11), false, FAINT);
                    c.uiText(dist, ex - d(10) - dw, cy + d(6), fs(11), true, SKY);
                    // eye: shown or hidden
                    int es = d(24), ey = cy + (h - es) / 2;
                    boolean eh = hover(ex, ey, es, es);
                    RoundRect.fill(c, ex, ey, es, es, es / 2, eh ? 0x33A9C1FF : 0x1AA9C1FF);
                    Glass.dot(c, ex + es / 2, ey + es / 2, Math.max(2, d(4)), p.visible() ? SKY : FAINT);
                }
                hit(rx - d(6), cy, rw + d(12), h, () -> {
                    wpSelected = isSel ? null : p.id();
                    wpDeleteArmed = false;
                });
                hit(ex, cy + (h - d(24)) / 2, d(24), d(24), () -> wp.update(p.withVisible(!p.visible())));
                cy += h;
            }
            if (sel != null) waypointDetails(c, wp, sel, hideCoords);
            if (list.stream().anyMatch(p -> p.kind() == dev.cobalmoon.core.waypoints.Waypoint.Kind.DEATH)) {
                buttonRow(c, Tr.of("cobalmoon.waypoints.clear_deaths"), false, wp::removeDeaths);
            }
        }
        section(c, Tr.of("cobalmoon.waypoints.section.keys"));
        gammaKeyRow(c, Tr.of("key.cobalmoon.waypoint_add"), wp.addKey());
        gammaKeyRow(c, Tr.of("key.cobalmoon.waypoints_toggle"), wp.toggleKey());
        sectioned(c, wp, wp.sections(), "cobalmoon.waypoints.section.markers", "cobalmoon.waypoints.section.edge",
                "cobalmoon.waypoints.section.beam", "cobalmoon.waypoints.section.worlds", "cobalmoon.waypoints.section.list");
        infoRow(c, Tr.of("cobalmoon.waypoints.help"), FAINT);
    }

    private void waypointDetails(GuiCanvas c, dev.cobalmoon.core.modules.Waypoints wp, dev.cobalmoon.core.waypoints.Waypoint p, boolean hideCoords) {
        wpFields(wp, p);
        section(c, Tr.of("cobalmoon.waypoints.section.edit", p.name()));
        textRow(c, Tr.of("cobalmoon.waypoints.name"), wpName, () -> {});
        textRow(c, Tr.of("cobalmoon.waypoints.note"), wpNote, () -> {});
        colorRow(c, Tr.of("cobalmoon.waypoints.color"), p::color, v -> wpEdit(wp, p.id(), x -> x.withColor(v)));
        var icons = dev.cobalmoon.core.waypoints.Waypoint.Icon.values();
        enumRow(c, Tr.of("cobalmoon.waypoints.icon"), Tr.of("cobalmoon.waypoints.icon." + p.icon().name().toLowerCase(Locale.ROOT)),
                dir -> wpEdit(wp, p.id(), x -> x.withIcon(icons[Math.floorMod(x.icon().ordinal() + dir, icons.length)])));
        if (!hideCoords) {
            textRow(c, "X", wpX, () -> {});
            textRow(c, "Y", wpY, () -> {});
            textRow(c, "Z", wpZ, () -> {});
            infoRow(c, Tr.of("cobalmoon.waypoints.dimension", Tr.of("cobalmoon.waypoints.dim." + (p.dim().matches("overworld|nether|end") ? p.dim() : "other"))), FAINT);
        }
        buttonPair(c, Tr.of("cobalmoon.waypoints.move_here"), false, () -> {
            var pl = Minecraft.getInstance().player;
            if (pl == null) return;
            wp.update(p.withPos(pl.getBlockX(), pl.getBlockY(), pl.getBlockZ(), dev.cobalmoon.core.modules.Waypoints.dimension()));
            wpEditing = null; // refresh the fields
        }, Tr.of("cobalmoon.waypoints.copy"), false, () -> {
            String text = hideCoords ? p.name() : p.name() + ": " + p.x() + " " + p.y() + " " + p.z();
            Minecraft.getInstance().keyboardHandler.setClipboard(text);
        });
        buttonRow(c, Tr.of(wpDeleteArmed ? "cobalmoon.waypoints.delete_confirm" : "cobalmoon.waypoints.delete"), false, () -> {
            if (!wpDeleteArmed) {
                wpDeleteArmed = true;
                return;
            }
            wpDeleteArmed = false;
            wp.remove(p.id());
            wpSelected = null;
            wpEditing = null;
        });
    }

    // ---- Block Overlay editor --------------------------------------------------------------------

    private static final int[] OVERLAY_PALETTE = {0xFF5B86FF, 0xFF9DB6FF, 0xFF2D55E0, 0xFF4DD8FF, 0xFF4ADE9B, 0xFFFFE066,
            0xFFFFB84D, 0xFFFF4D6D, 0xFFFF7AD9, 0xFFB57BFF, 0xFFFFFFFF, 0xFF111111};

    /** Preview, palette and hex field, above the module's regular controls. */
    private void overlayEditor(GuiCanvas c, dev.cobalmoon.core.modules.BlockOverlay bo) {
        section(c, Tr.of("cobalmoon.menu.preview"));
        int bh = d(150);
        if (!measuring) {
            RoundRect.gradient(c, rx, cy, rw, bh, d(10), 0xE6142046, 0xE6070C1C);
            RoundRect.ring(c, rx, cy, rw, bh, d(10), BORDER);
            isoBlock(c, rx + rw / 2f, cy + bh / 2f + d(4), Math.min(bh * 0.42f, rw * 0.3f), bo);
        }
        cy += bh + d(10);

        section(c, Tr.of("cobalmoon.overlay.palette"));
        var color = bo.colorSetting();
        int sw = d(26), g = d(6), perRow = Math.max(1, (rw + g) / (sw + g));
        for (int i = 0; i < OVERLAY_PALETTE.length; i++) {
            int x = rx + (i % perRow) * (sw + g), y = cy + (i / perRow) * (sw + g);
            int col = OVERLAY_PALETTE[i];
            boolean sel = (color.get() & 0xFFFFFF) == (col & 0xFFFFFF), hov = hover(x, y, sw, sw);
            if (!measuring) {
                if (sel) RoundRect.glow(c, x, y, sw, sw, d(7), col, 0.8f, 3);
                RoundRect.fill(c, x, y, sw, sw, d(7), col);
                RoundRect.ring(c, x, y, sw, sw, d(7), sel ? 0xFFFFFFFF : hov ? BORDER_STRONG : 0x40FFFFFF);
            }
            hit(x, y, sw, sw, () -> color.set(col));
        }
        cy += ((OVERLAY_PALETTE.length + perRow - 1) / perRow) * (sw + g) + d(6);

        hexRow(c, Tr.of("cobalmoon.overlay.hex"), color, "overlay.hex", () -> 0xFF000000 | bo.rgb());
    }

    /** A hex colour field: type #RRGGBB (Enter applies, Esc cancels), with a swatch of the colour now. */
    private void hexRow(GuiCanvas c, String label, dev.cobalmoon.api.setting.ColorSetting color, String key, IntSupplier swatch) {
        int h = d(34), fw = d(110), fx = rx + rw - fw;
        boolean focused = key.equals(numKey);
        String shown = focused ? numBuf.toString() : String.format(Locale.ROOT, "#%06X", color.get() & 0xFFFFFF);
        text(c, Glass.ellipsize(c, label, fx - rx - d(44), fs(13), false), rx, cy + (h - fs(13)) / 2, fs(13), false, TEXT);
        if (!measuring) {
            int px = fx - d(10) - d(22);
            RoundRect.fill(c, px, cy + (h - d(22)) / 2, d(22), d(22), d(6), swatch.getAsInt());
            RoundRect.ring(c, px, cy + (h - d(22)) / 2, d(22), d(22), d(6), BORDER_STRONG);
            RoundRect.fill(c, fx, cy, fw, h, d(8), FIELD);
            RoundRect.ring(c, fx, cy, fw, h, d(8), focused ? COBALT_SOFT : hover(fx, cy, fw, h) ? BORDER_STRONG : BORDER);
            int tw = c.uiWidth(shown, fs(13), true);
            c.uiText(shown, fx + (fw - tw) / 2, cy + (h - fs(13)) / 2, fs(13), true, focused ? TEXT : SKY);
            if (focused && (System.currentTimeMillis() / 530) % 2 == 0) {
                int caret = fx + (fw + tw) / 2 + 2;
                c.fill(caret, cy + (h - fs(13)) / 2, caret + Math.max(1, d(1.5f)), cy + (h + fs(13)) / 2 + d(2), SKY);
            }
        }
        hit(fx, cy, fw, h, () -> {
            commitNumber();
            numKey = key;
            numBuf.setLength(0);
            numBuf.append(String.format(Locale.ROOT, "#%06X", color.get() & 0xFFFFFF));
            numRawCommit = str -> {
                Integer parsed = parseHexColor(str);
                if (parsed != null) color.set(parsed);
            };
            searchFocused = false;
            textFocus = null;
        });
        cy += h + d(10);
    }

    /** "#RRGGBB", "RRGGBB" or "#RGB" to an opaque colour, or null. */
    static Integer parseHexColor(String s) {
        String t = s.trim();
        if (t.startsWith("#")) t = t.substring(1);
        if (t.length() == 3) t = "" + t.charAt(0) + t.charAt(0) + t.charAt(1) + t.charAt(1) + t.charAt(2) + t.charAt(2);
        if (t.length() != 6) return null;
        try {
            return 0xFF000000 | Integer.parseInt(t, 16);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** A block drawn in perspective (isometric) with the overlay on top, as it will look in game. */
    private void isoBlock(GuiCanvas c, float cx, float cy, float s, dev.cobalmoon.core.modules.BlockOverlay bo) {
        float[][] top = {iso(cx, cy, s, -.5f, .5f, -.5f), iso(cx, cy, s, .5f, .5f, -.5f), iso(cx, cy, s, .5f, .5f, .5f), iso(cx, cy, s, -.5f, .5f, .5f)};
        float[][] left = {iso(cx, cy, s, -.5f, -.5f, .5f), iso(cx, cy, s, .5f, -.5f, .5f), iso(cx, cy, s, .5f, .5f, .5f), iso(cx, cy, s, -.5f, .5f, .5f)};
        float[][] right = {iso(cx, cy, s, .5f, -.5f, -.5f), iso(cx, cy, s, .5f, -.5f, .5f), iso(cx, cy, s, .5f, .5f, .5f), iso(cx, cy, s, .5f, .5f, -.5f)};
        polyFill(c, top, 0xFF5FA83F);
        polyFill(c, left, 0xFF7A5232);
        polyFill(c, right, 0xFF5E3E26);
        // a grass fringe on the sides
        float fr = s * 0.16f;
        polyFill(c, new float[][]{left[3], left[2], {left[2][0], left[2][1] + fr}, {left[3][0], left[3][1] + fr}}, 0xFF4F9134);
        polyFill(c, new float[][]{right[3], right[2], {right[2][0], right[2][1] + fr}, {right[3][0], right[3][1] + fr}}, 0xFF447F2C);
        if (bo.drawsFill()) {
            int f = bo.fillArgb();
            polyFill(c, top, f);
            polyFill(c, left, f);
            polyFill(c, right, f);
        }
        if (bo.drawsOutline()) {
            int o = bo.outlineArgb();
            float t = Math.max(1f, bo.thickness() * d(1.1f));
            float[][] e = {top[0], top[1], top[1], top[2], top[2], top[3], top[3], top[0],
                    left[0], left[3], left[1], left[2], right[0], right[3], left[0], left[1], right[0], right[1]};
            for (int i = 0; i < e.length; i += 2) line(c, e[i][0], e[i][1], e[i + 1][0], e[i + 1][1], t, o);
        }
    }

    private static float[] iso(float cx, float cy, float s, float x, float y, float z) {
        return new float[]{cx + (x - z) * 0.866f * s, cy + (x + z) * 0.5f * s - y * s};
    }

    /** Fills a convex polygon row by row (rows of 2 px keep the draw count low). */
    private void polyFill(GuiCanvas c, float[][] p, int argb) {
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (float[] v : p) { minY = Math.min(minY, v[1]); maxY = Math.max(maxY, v[1]); }
        int step = 2;
        for (int y = Math.round(minY); y < Math.round(maxY); y += step) {
            float yc = y + step / 2f, lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
            for (int i = 0; i < p.length; i++) {
                float[] a = p[i], b = p[(i + 1) % p.length];
                if ((a[1] <= yc && b[1] > yc) || (b[1] <= yc && a[1] > yc)) {
                    float x = a[0] + (yc - a[1]) / (b[1] - a[1]) * (b[0] - a[0]);
                    lo = Math.min(lo, x);
                    hi = Math.max(hi, x);
                }
            }
            if (hi > lo) c.fill(Math.round(lo), y, Math.round(hi), y + step, argb);
        }
    }

    /** A thick line made of small squares along its length. */
    private void line(GuiCanvas c, float x1, float y1, float x2, float y2, float t, int argb) {
        float dx = x2 - x1, dy = y2 - y1, len = (float) Math.sqrt(dx * dx + dy * dy);
        float stepLen = Math.max(1f, t * 0.6f);
        int n = Math.max(1, (int) (len / stepLen));
        int half = Math.max(1, Math.round(t / 2));
        for (int i = 0; i <= n; i++) {
            int x = Math.round(x1 + dx * i / n), y = Math.round(y1 + dy * i / n);
            c.fill(x - half, y - half, x + half, y + half, argb);
        }
    }

    // ---- colour palette ----------------------------------------------------------------------------

    /** The Cobalmoon palette as swatches, then the hex field, for one colour setting. */
    private void paletteRow(GuiCanvas c, dev.cobalmoon.api.setting.ColorSetting color, String hexKey) {
        int sw = d(26), g = d(6), perRow = Math.max(1, (rw + g) / (sw + g));
        for (int i = 0; i < OVERLAY_PALETTE.length; i++) {
            int x = rx + (i % perRow) * (sw + g), y = cy + (i / perRow) * (sw + g);
            int col = OVERLAY_PALETTE[i];
            boolean sel = (color.get() & 0xFFFFFF) == (col & 0xFFFFFF), hov = hover(x, y, sw, sw);
            if (!measuring) {
                if (sel) RoundRect.glow(c, x, y, sw, sw, d(7), col, 0.8f, 3);
                RoundRect.fill(c, x, y, sw, sw, d(7), col);
                RoundRect.ring(c, x, y, sw, sw, d(7), sel ? 0xFFFFFFFF : hov ? BORDER_STRONG : 0x40FFFFFF);
            }
            hit(x, y, sw, sw, () -> color.set(col));
        }
        cy += ((OVERLAY_PALETTE.length + perRow - 1) / perRow) * (sw + g) + d(6);
        hexRow(c, Tr.of("cobalmoon.overlay.hex"), color, hexKey, color::get);
    }

    // ---- Damage Numbers editor ---------------------------------------------------------------------

    /** A server warning when it hides health, the preview, then the damage and heal colours. */
    private void damageEditor(GuiCanvas c, dev.cobalmoon.core.modules.DamageNumbers dn) {
        String warn = dn.playersHidden() && dn.mobsHidden() ? "cobalmoon.dmg.hidden_all"
                : dn.playersHidden() ? "cobalmoon.dmg.hidden_players" : dn.mobsHidden() ? "cobalmoon.dmg.hidden_mobs" : null;
        if (warn != null) {
            List<String> lines = Glass.wrap(c, Tr.of(warn), rw - d(24), fs(12), false, 6);
            int nh = d(12) * 2 + lines.size() * (fs(12) + d(4));
            if (!measuring) {
                RoundRect.fill(c, rx, cy, rw, nh, d(10), 0x26FFC86B);
                RoundRect.ring(c, rx, cy, rw, nh, d(10), withAlpha(WARN, 0x66));
            }
            int ly = cy + d(12);
            for (String l : lines) {
                text(c, l, rx + d(12), ly, fs(12), false, WARN);
                ly += fs(12) + d(4);
            }
            cy += nh + d(10);
        }
        section(c, Tr.of("cobalmoon.menu.preview"));
        int bh = d(170);
        if (!measuring) damagePreview(c, rx, cy, rw, bh, dn);
        cy += bh + d(10);
        section(c, Tr.of("cobalmoon.dmg.damage_color"));
        paletteRow(c, dn.damageColorSetting(), "dmg.hex");
        if (dn.showsHeals()) {
            section(c, Tr.of("cobalmoon.dmg.heal_color"));
            paletteRow(c, dn.healColorSetting(), "heal.hex");
        }
    }

    private void damagePreview(GuiCanvas c, int x, int y, int w, int h, dev.cobalmoon.core.modules.DamageNumbers dn) {
        RoundRect.gradient(c, x, y, w, h, d(10), 0xE6142046, 0xE6070C1C);
        RoundRect.ring(c, x, y, w, h, d(10), BORDER);
        boolean on = dn.isEnabled();
        float cx = x + w / 2f, feet = y + h * 0.9f, bodyH = h * 0.5f, block = bodyH / 1.8f;
        int fw = Math.round(block * 0.6f), top = Math.round(feet - bodyH);
        RoundRect.fill(c, Math.round(cx - fw / 2f), top + Math.round(fw * 0.9f), fw, Math.round(bodyH - fw * 0.9f), Math.max(2, fw / 4), 0xCC2A3A66);
        RoundRect.fill(c, Math.round(cx - fw * 0.32f), top, Math.round(fw * 0.64f), Math.round(fw * 0.64f), Math.max(2, fw / 5), 0xCC2A3A66);
        c.clip(x + 1, y + 1, x + w - 1, y + h - 1);
        float head = feet - bodyH * 0.9f;
        int px = Math.round(fs(13) * dn.sizeFactor() * 1.2f);
        for (var n : dn.preview(System.currentTimeMillis())) {
            float a = on ? n.alpha() : n.alpha() * 0.35f;
            dev.cobalmoon.core.modules.DamageNumbers.drawNumber(c, n.text(), cx + n.x() * block * 1.6f, head - n.y() * block, px, n.argb(), a, n.scale());
        }
        c.endClip();
        if (!on) {
            String s = Tr.of("cobalmoon.menu.preview_off");
            int sw = Math.min(w - d(20), c.uiWidth(s, fs(11), false));
            c.uiText(Glass.ellipsize(c, s, w - d(20), fs(11), false), x + (w - sw) / 2, y + d(10), fs(11), false, FAINT);
        }
    }

    // ---- Saturation editor --------------------------------------------------------------------------

    /** Notice when shaders take over, the before/after strip, the slider with its number field, and reset. */
    private void saturationEditor(GuiCanvas c, dev.cobalmoon.core.modules.Saturation sat) {
        if (dev.cobalmoon.core.modules.Saturation.blockedByShaders()) {
            List<String> lines = Glass.wrap(c, Tr.of("cobalmoon.saturation.shaders"), rw - d(24), fs(12), false, 5);
            int nh = d(12) * 2 + lines.size() * (fs(12) + d(4));
            if (!measuring) {
                RoundRect.fill(c, rx, cy, rw, nh, d(10), 0x26FFC86B);
                RoundRect.ring(c, rx, cy, rw, nh, d(10), withAlpha(WARN, 0x66));
            }
            int ly = cy + d(12);
            for (String l : lines) {
                text(c, l, rx + d(12), ly, fs(12), false, WARN);
                ly += fs(12) + d(4);
            }
            cy += nh + d(10);
        }
        section(c, Tr.of("cobalmoon.menu.preview"));
        float f = sat.isEnabled() ? (float) (sat.percent() / dev.cobalmoon.core.modules.Saturation.NORMAL) : 1f;
        int stripH = d(26), labelW = Math.min(d(96), rw / 3);
        for (int row = 0; row < 2; row++) {
            String label = Tr.of(row == 0 ? "cobalmoon.saturation.before" : "cobalmoon.saturation.after");
            text(c, Glass.ellipsize(c, label, labelW - d(8), fs(11), false), rx, cy + (stripH - fs(11)) / 2, fs(11), false, MUTED);
            int sx = rx + labelW, sw = rw - labelW;
            if (!measuring) {
                // the spectrum, then some everyday colours (grass, sky, skin, lava), as the shader would show them
                int[] samples = {0x5DA03A, 0x7BA4FF, 0xC8916B, 0xFF7A1A, 0x8C5BD6};
                int specW = sw * 3 / 5, step = Math.max(1, d(2));
                for (int x = 0; x < specW; x += step) {
                    float[] rgb = dev.cobalmoon.core.glint.GlintPainter.hsvPublic(x / (float) specW, 0.75f, 0.95f);
                    int col = (Math.round(rgb[0] * 255) << 16) | (Math.round(rgb[1] * 255) << 8) | Math.round(rgb[2] * 255);
                    if (row == 1) col = dev.cobalmoon.core.modules.Saturation.apply(col, f);
                    c.fill(sx + x, cy, sx + Math.min(specW, x + step), cy + stripH, 0xFF000000 | col);
                }
                int bw = (sw - specW - d(4)) / samples.length;
                for (int i = 0; i < samples.length; i++) {
                    int col = row == 1 ? dev.cobalmoon.core.modules.Saturation.apply(samples[i], f) : samples[i];
                    int bx = sx + specW + d(4) + i * bw;
                    c.fill(bx, cy, bx + bw - d(2), cy + stripH, 0xFF000000 | col);
                }
                RoundRect.ring(c, sx - 1, cy - 1, sw + 2, stripH + 2, d(4), BORDER);
            }
            cy += stripH + d(8);
        }
        text(c, Glass.ellipsize(c, Tr.of("cobalmoon.saturation.live"), rw, fs(11), false), rx, cy, fs(11), false, FAINT);
        cy += fs(11) + d(10);

        section(c, Tr.of("cobalmoon.saturation.value"));
        numRow(c, null, Tr.of("cobalmoon.saturation.percent"), (float) sat.percent(), 0f, 200f, 200f, 1f, 0,
                v -> { sat.setPercent(v); modules.markDirty(sat); }, "saturation.percent");
        if (!measuring) {
            // where 100 % (normal) sits on the slider
            int kx = d(8), tx = rx + kx + Math.round((rw - 2 * kx) * 0.5f);
            c.fill(tx, cy - d(26), tx + 1, cy - d(18), 0x80A9C1FF);
        }
        buttonRow(c, Tr.of("cobalmoon.saturation.reset"), false, () -> { sat.setPercent(100); modules.markDirty(sat); });
    }

    // ---- Performance editor -------------------------------------------------------------------------

    /** Profiles, each option with its value and what it does, undo, and other performance mods found. */
    private void performanceEditor(GuiCanvas c, dev.cobalmoon.core.modules.Performance pf) {
        for (String l : Glass.wrap(c, Tr.of("cobalmoon.perf.intro"), rw, fs(11), false, 8)) {
            text(c, l, rx, cy, fs(11), false, MUTED);
            cy += fs(11) + d(4);
        }
        cy += d(6);
        section(c, Tr.of("cobalmoon.perf.profile"));
        var profiles = dev.cobalmoon.core.modules.Performance.Profile.values();
        int g = d(6), ch = d(56);
        // one row when the names fit, otherwise two per row (so no profile name is cut)
        int cols = (rw - g * (profiles.length - 1)) / profiles.length < d(150) ? 2 : profiles.length;
        int cw = (rw - g * (cols - 1)) / cols;
        int top = cy;
        for (int i = 0; i < profiles.length; i++) {
            var p = profiles[i];
            int x = rx + (i % cols) * (cw + g);
            cy = top + (i / cols) * (ch + g);
            boolean sel = pf.profile() == p, hov = hover(x, cy, cw, ch);
            if (!measuring) {
                RoundRect.fill(c, x, cy, cw, ch, d(10), sel ? 0x402D55E0 : hov ? 0x1EA9C1FF : 0x10A9C1FF);
                RoundRect.ring(c, x, cy, cw, ch, d(10), sel ? COBALT_SOFT : BORDER);
            }
            String name = Tr.of("cobalmoon.perf.profile." + p.name().toLowerCase(Locale.ROOT));
            text(c, Glass.ellipsize(c, name, cw - d(16), fs(13), true), x + d(10), cy + d(10), fs(13), true, sel ? TEXT : MUTED);
            String sub = Tr.of("cobalmoon.perf.profile." + p.name().toLowerCase(Locale.ROOT) + ".sub");
            text(c, Glass.ellipsize(c, sub, cw - d(16), fs(10), false), x + d(10), cy + d(14) + fs(13), fs(10), false, FAINT);
            hit(x, cy, cw, ch, () -> { pf.chooseProfile(p); modules.markDirty(pf); });
        }
        cy = top + ((profiles.length + cols - 1) / cols) * (ch + g) - g + d(10);
        infoRow(c, Tr.of("cobalmoon.perf.profile." + pf.profile().name().toLowerCase(Locale.ROOT) + ".what"), MUTED);

        // beyond Cobalmoon's own limits: the game's video options and the sky, each only if you allow it
        section(c, Tr.of("cobalmoon.perf.extras"));
        toggleRow(c, Tr.of("cobalmoon.perf.apply_video"), pf.appliesVideo(),
                () -> { pf.setAppliesVideo(!pf.appliesVideo()); modules.markDirty(pf); }, "perf.apply_video");
        var video = dev.cobalmoon.core.modules.Performance.videoOf(pf.profile());
        String videoText = Tr.of("cobalmoon.perf.apply_video.help");
        if (video != null) {
            videoText += " " + Tr.of("cobalmoon.perf.video_values", video.renderDistance(), Math.round(video.entityScale() * 100),
                    Tr.of("cobalmoon.perf.particles." + video.particles().toLowerCase(Locale.ROOT)),
                    Tr.of("cobalmoon.perf.clouds." + video.clouds().toLowerCase(Locale.ROOT)),
                    Tr.of(video.entityShadows() ? "cobalmoon.perf.on" : "cobalmoon.perf.off"), video.biomeBlend());
        }
        infoRow(c, videoText, FAINT);
        toggleRow(c, Tr.of("cobalmoon.perf.apply_sky"), pf.appliesSky(),
                () -> { pf.setAppliesSky(!pf.appliesSky()); modules.markDirty(pf); }, "perf.apply_sky");
        infoRow(c, Tr.of("cobalmoon.perf.apply_sky.help"), FAINT);

        section(c, Tr.of("cobalmoon.perf.options"));
        perfNumber(c, pf, "entity_distance", 128, "cobalmoon.perf.unit_blocks");
        toggleRow(c, Tr.of("cobalmoon.perf.limit_players"), (Boolean) pf.setting("limit_players").get(),
                () -> { var s = pf.setting("limit_players"); s.fromJson(!(Boolean) s.get()); modules.markDirty(pf); }, "perf.limit_players");
        perfNumber(c, pf, "block_entity_distance", 128, "cobalmoon.perf.unit_blocks");
        perfNumber(c, pf, "max_particles", 16000, "cobalmoon.perf.unit_particles");
        perfToggle(c, pf, "no_weather");
        perfToggle(c, pf, "hide_armor_stands");
        cy += d(4);
        buttonRow(c, Tr.of(pf.canUndo() ? "cobalmoon.perf.undo" : "cobalmoon.perf.undo_none"), false, () -> {
            if (pf.canUndo()) { pf.undo(); modules.markDirty(pf); }
        });

        // real numbers, to compare profiles in the same scene
        section(c, Tr.of("cobalmoon.perf.measure"));
        infoRow(c, Tr.of("cobalmoon.perf.measure.help"), FAINT);
        buttonPair(c, Tr.of(pf.measuring() ? "cobalmoon.perf.measure.cancel" : "cobalmoon.perf.measure.start"), !pf.measuring(), () -> {
            if (pf.measuring()) {
                pf.cancelMeasure();
                return;
            }
            String label = Tr.of("cobalmoon.perf.profile." + pf.profile().name().toLowerCase(Locale.ROOT))
                    + (pf.appliesVideo() ? " + " + Tr.of("cobalmoon.perf.label_video") : "")
                    + (pf.isEnabled() ? "" : " (" + Tr.of("cobalmoon.perf.label_off") + ")");
            dev.cobalmoon.core.compat.Platform.closeScreen(); // the menu itself costs frames: measure the game alone
            pf.startMeasure(label, 20);
        }, Tr.of("cobalmoon.perf.measure.clear"), false, pf::clearResults);
        for (var r : pf.results()) {
            infoRow(c, Tr.of("cobalmoon.perf.measure.result", r.label(), Math.round(r.avgFps()), Math.round(r.onePercentLowFps()),
                    Math.round(r.worstMs()), r.frames()), SKY);
        }

        List<String> mods = dev.cobalmoon.core.modules.Performance.detectedMods();
        section(c, Tr.of("cobalmoon.perf.mods"));
        String modsText = mods.isEmpty() ? Tr.of("cobalmoon.perf.mods_none") : Tr.of("cobalmoon.perf.mods_found", String.join(", ", mods));
        if (dev.cobalmoon.core.modules.Performance.blockEntitiesBaked()) modsText += " " + Tr.of("cobalmoon.perf.mods_ebe");
        // checked with the compatibility test: its render caches keep Gamma Utils from brightening the night
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("badoptimizations")) modsText += " " + Tr.of("cobalmoon.perf.mods_badopt");
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("dynamic_fps")) modsText += " " + Tr.of("cobalmoon.perf.mods_dynfps");
        for (String l : Glass.wrap(c, modsText, rw, fs(11), false, 6)) {
            text(c, l, rx, cy, fs(11), false, MUTED);
            cy += fs(11) + d(4);
        }
        cy += d(6);
    }

    /** A number option: name and concrete value, what it does, a slider (0 = the game's own) and "Default". */
    private void perfNumber(GuiCanvas c, dev.cobalmoon.core.modules.Performance pf, String key, double max, String unit) {
        var s = (dev.cobalmoon.api.setting.NumberSetting) pf.setting(key);
        double v = s.get();
        String value = v <= 0 ? Tr.of("cobalmoon.perf.no_limit") : Tr.of(unit, Math.round(v));
        sliderRow(c, Tr.of("cobalmoon.perf." + key), value, v / max, f -> {
            double raw = f * max, step = s.step();
            s.set(Math.round(raw / step) * step);
            modules.markDirty(pf);
        });
        perfExplain(c, pf, key, v > 0);
    }

    private void perfToggle(GuiCanvas c, dev.cobalmoon.core.modules.Performance pf, String key) {
        var s = pf.setting(key);
        boolean on = (Boolean) s.get();
        toggleRow(c, Tr.of("cobalmoon.perf." + key), on, () -> { s.fromJson(!on); modules.markDirty(pf); }, "perf." + key);
        perfExplain(c, pf, key, on);
    }

    /** One line saying what an option does, and a "Default" link when it differs from the game's own. */
    private void perfExplain(GuiCanvas c, dev.cobalmoon.core.modules.Performance pf, String key, boolean changed) {
        String def = Tr.of("cobalmoon.perf.default");
        int dw = changed ? c.uiWidth(def, fs(11), true) + d(18) : 0;
        List<String> lines = Glass.wrap(c, Tr.of("cobalmoon.perf." + key + ".help"), rw - dw - d(8), fs(11), false, 8);
        int top = cy;
        for (String l : lines) {
            text(c, l, rx, cy, fs(11), false, FAINT);
            cy += fs(11) + d(4);
        }
        if (changed) {
            int bh = fs(11) + d(10), bx = rx + rw - dw;
            if (!measuring) Glass.button(c, bx, top - d(3), dw, bh, def, false, hover(bx, top - d(3), dw, bh), true, fs(11));
            hit(bx, top - d(3), dw, bh, () -> { pf.defaultValue(key); modules.markDirty(pf); });
            cy = Math.max(cy, top - d(3) + bh);
        }
        cy += d(8);
    }

    // ---- Crit Sounds editor -------------------------------------------------------------------------

    private dev.cobalmoon.core.modules.CritSounds.Weapon critWeapon = dev.cobalmoon.core.modules.CritSounds.Weapon.SWORD;
    private String critConfirmDelete, critStatus;
    private boolean critStatusWarn;
    private long critStatusAt;
    private volatile boolean critPicking;

    private void critSay(String key, boolean warn, Object... args) {
        critStatus = Tr.of(key, args);
        critStatusWarn = warn;
        critStatusAt = System.currentTimeMillis();
    }

    /** Server notice, per-weapon tabs, the sound list (built-in and imported) with Test, import and delete. */
    private void critSoundsEditor(GuiCanvas c, dev.cobalmoon.core.modules.CritSounds cs) {
        var sounds = dev.cobalmoon.core.modules.CritSounds.sounds();
        if (cs.serverSeemsSilent()) {
            List<String> lines = Glass.wrap(c, Tr.of("cobalmoon.crit.silent"), rw - d(24), fs(12), false, 5);
            int nh = d(12) * 2 + lines.size() * (fs(12) + d(4));
            if (!measuring) {
                RoundRect.fill(c, rx, cy, rw, nh, d(10), 0x26FFC86B);
                RoundRect.ring(c, rx, cy, rw, nh, d(10), withAlpha(WARN, 0x66));
            }
            int ly = cy + d(12);
            for (String l : lines) {
                text(c, l, rx + d(12), ly, fs(12), false, WARN);
                ly += fs(12) + d(4);
            }
            cy += nh + d(10);
        }
        section(c, Tr.of("cobalmoon.crit.sound"));
        var weapons = dev.cobalmoon.core.modules.CritSounds.Weapon.values();
        if (cs.perWeapon()) {
            String[] names = new String[weapons.length];
            for (int i = 0; i < weapons.length; i++) names[i] = Tr.of("cobalmoon.crit.weapon." + weapons[i].name().toLowerCase(Locale.ROOT));
            cy = vmChips(c, names, critWeapon.ordinal(), i -> { critWeapon = weapons[i]; critConfirmDelete = null; });
        }
        var target = cs.perWeapon() ? cs.soundFor(critWeapon) : cs.mainSound();
        String chosen = target.get();
        // built-in sounds
        List<String> choices = new ArrayList<>(), labels = new ArrayList<>();
        for (var b : dev.cobalmoon.core.modules.CritSounds.Builtin.values()) {
            choices.add("builtin:" + b.name());
            labels.add(Tr.of("cobalmoon.crit.builtin." + b.name().toLowerCase(Locale.ROOT)));
        }
        if (sounds != null) {
            for (String f : sounds.list()) {
                choices.add("file:" + f);
                labels.add("♪ " + f);
            }
        }
        int rowH = d(32), g = d(6);
        for (int i = 0; i < choices.size(); i++) {
            String ch = choices.get(i);
            boolean sel = ch.equals(chosen), hov = hover(rx, cy, rw, rowH);
            if (!measuring) {
                RoundRect.fill(c, rx, cy, rw, rowH, d(8), sel ? 0x402D55E0 : hov ? 0x1EA9C1FF : 0x10A9C1FF);
                RoundRect.ring(c, rx, cy, rw, rowH, d(8), sel ? COBALT_SOFT : BORDER);
            }
            int tw = d(56);
            text(c, Glass.ellipsize(c, labels.get(i), rw - tw - d(30), fs(12), sel), rx + d(12), cy + (rowH - fs(12)) / 2, fs(12), sel, sel ? TEXT : MUTED);
            hit(rx, cy, rw - tw - d(8), rowH, () -> { target.set(ch); critConfirmDelete = null; modules.markDirty(cs); });
            int bx = rx + rw - tw - d(4), by = cy + d(4);
            if (!measuring) Glass.button(c, bx, by, tw, rowH - d(8), Tr.of("cobalmoon.crit.test"), sel, hover(bx, by, tw, rowH - d(8)), true, fs(11));
            hit(bx, by, tw, rowH - d(8), () -> cs.playChoice(ch)); // same volume and pitch as in game
            cy += rowH + g;
        }
        // import / delete
        cy += d(4);
        for (String l : Glass.wrap(c, Tr.of("cobalmoon.crit.formats"), rw, fs(11), false, 3)) {
            text(c, l, rx, cy, fs(11), false, FAINT);
            cy += fs(11) + d(4);
        }
        cy += d(4);
        boolean isFile = chosen.startsWith("file:");
        int half = (rw - g) / 2, bh = d(34);
        if (!measuring) {
            Glass.button(c, rx, cy, isFile ? half : rw, bh, Tr.of(critPicking ? "cobalmoon.crit.picking" : "cobalmoon.crit.import"), false,
                    hover(rx, cy, isFile ? half : rw, bh), !critPicking, fs(12));
            if (isFile) Glass.button(c, rx + half + g, cy, rw - half - g, bh, Tr.of("cobalmoon.crit.delete"), false, hover(rx + half + g, cy, rw - half - g, bh), true, fs(12));
        }
        hit(rx, cy, isFile ? half : rw, bh, () -> critImport(cs, target));
        if (isFile) hit(rx + half + g, cy, rw - half - g, bh, () -> critConfirmDelete = chosen);
        cy += bh + d(8);
        buttonRow(c, Tr.of("cobalmoon.crit.open_folder"), false, () -> {
            try {
                java.nio.file.Files.createDirectories(sounds.folder());
                dev.cobalmoon.core.compat.Platform.openFolder(sounds.folder());
            } catch (java.io.IOException | RuntimeException e) {
                critSay("cobalmoon.crit.error", true, e.getMessage());
            }
        });
        if (chosen.equals(critConfirmDelete)) {
            String name = chosen.substring(5);
            text(c, Glass.ellipsize(c, Tr.of("cobalmoon.crit.confirm_delete", name), rw, fs(12), false), rx, cy, fs(12), false, WARN);
            cy += fs(12) + d(8);
            if (!measuring) {
                Glass.button(c, rx, cy, half, bh, Tr.of("cobalmoon.cfg.delete_yes"), false, hover(rx, cy, half, bh), true, fs(12));
                Glass.button(c, rx + half + g, cy, rw - half - g, bh, Tr.of("cobalmoon.cfg.cancel"), true, hover(rx + half + g, cy, rw - half - g, bh), true, fs(12));
            }
            hit(rx, cy, half, bh, () -> {
                try {
                    sounds.delete(name);
                    // anything that used it goes back to the default sound
                    for (var w : weapons) if (cs.soundFor(w).get().equals(chosen)) cs.soundFor(w).set("builtin:CRIT");
                    if (cs.mainSound().get().equals(chosen)) cs.mainSound().set("builtin:CRIT");
                    modules.markDirty(cs);
                    critSay("cobalmoon.crit.deleted", false, name);
                } catch (java.io.IOException e) {
                    critSay("cobalmoon.crit.error", true, e.getMessage());
                }
                critConfirmDelete = null;
                soundPositive = false;
            });
            hit(rx + half + g, cy, rw - half - g, bh, () -> critConfirmDelete = null);
            cy += bh + d(8);
        }
        if (critStatus != null && System.currentTimeMillis() - critStatusAt < 6000) {
            for (String l : Glass.wrap(c, critStatus, rw, fs(12), false, 3)) {
                text(c, l, rx, cy, fs(12), false, critStatusWarn ? WARN : OK);
                cy += fs(12) + d(4);
            }
            cy += d(4);
        }
    }

    /** Opens the system's file picker (off the game thread), checks the file and copies it into Cobalmoon's sounds. */
    private void critImport(dev.cobalmoon.core.modules.CritSounds cs, dev.cobalmoon.api.setting.StringSetting target) {
        if (critPicking) return;
        var sounds = dev.cobalmoon.core.modules.CritSounds.sounds();
        if (sounds == null) return;
        critPicking = true;
        dev.cobalmoon.core.compat.Platform.pickAudioFile(Tr.of("cobalmoon.crit.import"), Tr.of("cobalmoon.crit.filter"), picked -> {
            critPicking = false;
            if (picked == null) return; // cancelled
            try {
                String name = sounds.importFile(java.nio.file.Path.of(picked));
                target.set("file:" + name);
                modules.markDirty(cs);
                critSay("cobalmoon.crit.imported", false, name);
            } catch (java.io.IOException | RuntimeException e) {
                critSay("cobalmoon.crit.error", true, e.getMessage());
            }
        });
    }

    // ---- Profiles page --------------------------------------------------------------------------------

    private String cfgSelected, cfgConfirmDelete, cfgConfirmReset, cfgPendingSwitch, cfgStatus;
    private boolean cfgStatusWarn, numText;
    private long cfgStatusAt;
    private dev.cobalmoon.core.configs.Configs.Preview cfgImport;

    /** Selects a profile card on the Profiles page (for tests and links). */
    public void selectProfile(String id) {
        cfgSelected = id;
    }

    private void cfgSay(String key, boolean warn, Object... args) {
        cfgStatus = Tr.of(key, args);
        cfgStatusWarn = warn;
        cfgStatusAt = System.currentTimeMillis();
    }

    /** Runs a profile action, reporting a failure instead of throwing out of the menu. */
    private void cfgDo(String okKey, IoAction a) {
        try {
            a.run();
            if (okKey != null) cfgSay(okKey, false);
        } catch (java.io.IOException | RuntimeException e) {
            CobalmoonClient.LOG.warn("Profile action failed", e);
            cfgSay("cobalmoon.cfg.error", true, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private interface IoAction { void run() throws java.io.IOException; }

    /** A text field for a name or address (Enter saves, Esc cancels). */
    private void cfgNameField(int x, int y, int w, int h, String key, String current, java.util.function.Consumer<String> save) {
        hit(x, y, w, h, () -> {
            commitNumber();
            numKey = key;
            numText = true;
            numBuf.setLength(0);
            numBuf.append(current);
            numRawCommit = save;
            searchFocused = false;
            textFocus = null;
        });
    }

    /** Switches profile, first asking what to do with unsaved changes. */
    private void cfgSwitch(dev.cobalmoon.core.configs.Configs cfgs, String id) {
        if (cfgs.hasChangesNow()) {
            cfgPendingSwitch = id;
            cfgConfirmDelete = null;
            cfgConfirmReset = null;
            return;
        }
        cfgApplyNow(cfgs, id);
    }

    private void cfgApplyNow(dev.cobalmoon.core.configs.Configs cfgs, String id) {
        cfgPendingSwitch = null;
        cfgDo(null, () -> {
            var e = cfgs.apply(id);
            cfgSay("cobalmoon.cfg.applied", false, e.name());
        });
    }

    private void drawConfigsPage(GuiCanvas c, int x, int y, int w, int h) {
        var cfgs = CobalmoonClient.configs();
        if (cfgs == null) return;
        int bh = d(34);
        // the active profile, then the page-wide actions
        var active = cfgs.find(cfgs.activeId());
        boolean changes = cfgs.activeHasChanges();
        String nNew = Tr.of("cobalmoon.cfg.new"), nPaste = Tr.of("cobalmoon.cfg.paste"), nFile = Tr.of("cobalmoon.cfg.import_file");
        int w1 = c.uiWidth(nNew, fs(12), true) + d(30), w2 = c.uiWidth(nPaste, fs(12), true) + d(30), w3 = c.uiWidth(nFile, fs(12), true) + d(30);
        int bx3 = x + w - w3, bx2 = bx3 - d(8) - w2, bx1 = bx2 - d(8) - w1;
        String prevId = cfgs.previousId();
        var prev = cfgs.find(prevId);
        int bx0 = bx1, w0 = 0;
        if (prev != null) {
            String nBack = Tr.of("cobalmoon.cfg.back", prev.name());
            w0 = Math.min(c.uiWidth(nBack, fs(12), true) + d(30), d(220));
            bx0 = bx1 - d(8) - w0;
            Glass.button(c, bx0, y, w0, bh, Glass.ellipsize(c, nBack, w0 - d(14), fs(12), true), false, hover(bx0, y, w0, bh), true, fs(12));
            hit(bx0, y, w0, bh, () -> cfgSwitch(cfgs, prevId));
        }
        String act = Tr.of("cobalmoon.cfg.active_now", active == null ? "-" : active.name());
        int leftW = bx0 - x - d(12);
        int aw = Math.min(c.uiWidth(act, fs(13), true), leftW - (changes ? d(120) : 0));
        text(c, Glass.ellipsize(c, act, Math.max(d(40), aw), fs(13), true), x, y + (bh - fs(13)) / 2, fs(13), true, TEXT);
        if (changes) {
            String u = Tr.of("cobalmoon.cfg.unsaved");
            int cw = c.uiWidth(u, fs(10), true) + d(18), chH = d(22), cx0 = x + Math.max(d(40), aw) + d(10);
            if (cx0 + cw < bx0 - d(6)) {
                RoundRect.fill(c, cx0, y + (bh - chH) / 2, cw, chH, chH / 2, withAlpha(WARN, 0x30));
                RoundRect.ring(c, cx0, y + (bh - chH) / 2, cw, chH, chH / 2, withAlpha(WARN, 0x90));
                c.uiText(u, cx0 + d(9), y + (bh - fs(10)) / 2, fs(10), true, WARN);
            }
        }
        Glass.button(c, bx1, y, w1, bh, nNew, true, hover(bx1, y, w1, bh), true, fs(12));
        hit(bx1, y, w1, bh, () -> cfgDo(null, () -> {
            var e = cfgs.create(Tr.of("cobalmoon.cfg.default_name", cfgs.custom().size() + 1));
            cfgSelected = e.id();
            cfgSay("cobalmoon.cfg.created", false, e.name());
        }));
        Glass.button(c, bx2, y, w2, bh, nPaste, false, hover(bx2, y, w2, bh), true, fs(12));
        hit(bx2, y, w2, bh, () -> {
            try {
                cfgImport = cfgs.preview(Minecraft.getInstance().keyboardHandler.getClipboard());
                cfgConfirmDelete = null;
            } catch (IllegalArgumentException e) {
                cfgImport = null;
                cfgSay("cobalmoon.cfg.bad_code", true, e.getMessage());
            }
        });
        Glass.button(c, bx3, y, w3, bh, nFile, false, hover(bx3, y, w3, bh), true, fs(12));
        hit(bx3, y, w3, bh, () -> dev.cobalmoon.core.compat.Platform.pickFile(Tr.of("cobalmoon.cfg.import_file"), "Cobalmoon profile (.json)", "json", path -> {
            if (path == null) return;
            try {
                cfgImport = cfgs.previewFile(java.nio.file.Path.of(path));
                cfgConfirmDelete = null;
            } catch (IllegalArgumentException e) {
                cfgImport = null;
                cfgSay("cobalmoon.cfg.bad_file", true, e.getMessage());
            }
        }));
        y += bh + d(10);
        h -= bh + d(10);
        if (cfgStatus != null && System.currentTimeMillis() - cfgStatusAt < 6000) {
            text(c, Glass.ellipsize(c, cfgStatus, w, fs(12), false), x, y, fs(12), false, cfgStatusWarn ? WARN : OK);
            y += fs(12) + d(10);
            h -= fs(12) + d(10);
        }

        float off = beginScroll(c, "configs", x - d(4), y, w + d(8), h);
        rx = x;
        rw = w;
        cy = y - Math.round(off);
        int start = cy;
        if (cfgPendingSwitch != null) cfgSwitchCard(c, cfgs);
        if (cfgImport != null) cfgImportCard(c, cfgs);
        // which profile loads when the game starts
        List<String> starts = new ArrayList<>();
        starts.add(dev.cobalmoon.core.configs.Configs.LAST_USED);
        for (var e : cfgs.list()) starts.add(e.id());
        String st = cfgs.startupId();
        var stE = cfgs.find(st);
        enumRow(c, Tr.of("cobalmoon.cfg.startup"), stE == null ? Tr.of("cobalmoon.cfg.startup_last") : stE.name(), dir -> {
            int i = Math.max(0, starts.indexOf(st));
            String next = starts.get(Math.floorMod(i + dir, starts.size()));
            cfgDo(null, () -> cfgs.setStartup(next));
        });
        String activeId = cfgs.activeId();
        // favourites first in each group
        java.util.function.Function<List<dev.cobalmoon.core.configs.Configs.Entry>, List<dev.cobalmoon.core.configs.Configs.Entry>> favFirst = l -> {
            List<dev.cobalmoon.core.configs.Configs.Entry> out = new ArrayList<>();
            for (var e : l) if (cfgs.isFavorite(e.id())) out.add(e);
            for (var e : l) if (!cfgs.isFavorite(e.id())) out.add(e);
            return out;
        };
        section(c, Tr.of("cobalmoon.cfg.section_builtin"));
        for (var e : favFirst.apply(cfgs.builtins())) cfgCard(c, cfgs, e, e.id().equals(activeId), changes);
        section(c, Tr.of("cobalmoon.cfg.section_custom"));
        var own = cfgs.custom();
        if (own.isEmpty()) {
            for (String l : Glass.wrap(c, Tr.of("cobalmoon.cfg.empty"), rw, fs(13), false, 4)) {
                text(c, l, rx, cy, fs(13), false, MUTED);
                cy += fs(13) + d(5);
            }
            cy += d(6);
        }
        for (var e : favFirst.apply(own)) cfgCard(c, cfgs, e, e.id().equals(activeId), changes);
        section(c, Tr.of("cobalmoon.cfg.section_auto"));
        serverRules(c, cfgs);
        cy += d(6);
        endScroll(c, "configs", cy - start, y, h, x + w + d(2));
    }

    private void cfgCard(GuiCanvas c, dev.cobalmoon.core.configs.Configs cfgs, dev.cobalmoon.core.configs.Configs.Entry e,
                         boolean active, boolean changes) {
        boolean sel = e.id().equals(cfgSelected);
        boolean builtin = e.builtin();
        int pad = d(14), lineH = fs(15) + d(6) + fs(11), ah = d(34), g = d(6);
        int actionsH = sel ? (ah + d(10)) * 2 : 0;
        boolean confirmDel = sel && e.id().equals(cfgConfirmDelete), confirmReset = sel && e.id().equals(cfgConfirmReset);
        int confirmH = confirmDel || confirmReset ? ah + fs(12) * 2 + d(20) : 0;
        int h = pad * 2 + lineH + actionsH + confirmH;
        boolean hov = hover(rx, cy, rw, h);
        if (!measuring) {
            RoundRect.fill(c, rx, cy, rw, h, d(12), sel ? 0x332D55E0 : hov ? 0x1EA9C1FF : 0x12A9C1FF);
            RoundRect.ring(c, rx, cy, rw, h, d(12), active ? withAlpha(OK, 0xA0) : sel ? BORDER_STRONG : BORDER);
        }
        if (!sel) hit(rx, cy, rw, h, () -> { cfgSelected = e.id(); cfgConfirmDelete = null; cfgConfirmReset = null; });
        int x = rx + pad, y = cy + pad;
        // chips on the right: active, unsaved changes, favourite, loads at start, other version
        int chipX = rx + rw - pad;
        List<String[]> chips = new ArrayList<>();
        if (active) chips.add(new String[]{Tr.of("cobalmoon.cfg.active"), "ok"});
        if (active && changes) chips.add(new String[]{Tr.of("cobalmoon.cfg.unsaved"), "warn"});
        if (cfgs.isFavorite(e.id())) chips.add(new String[]{Tr.of("cobalmoon.cfg.favorite_chip"), "sky"});
        if (e.id().equals(cfgs.startupId())) chips.add(new String[]{Tr.of("cobalmoon.cfg.startup_chip"), "sky"});
        if (e.stored() && (!e.mc().equals(cfgs.mcVersion()) || !e.loader().equalsIgnoreCase(cfgs.loader()))) chips.add(new String[]{Tr.of("cobalmoon.cfg.other_version"), "warn"});
        int chH = d(22);
        for (String[] ch : chips) {
            int cw = c.uiWidth(ch[0], fs(10), true) + d(18);
            if (chipX - cw < x + d(80)) break;
            chipX -= cw;
            if (!measuring) {
                int col = ch[1].equals("ok") ? OK : ch[1].equals("sky") ? SKY : WARN;
                RoundRect.fill(c, chipX, y, cw, chH, chH / 2, withAlpha(col, 0x30));
                RoundRect.ring(c, chipX, y, cw, chH, chH / 2, withAlpha(col, 0x90));
                c.uiText(ch[0], chipX + d(9), y + (chH - fs(10)) / 2, fs(10), true, col);
            }
            chipX -= d(6);
        }
        String key = "cfg.rename." + e.id();
        boolean renaming = key.equals(numKey);
        int nameW = chipX - x - d(8);
        if (renaming) {
            if (!measuring) {
                RoundRect.fill(c, x - d(6), y - d(4), nameW, fs(15) + d(8), d(7), FIELD);
                RoundRect.ring(c, x - d(6), y - d(4), nameW, fs(15) + d(8), d(7), COBALT_SOFT);
            }
            String shown = numBuf + ((System.currentTimeMillis() / 530) % 2 == 0 ? "|" : "");
            text(c, Glass.ellipsize(c, shown, nameW - d(8), fs(15), true), x, y, fs(15), true, TEXT);
        } else {
            text(c, Glass.ellipsize(c, e.name(), nameW, fs(15), true), x, y, fs(15), true, TEXT);
        }
        String meta;
        var tpl = dev.cobalmoon.core.configs.ProfileTemplates.ofProfile(e.id());
        if (e.isDefault()) {
            meta = Tr.of("cobalmoon.cfg.default_meta");
        } else if (tpl != null && !e.stored()) {
            List<String> names = new ArrayList<>();
            for (String m : tpl.modules()) names.add(Tr.of("cobalmoon.module." + m));
            meta = Tr.of("cobalmoon.cfg.template_meta", String.join(", ", names));
        } else {
            meta = Tr.of("cobalmoon.cfg.saved", dev.cobalmoon.core.configs.Configs.date(e.saved(), Locale.getDefault()))
                    + "  ·  " + Tr.of("cobalmoon.cfg.version", e.mc(), e.loader());
            if (tpl != null) meta += "  ·  " + Tr.of("cobalmoon.cfg.own_copy");
        }
        text(c, Glass.ellipsize(c, meta, rw - pad * 2, fs(11), false), x, y + fs(15) + d(6), fs(11), false, FAINT);
        if (sel) {
            int ay = y + lineH + d(10);
            boolean fav = cfgs.isFavorite(e.id());
            // first row: use it, keep it
            List<String> l1 = new ArrayList<>(List.of(Tr.of(active ? "cobalmoon.cfg.reapply" : "cobalmoon.cfg.apply")));
            List<Runnable> a1 = new ArrayList<>();
            a1.add(() -> cfgSwitch(cfgs, e.id()));
            if (active) {
                l1.add(Tr.of("cobalmoon.cfg.save"));
                a1.add(() -> cfgDo(null, () -> { cfgs.saveCurrent(e.id()); cfgSay("cobalmoon.cfg.saved_now", false, e.name()); }));
            }
            l1.add(Tr.of("cobalmoon.cfg.rename"));
            a1.add(null); // the name field
            l1.add(Tr.of("cobalmoon.cfg.duplicate"));
            a1.add(() -> cfgDo(null, () -> { var copy = cfgs.duplicate(e.id(), Tr.of("cobalmoon.cfg.copy")); cfgSelected = copy.id(); cfgSay("cobalmoon.cfg.duplicated", false, copy.name()); }));
            l1.add(Tr.of(fav ? "cobalmoon.cfg.unfavorite" : "cobalmoon.cfg.favorite"));
            a1.add(() -> cfgDo(null, () -> cfgs.toggleFavorite(e.id())));
            int bw = (rw - pad * 2 - g * (l1.size() - 1)) / l1.size();
            for (int i = 0; i < l1.size(); i++) {
                int bx = x + i * (bw + g);
                if (!measuring) Glass.button(c, bx, ay, bw, ah, Glass.ellipsize(c, l1.get(i), bw - d(8), fs(11), true), i == 0, hover(bx, ay, bw, ah), true, fs(11));
                if (a1.get(i) != null) hit(bx, ay, bw, ah, a1.get(i));
                else cfgNameField(bx, ay, bw, ah, key, e.name(), name -> cfgDo(null, () -> { cfgs.rename(e.id(), name); cfgSay("cobalmoon.cfg.renamed", false, name); }));
            }
            // second row: reset, share, delete
            ay += ah + d(10);
            boolean canReset = cfgs.canReset(e.id());
            String[] l2 = {Tr.of("cobalmoon.cfg.reset"), Tr.of("cobalmoon.cfg.export"), Tr.of("cobalmoon.cfg.export_file"),
                    Tr.of(builtin ? "cobalmoon.cfg.protected" : "cobalmoon.cfg.delete")};
            boolean[] enabled = {canReset, true, true, !builtin};
            int bw2 = (rw - pad * 2 - g * (l2.length - 1)) / l2.length;
            for (int i = 0; i < l2.length; i++) {
                int bx = x + i * (bw2 + g);
                if (!measuring) {
                    if (enabled[i]) {
                        Glass.button(c, bx, ay, bw2, ah, Glass.ellipsize(c, l2[i], bw2 - d(8), fs(11), true), false, hover(bx, ay, bw2, ah), true, fs(11));
                    } else {
                        RoundRect.fill(c, bx, ay, bw2, ah, d(8), 0x10FFFFFF);
                        RoundRect.ring(c, bx, ay, bw2, ah, d(8), BORDER);
                        String lb = Glass.ellipsize(c, l2[i], bw2 - d(8), fs(11), true);
                        c.uiText(lb, bx + (bw2 - c.uiWidth(lb, fs(11), true)) / 2, ay + (ah - fs(11)) / 2, fs(11), true, FAINT);
                    }
                }
                if (!enabled[i]) continue;
                int idx = i;
                hit(bx, ay, bw2, ah, () -> {
                    switch (idx) {
                        case 0 -> { cfgConfirmReset = e.id(); cfgConfirmDelete = null; }
                        case 1 -> cfgDo(null, () -> { Minecraft.getInstance().keyboardHandler.setClipboard(cfgs.export(e.id())); cfgSay("cobalmoon.cfg.exported", false, e.name()); });
                        case 2 -> cfgDo(null, () -> {
                            var f = cfgs.exportFile(e.id());
                            cfgSay("cobalmoon.cfg.exported_file", false, f.getFileName().toString());
                            dev.cobalmoon.core.compat.Platform.openFolder(f.getParent());
                        });
                        case 3 -> { cfgConfirmDelete = e.id(); cfgConfirmReset = null; }
                        default -> { }
                    }
                });
            }
            if (confirmDel || confirmReset) {
                int qy = ay + ah + d(10);
                String q = confirmDel ? Tr.of("cobalmoon.cfg.confirm_delete", e.name()) : Tr.of("cobalmoon.cfg.confirm_reset", e.name());
                int ly = qy;
                for (String l : Glass.wrap(c, q, rw - pad * 2, fs(12), false, 2)) {
                    text(c, l, x, ly, fs(12), false, WARN);
                    ly += fs(12) + d(4);
                }
                int by = qy + fs(12) * 2 + d(10), half = (rw - pad * 2 - g) / 2;
                String yes = Tr.of(confirmDel ? "cobalmoon.cfg.delete_yes" : "cobalmoon.cfg.reset_yes");
                if (!measuring) {
                    Glass.button(c, x, by, half, ah, yes, false, hover(x, by, half, ah), true, fs(12));
                    Glass.button(c, x + half + g, by, half, ah, Tr.of("cobalmoon.cfg.cancel"), true, hover(x + half + g, by, half, ah), true, fs(12));
                }
                if (confirmDel) {
                    hit(x, by, half, ah, () -> cfgDo(null, () -> { cfgs.delete(e.id()); cfgConfirmDelete = null; cfgSelected = null; cfgSay("cobalmoon.cfg.deleted", false, e.name()); soundPositive = false; }));
                } else {
                    hit(x, by, half, ah, () -> cfgDo(null, () -> { cfgs.reset(e.id()); cfgConfirmReset = null; cfgSay("cobalmoon.cfg.reset_done", false, e.name()); soundPositive = false; }));
                }
                hit(x + half + g, by, half, ah, () -> { cfgConfirmDelete = null; cfgConfirmReset = null; });
            }
        }
        cy += h + d(8);
    }

    /** Switching with unsaved changes: save them first, drop them, or stay. */
    private void cfgSwitchCard(GuiCanvas c, dev.cobalmoon.core.configs.Configs cfgs) {
        var target = cfgs.find(cfgPendingSwitch);
        var active = cfgs.find(cfgs.activeId());
        if (target == null || active == null) {
            cfgPendingSwitch = null;
            return;
        }
        boolean same = target.id().equals(active.id());
        int pad = d(14), ah = d(34), g = d(6);
        List<String> lines = Glass.wrap(c, Tr.of(same ? "cobalmoon.cfg.switch_revert" : "cobalmoon.cfg.switch_body", active.name(), target.name()),
                rw - pad * 2, fs(12), false, 4);
        int h = pad * 2 + fs(15) + d(10) + lines.size() * (fs(12) + d(5)) + d(10) + ah;
        if (!measuring) {
            RoundRect.fill(c, rx, cy, rw, h, d(12), withAlpha(WARN, 0x18));
            RoundRect.ring(c, rx, cy, rw, h, d(12), withAlpha(WARN, 0xA0));
        }
        int x = rx + pad, y = cy + pad;
        text(c, Glass.ellipsize(c, Tr.of("cobalmoon.cfg.switch_title", active.name()), rw - pad * 2, fs(15), true), x, y, fs(15), true, TEXT);
        y += fs(15) + d(10);
        for (String l : lines) {
            text(c, l, x, y, fs(12), false, MUTED);
            y += fs(12) + d(5);
        }
        y += d(10);
        String[] labels = same ? new String[]{Tr.of("cobalmoon.cfg.switch_discard_only"), Tr.of("cobalmoon.cfg.cancel")}
                : new String[]{Tr.of("cobalmoon.cfg.switch_save"), Tr.of("cobalmoon.cfg.switch_discard"), Tr.of("cobalmoon.cfg.cancel")};
        int bw = (rw - pad * 2 - g * (labels.length - 1)) / labels.length;
        for (int i = 0; i < labels.length; i++) {
            int bx = x + i * (bw + g);
            if (!measuring) Glass.button(c, bx, y, bw, ah, Glass.ellipsize(c, labels[i], bw - d(8), fs(12), true), i == 0 && !same, hover(bx, y, bw, ah), true, fs(12));
        }
        String to = target.id();
        if (same) {
            hit(x, y, bw, ah, () -> cfgApplyNow(cfgs, to));
            hit(x + bw + g, y, bw, ah, () -> cfgPendingSwitch = null);
        } else {
            hit(x, y, bw, ah, () -> cfgDo(null, () -> { cfgs.saveCurrent(active.id()); cfgApplyNow(cfgs, to); }));
            hit(x + bw + g, y, bw, ah, () -> cfgApplyNow(cfgs, to));
            hit(x + 2 * (bw + g), y, bw, ah, () -> cfgPendingSwitch = null);
        }
        cy += h + d(10);
    }

    /** Automatic switching by server address: off by default; your own rules, edited here. */
    private void serverRules(GuiCanvas c, dev.cobalmoon.core.configs.Configs cfgs) {
        var sp = modules.get("server_profiles").orElse(null);
        if (!(sp instanceof dev.cobalmoon.core.modules.ServerProfilesModule prof)) return;
        infoRow(c, Tr.of("cobalmoon.cfg.auto_info"), MUTED);
        settingRow(c, prof.autoSwitch(), prof);
        if (!prof.autoSwitch().get()) return;
        settingRow(c, prof.multipleMatches(), prof);
        settingRow(c, prof.restoreOnLeave(), prof);
        var rules = prof.rules();
        List<String> ids = new ArrayList<>();
        for (var e : cfgs.list()) ids.add(e.id());
        if (rules.isEmpty()) infoRow(c, Tr.of("cobalmoon.cfg.rules_empty"), FAINT);
        int rh = d(34), g = d(6);
        for (int i = 0; i < rules.size(); i++) {
            var r = rules.get(i);
            int idx = i;
            cy += d(4);
            int delW = c.uiWidth(Tr.of("cobalmoon.cfg.rule_delete"), fs(11), true) + d(24);
            int profW = Math.min(d(220), (rw - delW - g * 2) / 2);
            int patW = rw - delW - profW - g * 2;
            // the address pattern (click to edit)
            String key = "rule.pattern." + i;
            boolean editing = key.equals(numKey);
            if (!measuring) {
                RoundRect.fill(c, rx, cy, patW, rh, d(8), FIELD);
                RoundRect.ring(c, rx, cy, patW, rh, d(8), editing ? COBALT_SOFT : hover(rx, cy, patW, rh) ? BORDER_STRONG : BORDER);
            }
            String shown = editing ? numBuf + ((System.currentTimeMillis() / 530) % 2 == 0 ? "|" : "") : r.pattern();
            boolean hint = !editing && shown.isEmpty();
            text(c, Glass.ellipsize(c, hint ? Tr.of("cobalmoon.cfg.rule_hint") : shown, patW - d(20), fs(12), false), rx + d(10),
                    cy + (rh - fs(12)) / 2, fs(12), false, hint ? FAINT : TEXT);
            cfgNameField(rx, cy, patW, rh, key, r.pattern(), v -> prof.setRule(idx, new dev.cobalmoon.core.modules.ServerProfilesModule.Rule(v, r.profile())));
            // its profile (‹ ›)
            int px = rx + patW + g;
            var pe = cfgs.find(r.profile());
            String pn = pe == null ? Tr.of("cobalmoon.cfg.rule_missing") : pe.name();
            boolean lh = hover(px, cy, profW / 2, rh), rhv = hover(px + profW / 2, cy, profW - profW / 2, rh);
            if (!measuring) {
                RoundRect.fill(c, px, cy, profW, rh, d(8), FIELD);
                RoundRect.ring(c, px, cy, profW, rh, d(8), lh || rhv ? BORDER_STRONG : BORDER);
                int a = fs(14);
                c.uiText("‹", px + d(10), cy + (rh - a) / 2 - d(1), a, true, lh ? SKY : MUTED);
                int arw = c.uiWidth("›", a, true);
                c.uiText("›", px + profW - d(10) - arw, cy + (rh - a) / 2 - d(1), a, true, rhv ? SKY : MUTED);
                String v = Glass.ellipsize(c, pn, profW - d(48), fs(12), true);
                c.uiText(v, px + (profW - c.uiWidth(v, fs(12), true)) / 2, cy + (rh - fs(12)) / 2, fs(12), true, pe == null ? WARN : TEXT);
            }
            java.util.function.IntConsumer cycle = dir -> {
                int at = Math.max(0, ids.indexOf(r.profile()));
                prof.setRule(idx, new dev.cobalmoon.core.modules.ServerProfilesModule.Rule(r.pattern(), ids.get(Math.floorMod(at + dir, ids.size()))));
            };
            hit(px, cy, profW / 2, rh, () -> cycle.accept(-1));
            hit(px + profW / 2, cy, profW - profW / 2, rh, () -> cycle.accept(1));
            int dx = px + profW + g;
            if (!measuring) Glass.button(c, dx, cy, delW, rh, Tr.of("cobalmoon.cfg.rule_delete"), false, hover(dx, cy, delW, rh), true, fs(11));
            hit(dx, cy, delW, rh, () -> { prof.removeRule(idx); soundPositive = false; });
            cy += rh + d(4);
        }
        String host = prof.currentHost();
        buttonPair(c, Tr.of("cobalmoon.cfg.add_rule"), false, () -> prof.addRule("", cfgs.activeId()),
                host == null ? Tr.of("cobalmoon.cfg.add_current_none") : Tr.of("cobalmoon.cfg.add_current", host), false, () -> {
                    if (host == null) cfgSay("cobalmoon.profiles.no_server", true);
                    else prof.addRule(host, cfgs.activeId());
                });
    }

    /** What a pasted code or a chosen file would do, before anything changes: then save it as a new profile, or cancel. */
    private void cfgImportCard(GuiCanvas c, dev.cobalmoon.core.configs.Configs cfgs) {
        var p = cfgImport;
        int pad = d(14);
        List<String> lines = new ArrayList<>();
        lines.add(Tr.of("cobalmoon.cfg.import_what", p.modules().size()));
        if (p.otherVersion()) lines.add(Tr.of("cobalmoon.cfg.import_version", p.mc(), p.loader(), cfgs.mcVersion(), cfgs.loader()));
        if (!p.unknownModules().isEmpty()) lines.add(Tr.of("cobalmoon.cfg.import_unknown", String.join(", ", p.unknownModules())));
        if (p.unknownSettings() > 0) lines.add(Tr.of("cobalmoon.cfg.import_unknown_settings", p.unknownSettings()));
        if (p.defaultedSettings() > 0) lines.add(Tr.of("cobalmoon.cfg.import_defaults", p.defaultedSettings()));
        lines.add(Tr.of("cobalmoon.cfg.import_safe"));
        List<String> wrapped = new ArrayList<>();
        for (String l : lines) wrapped.addAll(Glass.wrap(c, l, rw - pad * 2, fs(12), false, 4));
        int h = pad * 2 + fs(15) + d(10) + wrapped.size() * (fs(12) + d(5)) + d(10) + d(34);
        if (!measuring) {
            RoundRect.fill(c, rx, cy, rw, h, d(12), 0x332D55E0);
            RoundRect.ring(c, rx, cy, rw, h, d(12), withAlpha(COBALT, 0xC0));
        }
        int x = rx + pad, y = cy + pad;
        text(c, Glass.ellipsize(c, Tr.of("cobalmoon.cfg.import_title", p.name()), rw - pad * 2, fs(15), true), x, y, fs(15), true, TEXT);
        y += fs(15) + d(10);
        for (String l : wrapped) {
            boolean warn = p.otherVersion() && l.equals(wrapped.get(Math.min(1, wrapped.size() - 1)));
            text(c, l, x, y, fs(12), false, warn ? WARN : MUTED);
            y += fs(12) + d(5);
        }
        y += d(10);
        int half = (rw - pad * 2 - d(6)) / 2, ah = d(34);
        if (!measuring) {
            Glass.button(c, x, y, half, ah, Tr.of("cobalmoon.cfg.import_save"), true, hover(x, y, half, ah), true, fs(12));
            Glass.button(c, x + half + d(6), y, half, ah, Tr.of("cobalmoon.cfg.cancel"), false, hover(x + half + d(6), y, half, ah), true, fs(12));
        }
        hit(x, y, half, ah, () -> cfgDo(null, () -> {
            var e = cfgs.importAsNew(p);
            cfgImport = null;
            cfgSelected = e.id();
            cfgSay("cobalmoon.cfg.imported", false, e.name());
        }));
        hit(x + half + d(6), y, half, ah, () -> cfgImport = null);
        cy += h + d(10);
    }

    // ---- Scoreboard editor --------------------------------------------------------------------------

    private int sbDragX, sbDragY, sbStartX, sbStartY;

    /** A small screen to drag the scoreboard around, then the colours (custom ones only when switched on). */
    private void scoreboardEditor(GuiCanvas c, dev.cobalmoon.core.modules.ScoreboardModule sb) {
        section(c, Tr.of("cobalmoon.sb.position"));
        var el = sb.hudElements().get(0);
        HudLayout l = el.layout();
        int sw = Math.max(1, c.screenWidth()), sh = Math.max(1, c.screenHeight());
        int boxW = rw, boxH = Math.min(d(200), Math.round(rw * sh / (float) sw));
        if (boxH < Math.round(rw * sh / (float) sw)) boxW = Math.round(boxH * sw / (float) sh);
        int bx = rx + (rw - boxW) / 2, by = cy;
        float f = boxW / (float) sw;
        if (!measuring) {
            RoundRect.fill(c, bx, by, boxW, boxH, d(8), 0xE6070C1C);
            c.fill(bx + boxW / 2, by + d(6), bx + boxW / 2 + 1, by + boxH - d(6), 0x14A9C1FF);
            c.fill(bx + d(6), by + boxH / 2, bx + boxW - d(6), by + boxH / 2 + 1, 0x14A9C1FF);
            c.clip(bx + 1, by + 1, bx + boxW - 1, by + boxH - 1);
            c.push(bx, by, f);
            try {
                HudRenderer.render(el, c, true, t -> CobalmoonClient.LOG.warn("Scoreboard preview failed", t));
            } finally {
                c.pop();
                c.endClip();
            }
            Bounds b = HudRenderer.bounds(el, c, true);
            RoundRect.ring(c, bx + Math.round(b.x() * f) - 1, by + Math.round(b.y() * f) - 1,
                    Math.round(b.w() * f) + 2, Math.round(b.h() * f) + 2, d(4), withAlpha(COBALT, 0xA0));
            RoundRect.ring(c, bx, by, boxW, boxH, d(8), BORDER_STRONG);
        }
        paintArea(bx, by, boxW, boxH, new Paint() {
            @Override public void down(double x, double y, boolean erase) {
                sbDragX = (int) x;
                sbDragY = (int) y;
                sbStartX = l.offsetX;
                sbStartY = l.offsetY;
            }

            @Override public void drag(double x, double y) {
                // screen movement, in GUI units, turned into the anchor's offset direction
                int dx = Math.round((float) ((x - sbDragX) / f)), dy = Math.round((float) ((y - sbDragY) / f));
                int dirX = l.anchor == dev.cobalmoon.api.hud.Anchor.TOP_RIGHT || l.anchor == dev.cobalmoon.api.hud.Anchor.CENTER_RIGHT
                        || l.anchor == dev.cobalmoon.api.hud.Anchor.BOTTOM_RIGHT ? -1 : 1;
                int dirY = l.anchor == dev.cobalmoon.api.hud.Anchor.BOTTOM_LEFT || l.anchor == dev.cobalmoon.api.hud.Anchor.BOTTOM_CENTER
                        || l.anchor == dev.cobalmoon.api.hud.Anchor.BOTTOM_RIGHT ? -1 : 1;
                l.offsetX = sbStartX + dirX * dx;
                l.offsetY = sbStartY + dirY * dy;
            }

            @Override public void up() { modules.markDirty(sb); }
        });
        cy += boxH + d(6);
        text(c, Glass.ellipsize(c, Tr.of("cobalmoon.sb.drag_hint"), rw, fs(11), false), rx, cy, fs(11), false, FAINT);
        cy += fs(11) + d(8);
        if (sb.background()) {
            section(c, Tr.of("cobalmoon.sb.background_color"));
            paletteRow(c, sb.backgroundColorSetting(), "sb.bg.hex");
        }
        if (sb.customAccent()) {
            section(c, Tr.of("cobalmoon.sb.accent"));
            paletteRow(c, sb.accentSetting(), "sb.accent.hex");
        }
        if (sb.customText()) {
            section(c, Tr.of("cobalmoon.sb.text_color"));
            paletteRow(c, sb.textColorSetting(), "sb.text.hex");
        }
    }

    // ---- Motion Blur editor -------------------------------------------------------------------------

    /** Notice with shader packs, a moving preview of the trail, the strength (slider and number) and reset. */
    private void motionBlurEditor(GuiCanvas c, dev.cobalmoon.core.modules.MotionBlur mb) {
        if (dev.cobalmoon.core.modules.MotionBlur.blockedByShaders()) {
            List<String> lines = Glass.wrap(c, Tr.of("cobalmoon.blur.shaders"), rw - d(24), fs(12), false, 5);
            int nh = d(12) * 2 + lines.size() * (fs(12) + d(4));
            if (!measuring) {
                RoundRect.fill(c, rx, cy, rw, nh, d(10), 0x26FFC86B);
                RoundRect.ring(c, rx, cy, rw, nh, d(10), withAlpha(WARN, 0x66));
            }
            int ly = cy + d(12);
            for (String l : lines) {
                text(c, l, rx + d(12), ly, fs(12), false, WARN);
                ly += fs(12) + d(4);
            }
            cy += nh + d(10);
        }
        section(c, Tr.of("cobalmoon.menu.preview"));
        int bh = d(90);
        if (!measuring) motionBlurPreview(c, rx, cy, rw, bh, mb);
        cy += bh + d(8);
        double s = mb.isEnabled() ? mb.percent() / 100.0 : 0;
        String what = Tr.of("cobalmoon.blur.level." + mb.describe());
        String desc = s <= 0 ? Tr.of("cobalmoon.blur.desc_off")
                : Tr.of("cobalmoon.blur.desc", what, Math.round(dev.cobalmoon.core.modules.MotionBlur.trailMs(s)));
        for (String l : Glass.wrap(c, desc, rw, fs(11), false, 3)) {
            text(c, l, rx, cy, fs(11), false, MUTED);
            cy += fs(11) + d(4);
        }
        cy += d(6);
        section(c, Tr.of("cobalmoon.blur.strength"));
        numRow(c, null, Tr.of("cobalmoon.blur.strength_pct"), (float) mb.percent(), 0f, 100f, 100f, 1f, 0,
                v -> { mb.setPercent(v); modules.markDirty(mb); }, "blur.strength");
        buttonRow(c, Tr.of("cobalmoon.blur.reset"), false, () -> { mb.setPercent(35); modules.markDirty(mb); });
    }

    /** A bright block sweeping across, with the trail the chosen strength leaves at 60 frames a second. */
    private void motionBlurPreview(GuiCanvas c, int x, int y, int w, int h, dev.cobalmoon.core.modules.MotionBlur mb) {
        RoundRect.gradient(c, x, y, w, h, d(10), 0xE6142046, 0xE6070C1C);
        RoundRect.ring(c, x, y, w, h, d(10), BORDER);
        int bs = d(26), travel = w - bs - d(32);
        double strength = mb.isEnabled() ? mb.percent() / 100.0 : 0;
        float keep = dev.cobalmoon.core.modules.MotionBlur.keep(strength, 1 / 60.0);
        long ms = System.currentTimeMillis();
        c.clip(x + 1, y + 1, x + w - 1, y + h - 1);
        // older frames first, each faded by how much of it is still kept
        int ghosts = keep <= 0 ? 0 : Math.min(40, (int) Math.ceil(Math.log(0.02) / Math.log(keep)));
        for (int i = ghosts; i >= 0; i--) {
            double t = ((ms - i * 1000.0 / 60) % 1600) / 1600.0;
            double pos = 0.5 - 0.5 * Math.cos(t * Math.PI * 2); // back and forth
            float a = i == 0 ? 1f : (float) (Math.pow(keep, i) * (1 - keep));
            int alpha = Math.round(Math.max(0f, Math.min(1f, i == 0 ? 1f : a * 1.6f)) * 255);
            if (alpha <= 3) continue;
            int bx = x + d(16) + (int) Math.round(pos * travel), by = y + (h - bs) / 2;
            RoundRect.fill(c, bx, by, bs, bs, d(6), (alpha << 24) | 0x9DB6FF);
        }
        c.endClip();
    }

    // ---- Item Physics editor ------------------------------------------------------------------------

    private net.minecraft.world.item.ItemStack itemPhysicsSample;

    /** A side view: an item drops (spinning at the chosen speed), lands, settles and rests, then again. */
    private void itemPhysicsEditor(GuiCanvas c, dev.cobalmoon.core.modules.ItemPhysics ip) {
        section(c, Tr.of("cobalmoon.menu.preview"));
        int bh = d(150);
        if (!measuring) itemPhysicsPreview(c, rx, cy, rw, bh, ip);
        cy += bh + d(10);
    }

    private void itemPhysicsPreview(GuiCanvas c, int x, int y, int w, int h, dev.cobalmoon.core.modules.ItemPhysics ip) {
        RoundRect.gradient(c, x, y, w, h, d(10), 0xE6142046, 0xE6070C1C);
        RoundRect.ring(c, x, y, w, h, d(10), BORDER);
        int ground = y + h - d(28);
        c.fill(x + d(12), ground, x + w - d(12), ground + Math.max(1, d(2)), 0x8052E0D0);
        if (itemPhysicsSample == null) itemPhysicsSample = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD);
        var p = ip.previewPose(System.currentTimeMillis());
        int size = d(44);
        float cx = x + w / 2f, top = y + d(16) + size / 2f, rest = ground - size * 0.18f;
        float iy = top + (rest - top) * p.drop();
        if (c.canDrawTextures()) {
            c.pushRotated(cx, iy, size / 16f, p.angle());
            try {
                c.item(itemPhysicsSample, -8, -8);
            } finally {
                c.pop();
            }
        }
        String label = Tr.of(p.drop() < 1f ? "cobalmoon.itemphys.preview_air" : "cobalmoon.itemphys.preview_ground");
        if (!ip.isEnabled()) label = Tr.of("cobalmoon.menu.preview_off");
        int lw = Math.min(w - d(20), c.uiWidth(label, fs(11), false));
        c.uiText(Glass.ellipsize(c, label, w - d(20), fs(11), false), x + (w - lw) / 2, ground + d(8), fs(11), false, MUTED);
    }

    // ---- FreeLook editor ----------------------------------------------------------------------------

    private boolean bindingFreeLook;

    /** Status, the key (press to assign, with a reset to Left Alt) and a warning when another binding shares it. */
    private void freeLookEditor(GuiCanvas c, dev.cobalmoon.core.modules.FreeLook fl) {
        section(c, Tr.of("cobalmoon.freelook.status_title"));
        boolean live = dev.cobalmoon.core.modules.FreeLook.overridesCamera();
        String status = Tr.of(!fl.isEnabled() ? "cobalmoon.freelook.status_off" : live ? "cobalmoon.freelook.status_live" : "cobalmoon.freelook.status_ready");
        int sh = d(34);
        if (!measuring) {
            RoundRect.fill(c, rx, cy, rw, sh, d(9), live ? 0x334ADE9B : 0x14A9C1FF);
            RoundRect.ring(c, rx, cy, rw, sh, d(9), live ? 0x804ADE9B : BORDER);
            int dot = d(8);
            RoundRect.fill(c, rx + d(12), cy + (sh - dot) / 2, dot, dot, dot / 2, !fl.isEnabled() ? 0xFF55607A : live ? 0xFF4ADE9B : 0xFF5B86FF);
        }
        text(c, Glass.ellipsize(c, status, rw - d(40), fs(12), false), rx + d(28), cy + (sh - fs(12)) / 2, fs(12), false, TEXT);
        cy += sh + d(10);

        section(c, Tr.of("cobalmoon.freelook.key_title"));
        var key = fl.key();
        String keyName = bindingFreeLook ? Tr.of("cobalmoon.freelook.press_key")
                : key == null ? "-" : key.getTranslatedKeyMessage().getString();
        int h = d(34), bw = Math.min(d(150), rw / 2);
        text(c, Glass.ellipsize(c, Tr.of("cobalmoon.freelook.key"), rw - bw - d(10), fs(13), false), rx, cy + (h - fs(13)) / 2, fs(13), false, TEXT);
        int bx = rx + rw - bw;
        if (!measuring) Glass.button(c, bx, cy, bw, h, Glass.ellipsize(c, keyName, bw - d(12), fs(12), true), bindingFreeLook, hover(bx, cy, bw, h), true, fs(12));
        hit(bx, cy, bw, h, () -> { commitNumber(); bindingFreeLook = !bindingFreeLook; });
        cy += h + d(8);
        buttonRow(c, Tr.of("cobalmoon.freelook.key_reset"), false, () -> { bindingFreeLook = false; fl.resetKey(); });
        java.util.List<String> conflicts = fl.conflicts();
        if (!conflicts.isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (String n : conflicts) {
                if (!names.isEmpty()) names.append(", ");
                names.append(Tr.of(n));
            }
            List<String> lines = Glass.wrap(c, Tr.of("cobalmoon.freelook.conflict", names), rw - d(24), fs(12), false, 5);
            int nh = d(12) * 2 + lines.size() * (fs(12) + d(4));
            if (!measuring) {
                RoundRect.fill(c, rx, cy, rw, nh, d(10), 0x26FFC86B);
                RoundRect.ring(c, rx, cy, rw, nh, d(10), withAlpha(WARN, 0x66));
            }
            int ly = cy + d(12);
            for (String l : lines) {
                text(c, l, rx + d(12), ly, fs(12), false, WARN);
                ly += fs(12) + d(4);
            }
            cy += nh + d(10);
        }
    }

    // ---- Replay Mod editor ----------------------------------------------------------------------------

    private boolean ffmpegConfirm;

    /** FFmpeg (status, download with confirmation), recording status, keys, folder, reset and what is captured. */
    private void replayEditor(GuiCanvas c, dev.cobalmoon.core.modules.ReplayModule rm) {
        var ff = rm.ffmpeg();
        section(c, Tr.of("cobalmoon.replay.ffmpeg_title"));
        String status = switch (ff.state()) {
            case READY -> Tr.of("cobalmoon.replay.ffmpeg_ready", ff.encoder());
            case DOWNLOADING -> Tr.of("cobalmoon.replay.ffmpeg_downloading", Math.round(ff.progress() * 100),
                    ff.downloadSize() > 0 ? Math.round(ff.downloadSize() / 1048576.0) : 0);
            case FAILED -> Tr.of("cobalmoon.replay.ffmpeg_failed", ff.error());
            case UNSUPPORTED_OS -> Tr.of("cobalmoon.replay.ffmpeg_os");
            case MISSING -> Tr.of("cobalmoon.replay.ffmpeg_missing");
        };
        noteBox(c, status, ff.state() == dev.cobalmoon.core.replay.Ffmpeg.State.READY ? 0xFF4ADE9B
                : ff.state() == dev.cobalmoon.core.replay.Ffmpeg.State.DOWNLOADING ? SKY : WARN);
        if (ff.state() == dev.cobalmoon.core.replay.Ffmpeg.State.MISSING || ff.state() == dev.cobalmoon.core.replay.Ffmpeg.State.FAILED) {
            buttonRow(c, Tr.of(ffmpegConfirm ? "cobalmoon.replay.ffmpeg_confirm" : "cobalmoon.replay.ffmpeg_download"), true, () -> {
                if (!ffmpegConfirm) {
                    ffmpegConfirm = true;
                    return;
                }
                ffmpegConfirm = false;
                Thread t = new Thread(() -> ff.download(rm.ffmpegPathSetting().get()), "Cobalmoon FFmpeg download");
                t.setDaemon(true);
                t.start();
            });
            infoRow(c, Tr.of("cobalmoon.replay.ffmpeg_what"), FAINT);
            buttonRow(c, Tr.of("cobalmoon.replay.ffmpeg_recheck"), false, () -> {
                Thread t = new Thread(() -> ff.locate(rm.ffmpegPathSetting().get()), "Cobalmoon FFmpeg check");
                t.setDaemon(true);
                t.start();
            });
        }

        section(c, Tr.of("cobalmoon.replay.status_title"));
        var full = rm.fullRecorder();
        var ring = rm.ringRecorder();
        infoRow(c, full == null ? Tr.of("cobalmoon.replay.status_no_rec")
                : Tr.of("cobalmoon.replay.status_rec", Math.round(full.seconds()), full.dropped()), TEXT);
        infoRow(c, ring == null ? Tr.of("cobalmoon.replay.status_no_buffer")
                : Tr.of("cobalmoon.replay.status_buffer", Math.round(Math.min(ring.seconds(), 9999)),
                        String.format(Locale.ROOT, "%.1f", ring.bufferBytes() / 1048576.0)), TEXT);
        if (rm.struggling()) noteBox(c, Tr.of("cobalmoon.replay.slow"), WARN);
        if (!rm.lastSaved().isEmpty()) infoRow(c, Tr.of("cobalmoon.replay.last_saved", rm.lastSaved()), MUTED);
        if (Minecraft.getInstance().player != null) {
            buttonPair(c, Tr.of(full == null ? "cobalmoon.replay.start" : "cobalmoon.replay.stop"), full == null, rm::toggleFull,
                    Tr.of("cobalmoon.replay.save_clip"), false, rm::saveClip);
        }

        section(c, Tr.of("cobalmoon.gamma.keys_title"));
        gammaKeyRow(c, Tr.of("key.cobalmoon.replay_record"), rm.recordKey());
        gammaKeyRow(c, Tr.of("key.cobalmoon.replay_clip"), rm.clipKey());
        gammaKeyRow(c, Tr.of("key.cobalmoon.replay_pause"), rm.pauseKey());

        section(c, Tr.of("cobalmoon.replay.files_title"));
        infoRow(c, Tr.of("cobalmoon.replay.folder_now", rm.outputDir().toAbsolutePath().toString()), MUTED);
        buttonPair(c, Tr.of("cobalmoon.replay.open_folder"), false, () -> {
            try {
                java.nio.file.Files.createDirectories(rm.outputDir());
            } catch (java.io.IOException ignored) {
                // opened anyway; the system shows what is wrong
            }
            dev.cobalmoon.core.compat.Platform.openFolder(rm.outputDir());
        }, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : rm.settings()) s.reset();
            modules.markDirty(rm);
        });
        infoRow(c, Tr.of("cobalmoon.replay.privacy"), FAINT);
    }

    // ---- Health Indicators editor ----------------------------------------------------------------------

    /** Filters, conditions and look in sections, the "show all" key, a reset button and what data can be shown. */
    private void healthEditor(GuiCanvas c, dev.cobalmoon.core.modules.HealthIndicators hi) {
        String[] titles = {"cobalmoon.health.section.who", "cobalmoon.health.section.when", "cobalmoon.health.section.look"};
        var sections = hi.sections();
        for (int i = 0; i < sections.size(); i++) {
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, hi);
            if (i == 1) {
                gammaKeyRow(c, Tr.of("key.cobalmoon.health_show_all"), hi.key());
                infoRow(c, Tr.of("cobalmoon.health.key.help"), FAINT);
            }
        }
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : hi.settings()) s.reset();
            modules.markDirty(hi);
        });
        section(c, Tr.of("cobalmoon.shulker.data_title"));
        infoRow(c, Tr.of("cobalmoon.health.data"), MUTED);
        if (dev.cobalmoon.core.combat.HealthWatch.playersHidden()) noteBox(c, Tr.of("cobalmoon.health.players_hidden"), WARN);
    }

    // ---- Custom Fog editor ----------------------------------------------------------------------------

    /** Notes about other fog changers and shaders, how it works, and a button back to the vanilla look. */
    private void fogEditor(GuiCanvas c, dev.cobalmoon.core.modules.CustomFog cf) {
        if (dev.cobalmoon.core.modules.CustomFog.noFogOn()) noteBox(c, Tr.of("cobalmoon.fog.nofog_on"), WARN);
        if (dev.cobalmoon.core.modules.CustomFog.shaderModLoaded()) noteBox(c, Tr.of("cobalmoon.fog.shaders"), WARN);
        if (dev.cobalmoon.core.atmosphere.Atmosphere.active() != null) infoRow(c, Tr.of("cobalmoon.fog.atmosphere"), FAINT);
        infoRow(c, Tr.of("cobalmoon.fog.how"), MUTED);
        buttonRow(c, Tr.of("cobalmoon.fog.vanilla"), false, () -> {
            for (var s : cf.settings()) s.reset();
            cf.setEnabled(false);
            modules.markDirty(cf);
        });
    }

    // ---- Totem Features editor -----------------------------------------------------------------------

    /** The settings in three sections, a warning when the duration range is reversed, notes and a reset button. */
    private void totemEditor(GuiCanvas c, dev.cobalmoon.core.modules.TotemFeatures tf) {
        String[] titles = {"cobalmoon.totem.section.counter", "cobalmoon.totem.section.particles", "cobalmoon.totem.section.look"};
        String[] notes = {"cobalmoon.totem.counter.help", "cobalmoon.totem.particles.help", "cobalmoon.totem.look.help"};
        var sections = tf.sections();
        for (int i = 0; i < sections.size(); i++) {
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, tf);
            if (i == 1 && tf.lifeSwapped()) noteBox(c, Tr.of("cobalmoon.totem.life_swapped"), WARN);
            if (i == 0) {
                infoRow(c, Tr.of("cobalmoon.totem.counts_now", tf.own(), tf.seen()), MUTED);
                buttonRow(c, Tr.of("cobalmoon.totem.reset_counts"), false, tf::resetCounts);
                var k = tf.key();
                infoRow(c, Tr.of("cobalmoon.totem.reset_key", k == null || k.isUnbound() ? Tr.of("cobalmoon.totem.key_none")
                        : k.getTranslatedKeyMessage().getString()), FAINT);
            }
            infoRow(c, Tr.of(notes[i]), FAINT);
        }
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : tf.settings()) s.reset();
            modules.markDirty(tf);
        });
        infoRow(c, Tr.of("cobalmoon.totem.safe"), MUTED);
    }

    // ---- Audio Subtitles editor -------------------------------------------------------------------------

    /** Minecraft's own switch (with a button), the look, the duration, the position, the key and a reset button. */
    private void subtitlesEditor(GuiCanvas c, dev.cobalmoon.core.modules.AudioSubtitles as) {
        boolean on = dev.cobalmoon.core.modules.AudioSubtitles.subtitlesOn();
        infoRow(c, Tr.of(on ? "cobalmoon.subtitles.state_on" : "cobalmoon.subtitles.state_off"), on ? OK : WARN);
        buttonRow(c, Tr.of(on ? "cobalmoon.subtitles.turn_off" : "cobalmoon.subtitles.turn_on"), false,
                dev.cobalmoon.core.modules.AudioSubtitles::toggleSubtitles);
        String[] titles = {"cobalmoon.subtitles.section.look", "cobalmoon.subtitles.section.time", "cobalmoon.subtitles.section.position"};
        var sections = as.sections();
        for (int i = 0; i < sections.size(); i++) {
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, as);
        }
        var k = as.key();
        infoRow(c, Tr.of("cobalmoon.subtitles.key", k == null || k.isUnbound() ? Tr.of("cobalmoon.totem.key_none")
                : k.getTranslatedKeyMessage().getString()), FAINT);
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : as.settings()) s.reset();
            modules.markDirty(as);
        });
        infoRow(c, Tr.of("cobalmoon.subtitles.help"), FAINT);
    }

    // ---- 3D Skins editor ------------------------------------------------------------------------------------

    private String skinConfirmDelete, skinStatus;
    private boolean skinStatusWarn, skinPicking;

    /** The active file and any problem, a 3D preview, the model list (import, remove, folder, reload) and the fit. */
    private void landingEditor(GuiCanvas c, dev.cobalmoon.core.modules.LandingFx lf) {
        infoRow(c, Tr.of("cobalmoon.landing.local"), MUTED);
        section(c, Tr.of("cobalmoon.menu.preview"));
        int bh = d(170);
        if (!measuring) landingPreview(c, rx, cy, rw, bh, lf);
        cy += bh + d(10);

        section(c, Tr.of("cobalmoon.landing.presets"));
        var match = lf.matching();
        var presets = dev.cobalmoon.core.modules.LandingFx.Preset.values();
        int g = d(6), bw = (rw - g) / 2, bhh = d(32);
        for (int i = 0; i < presets.length; i++) {
            var pr = presets[i];
            int col = i % 2, bx = rx + col * (bw + g);
            boolean sel = pr == match;
            if (!measuring) Glass.button(c, bx, cy, col == 1 ? rw - bw - g : bw, bhh,
                    Tr.of("cobalmoon.landing.preset." + pr.name().toLowerCase(Locale.ROOT)), sel, hover(bx, cy, bw, bhh), true, fs(12));
            hit(bx, cy, bw, bhh, () -> { lf.apply(pr); modules.markDirty(lf); });
            if (col == 1 || i == presets.length - 1) cy += bhh + g;
        }
        infoRow(c, Tr.of(match == null ? "cobalmoon.landing.preset_custom" : "cobalmoon.landing.preset_editable"), FAINT);

        String[] titles = {"cobalmoon.landing.section.when", "cobalmoon.landing.section.shape", "cobalmoon.landing.section.rotation",
                "cobalmoon.landing.section.motion", "cobalmoon.landing.section.colour"};
        var sections = lf.sections();
        for (int i = 0; i < sections.size(); i++) {
            if (sections.get(i).stream().allMatch(Setting::isHidden)) continue;
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, lf);
        }
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : lf.settings()) s.reset();
            modules.markDirty(lf);
        });
        infoRow(c, Tr.of("cobalmoon.landing.help"), FAINT);
    }

    /** The wave as in game, seen from a little above, playing over and over beside a standing figure. */
    private void landingPreview(GuiCanvas c, int x, int y, int w, int h, dev.cobalmoon.core.modules.LandingFx lf) {
        RoundRect.gradient(c, x, y, w, h, d(10), 0xE6142046, 0xE6070C1C);
        RoundRect.ring(c, x, y, w, h, d(10), BORDER);
        var prm = lf.params();
        float loop = prm.duration() + 0.45f;
        float t = (float) ((System.nanoTime() / 1e9) % loop);
        float cx = x + w / 2f, feet = y + h * 0.72f;
        float scale = Math.min(w * 0.42f, h * 0.9f) / Math.max(1f, prm.reach() * 1.25f);
        double e = Math.toRadians(40); // looking down a little
        float ce = (float) Math.cos(e), se = (float) Math.sin(e);
        float[] view = {0, se, ce};
        // the figure, then the wave over the ground around it
        int fw = Math.round(scale * 0.6f), fh = Math.round(scale * 1.8f * ce);
        RoundRect.fill(c, Math.round(cx - fw / 2f), Math.round(feet - fh), fw, fh, Math.max(2, fw / 4), 0x992A3A66);
        boolean on = lf.isEnabled();
        dev.cobalmoon.core.landing.LandingGeometry.build(prm, t, 12345L, 0f, null, view, (xyz, c0, c1, c2, c3) -> {
            float[][] pts = new float[4][];
            for (int k = 0; k < 4; k++) {
                float px = xyz[k * 3], py = xyz[k * 3 + 1], pz = xyz[k * 3 + 2];
                pts[k] = new float[]{cx + px * scale, feet - py * scale * ce + pz * scale * se};
            }
            int argb = dev.cobalmoon.core.landing.LandingGeometry.mixArgb(c0, c2);
            if (!on) argb = (argb & 0x00FFFFFF) | (((argb >>> 24) / 3) << 24);
            previewQuad(c, pts, argb);
        });
        if (!on) {
            String s = Tr.of("cobalmoon.menu.preview_off");
            int sw = Math.min(w - d(20), c.uiWidth(s, fs(11), false));
            c.uiText(Glass.ellipsize(c, s, w - d(20), fs(11), false), x + (w - sw) / 2, y + d(10), fs(11), false, FAINT);
        }
    }

    /** A projected quad of an effect preview; seen almost edge-on (thin lines on the ground) it becomes a line. */
    private void previewQuad(GuiCanvas c, float[][] pts, int argb) {
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (float[] q : pts) { minY = Math.min(minY, q[1]); maxY = Math.max(maxY, q[1]); }
        if (maxY - minY >= 3) polyFill(c, pts, argb);
        else {
            float w0 = (float) Math.hypot(pts[0][0] - pts[1][0], pts[0][1] - pts[1][1]);
            line(c, (pts[0][0] + pts[1][0]) / 2, (pts[0][1] + pts[1][1]) / 2, (pts[2][0] + pts[3][0]) / 2, (pts[2][1] + pts[3][1]) / 2,
                    Math.max(1.5f, w0), argb);
        }
    }

    private void trailsEditor(GuiCanvas c, dev.cobalmoon.core.modules.Trails tr) {
        infoRow(c, Tr.of("cobalmoon.trails.local"), MUTED);
        section(c, Tr.of("cobalmoon.menu.preview"));
        int bh = d(170);
        if (!measuring) trailsPreview(c, rx, cy, rw, bh, tr);
        cy += bh + d(10);

        section(c, Tr.of("cobalmoon.trails.presets"));
        var chosen = tr.selectedPreset();
        boolean same = tr.presetUnchanged();
        var presets = dev.cobalmoon.core.modules.Trails.Preset.values();
        int g = d(6), bw = (rw - g) / 2, bhh = d(32), shown = 0;
        for (var pr : presets) {
            if (pr == dev.cobalmoon.core.modules.Trails.Preset.CUSTOM) continue;
            int col = shown % 2, bx = rx + col * (bw + g), w = col == 1 ? rw - bw - g : bw;
            if (!measuring) Glass.button(c, bx, cy, w, bhh, Tr.of("cobalmoon.trails.preset." + pr.name().toLowerCase(Locale.ROOT)),
                    pr == chosen, hover(bx, cy, w, bhh), true, fs(12));
            hit(bx, cy, w, bhh, () -> { tr.apply(pr); modules.markDirty(tr); });
            shown++;
            if (col == 1) cy += bhh + g;
        }
        if (shown % 2 == 1) cy += bhh + g;
        String state = chosen == dev.cobalmoon.core.modules.Trails.Preset.CUSTOM ? Tr.of("cobalmoon.trails.preset_custom")
                : Tr.of(same ? "cobalmoon.trails.preset_selected" : "cobalmoon.trails.preset_edited",
                Tr.of("cobalmoon.trails.preset." + chosen.name().toLowerCase(Locale.ROOT)));
        infoRow(c, state, FAINT);

        String[] titles = {"cobalmoon.trails.section.style", "cobalmoon.trails.section.when", "cobalmoon.trails.section.size",
                "cobalmoon.trails.section.style_options", "cobalmoon.trails.section.colour"};
        var sections = tr.sections();
        for (int i = 0; i < sections.size(); i++) {
            if (sections.get(i).stream().allMatch(Setting::isHidden)) continue;
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, tr);
        }
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : tr.settings()) s.reset();
            modules.markDirty(tr);
        });
        infoRow(c, Tr.of("cobalmoon.trails.help"), FAINT);
    }

    // ---- Player kill effects -------------------------------------------------------------------------------

    /** The effect to use, a preview in the world, that effect's settings by group, the common ones, and restoring. */
    private void playerKillEditor(GuiCanvas c, dev.cobalmoon.core.modules.PlayerKillEffects pk) {
        infoRow(c, Tr.of("cobalmoon.pkfx.local"), MUTED);
        section(c, Tr.of("cobalmoon.pkfx.effect"));
        var effects = dev.cobalmoon.core.modules.PlayerKillEffects.Effect.values();
        int g = d(6), cols = 2, bw = (rw - g) / cols, bhh = d(32);
        for (int i = 0; i < effects.length; i++) {
            var e = effects[i];
            int bx = rx + (i % cols) * (bw + g), by = cy + (i / cols) * (bhh + g);
            String name = Tr.of("cobalmoon.pkfx.effect." + e.name().toLowerCase(Locale.ROOT));
            if (!measuring) Glass.button(c, bx, by, bw, bhh, Glass.ellipsize(c, name, bw - d(12), fs(12), true), pk.chosenEffect() == e,
                    hover(bx, by, bw, bhh), true, fs(12));
            hit(bx, by, bw, bhh, () -> { pk.choose(e); modules.markDirty(pk); });
        }
        cy += ((effects.length + cols - 1) / cols) * (bhh + g) + d(4);
        String id = pk.effectId();
        infoRow(c, Tr.of("cobalmoon." + id + ".help"), FAINT);
        buttonRow(c, Tr.of("cobalmoon.pkfx.preview"), true, () -> {
            if (!pk.isEnabled()) pk.setEnabled(true);
            dev.cobalmoon.core.compat.Platform.closeScreen();
            pk.previewInWorld();
        });
        infoRow(c, Tr.of("cobalmoon.pkfx.preview.help"), FAINT);
        var groups = pk.effectSections();
        for (int i = 0; i < groups.size(); i++) {
            section(c, Tr.of(pk.sectionTitle(i)));
            for (Setting<?> s : groups.get(i)) settingRow(c, s, pk);
        }
        section(c, Tr.of("cobalmoon.pkfx.section.detection"));
        for (Setting<?> s : pk.commonSettings()) settingRow(c, s, pk);
        infoRow(c, Tr.of("cobalmoon.pkfx.confirm.help"), FAINT);
        section(c, Tr.of("cobalmoon.tfx.section.reset"));
        buttonPair(c, Tr.of("cobalmoon.pkfx.reset_effect"), false, () -> { pk.resetEffect(); modules.markDirty(pk); },
                Tr.of("cobalmoon.tfx.reset_all"), false, () -> { pk.resetAll(); modules.markDirty(pk); });
    }

    // ---- Target Effects ------------------------------------------------------------------------------------

    /** Preview with the six styles to pick from, then the style's own settings, then the common ones by section. */
    private void targetEffectsEditor(GuiCanvas c, dev.cobalmoon.core.modules.TargetEffects te) {
        infoRow(c, Tr.of("cobalmoon.tfx.local"), MUTED);
        section(c, Tr.of("cobalmoon.menu.preview"));
        int bh = d(190);
        if (!measuring) targetEffectsPreview(c, rx, cy, rw, bh, te);
        cy += bh + d(10);

        section(c, Tr.of("cobalmoon.tfx.style"));
        var styles = dev.cobalmoon.core.target.TargetFx.Style.values();
        int g = d(6), cols = rw < d(460) ? 2 : 3, bw = (rw - g * (cols - 1)) / cols, bhh = d(32);
        for (int i = 0; i < styles.length; i++) {
            var s = styles[i];
            int col = i % cols, bx = rx + col * (bw + g), by = cy + (i / cols) * (bhh + g);
            boolean sel = te.style() == s;
            String name = Tr.of("cobalmoon.tfx.style." + s.name().toLowerCase(Locale.ROOT));
            if (!measuring) Glass.button(c, bx, by, bw, bhh, Glass.ellipsize(c, name, bw - d(12), fs(12), true), sel, hover(bx, by, bw, bhh), true, fs(12));
            hit(bx, by, bw, bhh, () -> { te.setStyle(s); modules.markDirty(te); });
        }
        cy += ((styles.length + cols - 1) / cols) * (bhh + g) + d(4);
        String key = te.style().name().toLowerCase(Locale.ROOT);
        infoRow(c, Tr.of("cobalmoon.tfx.style." + key + ".help"), FAINT);
        for (Setting<?> s : te.styleSettings(te.style())) settingRow(c, s, te);

        String[] titles = {"cobalmoon.tfx.section.general", "cobalmoon.tfx.section.color", "cobalmoon.tfx.section.size",
                "cobalmoon.tfx.section.animation", "cobalmoon.tfx.section.performance"};
        var sections = te.commonSections(te.style());
        for (int i = 0; i < sections.size(); i++) {
            section(c, Tr.of(titles[i]));
            if (i == 1) infoRow(c, Tr.of("cobalmoon.tfx.colors." + key), FAINT);
            for (Setting<?> s : sections.get(i)) settingRow(c, s, te);
            if (i == 4) infoRow(c, Tr.of("cobalmoon.tfx.quality.help"), FAINT);
        }
        section(c, Tr.of("cobalmoon.tfx.section.reset"));
        buttonPair(c, Tr.of("cobalmoon.tfx.reset_style"), false, () -> { te.resetStyle(); modules.markDirty(te); },
                Tr.of("cobalmoon.tfx.reset_all"), false, () -> { te.resetAll(); modules.markDirty(te); });
    }

    /** A standing figure seen from a little above, with the chosen style drawn by the module itself (same geometry as in game). */
    private void targetEffectsPreview(GuiCanvas c, int x, int y, int w, int h, dev.cobalmoon.core.modules.TargetEffects te) {
        RoundRect.gradient(c, x, y, w, h, d(10), 0xE6142046, 0xE6070C1C);
        RoundRect.ring(c, x, y, w, h, d(10), BORDER);
        long now = System.nanoTime();
        float cx = x + w / 2f, base = y + h * 0.84f;
        float scale = Math.min(w / 3.2f, h / 2.45f);
        double e = Math.toRadians(14);
        float ce = (float) Math.cos(e), se = (float) Math.sin(e);
        double[] cam = {0, 0.9 + 6 * se, 6 * ce};
        c.clip(x + 1, y + 1, x + w - 1, y + h - 1);
        try {
            // the figure (under the effect)
            double walk = te.previewWalk(now);
            float fx = cx + (float) walk * scale;
            int fw = Math.max(6, Math.round(scale * 0.6f)), fh = Math.round(scale * 1.8f * ce);
            RoundRect.fill(c, Math.round(fx - fw / 2f), Math.round(base - fh), fw, fh, Math.max(2, fw / 4), 0xF0101828);
            RoundRect.fill(c, Math.round(fx - fw * 0.32f), Math.round(base - fh), Math.round(fw * 0.64f), Math.round(fw * 0.64f), Math.max(2, fw / 5), 0xF0182238);
            boolean on = te.isEnabled();
            te.preview(now, cam, (xyz, c0, c1, c2, c3) -> {
                float[][] pts = new float[4][];
                for (int k = 0; k < 4; k++) {
                    double px = xyz[k * 3] + cam[0], py = xyz[k * 3 + 1] + cam[1], pz = xyz[k * 3 + 2] + cam[2];
                    pts[k] = new float[]{cx + (float) px * scale, base - (float) py * scale * ce + (float) pz * scale * se};
                }
                int argb = dev.cobalmoon.core.landing.LandingGeometry.mixArgb(dev.cobalmoon.core.landing.LandingGeometry.mixArgb(c0, c1),
                        dev.cobalmoon.core.landing.LandingGeometry.mixArgb(c2, c3));
                if ((argb >>> 24) < 4) return;
                if (!on) argb = (argb & 0x00FFFFFF) | (((argb >>> 24) / 3) << 24);
                previewQuad(c, pts, argb);
            });
            if (!on) {
                String s = Tr.of("cobalmoon.menu.preview_off");
                int sw = Math.min(w - d(20), c.uiWidth(s, fs(11), false));
                c.uiText(Glass.ellipsize(c, s, w - d(20), fs(11), false), x + (w - sw) / 2, y + d(10), fs(11), false, FAINT);
            }
        } finally {
            c.endClip();
        }
    }

    /** The trail of a walker going round a figure of eight, seen from a little above, with the same settings as in game. */
    private void trailsPreview(GuiCanvas c, int x, int y, int w, int h, dev.cobalmoon.core.modules.Trails tr) {
        RoundRect.gradient(c, x, y, w, h, d(10), 0xE6142046, 0xE6070C1C);
        RoundRect.ring(c, x, y, w, h, d(10), BORDER);
        long now = System.nanoTime();
        float cx = x + w / 2f, base = y + h * 0.66f;
        float scale = Math.min(w / 5.2f, h / 2.6f);
        double e = Math.toRadians(35);
        float ce = (float) Math.cos(e), se = (float) Math.sin(e);
        double[] cam = {0, 12 * se, 12 * ce};
        boolean on = tr.isEnabled();
        c.clip(x + 1, y + 1, x + w - 1, y + h - 1);
        try {
            tr.preview(now, cam, (xyz, c0, c1, c2, c3) -> {
                float[][] pts = new float[4][];
                for (int k = 0; k < 4; k++) {
                    double px = xyz[k * 3] + cam[0], py = xyz[k * 3 + 1] + cam[1], pz = xyz[k * 3 + 2] + cam[2];
                    pts[k] = new float[]{cx + (float) px * scale, base - (float) py * scale * ce + (float) pz * scale * se};
                }
                int argb = dev.cobalmoon.core.landing.LandingGeometry.mixArgb(c0, c2);
                if (!on) argb = (argb & 0x00FFFFFF) | (((argb >>> 24) / 3) << 24);
                previewQuad(c, pts, argb);
            });
            // the walker
            double[] wk = dev.cobalmoon.core.modules.Trails.walkerNow(now);
            float fx = cx + (float) wk[0] * scale, fy = base - (float) wk[1] * scale * ce + (float) wk[2] * scale * se;
            int fw = Math.max(4, Math.round(scale * 0.35f)), fh = Math.round(scale * 1.6f * ce);
            RoundRect.fill(c, Math.round(fx - fw / 2f), Math.round(fy - fh), fw, fh, Math.max(2, fw / 3), 0xCC2A3A66);
        } finally {
            c.endClip();
        }
        if (!on) {
            String s = Tr.of("cobalmoon.menu.preview_off");
            int sw = Math.min(w - d(20), c.uiWidth(s, fs(11), false));
            c.uiText(Glass.ellipsize(c, s, w - d(20), fs(11), false), x + (w - sw) / 2, y + d(10), fs(11), false, FAINT);
        }
    }

    /**
     * An element's appearance: it follows the shared HUD Appearance, or (switched on) has its own, starting from what
     * it looks like now. Every control here changes the real HUD; "reset" makes it follow the shared look again.
     */
    private void hudStyleRows(GuiCanvas c, HudElement el, HudLayout l, Runnable dirty) {
        toggleRow(c, Tr.of("cobalmoon.appearance.custom"), l.customStyle, () -> {
            if (!l.customStyle) {
                l.setStyle(dev.cobalmoon.core.render.HudStyles.resolve(el)); // start from the look it has now
                l.customStyle = true;
            } else {
                l.customStyle = false;
            }
            dirty.run();
        }, el.id() + ".custom_style");
        if (!l.customStyle) {
            infoRow(c, Tr.of("cobalmoon.appearance.follows"), FAINT);
            var app = dev.cobalmoon.core.modules.HudAppearance.module();
            if (app != null) buttonRow(c, Tr.of("cobalmoon.appearance.open"), false, () -> select(app));
            return;
        }
        enumRow(c, Tr.of("cobalmoon.appearance.base"), Tr.of("cobalmoon.appearance.base." + l.styleBase.name().toLowerCase(Locale.ROOT)), dir -> {
            var all = dev.cobalmoon.api.hud.HudStyle.Base.values();
            l.styleBase = all[Math.floorMod(l.styleBase.ordinal() + dir, all.length)];
            dirty.run();
        });
        sliderRow(c, Tr.of("cobalmoon.appearance.radius"), String.format(Locale.ROOT, "%.1f", l.radius), l.radius / 12.0,
                f -> { l.radius = Math.round(f * 24) / 2f; dirty.run(); });
        if (el.supportsBackground()) {
            toggleRow(c, Tr.of("cobalmoon.editor.background"), l.background, () -> { l.background = !l.background; dirty.run(); }, el.id() + ".bg");
        }
        colorRow(c, Tr.of("cobalmoon.appearance.background"), () -> l.backgroundColor, v -> { l.backgroundColor = v; dirty.run(); });
        sliderRow(c, Tr.of("cobalmoon.appearance.background_opacity"), Math.round((l.backgroundColor >>> 24) / 2.55f) + "%",
                (l.backgroundColor >>> 24) / 255.0, f -> { l.backgroundColor = ((int) Math.round(f * 255) << 24) | (l.backgroundColor & 0xFFFFFF); dirty.run(); });
        colorRow(c, Tr.of("cobalmoon.appearance.border"), () -> l.borderColor, v -> { l.borderColor = v; dirty.run(); });
        sliderRow(c, Tr.of("cobalmoon.appearance.border_opacity"), Math.round((l.borderColor >>> 24) / 2.55f) + "%",
                (l.borderColor >>> 24) / 255.0, f -> { l.borderColor = ((int) Math.round(f * 255) << 24) | (l.borderColor & 0xFFFFFF); dirty.run(); });
        sliderRow(c, Tr.of("cobalmoon.appearance.border_width"), String.format(Locale.ROOT, "%.1f px", l.borderWidth), l.borderWidth / 4.0,
                f -> { l.borderWidth = Math.round(f * 8) / 2f; dirty.run(); });
        sliderRow(c, Tr.of("cobalmoon.appearance.shadow"), Math.round(l.shadowStrength * 100) + "%", l.shadowStrength,
                f -> { l.shadowStrength = Math.round(f * 20) / 20f; dirty.run(); });
        sliderRow(c, Tr.of("cobalmoon.appearance.shadow_blur"), String.format(Locale.ROOT, "%.1f", l.shadowBlur), l.shadowBlur / 10.0,
                f -> { l.shadowBlur = Math.round(f * 20) / 2f; dirty.run(); });
        colorRow(c, Tr.of("cobalmoon.appearance.text"), () -> l.textColor, v -> { l.textColor = v; dirty.run(); });
        enumRow(c, Tr.of("cobalmoon.appearance.font"), Tr.of("cobalmoon.appearance.font." + l.font.name().toLowerCase(Locale.ROOT)), dir -> {
            var all = dev.cobalmoon.api.hud.HudStyle.Font.values();
            l.font = all[Math.floorMod(l.font.ordinal() + dir, all.length)];
            dirty.run();
        });
        sliderRow(c, Tr.of("cobalmoon.appearance.text_scale"), String.format(Locale.ROOT, "%.2fx", l.textScale), (l.textScale - 0.75) / 0.75,
                f -> { l.textScale = Math.round((0.75 + f * 0.75) * 20) / 20f; dirty.run(); });
        toggleRow(c, Tr.of("cobalmoon.appearance.text_shadow"), l.shadow, () -> { l.shadow = !l.shadow; dirty.run(); }, el.id() + ".shadow");
        colorRow(c, Tr.of("cobalmoon.appearance.accent"), () -> l.accentColor, v -> { l.accentColor = v; dirty.run(); });
        sliderRow(c, Tr.of("cobalmoon.appearance.padding"), String.valueOf(l.padding), l.padding / 12.0,
                f -> { l.padding = (int) Math.round(f * 12); dirty.run(); });
        sliderRow(c, Tr.of("cobalmoon.appearance.line_spacing"), String.valueOf(l.lineSpacing), l.lineSpacing / 10.0,
                f -> { l.lineSpacing = (int) Math.round(f * 10); dirty.run(); });
        sliderRow(c, Tr.of("cobalmoon.appearance.icon_size"), String.valueOf(l.iconSize), (l.iconSize - 8) / 24.0,
                f -> { l.iconSize = 8 + (int) Math.round(f * 24); dirty.run(); });
        toggleRow(c, Tr.of("cobalmoon.appearance.animate"), l.animate, () -> { l.animate = !l.animate; dirty.run(); }, el.id() + ".animate");
        buttonRow(c, Tr.of("cobalmoon.appearance.reset_element"), false, () -> { el.resetStyle(); dirty.run(); });
    }

    /** The shared HUD Appearance: a live preview of two HUDs that follow it, then every option. */
    private void appearanceEditor(GuiCanvas c, dev.cobalmoon.core.modules.HudAppearance ha) {
        infoRow(c, Tr.of("cobalmoon.appearance.intro"), MUTED);
        section(c, Tr.of("cobalmoon.menu.preview"));
        for (String id : new String[]{"fps", "keystrokes"}) {
            var mod = modules.get(id).orElse(null);
            if (mod != null && !mod.hudElements().isEmpty()) elementPreview(c, mod.hudElements().get(0), true);
        }
        String[] titles = {"cobalmoon.appearance.section.base", "cobalmoon.appearance.section.panel", "cobalmoon.appearance.section.text",
                "cobalmoon.appearance.section.spacing", "cobalmoon.appearance.section.motion"};
        var sections = ha.sections();
        for (int i = 0; i < sections.size(); i++) {
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, ha);
        }
        buttonRow(c, Tr.of("cobalmoon.appearance.reset_all"), false, () -> { ha.resetAll(); modules.markDirty(ha); });
        infoRow(c, Tr.of("cobalmoon.appearance.help"), FAINT);
    }

    /** A module's settings under section titles (a section whose rows are all hidden is left out), then reset. */
    private void sectioned(GuiCanvas c, Module m, List<List<Setting<?>>> sections, String... titles) {
        for (int i = 0; i < sections.size(); i++) {
            if (sections.get(i).stream().allMatch(Setting::isHidden)) continue;
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, m);
        }
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : m.settings()) s.reset();
            modules.markDirty(m);
        });
    }

    /** The crosshair: previews (normal, on a target, charging), presets, the drawing grid for Custom, then every option. */
    private void crosshairEditor(GuiCanvas c, dev.cobalmoon.core.modules.CrosshairModule ch) {
        section(c, Tr.of("cobalmoon.menu.preview"));
        int bh = d(96), g = d(6), bw = (rw - 2 * g) / 3;
        String[] cap = {"cobalmoon.crosshair.preview_normal", "cobalmoon.crosshair.preview_target", "cobalmoon.crosshair.preview_charging"};
        if (!measuring) {
            long now = System.nanoTime();
            for (int i = 0; i < 3; i++) {
                int bx = rx + i * (bw + g);
                RoundRect.gradient(c, bx, cy, bw, bh, d(10), 0xE6243B2A, 0xE6141E26); // a grassy backdrop, like the game
                RoundRect.ring(c, bx, cy, bw, bh, d(10), BORDER);
                float k = Math.max(1f, gs * 1.5f);
                c.push(bx + bw / 2f, cy + (bh - fs(11) - d(8)) / 2f, k);
                try {
                    ch.draw(c, 0, 0, i == 1, i == 2 ? (float) ((now / 1e9) % 1.0) : 1f, 0f, now);
                } finally {
                    c.pop();
                }
                String t = Tr.of(cap[i]);
                int tw = Math.min(bw - d(8), c.uiWidth(t, fs(11), false));
                c.uiText(Glass.ellipsize(c, t, bw - d(8), fs(11), false), bx + (bw - tw) / 2, cy + bh - fs(11) - d(6), fs(11), false, FAINT);
            }
        }
        cy += bh + d(10);

        section(c, Tr.of("cobalmoon.crosshair.presets"));
        var presets = dev.cobalmoon.core.modules.CrosshairModule.Preset.values();
        int ph = d(32);
        for (int i = 0; i < presets.length; i++) {
            var pr = presets[i];
            int col = i % 3, bx = rx + col * (bw + g), w = col == 2 ? rw - 2 * (bw + g) : bw;
            if (!measuring) Glass.button(c, bx, cy, w, ph, Tr.of("cobalmoon.crosshair.preset." + pr.name().toLowerCase(Locale.ROOT)), false, hover(bx, cy, w, ph), true, fs(12));
            hit(bx, cy, w, ph, () -> { ch.apply(pr); modules.markDirty(ch); });
            if (col == 2 || i == presets.length - 1) cy += ph + g;
        }

        if (ch.style() == dev.cobalmoon.core.modules.CrosshairModule.Style.CUSTOM) {
            section(c, Tr.of("cobalmoon.crosshair.drawing"));
            int n = dev.cobalmoon.core.modules.CrosshairModule.GRID;
            int cell = Math.max(d(8), Math.min(d(16), (rw - d(20)) / n)), size = cell * n, gx = rx + (rw - size) / 2;
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) {
                    int px = gx + x * cell, py = cy + y * cell;
                    boolean on = ch.cell(x, y), mid = x == n / 2 && y == n / 2;
                    if (!measuring) {
                        c.fill(px, py, px + cell - 1, py + cell - 1, on ? 0xFF8FAEFF : mid ? 0x40FFC86B : hover(px, py, cell, cell) ? 0x30A9C1FF : 0x18A9C1FF);
                    }
                    int fx = x, fy = y;
                    hit(px, py, cell, cell, () -> { ch.toggleCell(fx, fy); modules.markDirty(ch); });
                }
            }
            cy += size + d(8);
            infoRow(c, Tr.of("cobalmoon.crosshair.drawing_help"), FAINT);
            buttonRow(c, Tr.of("cobalmoon.crosshair.clear"), false, () -> { ch.clearPattern(); modules.markDirty(ch); });
        }
        sectioned(c, ch, ch.sections(), "cobalmoon.crosshair.section.shape", "cobalmoon.crosshair.section.colour",
                "cobalmoon.crosshair.section.target", "cobalmoon.crosshair.section.charge", "cobalmoon.crosshair.section.movement");
    }

    private void brandEditor(GuiCanvas c, dev.cobalmoon.core.modules.BrandHud bh) {
        section(c, Tr.of("cobalmoon.menu.appearance"));
        for (Setting<?> s : bh.appearance()) settingRow(c, s, bh);
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : bh.settings()) s.reset();
            modules.markDirty(bh);
        });
        infoRow(c, Tr.of("cobalmoon.brand.help"), FAINT);
    }

    private void nameTagsEditor(GuiCanvas c, dev.cobalmoon.core.modules.NameTags nt) {
        infoRow(c, Tr.of("cobalmoon.nametags.local"), WARN);
        if (!nt.isEnabled()) infoRow(c, Tr.of("cobalmoon.nametags.off"), MUTED);

        section(c, Tr.of("cobalmoon.nametags.section.preview"));
        int ph = d(96);
        if (!measuring) {
            c.fill(rx, cy, rx + rw, cy + ph, 0x330A1226);
            net.minecraft.network.chat.Component t = nt.previewText();
            var font = net.minecraft.client.Minecraft.getInstance().font;
            int w = Math.max(1, font.width(t));
            // like in the world: 9 px text on Minecraft's dark backdrop, grown by the chosen size (kept inside the box)
            float sc = Math.min(1.8f * dp * nt.scale(), Math.min((rw - d(24)) / (float) (w + 2), (ph - d(30)) / 10f));
            float x = rx + rw / 2f - (w + 2) * sc / 2f, y = cy + (ph - d(18)) / 2f - 5 * sc;
            c.push(x, y, sc);
            c.fill(0, 0, w + 2, 10, 0x40000000);
            c.component(t, 1, 1, 0xFFFFFFFF);
            c.pop();
            String note = Tr.of(nt.larpText() != null ? "cobalmoon.nametags.showing_larp" : "cobalmoon.nametags.showing_real");
            text(c, Glass.ellipsize(c, note, rw - d(20), fs(11), false), rx + d(10), cy + ph - d(18), fs(11), false, FAINT);
        }
        cy += ph + d(6);

        String[] titles = {"cobalmoon.nametags.section.look", "cobalmoon.nametags.section.larp"};
        var sections = nt.sections();
        for (int i = 0; i < sections.size(); i++) {
            section(c, Tr.of(titles[i]));
            if (i == 1 && !nt.isEnabled()) noteBox(c, Tr.of("cobalmoon.nametags.larp_needs"), WARN);
            for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, nt);
            if (i == 1 && nt.larpSetting().get()) {
                if (nt.larpText() == null) infoRow(c, Tr.of("cobalmoon.nametags.larp_empty"), MUTED);
                infoRow(c, Tr.of("cobalmoon.nametags.larp_limit", dev.cobalmoon.core.modules.NameTags.MAX_LARP), FAINT);
            }
        }
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : nt.settings()) s.reset();
            modules.markDirty(nt);
        });
        infoRow(c, Tr.of("cobalmoon.nametags.help"), FAINT);
    }

    private void skins3dEditor(GuiCanvas c, dev.cobalmoon.core.modules.Skins3D s3) {
        var lib = s3.library();
        var cur = lib.current();
        String problem = s3.problem();
        if (!s3.isEnabled()) infoRow(c, Tr.of("cobalmoon.skins3d.off"), MUTED);
        else if (problem != null) {
            String msg = problem.startsWith("missing:") ? Tr.of("cobalmoon.skins3d.missing", problem.substring(8)) : Tr.of("cobalmoon.skins3d.error", problem);
            noteBox(c, msg, WARN);
        } else if (lib.loading()) infoRow(c, Tr.of("cobalmoon.skins3d.loading"), MUTED);
        else if (cur != null) {
            var md = cur.model();
            infoRow(c, Tr.of("cobalmoon.skins3d.active", lib.nameOf(cur.id()), md.cubes, md.bones, md.textures.size()), OK);
            if (md.skippedMeshes > 0) noteBox(c, Tr.of("cobalmoon.skins3d.meshes", md.skippedMeshes), WARN);
            if (md.animations > 0) infoRow(c, Tr.of(md.hasPose ? "cobalmoon.skins3d.pose_used" : "cobalmoon.skins3d.anims_unused"), FAINT);
        }

        section(c, Tr.of("cobalmoon.skins3d.section.preview"));
        int ph = d(150);
        if (!measuring) {
            c.fill(rx, cy, rx + rw, cy + ph, 0x330A1226);
            if (s3.isEnabled() && cur != null) {
                dev.cobalmoon.core.modules.Skins3D.preview(c, rx, cy + d(4), rx + rw, cy + ph - d(4),
                        Math.round(d(70) * s3.previewZoom()), s3.previewYaw());
            } else {
                text(c, Tr.of("cobalmoon.skins3d.no_preview"), rx + d(10), cy + ph / 2 - fs(12) / 2, fs(12), false, FAINT);
            }
        }
        cy += ph + d(6);
        for (Setting<?> s : s3.previewSettings()) settingRow(c, s, s3);

        section(c, Tr.of("cobalmoon.skins3d.section.models"));
        String chosen = s3.modelSetting().get();
        int rowH = d(30), g = d(6);
        for (var e : lib.entries()) {
            boolean sel = e.id().equals(chosen), hov = hover(rx, cy, rw, rowH);
            if (!measuring) {
                RoundRect.fill(c, rx, cy, rw, rowH, d(8), sel ? 0x402D55E0 : hov ? 0x1EA9C1FF : 0x10A9C1FF);
                RoundRect.ring(c, rx, cy, rw, rowH, d(8), sel ? COBALT_SOFT : BORDER);
            }
            int tw = e.builtin() ? 0 : d(64);
            String label = e.name() + (e.builtin() ? "  \u00b7 " + Tr.of("cobalmoon.skins3d.builtin") : "");
            text(c, Glass.ellipsize(c, label, rw - tw - d(30), fs(12), sel), rx + d(12), cy + (rowH - fs(12)) / 2, fs(12), sel, sel ? TEXT : MUTED);
            hit(rx, cy, rw - tw - d(8), rowH, () -> { s3.modelSetting().set(e.id()); skinConfirmDelete = null; modules.markDirty(s3); });
            if (!e.builtin()) {
                int bx = rx + rw - tw - d(4), by = cy + d(4);
                if (!measuring) Glass.button(c, bx, by, tw, rowH - d(8), Tr.of("cobalmoon.skins3d.remove"), false, hover(bx, by, tw, rowH - d(8)), true, fs(11));
                hit(bx, by, tw, rowH - d(8), () -> skinConfirmDelete = e.id());
            }
            cy += rowH + g;
            if (e.id().equals(skinConfirmDelete)) {
                text(c, Glass.ellipsize(c, Tr.of("cobalmoon.skins3d.confirm_remove", e.name()), rw, fs(12), false), rx, cy, fs(12), false, WARN);
                cy += fs(12) + d(6);
                int half = (rw - g) / 2, bh = d(30);
                if (!measuring) {
                    Glass.button(c, rx, cy, half, bh, Tr.of("cobalmoon.cfg.delete_yes"), false, hover(rx, cy, half, bh), true, fs(12));
                    Glass.button(c, rx + half + g, cy, rw - half - g, bh, Tr.of("cobalmoon.cfg.cancel"), true, hover(rx + half + g, cy, rw - half - g, bh), true, fs(12));
                }
                hit(rx, cy, half, bh, () -> {
                    try {
                        lib.delete(e.id());
                        if (s3.modelSetting().get().equals(e.id())) s3.modelSetting().set(dev.cobalmoon.core.skin3d.SkinLibrary.BUILTIN_VERITY);
                        modules.markDirty(s3);
                        skinSay(Tr.of("cobalmoon.skins3d.removed", e.name()), false);
                    } catch (java.io.IOException ex) {
                        skinSay(Tr.of("cobalmoon.skins3d.error", ex.getMessage()), true);
                    }
                    skinConfirmDelete = null;
                });
                hit(rx + half + g, cy, rw - half - g, bh, () -> skinConfirmDelete = null);
                cy += bh + d(8);
            }
        }
        buttonRow(c, Tr.of(skinPicking ? "cobalmoon.skins3d.picking" : "cobalmoon.skins3d.import"), true, () -> skinImport(s3));
        buttonRow(c, Tr.of("cobalmoon.skins3d.open_folder"), false, () -> {
            try {
                java.nio.file.Files.createDirectories(lib.folder());
                dev.cobalmoon.core.compat.Platform.openFolder(lib.folder());
            } catch (java.io.IOException | RuntimeException ex) {
                skinSay(Tr.of("cobalmoon.skins3d.error", ex.getMessage()), true);
            }
        });
        buttonRow(c, Tr.of("cobalmoon.skins3d.reload"), false, () -> {
            lib.unload();
            if (s3.isEnabled()) s3.loadChosen();
            skinSay(Tr.of("cobalmoon.skins3d.reloaded"), false);
        });
        if (skinStatus != null) infoRow(c, skinStatus, skinStatusWarn ? WARN : OK);
        infoRow(c, Tr.of("cobalmoon.skins3d.formats"), FAINT);

        String[] titles = {"cobalmoon.skins3d.section.fit", "cobalmoon.skins3d.section.motion"};
        var sections = s3.fitSettings();
        for (int i = 0; i < sections.size(); i++) {
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : sections.get(i)) settingRow(c, s, s3);
        }
        buttonRow(c, Tr.of("cobalmoon.skins3d.reset"), false, () -> {
            s3.resetFit();
            modules.markDirty(s3);
        });
        infoRow(c, Tr.of("cobalmoon.skins3d.help"), FAINT);
    }

    private void skinSay(String s, boolean warn) {
        skinStatus = s;
        skinStatusWarn = warn;
    }

    private void skinImport(dev.cobalmoon.core.modules.Skins3D s3) {
        if (skinPicking) return;
        skinPicking = true;
        dev.cobalmoon.core.compat.Platform.pickModelFile(Tr.of("cobalmoon.skins3d.import"), Tr.of("cobalmoon.skins3d.filter"), picked -> {
            skinPicking = false;
            if (picked == null) return;
            java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    return s3.library().importFile(java.nio.file.Path.of(picked));
                } catch (Exception ex) {
                    throw new java.util.concurrent.CompletionException(ex);
                }
            }).whenComplete((id, err) -> net.minecraft.client.Minecraft.getInstance().execute(() -> {
                if (err != null) {
                    Throwable cause = err.getCause() != null ? err.getCause() : err;
                    skinSay(Tr.of("cobalmoon.skins3d.import_failed", cause.getMessage()), true);
                    return;
                }
                s3.modelSetting().set(id);
                modules.markDirty(s3);
                skinSay(Tr.of("cobalmoon.skins3d.imported", s3.library().nameOf(id)), false);
            }));
        });
    }

    // ---- Kill Sounds editor ------------------------------------------------------------------------------

    private boolean killSoundForPlayers = true;

    /** Player and mob kills, each with its sound: none, Cobalmoon's, the game's (with a filter) or your own files. */
    private void killSoundEditor(GuiCanvas c, dev.cobalmoon.core.modules.KillEffectModules.Sound ks) {
        section(c, Tr.of("cobalmoon.killsound.which"));
        cy = vmChips(c, new String[]{Tr.of("cobalmoon.killsound.player"), Tr.of("cobalmoon.killsound.mob")},
                killSoundForPlayers ? 0 : 1, i -> killSoundForPlayers = i == 0);
        boolean pl = killSoundForPlayers;
        var target = ks.target(pl);
        infoRow(c, Tr.of("cobalmoon.killsound.current", ks.label(pl)), TEXT);
        List<String> choices = new ArrayList<>(), labels = new ArrayList<>();
        choices.add("none");
        labels.add(Tr.of("cobalmoon.killsound.none"));
        for (var k : dev.cobalmoon.core.modules.KillEffectModules.Sound.Kind.values()) {
            choices.add("kill:" + k.name());
            labels.add(Tr.of("cobalmoon.killsound." + k.name().toLowerCase(Locale.ROOT)));
        }
        var files = dev.cobalmoon.core.modules.CritSounds.sounds();
        if (files != null) for (String f : files.list()) {
            choices.add("file:" + f);
            labels.add("\u266a " + f);
        }
        killSoundRows(c, ks, target, choices, labels);
        section(c, Tr.of("cobalmoon.killsound.game"));
        settingRow(c, ks.filter, ks);
        List<String> game = dev.cobalmoon.core.modules.KillEffectModules.Sound.gameSounds(ks.filter.get(), 8);
        List<String> gameChoices = new ArrayList<>();
        for (String g : game) gameChoices.add("game:" + g);
        killSoundRows(c, ks, target, gameChoices, game);
        infoRow(c, Tr.of("cobalmoon.killsound.files"), FAINT);
        section(c, Tr.of("cobalmoon.menu.options"));
        for (Setting<?> s : ks.settings()) if (!s.isHidden()) settingRow(c, s, ks);
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : ks.settings()) s.reset();
            modules.markDirty(ks);
        });
        infoRow(c, Tr.of("cobalmoon.killsound.help"), FAINT);
    }

    private void killSoundRows(GuiCanvas c, dev.cobalmoon.core.modules.KillEffectModules.Sound ks,
                               dev.cobalmoon.api.setting.StringSetting target, List<String> choices, List<String> labels) {
        int rowH = d(30), g = d(6);
        for (int i = 0; i < choices.size(); i++) {
            String ch = choices.get(i);
            boolean sel = ch.equals(target.get()), hov = hover(rx, cy, rw, rowH);
            if (!measuring) {
                RoundRect.fill(c, rx, cy, rw, rowH, d(8), sel ? 0x402D55E0 : hov ? 0x1EA9C1FF : 0x10A9C1FF);
                RoundRect.ring(c, rx, cy, rw, rowH, d(8), sel ? COBALT_SOFT : BORDER);
            }
            int tw = d(56);
            text(c, Glass.ellipsize(c, labels.get(i), rw - tw - d(30), fs(12), sel), rx + d(12), cy + (rowH - fs(12)) / 2, fs(12), sel, sel ? TEXT : MUTED);
            hit(rx, cy, rw - tw - d(8), rowH, () -> { target.set(ch); modules.markDirty(ks); });
            if (!ch.equals("none")) {
                int bx = rx + rw - tw - d(4), by = cy + d(4);
                if (!measuring) Glass.button(c, bx, by, tw, rowH - d(8), Tr.of("cobalmoon.crit.test"), sel, hover(bx, by, tw, rowH - d(8)), true, fs(11));
                hit(bx, by, tw, rowH - d(8), () -> ks.playChoice(ch));
            }
            cy += rowH + g;
        }
    }

    // ---- FOV Changer editor ------------------------------------------------------------------------------

    /** What applies now, static or per state, the easing, a reset button and the notes. */
    private void fovEditor(GuiCanvas c, dev.cobalmoon.core.modules.FovChanger fc) {
        var now = fc.active();
        infoRow(c, Tr.of("cobalmoon.fov.now", now.isEmpty() ? Tr.of("cobalmoon.fov.state.none") : String.join(" + ", now)), OK);
        String[] titles = {"cobalmoon.fov.section.mode", "cobalmoon.fov.section.states", "cobalmoon.fov.section.smooth"};
        var sections = fc.sections();
        for (int i = 0; i < sections.size(); i++) {
            List<Setting<?>> shown = sections.get(i).stream().filter(s -> !s.isHidden()).toList();
            if (shown.isEmpty()) continue;
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : shown) settingRow(c, s, fc);
        }
        buttonRow(c, Tr.of("cobalmoon.fov.reset"), false, () -> {
            for (var s : fc.settings()) s.reset();
            modules.markDirty(fc);
        });
        infoRow(c, Tr.of("cobalmoon.fov.help"), FAINT);
    }

    // ---- F3 Display editor ------------------------------------------------------------------------------

    /** Minecraft's own group chooser, the size, the colours, a reset button and the limits. */
    private void f3Editor(GuiCanvas c, dev.cobalmoon.core.modules.F3Display f3) {
        section(c, Tr.of("cobalmoon.f3.section.what"));
        infoRow(c, Tr.of("cobalmoon.f3.what_help"), MUTED);
        buttonRow(c, Tr.of("cobalmoon.f3.open_options"), false,
                () -> dev.cobalmoon.core.compat.Platform.setScreen(new net.minecraft.client.gui.screens.debug.DebugOptionsScreen()));
        String[] titles = {"cobalmoon.f3.section.size", "cobalmoon.f3.section.look"};
        var sections = f3.sections();
        for (int i = 0; i < sections.size(); i++) {
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, f3);
        }
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : f3.settings()) s.reset();
            modules.markDirty(f3);
        });
        infoRow(c, Tr.of("cobalmoon.f3.help"), FAINT);
    }

    // ---- Inventory Tweaks editor -------------------------------------------------------------------------

    /** Each group with how it works, the lock key, clearing locks and a reset button. */
    private void inventoryEditor(GuiCanvas c, dev.cobalmoon.core.modules.InventoryTweaks it) {
        String[] titles = {"cobalmoon.inv.section.search", "cobalmoon.inv.section.labels", "cobalmoon.inv.section.drop",
                "cobalmoon.inv.section.screens", "cobalmoon.inv.section.hotbar"};
        String[] notes = {"cobalmoon.inv.search.help", "cobalmoon.inv.labels.help", "cobalmoon.inv.drop.help",
                "cobalmoon.inv.screens.help", "cobalmoon.inv.hotbar.help"};
        var sections = it.sections();
        for (int i = 0; i < sections.size(); i++) {
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, it);
            if (i == 0) {
                var k = it.key();
                infoRow(c, Tr.of("cobalmoon.inv.lock_key", k == null || k.isUnbound() ? Tr.of("cobalmoon.totem.key_none")
                        : k.getTranslatedKeyMessage().getString(), it.lockCount()), MUTED);
                if (it.lockCount() > 0) buttonRow(c, Tr.of("cobalmoon.inv.clear_locks"), false, () -> {
                    it.clearLocks();
                    modules.markDirty(it);
                });
            }
            infoRow(c, Tr.of(notes[i]), FAINT);
        }
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : it.settings()) s.reset();
            modules.markDirty(it);
        });
        infoRow(c, Tr.of("cobalmoon.inv.help"), FAINT);
    }

    // ---- Shields editor ----------------------------------------------------------------------------------

    /** The two state colours as a preview, the settings, a reset button and what it never changes. */
    private void shieldsEditor(GuiCanvas c, dev.cobalmoon.core.modules.Shields sh) {
        if (!measuring) {
            section(c, Tr.of("cobalmoon.shields.preview"));
            int w = (rw - d(36)) / 2, h = d(26);
            for (int i = 0; i < 2; i++) {
                int x = rx + i * (w + d(12));
                c.fill(x, cy, x + w, cy + h, sh.previewColor(i == 1));
                c.uiText(Tr.of(i == 0 ? "cobalmoon.shields.state_active" : "cobalmoon.shields.state_inactive"),
                        x + d(8), cy + (h - fs(11)) / 2, fs(11), true, 0xFF0A1022);
            }
            cy += h + d(8);
        }
        section(c, Tr.of("cobalmoon.shields.section"));
        for (Setting<?> s : sh.sections().get(0)) if (!s.isHidden()) settingRow(c, s, sh);
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : sh.settings()) s.reset();
            modules.markDirty(sh);
        });
        infoRow(c, Tr.of("cobalmoon.shields.help"), FAINT);
    }

    // ---- Mob Size editor --------------------------------------------------------------------------------

    /** A before/after preview of your own model, the players and mobs sections, each kind, a reset button and notes. */
    private void mobSizeEditor(GuiCanvas c, dev.cobalmoon.core.modules.MobSize ms) {
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player != null && !measuring) {
            section(c, Tr.of("cobalmoon.mobsize.preview"));
            int h = d(110), w = rw - d(24), half = w / 2;
            int base = d(34);
            int y0 = cy;
            c.fill(rx, y0, rx + w, y0 + h, 0x330A1226);
            dev.cobalmoon.core.compat.Platform.drawPlayerModel(c, player, rx, y0 + d(6), rx + half, y0 + h - d(14), base, 20f, 0f);
            dev.cobalmoon.core.compat.Platform.drawPlayerModel(c, player, rx + half, y0 + d(6), rx + w, y0 + h - d(14),
                    Math.round(base * ms.selfScale()), 20f, 0f);
            c.uiText(Tr.of("cobalmoon.mobsize.before"), rx + d(6), y0 + h - d(12), fs(10), false, FAINT);
            c.uiText(Tr.of("cobalmoon.mobsize.after"), rx + half + d(6), y0 + h - d(12), fs(10), false, FAINT);
            cy += h + d(6);
        }
        String[] titles = {"cobalmoon.mobsize.section.players", "cobalmoon.mobsize.section.mobs", "cobalmoon.mobsize.section.kinds"};
        var sections = ms.sections();
        for (int i = 0; i < sections.size(); i++) {
            List<Setting<?>> shown = sections.get(i).stream().filter(s -> !s.isHidden()).toList();
            if (shown.isEmpty()) continue;
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : shown) settingRow(c, s, ms);
        }
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : ms.settings()) s.reset();
            modules.markDirty(ms);
        });
        infoRow(c, Tr.of("cobalmoon.mobsize.help"), FAINT);
    }

    // ---- 2D Items editor -------------------------------------------------------------------------------

    /** Vanilla or sprite, the kinds of items, how sprites look, a reset button and the limits. */
    private void items2dEditor(GuiCanvas c, dev.cobalmoon.core.modules.TwoDItems ti) {
        String[] titles = {"cobalmoon.items2d.section.mode", "cobalmoon.items2d.section.kinds", "cobalmoon.items2d.section.look"};
        var sections = ti.sections();
        for (int i = 0; i < sections.size(); i++) {
            List<Setting<?>> shown = sections.get(i).stream().filter(s -> !s.isHidden()).toList();
            if (shown.isEmpty()) continue;
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : shown) settingRow(c, s, ti);
            if (i == 1) infoRow(c, Tr.of("cobalmoon.items2d.kinds_help"), FAINT);
        }
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : ti.settings()) s.reset();
            modules.markDirty(ti);
        });
        infoRow(c, Tr.of("cobalmoon.items2d.help"), FAINT);
    }

    // ---- Waila editor ----------------------------------------------------------------------------------

    /** What it describes, which details, how the label looks, a reset button and what it never shows. */
    private void wailaEditor(GuiCanvas c, dev.cobalmoon.core.modules.Waila wl) {
        String[] titles = {"cobalmoon.waila.section.what", "cobalmoon.waila.section.details", "cobalmoon.waila.section.look"};
        var sections = wl.sections();
        for (int i = 0; i < sections.size(); i++) {
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, wl);
            if (i == 2) infoRow(c, Tr.of("cobalmoon.waila.look_help"), FAINT);
        }
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : wl.settings()) s.reset();
            for (var el : wl.hudElements()) el.resetLayout();
            modules.markDirty(wl);
        });
        infoRow(c, Tr.of("cobalmoon.waila.help"), FAINT);
    }

    // ---- Menu Blur editor ------------------------------------------------------------------------------

    /** Strength and low-cost mode, then each kind of menu with its colour layer, a reset button and the notes. */
    private void menuBlurEditor(GuiCanvas c, dev.cobalmoon.core.modules.MenuBlur mb) {
        String[] titles = {"cobalmoon.menublur.section.strength", "cobalmoon.menublur.section.client",
                "cobalmoon.menublur.section.containers", "cobalmoon.menublur.section.pause"};
        var sections = mb.sections();
        for (int i = 0; i < sections.size(); i++) {
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, mb);
            if (i == 0) infoRow(c, Tr.of("cobalmoon.menublur.cost"), FAINT);
        }
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : mb.settings()) s.reset();
            modules.markDirty(mb);
        });
        infoRow(c, Tr.of("cobalmoon.menublur.help"), FAINT);
    }

    // ---- Chunk Borders editor --------------------------------------------------------------------------

    /** Whether the borders show now (with a button that works like F3+G), the four parts, the key and a reset button. */
    private void chunkEditor(GuiCanvas c, dev.cobalmoon.core.modules.ChunkBorders cb) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        boolean shown = mc.level != null && dev.cobalmoon.core.modules.ChunkBorders.vanillaShown();
        infoRow(c, Tr.of(shown ? "cobalmoon.chunk.shown" : "cobalmoon.chunk.hidden"), shown ? OK : MUTED);
        if (mc.level != null) buttonRow(c, Tr.of(shown ? "cobalmoon.chunk.hide" : "cobalmoon.chunk.show"), false,
                dev.cobalmoon.core.modules.ChunkBorders::toggleVanilla);
        String[] titles = {"cobalmoon.chunk.section.grid", "cobalmoon.chunk.section.inner", "cobalmoon.chunk.section.outer",
                "cobalmoon.chunk.section.section"};
        var sections = cb.sections();
        for (int i = 0; i < sections.size(); i++) {
            section(c, Tr.of(titles[i]));
            for (Setting<?> s : sections.get(i)) if (!s.isHidden()) settingRow(c, s, cb);
        }
        var k = cb.key();
        infoRow(c, Tr.of("cobalmoon.chunk.key", k == null || k.isUnbound() ? Tr.of("cobalmoon.totem.key_none")
                : k.getTranslatedKeyMessage().getString()), FAINT);
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : cb.settings()) s.reset();
            modules.markDirty(cb);
        });
        infoRow(c, Tr.of("cobalmoon.chunk.help"), FAINT);
    }

    // ---- Custom Brightness editor ----------------------------------------------------------------------

    /** Mode buttons, the key, a reset button, how it shares the brightness with Gamma Utils and the server note. */
    private void brightnessEditor(GuiCanvas c, dev.cobalmoon.core.modules.CustomBrightness cb) {
        section(c, Tr.of("cobalmoon.brightness.mode"));
        var modes = dev.cobalmoon.core.modules.CustomBrightness.Mode.values();
        int g = d(6), bh = d(32), bw = (rw - g * (modes.length - 1)) / modes.length;
        for (int i = 0; i < modes.length; i++) {
            var md = modes[i];
            int bx = rx + i * (bw + g);
            boolean on = cb.modeSetting().get() == md;
            String l = Tr.of(cb.modeSetting().label(md));
            if (!measuring) Glass.button(c, bx, cy, bw, bh, Glass.ellipsize(c, l, bw - d(10), fs(12), true), on, hover(bx, cy, bw, bh), true, fs(12));
            hit(bx, cy, bw, bh, () -> { cb.modeSetting().set(md); modules.markDirty(cb); });
        }
        cy += bh + d(8);
        infoRow(c, Tr.of("cobalmoon.brightness.mode." + cb.modeSetting().get().name().toLowerCase(Locale.ROOT) + ".help"), FAINT);
        var gu = dev.cobalmoon.core.modules.GammaUtils.module();
        if (gu != null && gu.isEnabled()) noteBox(c, Tr.of("cobalmoon.brightness.gamma_on"), WARN);
        section(c, Tr.of("cobalmoon.gamma.keys_title"));
        gammaKeyRow(c, Tr.of("key.cobalmoon.brightness_cycle"), cb.key());
        buttonRow(c, Tr.of("cobalmoon.brightness.reset"), false, () -> {
            for (var s : cb.settings()) s.reset();
            modules.markDirty(cb);
        });
        infoRow(c, Tr.of("cobalmoon.brightness.how"), MUTED);
        noteBox(c, Tr.of("cobalmoon.brightness.servers"), WARN);
    }

    // ---- Food Saturation editor ----------------------------------------------------------------------

    /** A golden apple's values drawn with the current style, the estimate note and a reset button. */
    private void foodEditor(GuiCanvas c, dev.cobalmoon.core.modules.FoodSaturation fs) {
        section(c, Tr.of("cobalmoon.ratio.preview_title"));
        var pic = fs.sample();
        int sh = Minecraft.getInstance().getWindow().getGuiScaledHeight();
        int[] sz = pic.size(sh);
        double k = Math.min(dp * 2, (rw - d(24)) / (double) Math.max(1, sz[0]));
        int boxH = (int) Math.round(sz[1] * k) + d(24);
        if (!measuring) {
            RoundRect.fill(c, rx, cy, rw, boxH, d(10), 0xE0100A1E);
            RoundRect.ring(c, rx, cy, rw, boxH, d(10), BORDER);
            text(c, Tr.of("cobalmoon.food.sample"), rx + d(12), cy + d(6), fs(10), true, FAINT);
            c.push(rx + d(12), cy + d(18), (float) k);
            pic.draw(c, 0, 0, sh);
            c.pop();
        }
        cy += boxH + d(8);
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : fs.settings()) s.reset();
            modules.markDirty(fs);
        });
        infoRow(c, Tr.of("cobalmoon.food.how"), MUTED);
    }

    // ---- Shulkerbox Tooltips editor -------------------------------------------------------------------

    /** A sample box drawn with the current settings, the key (when used), a reset button and what data is shown. */
    private void shulkerEditor(GuiCanvas c, dev.cobalmoon.core.modules.ShulkerTooltips st) {
        section(c, Tr.of("cobalmoon.ratio.preview_title"));
        var sample = dev.cobalmoon.core.modules.ShulkerTooltips.sample(st.mode());
        int[] sz = dev.cobalmoon.core.modules.ShulkerTooltips.size(sample, 0);
        // as wide as the panel allows (the menu draws in real pixels), scaled by the setting relative to the default
        double k = (rw - d(24)) / (double) sz[0] * Math.min(1.0, st.scale());
        int pw = (int) Math.round(sz[0] * k), ph = (int) Math.round(sz[1] * k);
        int boxH = ph + d(24);
        if (!measuring) {
            RoundRect.fill(c, rx, cy, rw, boxH, d(10), 0x26101B3D);
            RoundRect.ring(c, rx, cy, rw, boxH, d(10), BORDER);
            st.draw(c, sample, rx + (rw - pw) / 2, cy + d(12), k);
        }
        cy += boxH + d(8);
        infoRow(c, Tr.of("cobalmoon.shulker.sample_note"), FAINT);

        if (st.triggerSetting().get() == dev.cobalmoon.core.modules.ShulkerTooltips.Trigger.KEY) {
            section(c, Tr.of("cobalmoon.gamma.keys_title"));
            gammaKeyRow(c, Tr.of("key.cobalmoon.shulker_preview"), st.key());
        }
        buttonRow(c, Tr.of("cobalmoon.shulker.reset"), false, () -> {
            for (var s : st.settings()) s.reset();
            modules.markDirty(st);
        });
        section(c, Tr.of("cobalmoon.shulker.data_title"));
        infoRow(c, Tr.of("cobalmoon.shulker.data"), MUTED);
    }

    // ---- Gamma Utils editor ------------------------------------------------------------------------

    private net.minecraft.client.KeyMapping bindingGamma;

    /** A key with a button to assign it (Esc cancels), a button to clear it and a note when another binding shares it. */
    private void gammaKeyRow(GuiCanvas c, String label, net.minecraft.client.KeyMapping key) {
        if (key == null) return;
        boolean binding = bindingGamma == key;
        String name = binding ? Tr.of("cobalmoon.freelook.press_key")
                : key.isUnbound() ? Tr.of("cobalmoon.gamma.unbound") : key.getTranslatedKeyMessage().getString();
        int h = d(32), cw = d(32), bw = Math.min(d(150), rw / 2);
        text(c, Glass.ellipsize(c, label, rw - bw - cw - d(16), fs(13), false), rx, cy + (h - fs(13)) / 2, fs(13), false, TEXT);
        int bx = rx + rw - bw - cw - d(6);
        if (!measuring) Glass.button(c, bx, cy, bw, h, Glass.ellipsize(c, name, bw - d(12), fs(12), true), binding, hover(bx, cy, bw, h), true, fs(12));
        hit(bx, cy, bw, h, () -> { commitNumber(); bindingGamma = binding ? null : key; });
        int xx = rx + rw - cw;
        if (!measuring) Glass.button(c, xx, cy, cw, h, "\u00D7", false, hover(xx, cy, cw, h), !key.isUnbound(), fs(13));
        hit(xx, cy, cw, h, () -> {
            if (key.isUnbound()) return;
            key.setKey(com.mojang.blaze3d.platform.InputConstants.UNKNOWN);
            net.minecraft.client.KeyMapping.resetMapping();
            Minecraft.getInstance().options.save();
        });
        cy += h + d(6);
        if (!key.isUnbound()) {
            List<String> others = new ArrayList<>();
            for (var k : Minecraft.getInstance().options.keyMappings) {
                if (k != key && !k.isUnbound() && k.same(key)) others.add(Tr.of(k.getName()));
            }
            if (!others.isEmpty()) noteBox(c, Tr.of("cobalmoon.gamma.conflict", String.join(", ", others)), WARN);
        }
    }

    /** Current value, the two values, keys, transition, limits, step, message and what happens when it is turned off. */
    private void gammaEditor(GuiCanvas c, dev.cobalmoon.core.modules.GammaUtils gu) {
        // status: the value in use, as a bar over the 0-1500% range
        section(c, Tr.of("cobalmoon.freelook.status_title"));
        double now = gu.isEnabled() ? gu.target() : dev.cobalmoon.core.modules.GammaUtils.vanillaPercent();
        String which = !gu.isEnabled() ? Tr.of("cobalmoon.gamma.status_off", dev.cobalmoon.core.modules.GammaUtils.vanillaPercent())
                : Tr.of(gu.toggled() ? "cobalmoon.gamma.status_alt" : "cobalmoon.gamma.status_normal", Math.round(now));
        int sh = d(46);
        if (!measuring) {
            RoundRect.fill(c, rx, cy, rw, sh, d(9), 0x14A9C1FF);
            RoundRect.ring(c, rx, cy, rw, sh, d(9), BORDER);
            int bx = rx + d(12), bw = rw - d(24), by = cy + sh - d(14), bh = d(5);
            RoundRect.fill(c, bx, by, bw, bh, bh / 2, 0x33A9C1FF);
            int fw = (int) Math.round(bw * Math.max(0, Math.min(1, now / dev.cobalmoon.core.modules.GammaUtils.MAX)));
            if (fw > 0) RoundRect.fill(c, bx, by, Math.max(bh, fw), bh, bh / 2, gu.isEnabled() ? 0xFFFFE066 : 0xFF55607A);
        }
        text(c, Glass.ellipsize(c, which, rw - d(24), fs(12), false), rx + d(12), cy + d(9), fs(12), false, TEXT);
        cy += sh + d(8);
        if (gu.isEnabled()) {
            buttonPair(c, Tr.of("cobalmoon.gamma.switch_now"), true, gu::switchValue,
                    Tr.of("cobalmoon.gamma.back_normal"), false, () -> { if (gu.toggled()) gu.switchValue(); else gu.normalSetting().set(gu.normalSetting().get()); });
        }

        section(c, Tr.of("cobalmoon.gamma.values_title"));
        settingRow(c, gu.normalSetting(), gu);
        settingRow(c, gu.alternateSetting(), gu);
        infoRow(c, Tr.of("cobalmoon.gamma.values.help"), FAINT);

        section(c, Tr.of("cobalmoon.gamma.keys_title"));
        gammaKeyRow(c, Tr.of("key.cobalmoon.gamma_toggle"), gu.toggleKey());
        gammaKeyRow(c, Tr.of("key.cobalmoon.gamma_up"), gu.upKey());
        gammaKeyRow(c, Tr.of("key.cobalmoon.gamma_down"), gu.downKey());
        settingRow(c, gu.stepSetting(), gu);
        infoRow(c, Tr.of("cobalmoon.gamma.step.help"), FAINT);
        settingRow(c, gu.messageSetting(), gu);

        section(c, Tr.of("cobalmoon.gamma.transition_title"));
        settingRow(c, gu.smoothSetting(), gu);
        if (gu.smoothSetting().get()) {
            settingRow(c, gu.speedSetting(), gu);
            infoRow(c, Tr.of("cobalmoon.gamma.speed.help"), FAINT);
        }

        section(c, Tr.of("cobalmoon.gamma.limits_title"));
        settingRow(c, gu.limitSetting(), gu);
        if (gu.limitSetting().get()) {
            settingRow(c, gu.minSetting(), gu);
            settingRow(c, gu.maxSetting(), gu);
            if (gu.minSetting().get() > gu.maxSetting().get()) noteBox(c, Tr.of("cobalmoon.gamma.limits_swapped"), WARN);
        }
        infoRow(c, Tr.of("cobalmoon.gamma.limits.help"), FAINT);

        section(c, Tr.of("cobalmoon.gamma.restore_title"));
        settingRow(c, gu.rememberSetting(), gu);
        infoRow(c, Tr.of("cobalmoon.gamma.restore.help", dev.cobalmoon.core.modules.GammaUtils.vanillaPercent()), MUTED);
        infoRow(c, Tr.of("cobalmoon.gamma.versions"), FAINT);
    }

    // ---- Visual Ratio editor -----------------------------------------------------------------------

    /** Ratio slider with the value, common ratios, "no distortion", a side-by-side preview and the server note. */
    private void visualRatioEditor(GuiCanvas c, dev.cobalmoon.core.modules.VisualRatio vr) {
        var setting = vr.ratioSetting();
        double r = setting.get(), win = dev.cobalmoon.core.modules.VisualRatio.windowAspect();
        double stretch = dev.cobalmoon.core.modules.VisualRatio.stretch(win, r);
        Runnable dirty = () -> modules.markDirty(vr);

        section(c, Tr.of("cobalmoon.ratio.title"));
        sliderRow(c, Tr.of("cobalmoon.ratio.ratio"), dev.cobalmoon.core.modules.VisualRatio.label(r)
                        + (dev.cobalmoon.core.modules.VisualRatio.label(r).contains(":") ? String.format(Locale.ROOT, "  (%.2f)", r) : ""),
                setting.fraction(), f -> { setting.setFraction(f); dirty.run(); });
        // common ratios
        double[][] presets = dev.cobalmoon.core.modules.VisualRatio.PRESETS;
        int g = d(6), bh = d(30), bw = (rw - g * (presets.length - 1)) / presets.length;
        for (int i = 0; i < presets.length; i++) {
            double pr = presets[i][0] / presets[i][1];
            String l = (int) presets[i][0] + ":" + (int) presets[i][1];
            int bx = rx + i * (bw + g);
            boolean on = Math.abs(pr - r) < 0.006;
            if (!measuring) Glass.button(c, bx, cy, bw, bh, l, on, hover(bx, cy, bw, bh), true, fs(12));
            hit(bx, cy, bw, bh, () -> { setting.set(pr); dirty.run(); });
        }
        cy += bh + d(10);
        String effect = Math.abs(stretch - 1) < 0.01 ? Tr.of("cobalmoon.ratio.effect_none")
                : Tr.of(stretch > 1 ? "cobalmoon.ratio.effect_wider" : "cobalmoon.ratio.effect_narrower",
                        Math.round(Math.abs(stretch - 1) * 100), dev.cobalmoon.core.modules.VisualRatio.label(win));
        infoRow(c, effect, TEXT);
        buttonRow(c, Tr.of("cobalmoon.ratio.restore"), false, () -> {
            setting.set(Math.max(dev.cobalmoon.core.modules.VisualRatio.MIN, Math.min(dev.cobalmoon.core.modules.VisualRatio.MAX, win)));
            dirty.run();
        });

        section(c, Tr.of("cobalmoon.ratio.preview_title"));
        ratioPreview(c, win, stretch);
        infoRow(c, Tr.of(vr.isEnabled() ? "cobalmoon.ratio.live" : "cobalmoon.ratio.off"), FAINT);
        noteBox(c, Tr.of("cobalmoon.ratio.note"), WARN);
    }

    /** Two small screens: the same figure as Minecraft draws it and stretched by the chosen ratio. */
    private void ratioPreview(GuiCanvas c, double win, double stretch) {
        int g = d(10), pw = (rw - g) / 2, ph = Math.min(d(120), (int) Math.round(pw / Math.max(1.0, win)));
        for (int k = 0; k < 2; k++) {
            String l = Tr.of(k == 0 ? "cobalmoon.ratio.preview_vanilla" : "cobalmoon.ratio.preview_ratio");
            text(c, Glass.ellipsize(c, l, pw, fs(11), true), rx + k * (pw + g), cy, fs(11), true, k == 1 ? SKY : MUTED);
        }
        cy += fs(11) + d(6);
        for (int k = 0; k < 2; k++) {
            int px = rx + k * (pw + g), py = cy;
            double sx = k == 0 ? 1 : stretch;
            if (!measuring) {
                RoundRect.fill(c, px, py, pw, ph, d(8), 0xFF0E1A3A);
                RoundRect.ring(c, px, py, pw, ph, d(8), k == 1 ? withAlpha(COBALT_SOFT, 0xAA) : BORDER);
                int cx = px + pw / 2, base = py + ph * 4 / 5;
                c.fill(px + d(2), base, px + pw - d(2), py + ph - d(2), 0xFF1E3B2A); // ground
                // a figure: head, body, legs, scaled horizontally
                int u = Math.max(2, ph / 18);
                rectC(c, cx - u * 2 * sx, base - u * 12, u * 4 * sx, u * 4, 0xFFE9C9A7);
                rectC(c, cx - u * 2 * sx, base - u * 8, u * 4 * sx, u * 5, COBALT_SOFT);
                rectC(c, cx - u * 2 * sx, base - u * 3, u * 4 * sx, u * 3, 0xFF2D3F75);
                // a round target next to it
                int r = u * 3, ox = (int) Math.round(u * 8 * sx);
                for (int yy = -r; yy <= r; yy++) {
                    double half = Math.sqrt(r * r - yy * yy) * sx;
                    rectC(c, cx + ox - half, base - u * 7 + yy, half * 2, 1, 0xFFFFC86B);
                }
            }
        }
        cy += ph + d(8);
    }

    private static void rectC(GuiCanvas c, double x, double y, double w, double h, int col) {
        int x0 = (int) Math.round(x), y0 = (int) Math.round(y);
        c.fill(x0, y0, x0 + Math.max(1, (int) Math.round(w)), y0 + Math.max(1, (int) Math.round(h)), col);
    }

    // ---- Mouse Tweaks editor -----------------------------------------------------------------------

    /** Each tweak with what it does under it; the wheel's own options only while the wheel tweak is on. */
    private void mouseTweaksEditor(GuiCanvas c, dev.cobalmoon.core.modules.MouseTweaks mt) {
        infoRow(c, Tr.of("cobalmoon.mousetweaks.where"), MUTED);

        section(c, Tr.of("cobalmoon.mousetweaks.rmb_title"));
        settingRow(c, mt.rmbSetting(), mt);
        infoRow(c, Tr.of("cobalmoon.mousetweaks.rmb.help"), FAINT);

        section(c, Tr.of("cobalmoon.mousetweaks.lmb_title"));
        settingRow(c, mt.lmbItemSetting(), mt);
        infoRow(c, Tr.of("cobalmoon.mousetweaks.lmb_item.help"), FAINT);
        settingRow(c, mt.lmbEmptySetting(), mt);
        infoRow(c, Tr.of("cobalmoon.mousetweaks.lmb_empty.help"), FAINT);

        section(c, Tr.of("cobalmoon.mousetweaks.wheel_title"));
        settingRow(c, mt.wheelSetting(), mt);
        infoRow(c, Tr.of("cobalmoon.mousetweaks.wheel.help"), FAINT);
        if (mt.wheelSetting().get()) {
            settingRow(c, mt.directionSetting(), mt);
            settingRow(c, mt.orderSetting(), mt);
            infoRow(c, Tr.of("cobalmoon.mousetweaks.order.help"), FAINT);
            settingRow(c, mt.scalingSetting(), mt);
            settingRow(c, mt.perStepSetting(), mt);
            infoRow(c, Tr.of("cobalmoon.mousetweaks.per_step.help"), FAINT);
        }
        noteBox(c, Tr.of("cobalmoon.mousetweaks.clicks"), WARN);
    }

    // ---- Firework Fixed editor ---------------------------------------------------------------------

    /** Status (off / ready / working now) and what Minecraft already does versus what the module changes. */
    private void fireworkEditor(GuiCanvas c, dev.cobalmoon.core.modules.FireworkFixed ff) {
        section(c, Tr.of("cobalmoon.freelook.status_title"));
        var p = Minecraft.getInstance().player;
        boolean gliding = p != null && p.isFallFlying();
        boolean live = ff.isEnabled() && gliding;
        String status = Tr.of(!ff.isEnabled() ? "cobalmoon.firework.status_off" : live ? "cobalmoon.firework.status_live" : "cobalmoon.firework.status_ready");
        int sh = d(34);
        if (!measuring) {
            RoundRect.fill(c, rx, cy, rw, sh, d(9), live ? 0x334ADE9B : 0x14A9C1FF);
            RoundRect.ring(c, rx, cy, rw, sh, d(9), live ? 0x804ADE9B : BORDER);
            int dot = d(8);
            RoundRect.fill(c, rx + d(12), cy + (sh - dot) / 2, dot, dot, dot / 2, !ff.isEnabled() ? 0xFF55607A : live ? 0xFF4ADE9B : 0xFF5B86FF);
        }
        text(c, Glass.ellipsize(c, status, rw - d(40), fs(12), false), rx + d(28), cy + (sh - fs(12)) / 2, fs(12), false, TEXT);
        cy += sh + d(10);

        section(c, Tr.of("cobalmoon.firework.version_title"));
        infoRow(c, Tr.of("cobalmoon.firework.vanilla", dev.cobalmoon.api.Cobalmoon.api().minecraftVersion()), MUTED);
        infoRow(c, Tr.of("cobalmoon.firework.fixes"), TEXT);
        infoRow(c, Tr.of("cobalmoon.firework.safe"), FAINT);
    }

    // ---- Chat Macros editor ------------------------------------------------------------------------

    private static final int ERROR = 0xFFFF8A94;
    /** The macro being edited, the one waiting for a key and the one whose delete needs a second click (ids). */
    private String macroSel, bindingMacro, deleteArmed;
    private boolean swallowChar;
    private final StringSetting macroName = new StringSetting("macro_name", "cobalmoon.macros.name", "", ChatMacros.MAX_NAME);
    private final StringSetting macroText = new StringSetting("macro_text", "cobalmoon.macros.text", "", ChatMacros.MAX_TEXT);

    /** Opens a macro in the editor (also for tests). */
    public void editMacro(String id) {
        ChatMacros cm = ChatMacros.module();
        ChatMacros.Macro m = cm == null ? null : cm.find(id);
        macroSel = m == null ? null : m.id();
        bindingMacro = null;
        deleteArmed = null;
        textFocus = null;
        if (m != null) {
            macroName.set(m.name());
            macroText.set(m.text());
        }
    }

    /** A rounded note in a colour (warnings, errors), wrapped to the panel width. */
    private void noteBox(GuiCanvas c, String s, int color) {
        List<String> lines = Glass.wrap(c, s, rw - d(24), fs(12), false, 8);
        int nh = d(12) * 2 + lines.size() * (fs(12) + d(4)) - d(4);
        if (!measuring) {
            RoundRect.fill(c, rx, cy, rw, nh, d(10), withAlpha(color, 0x24));
            RoundRect.ring(c, rx, cy, rw, nh, d(10), withAlpha(color, 0x66));
        }
        int ly = cy + d(12);
        for (String l : lines) {
            text(c, l, rx + d(12), ly, fs(12), false, color);
            ly += fs(12) + d(4);
        }
        cy += nh + d(10);
    }

    /** The list (select, switch on/off), the selected macro's fields, key, mode and actions, then the local history. */
    private void chatMacrosEditor(GuiCanvas c, ChatMacros cm) {
        List<ChatMacros.Macro> list = cm.macros();
        ChatMacros.Macro sel = macroSel == null ? null : cm.find(macroSel);
        if (sel == null) macroSel = null;
        boolean anySend = list.stream().anyMatch(m -> m.mode() == ChatMacros.Mode.SEND);
        if (anySend && (sel == null || sel.mode() != ChatMacros.Mode.SEND)) noteBox(c, Tr.of("cobalmoon.macros.send_warning"), WARN);

        section(c, Tr.of("cobalmoon.macros.list_title", list.size(), ChatMacros.MAX_MACROS));
        if (list.isEmpty()) infoRow(c, Tr.of("cobalmoon.macros.empty"), MUTED);
        for (ChatMacros.Macro m : list) macroRow(c, cm, m, m.id().equals(macroSel));
        if (list.size() < ChatMacros.MAX_MACROS) {
            buttonRow(c, Tr.of("cobalmoon.macros.new"), true, () -> {
                ChatMacros.Macro n = cm.create(Tr.of("cobalmoon.macros.default_name"));
                if (n != null) editMacro(n.id());
            });
        } else {
            infoRow(c, Tr.of("cobalmoon.macros.full", ChatMacros.MAX_MACROS), WARN);
        }

        if (sel != null) macroDetails(c, cm, sel);

        section(c, Tr.of("cobalmoon.macros.history_title"));
        if (!cm.historySetting().get()) {
            infoRow(c, Tr.of("cobalmoon.macros.history_off", ChatMacros.MAX_HISTORY), FAINT);
        } else if (cm.history().isEmpty()) {
            infoRow(c, Tr.of("cobalmoon.macros.history_empty"), FAINT);
        } else {
            int shown = 0;
            for (ChatMacros.HistoryEntry e : cm.history()) {
                if (shown++ >= 8) break;
                String time = java.time.Instant.ofEpochMilli(e.time()).atZone(java.time.ZoneId.systemDefault())
                        .toLocalTime().withNano(0).toString();
                String how = Tr.of(e.mode() == ChatMacros.Mode.SEND ? "cobalmoon.macros.history_sent" : "cobalmoon.macros.history_filled");
                text(c, Glass.ellipsize(c, time + "  ·  " + e.name() + "  ·  " + how, rw, fs(12), false), rx, cy, fs(12), false, TEXT);
                cy += fs(12) + d(4);
                text(c, Glass.ellipsize(c, e.text(), rw - d(10), fs(11), false), rx + d(10), cy, fs(11), false, FAINT);
                cy += fs(11) + d(10);
            }
            buttonRow(c, Tr.of("cobalmoon.macros.history_clear"), false, cm::clearHistory);
        }
    }

    private void macroRow(GuiCanvas c, ChatMacros cm, ChatMacros.Macro m, boolean selectedRow) {
        int h = d(54), pad = d(12);
        boolean hov = hover(rx, cy, rw, h);
        List<ChatMacros.Problem> problems = ChatMacros.problems(m);
        if (!measuring) {
            RoundRect.fill(c, rx, cy, rw, h, d(10), selectedRow ? 0x332D55E0 : hov ? CARD_HOVER : CARD);
            RoundRect.ring(c, rx, cy, rw, h, d(10), selectedRow ? withAlpha(COBALT_SOFT, 0xCC) : hov ? BORDER_STRONG : BORDER);
        }
        // on/off switch
        int tw = d(34), th = d(20), tx = rx + pad, ty = cy + (h - th) / 2;
        if (!measuring) Glass.toggle(c, tx, ty, tw, th, anim("macro." + m.id(), m.enabled()), hover(tx, ty, tw, th), true);
        // key badge, mode under it
        String key = ChatMacros.keyLabel(m.key());
        int kw = Math.min(rw / 3, Math.max(d(34), c.uiWidth(key, fs(12), true) + d(18))), kh = d(24);
        int kx = rx + rw - pad - kw, ky = cy + d(7);
        if (!measuring) {
            RoundRect.fill(c, kx, ky, kw, kh, d(7), FIELD);
            RoundRect.ring(c, kx, ky, kw, kh, d(7), m.key().isEmpty() ? withAlpha(ERROR, 0x80) : BORDER_STRONG);
        }
        String kt = Glass.ellipsize(c, key, kw - d(10), fs(12), true);
        text(c, kt, kx + (kw - c.uiWidth(kt, fs(12), true)) / 2, ky + (kh - fs(12)) / 2, fs(12), true, m.key().isEmpty() ? ERROR : SKY);
        boolean send = m.mode() == ChatMacros.Mode.SEND;
        String mode = Tr.of(send ? "cobalmoon.macros.mode.send_short" : "cobalmoon.macros.mode.fill_short");
        int mw = c.uiWidth(mode, fs(10), false);
        text(c, mode, kx + kw - mw, ky + kh + d(4), fs(10), false, send ? WARN : FAINT);
        // name, then the text (or what is missing)
        int lx = tx + tw + d(12), lw = Math.max(d(20), Math.min(kx, kx + kw - mw) - d(10) - lx);
        text(c, Glass.ellipsize(c, ChatMacros.displayName(m), lw, fs(13), true), lx, cy + d(10), fs(13), true, m.enabled() ? TEXT : FAINT);
        String sub = problems.isEmpty() ? ChatMacros.normalize(m.text()) : Tr.of(ChatMacros.problemKey(problems.get(0)));
        text(c, Glass.ellipsize(c, sub, lw, fs(11), false), lx, cy + d(31), fs(11), false, problems.isEmpty() ? MUTED : ERROR);
        String id = m.id();
        hit(rx, cy, rw, h, () -> {
            if (id.equals(macroSel)) macroSel = null;
            else editMacro(id);
        });
        hit(tx - d(4), ty - d(6), tw + d(8), th + d(12), () -> {
            ChatMacros.Macro cur = cm.find(id);
            if (cur != null) {
                cm.update(cur.withEnabled(!cur.enabled()));
                soundPositive = !cur.enabled();
            }
        });
        cy += h + d(8);
    }

    private void macroDetails(GuiCanvas c, ChatMacros cm, ChatMacros.Macro sel) {
        String id = sel.id();
        // the fields follow the macro unless they are being typed in
        if (textFocus != macroName) macroName.set(sel.name());
        if (textFocus != macroText) macroText.set(sel.text());
        section(c, Tr.of("cobalmoon.macros.edit_title"));
        textRow(c, Tr.of("cobalmoon.macros.name"), macroName, () -> {
            ChatMacros.Macro cur = cm.find(id);
            if (cur != null) cm.update(cur.withName(macroName.get()));
        });
        textRow(c, Tr.of("cobalmoon.macros.text"), macroText, () -> {
            ChatMacros.Macro cur = cm.find(id);
            if (cur != null) cm.update(cur.withText(macroText.get()));
        });
        String norm = ChatMacros.normalize(sel.text());
        String kind = norm.isEmpty() ? "" : Tr.of(ChatMacros.isCommand(sel) ? "cobalmoon.macros.kind_command" : "cobalmoon.macros.kind_chat");
        infoRow(c, (kind.isEmpty() ? "" : kind + "  ·  ") + sel.text().length() + "/" + ChatMacros.MAX_TEXT, FAINT);
        for (ChatMacros.Problem p : ChatMacros.problems(sel)) {
            if (p != ChatMacros.Problem.NO_KEY) noteBox(c, Tr.of(ChatMacros.problemKey(p) + ".help"), ERROR);
        }
        if (ChatMacros.isPrivate(sel.text())) infoRow(c, Tr.of("cobalmoon.macros.private"), MUTED);

        // key
        section(c, Tr.of("cobalmoon.macros.key_title"));
        boolean binding = id.equals(bindingMacro);
        String keyName = binding ? Tr.of("cobalmoon.freelook.press_key")
                : sel.key().isEmpty() ? Tr.of("cobalmoon.macros.no_key") : ChatMacros.keyLabel(sel.key());
        int h = d(34), bw = Math.min(d(190), rw * 3 / 5);
        text(c, Glass.ellipsize(c, Tr.of("cobalmoon.macros.key"), rw - bw - d(10), fs(13), false), rx, cy + (h - fs(13)) / 2, fs(13), false, TEXT);
        int bx = rx + rw - bw;
        if (!measuring) Glass.button(c, bx, cy, bw, h, Glass.ellipsize(c, keyName, bw - d(12), fs(12), true), binding, hover(bx, cy, bw, h), true, fs(12));
        hit(bx, cy, bw, h, () -> {
            commitNumber();
            bindingMacro = binding ? null : id;
        });
        cy += h + d(8);
        if (sel.key().isEmpty()) {
            noteBox(c, Tr.of("cobalmoon.macros.problem.no_key.help"), ERROR);
        } else {
            buttonRow(c, Tr.of("cobalmoon.macros.key_clear"), false, () -> {
                ChatMacros.Macro cur = cm.find(id);
                if (cur != null) cm.update(cur.withKey(""));
                bindingMacro = null;
            });
            String kl = ChatMacros.keyLabel(sel.key());
            ChatMacros.KeyConflicts game = ChatMacros.gameConflicts(sel.key());
            if (game.chatKey()) {
                noteBox(c, Tr.of("cobalmoon.macros.conflict_chat", kl), ERROR);
            } else if (!game.names().isEmpty()) {
                noteBox(c, Tr.of("cobalmoon.macros.conflict_game", kl, String.join(", ", game.names())), WARN);
            }
            List<ChatMacros.Macro> shared = ChatMacros.sharingKey(cm.macros(), sel);
            if (!shared.isEmpty()) {
                List<String> names = new ArrayList<>();
                for (ChatMacros.Macro o : shared) names.add(ChatMacros.displayName(o));
                boolean wins = sel.enabled() && ChatMacros.forKey(cm.macros(), sel.key()) == sel;
                noteBox(c, Tr.of(wins ? "cobalmoon.macros.conflict_macro_wins" : "cobalmoon.macros.conflict_macro_loses", kl, String.join(", ", names)), WARN);
            }
        }

        // mode
        section(c, Tr.of("cobalmoon.macros.mode_title"));
        boolean send = sel.mode() == ChatMacros.Mode.SEND;
        buttonPair(c, Tr.of("cobalmoon.macros.mode.fill"), !send, () -> {
            ChatMacros.Macro cur = cm.find(id);
            if (cur != null) cm.update(cur.withMode(ChatMacros.Mode.FILL));
        }, Tr.of("cobalmoon.macros.mode.send"), send, () -> {
            ChatMacros.Macro cur = cm.find(id);
            if (cur != null) cm.update(cur.withMode(ChatMacros.Mode.SEND));
        });
        infoRow(c, Tr.of(send ? "cobalmoon.macros.mode.send.desc" : "cobalmoon.macros.mode.fill.desc"), MUTED);
        if (send) noteBox(c, Tr.of("cobalmoon.macros.send_warning"), WARN);
        toggleRow(c, Tr.of("cobalmoon.macros.enabled"), sel.enabled(), () -> {
            ChatMacros.Macro cur = cm.find(id);
            if (cur != null) cm.update(cur.withEnabled(!cur.enabled()));
        }, "macro." + id);

        // order, copy, delete
        section(c, Tr.of("cobalmoon.macros.actions_title"));
        buttonPair(c, Tr.of("cobalmoon.macros.up"), false, () -> cm.move(id, -1), Tr.of("cobalmoon.macros.down"), false, () -> cm.move(id, 1));
        boolean armed = id.equals(deleteArmed);
        buttonPair(c, Tr.of("cobalmoon.macros.duplicate"), false, () -> {
            ChatMacros.Macro copy = cm.duplicate(id, Tr.of("cobalmoon.macros.copy_suffix"));
            if (copy != null) editMacro(copy.id());
        }, Tr.of(armed ? "cobalmoon.macros.delete_confirm" : "cobalmoon.macros.delete"), armed, () -> {
            if (id.equals(deleteArmed)) {
                cm.delete(id);
                macroSel = null;
                deleteArmed = null;
            } else {
                deleteArmed = id;
            }
        });
    }

    // ---- Hit Colour editor --------------------------------------------------------------------------

    /** A small figure, as it looks normally and as it flashes (blended like the game's entity shader). */
    private static final int[] HIT_FIGURE = {
            0, 0, 1, 1, 1, 1, 0, 0,
            0, 0, 1, 2, 2, 1, 0, 0,
            0, 0, 2, 3, 3, 2, 0, 0,
            0, 0, 2, 2, 2, 2, 0, 0,
            0, 4, 4, 4, 4, 4, 4, 0,
            4, 4, 5, 4, 4, 5, 4, 4,
            2, 4, 4, 4, 4, 4, 4, 2,
            2, 4, 5, 4, 4, 5, 4, 2,
            0, 4, 4, 4, 4, 4, 4, 0,
            0, 6, 6, 6, 6, 6, 6, 0,
            0, 6, 6, 0, 0, 6, 6, 0,
            0, 6, 6, 0, 0, 6, 6, 0,
            0, 7, 7, 0, 0, 7, 7, 0};
    private static final int[] HIT_PALETTE = {0, 0x3B2A1E, 0xC69C7A, 0x3A5BA8, 0x2E9E9A, 0x237573, 0x3B3F8C, 0x55565E};

    private void hitColorEditor(GuiCanvas c, dev.cobalmoon.core.modules.HitColorModule hc) {
        section(c, Tr.of("cobalmoon.menu.preview"));
        int bh = d(150);
        if (!measuring) hitColorPreview(c, rx, cy, rw, bh, hc);
        cy += bh + d(10);
        section(c, Tr.of("cobalmoon.ring.colour_title"));
        paletteRow(c, hc.colorSetting(), "hitcolor.hex");
    }

    private void hitColorPreview(GuiCanvas c, int x, int y, int w, int h, dev.cobalmoon.core.modules.HitColorModule hc) {
        RoundRect.gradient(c, x, y, w, h, d(10), 0xE6142046, 0xE6070C1C);
        RoundRect.ring(c, x, y, w, h, d(10), BORDER);
        // a hit, its duration, its fade, then a pause; the same strength curve as in game
        double dur = hc.setting("duration").get() instanceof Number n ? n.doubleValue() : 0.5;
        double fd = hc.setting("fade").get() instanceof Number n2 ? n2.doubleValue() : 0.15;
        long cycle = Math.round((dur + fd + 0.7) * 1000);
        long t = System.currentTimeMillis() % cycle;
        float level = hc.isEnabled() ? dev.cobalmoon.core.modules.HitColorModule.level(t, dur, fd) : 0f;
        int[] rows = dev.cobalmoon.core.modules.HitColorModule.rows(hc.colorSetting().get(), hc.opacity());
        float now = level <= 0 ? 0f : dev.cobalmoon.core.modules.HitColorModule.effectOf(rows[dev.cobalmoon.core.modules.HitColorModule.rowFor(level)]);
        float full = dev.cobalmoon.core.modules.HitColorModule.effectOf(rows[rows.length - 1]);
        int cell = Math.max(2, Math.min((h - d(40)) / 13, (w / 2 - d(30)) / 8));
        int fw = cell * 8, fh = cell * 13, top = y + d(12);
        String[] labels = {Tr.of("cobalmoon.hitcolor.at_peak"), Tr.of("cobalmoon.hitcolor.live")};
        float[] effects = {full, now};
        for (int k = 0; k < 2; k++) {
            int cx = x + w * (2 * k + 1) / 4 - fw / 2;
            for (int i = 0; i < HIT_FIGURE.length; i++) {
                int p = HIT_FIGURE[i];
                if (p == 0) continue;
                int base = HIT_PALETTE[p];
                int col = blend(hc.colorSetting().get(), base, effects[k]);
                int px = cx + (i % 8) * cell, py = top + (i / 8) * cell;
                c.fill(px, py, px + cell, py + cell, 0xFF000000 | col);
            }
            String l = labels[k] + "  " + Math.round(effects[k] * 100) + " %";
            int lw = Math.min(w / 2 - d(10), c.uiWidth(l, fs(11), false));
            c.uiText(Glass.ellipsize(c, l, w / 2 - d(10), fs(11), false), x + w * (2 * k + 1) / 4 - lw / 2, top + fh + d(8), fs(11), false, MUTED);
        }
    }

    /** The entity shader's blend: mix(hit, base, 1 - effect). */
    private static int blend(int hit, int base, float effect) {
        int r = Math.round(((base >> 16) & 0xFF) * (1 - effect) + ((hit >> 16) & 0xFF) * effect);
        int g = Math.round(((base >> 8) & 0xFF) * (1 - effect) + ((hit >> 8) & 0xFF) * effect);
        int b = Math.round((base & 0xFF) * (1 - effect) + (hit & 0xFF) * effect);
        return (r << 16) | (g << 8) | b;
    }

    // ---- Hitbox editor ------------------------------------------------------------------------------

    /** Preview (a figure in its box, turning slowly), then the palette and hex field. */
    private void hitboxEditor(GuiCanvas c, dev.cobalmoon.core.modules.Hitbox hb) {
        section(c, Tr.of("cobalmoon.menu.preview"));
        int bh = d(170);
        if (!measuring) hitboxPreview(c, rx, cy, rw, bh, hb);
        cy += bh + d(10);
        if (hb.drawsOutline()) {
            section(c, Tr.of("cobalmoon.ring.colour_title"));
            paletteRow(c, hb.colorSetting(), "hitbox.hex");
        }
        if (hb.drawsFill()) {
            section(c, Tr.of("cobalmoon.hitbox.fill_color"));
            paletteRow(c, hb.fillColorSetting(), "hitbox.fill.hex");
        }
    }

    private void hitboxPreview(GuiCanvas c, int x, int y, int w, int h, dev.cobalmoon.core.modules.Hitbox hb) {
        RoundRect.gradient(c, x, y, w, h, d(10), 0xE6142046, 0xE6070C1C);
        RoundRect.ring(c, x, y, w, h, d(10), BORDER);
        boolean on = hb.isEnabled();
        float cx = x + w / 2f, feet = y + h * 0.84f, bodyH = h * 0.68f;
        float half = bodyH * 0.6f / 1.8f / 2f; // a player's box: 0.6 wide, 1.8 tall
        // the figure
        int fw = Math.round(half * 1.5f), top = Math.round(feet - bodyH);
        RoundRect.fill(c, Math.round(cx - fw / 2f), top + Math.round(fw * 0.9f), fw, Math.round(bodyH - fw * 0.9f), Math.max(2, fw / 4), 0xCC2A3A66);
        RoundRect.fill(c, Math.round(cx - fw * 0.32f), top, Math.round(fw * 0.64f), Math.round(fw * 0.64f), Math.max(2, fw / 5), 0xCC2A3A66);
        // the box, seen from a little above and turning, its corners projected
        double a = (System.nanoTime() / 1e9) * 0.6;
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a), squash = 0.35f;
        float[][] base = {{-half, -half}, {half, -half}, {half, half}, {-half, half}};
        float[][] lo = new float[4][], hi = new float[4][];
        for (int i = 0; i < 4; i++) {
            float bx = base[i][0] * cos - base[i][1] * sin, bz = base[i][0] * sin + base[i][1] * cos;
            lo[i] = new float[]{cx + bx, feet + bz * squash};
            hi[i] = new float[]{cx + bx, feet - bodyH + bz * squash};
        }
        if (hb.drawsFill()) { // the see-through sides
            int fill = hb.fillArgb(0, System.nanoTime());
            if (!on) fill = (fill & 0x00FFFFFF) | (((fill >>> 24) / 3) << 24);
            for (int i = 0; i < 4; i++) {
                int j = (i + 1) % 4;
                polyFill(c, new float[][]{lo[i], lo[j], hi[j], hi[i]}, fill);
            }
        }
        int argb = hb.argb(0, System.nanoTime());
        if (!on) argb = (argb & 0x00FFFFFF) | (((argb >>> 24) / 3) << 24);
        float t = Math.max(1f, hb.thickness() * gs * 0.5f);
        for (int i = 0; hb.drawsOutline() && i < 4; i++) {
            int j = (i + 1) % 4;
            line(c, lo[i][0], lo[i][1], lo[j][0], lo[j][1], t, argb);
            line(c, hi[i][0], hi[i][1], hi[j][0], hi[j][1], t, argb);
            line(c, lo[i][0], lo[i][1], hi[i][0], hi[i][1], t, argb);
        }
        if (!on) {
            String s = Tr.of("cobalmoon.menu.preview_off");
            int sw = Math.min(w - d(20), c.uiWidth(s, fs(11), false));
            c.uiText(Glass.ellipsize(c, s, w - d(20), fs(11), false), x + (w - sw) / 2, y + d(10), fs(11), false, FAINT);
        }
    }

    // ---- Target Ring editor ------------------------------------------------------------------------

    /** Something the pointer draws on: pressed, dragged (both in real pixels) and released. */
    private interface Paint {
        void down(double x, double y, boolean erase);

        void drag(double x, double y);

        void up();
    }

    private record PaintArea(int x, int y, int w, int h, Paint paint) {
        boolean contains(double px, double py) { return px >= x && px < x + w && py >= y && py < y + h; }
    }

    private record ZoomArea(int x, int y, int w, int h, java.util.function.BiConsumer<Double, double[]> zoom) {}

    private final List<PaintArea> paints = new ArrayList<>();
    private final List<ZoomArea> zooms = new ArrayList<>();
    private Paint painting;
    private float shapeZoom = 1f, shapePanX, shapePanY; // pan in cells, from the centre
    private int[] linePreviewEnd;

    private void paintArea(int x, int y, int w, int h, Paint p) {
        if (measuring) return;
        Hit hit = clipped(x, y, w, h, null, null);
        if (hit.w > 0 && hit.h > 0) paints.add(new PaintArea(hit.x, hit.y, hit.w, hit.h, p));
    }

    /** Preview, colour, presets and (for Custom) the shape editor, above the module's other options. */
    private void ringEditor(GuiCanvas c, dev.cobalmoon.core.modules.TargetRing tr) {
        section(c, Tr.of("cobalmoon.menu.preview"));
        int bh = d(180);
        if (!measuring) ringPreview(c, rx, cy, rw, bh, tr);
        cy += bh + d(10);

        if (tr.shape() == dev.cobalmoon.core.targetring.RingShapes.Shape.CUSTOM) shapeEditor(c, tr);
        settingRow(c, tr.smoothSetting(), tr);

        section(c, Tr.of("cobalmoon.ring.colour_title"));
        paletteRow(c, tr.colorSetting(), "ring.hex");

        section(c, Tr.of("cobalmoon.ring.presets"));
        List<String> names = tr.presetNames();
        if (names.isEmpty()) infoRow(c, Tr.of("cobalmoon.ring.presets_empty"), FAINT);
        for (int i = 0; i < names.size(); i++) {
            int idx = i;
            int h = d(34), bw = d(74), dw = d(34);
            boolean hov = hover(rx, cy, rw, h);
            if (!measuring) {
                RoundRect.fill(c, rx, cy, rw, h, d(9), hov ? 0x26A9C1FF : 0x14A9C1FF);
                RoundRect.ring(c, rx, cy, rw, h, d(9), BORDER);
            }
            text(c, Glass.ellipsize(c, names.get(i), rw - bw - dw - d(30), fs(13), false), rx + d(12), cy + (h - fs(13)) / 2, fs(13), false, TEXT);
            int ax = rx + rw - bw - dw - d(10);
            if (!measuring) Glass.button(c, ax, cy + d(4), bw, h - d(8), Tr.of("cobalmoon.ring.preset_apply"), true, hover(ax, cy + d(4), bw, h - d(8)), true, fs(12));
            hit(ax, cy + d(4), bw, h - d(8), () -> { tr.applyPreset(idx); modules.markDirty(tr); });
            int dx = rx + rw - dw - d(4);
            if (!measuring) Glass.button(c, dx, cy + d(4), dw, h - d(8), "×", false, hover(dx, cy + d(4), dw, h - d(8)), true, fs(14));
            hit(dx, cy + d(4), dw, h - d(8), () -> { tr.deletePreset(idx); modules.markDirty(tr); soundPositive = false; });
            cy += h + d(6);
        }
        buttonRow(c, Tr.of("cobalmoon.ring.preset_save"), false, () -> { tr.savePreset(); modules.markDirty(tr); });
    }

    /**
     * The ring as it looks in game, from slightly above, spinning around a standing figure: the half behind the
     * figure is drawn first, the half in front after it.
     */
    private void ringPreview(GuiCanvas c, int x, int y, int w, int h, dev.cobalmoon.core.modules.TargetRing tr) {
        RoundRect.gradient(c, x, y, w, h, d(10), 0xE6142046, 0xE6070C1C);
        RoundRect.ring(c, x, y, w, h, d(10), BORDER);
        boolean on = tr.isEnabled();
        float cx = x + w / 2f, feet = y + h * 0.78f;
        float bodyH = h * 0.62f, R = Math.min(w * 0.36f, h * 0.55f), squash = 0.36f;
        var p = tr.preview(System.nanoTime());
        // floor shadow
        c.fill(Math.round(cx - R), Math.round(feet), Math.round(cx + R), Math.round(feet) + 1, 0x18A9C1FF);
        for (int pass = 0; pass < 2; pass++) {
            boolean front = pass == 1;
            if (p.body()) {
                // body mode: the figure, then the symbol standing in front of it, facing us
                if (!front) continue;
                int fw = Math.round(R * 0.42f), top = Math.round(feet - bodyH);
                RoundRect.fill(c, Math.round(cx - fw / 2f), top + Math.round(fw * 0.9f), fw, Math.round(bodyH - fw * 0.9f), Math.max(2, fw / 4), 0xCC2A3A66);
                RoundRect.fill(c, Math.round(cx - fw * 0.32f), top, Math.round(fw * 0.64f), Math.round(fw * 0.64f), Math.max(2, fw / 5), 0xCC2A3A66);
                float mid = feet - bodyH * 0.5f, rb = bodyH * 0.36f;
                for (var layer : p.layers()) {
                    for (var q : layer.quads()) {
                        float[][] pts = new float[4][];
                        float[][] uv = {{q.x0(), q.y0()}, {q.x0(), q.y1()}, {q.x1(), q.y1()}, {q.x1(), q.y0()}};
                        for (int k = 0; k < 4; k++) {
                            float u = uv[k][0], v = uv[k][1];
                            pts[k] = new float[]{cx + (u * layer.cos() - v * layer.sin()) * rb, mid + (u * layer.sin() + v * layer.cos()) * rb};
                        }
                        polyFill(c, pts, on ? q.argb() : (q.argb() & 0x00FFFFFF) | (((q.argb() >>> 24) / 3) << 24));
                    }
                }
                for (var pl : p.pillars()) {
                    float px = cx + pl.x() * R, py = feet + pl.z() * R * squash;
                    int pw = Math.max(2, Math.round(pl.width() * R));
                    c.gradient(Math.round(px - pw / 2f), Math.round(py - bodyH * pl.height()), Math.round(px + pw / 2f), Math.round(py),
                            pl.argb() & 0x00FFFFFF, pl.argb());
                }
                continue;
            }
            if (front) {
                // the figure: a simple glass silhouette
                int fw = Math.round(R * 0.42f), top = Math.round(feet - bodyH);
                RoundRect.fill(c, Math.round(cx - fw / 2f), top + Math.round(fw * 0.9f), fw, Math.round(bodyH - fw * 0.9f), Math.max(2, fw / 4), 0xCC2A3A66);
                RoundRect.fill(c, Math.round(cx - fw * 0.32f), top, Math.round(fw * 0.64f), Math.round(fw * 0.64f), Math.max(2, fw / 5), 0xCC2A3A66);
            }
            for (var layer : p.layers()) {
                float ly = feet - bodyH * layer.height();
                for (var q : layer.quads()) {
                    float[][] pts = new float[4][];
                    float zSum = 0;
                    float[][] uv = {{q.x0(), q.y0()}, {q.x0(), q.y1()}, {q.x1(), q.y1()}, {q.x1(), q.y0()}};
                    for (int k = 0; k < 4; k++) {
                        float u = uv[k][0], v = uv[k][1];
                        float X = u * layer.cos() - v * layer.sin(), Z = u * layer.sin() + v * layer.cos();
                        zSum += Z;
                        pts[k] = new float[]{cx + X * R, ly + Z * R * squash};
                    }
                    if ((zSum > 0) != front) continue;
                    polyFill(c, pts, on ? q.argb() : (q.argb() & 0x00FFFFFF) | (((q.argb() >>> 24) / 3) << 24));
                }
            }
            if (front) {
                for (var pl : p.pillars()) {
                    float px = cx + pl.x() * R, py = feet + pl.z() * R * squash;
                    int pw = Math.max(2, Math.round(pl.width() * R));
                    c.gradient(Math.round(px - pw / 2f), Math.round(py - bodyH * pl.height()), Math.round(px + pw / 2f), Math.round(py),
                            pl.argb() & 0x00FFFFFF, pl.argb());
                }
            }
        }
        if (!on) {
            String s = Tr.of("cobalmoon.menu.preview_off");
            int sw = Math.min(w - d(20), c.uiWidth(s, fs(11), false));
            c.uiText(Glass.ellipsize(c, s, w - d(20), fs(11), false), x + (w - sw) / 2, y + d(10), fs(11), false, FAINT);
        }
    }

    /**
     * The custom shape editor: the zoomable grid canvas on the left, the tools in a column on the right
     * (pencil, eraser, line, stroke sizes, clear, undo/redo). Left button paints, right button erases.
     */
    private void shapeEditor(GuiCanvas c, dev.cobalmoon.core.modules.TargetRing tr) {
        var ed = tr.editor();
        section(c, Tr.of("cobalmoon.ring.editor"));
        int n = dev.cobalmoon.core.targetring.ShapeEditor.SIZE;
        int gap = d(12);
        int colW = Math.max(d(96), Math.min(d(130), rw * 2 / 5));
        int size = Math.min(rw - colW - gap, d(300));
        int ox = rx, oy = cy;

        // ---- canvas: a transparent (checkered) square with a grid, zoomed around the pan point
        float cell = size / (float) n * shapeZoom;
        float viewX = ox + size / 2f - (n / 2f + shapePanX) * cell, viewY = oy + size / 2f - (n / 2f + shapePanY) * cell;
        if (!measuring) {
            RoundRect.fill(c, ox, oy, size, size, d(8), 0xFF0B1226);
            c.clip(ox + 1, oy + 1, ox + size - 1, oy + size - 1);
            for (int gy = 0; gy < n; gy++) {
                for (int gx = 0; gx < n; gx++) {
                    int x1 = Math.round(viewX + gx * cell), y1 = Math.round(viewY + gy * cell);
                    int x2 = Math.round(viewX + (gx + 1) * cell), y2 = Math.round(viewY + (gy + 1) * cell);
                    if (x2 < ox || y2 < oy || x1 > ox + size || y1 > oy + size) continue;
                    boolean on = ed.get(gx, gy);
                    int bg = ((gx + gy) & 1) == 0 ? 0xFF141C33 : 0xFF0F162B; // checkerboard = transparent
                    c.fill(x1, y1, x2, y2, on ? 0xFF5B86FF : bg);
                }
            }
            if (cell >= 5) {
                for (int i = 0; i <= n; i++) {
                    int gx = Math.round(viewX + i * cell), gy = Math.round(viewY + i * cell);
                    int col = i == n / 2 ? 0x55A9C1FF : 0x16A9C1FF; // the centre lines stand out
                    c.fill(gx, oy, gx + 1, oy + size, col);
                    c.fill(ox, gy, ox + size, gy + 1, col);
                }
            }
            int[] ls = ed.lineStart();
            if (ls != null && linePreviewEnd != null) {
                line(c, viewX + (ls[0] + 0.5f) * cell, viewY + (ls[1] + 0.5f) * cell,
                        viewX + (linePreviewEnd[0] + 0.5f) * cell, viewY + (linePreviewEnd[1] + 0.5f) * cell, Math.max(2, cell * 0.3f), 0x80FFFFFF);
            }
            c.endClip();
            RoundRect.ring(c, ox, oy, size, size, d(8), BORDER_STRONG);
        }
        final float fCell = cell, fx = viewX, fy = viewY;
        java.util.function.Function<double[], int[]> toCell = pt -> new int[]{
                (int) Math.floor((pt[0] - fx) / fCell), (int) Math.floor((pt[1] - fy) / fCell)};
        paintArea(ox, oy, size, size, new Paint() {
            @Override public void down(double x, double y, boolean erase) {
                int[] p = toCell.apply(new double[]{x, y});
                ed.begin(p[0], p[1], erase);
                linePreviewEnd = p;
                tr.editorChanged();
            }

            @Override public void drag(double x, double y) {
                int[] p = toCell.apply(new double[]{x, y});
                ed.drag(p[0], p[1]);
                linePreviewEnd = p;
                tr.editorChanged();
            }

            @Override public void up() {
                ed.end();
                linePreviewEnd = null;
                tr.editorChanged();
                modules.markDirty(tr);
            }
        });
        if (!measuring) {
            zooms.add(new ZoomArea(ox, oy, size, size, (amount, at) -> {
                // zoom around the pointer: the cell under it stays under it
                double cxCell = (at[0] - fx) / fCell, cyCell = (at[1] - fy) / fCell;
                float before = shapeZoom;
                shapeZoom = (float) Math.max(1, Math.min(4, shapeZoom * (amount > 0 ? 1.25 : 0.8)));
                float k = before / shapeZoom;
                double ncx = (n / 2.0 + shapePanX) + (cxCell - (n / 2.0 + shapePanX)) * (1 - k);
                double ncy = (n / 2.0 + shapePanY) + (cyCell - (n / 2.0 + shapePanY)) * (1 - k);
                float limit = n / 2f * (1 - 1 / shapeZoom);
                shapePanX = (float) Math.max(-limit, Math.min(limit, ncx - n / 2.0));
                shapePanY = (float) Math.max(-limit, Math.min(limit, ncy - n / 2.0));
            }));
        }

        // ---- tool column
        int tx = ox + size + gap, ty = oy, bh = d(30), bg = d(6);
        var tools = dev.cobalmoon.core.targetring.ShapeEditor.Tool.values();
        for (var t : tools) {
            String label = Tr.of("cobalmoon.ring.tool." + t.name().toLowerCase(Locale.ROOT));
            boolean sel = ed.tool() == t;
            if (!measuring) Glass.button(c, tx, ty, colW, bh, Glass.ellipsize(c, label, colW - d(12), fs(12), true), sel, hover(tx, ty, colW, bh), true, fs(12));
            hit(tx, ty, colW, bh, () -> ed.setTool(t));
            ty += bh + bg;
        }
        ty += d(4);
        text(c, Tr.of("cobalmoon.ring.brush"), tx, ty, fs(11), false, MUTED);
        ty += fs(11) + d(6);
        int sw = (colW - 3 * d(4)) / 4;
        for (int i = 0; i < 4; i++) {
            int bx = tx + i * (sw + d(4)), b = i + 1;
            if (!measuring) Glass.button(c, bx, ty, sw, bh, String.valueOf(b), ed.brush() == b, hover(bx, ty, sw, bh), true, fs(12));
            hit(bx, ty, sw, bh, () -> ed.setBrush(b));
        }
        ty += bh + d(10);
        for (int k = 0; k < 2; k++) {
            boolean undo = k == 0;
            String label = Tr.of(undo ? "cobalmoon.ring.undo" : "cobalmoon.ring.redo");
            boolean can = undo ? ed.canUndo() : ed.canRedo();
            if (!measuring) Glass.button(c, tx, ty, colW, bh, Glass.ellipsize(c, label, colW - d(12), fs(12), true), false, hover(tx, ty, colW, bh), can, fs(12));
            hit(tx, ty, colW, bh, () -> {
                if (undo ? ed.undo() : ed.redo()) {
                    tr.editorChanged();
                    modules.markDirty(tr);
                }
            });
            ty += bh + bg;
        }
        String clear = Tr.of("cobalmoon.ring.clear");
        if (!measuring) Glass.button(c, tx, ty, colW, bh, Glass.ellipsize(c, clear, colW - d(12), fs(12), true), false, hover(tx, ty, colW, bh), true, fs(12));
        hit(tx, ty, colW, bh, () -> { ed.clear(); tr.editorChanged(); modules.markDirty(tr); soundPositive = false; });
        ty += bh + bg;
        String fit = Tr.of("cobalmoon.ring.zoom_reset");
        if (!measuring) Glass.button(c, tx, ty, colW, bh, Glass.ellipsize(c, fit, colW - d(12), fs(12), true), false, hover(tx, ty, colW, bh), shapeZoom > 1f, fs(12));
        hit(tx, ty, colW, bh, () -> { shapeZoom = 1f; shapePanX = shapePanY = 0f; });
        ty += bh + bg;

        cy = Math.max(oy + size, ty) + d(8);
        for (String l : Glass.wrap(c, Tr.of("cobalmoon.ring.editor_hint", Math.round(shapeZoom * 100)), rw, fs(11), false, 2)) {
            text(c, l, rx, cy, fs(11), false, FAINT);
            cy += fs(11) + d(4);
        }
        cy += d(4);
    }

    // ---- Custom Glint editor ---------------------------------------------------------------------

    private boolean glintLive;
    private InteractionHand glintHand = InteractionHand.MAIN_HAND;
    private ViewModel.Sample glintPrevSample;

    public boolean glintLive() { return glintLive; }

    /**
     * The live preview: the menu docks to one side so the real first-person hand shows the glint. With an
     * empty main hand a sample sword is drawn there (drawing only, as in the ViewModel preview).
     */
    public void setGlintLive(boolean on) {
        if (on == glintLive) return;
        glintLive = on;
        var player = Minecraft.getInstance().player;
        if (on) {
            glintPrevSample = ViewModel.sample();
            boolean empty = player == null || player.getMainHandItem().isEmpty();
            ViewModel.setPreview(true, empty ? ViewModel.Sample.SWORD : ViewModel.Sample.HELD);
        } else {
            ViewModel.setPreview(false, glintPrevSample);
        }
        jumpScroll("glint");
    }

    /** Above the module's options: a moving sample of the glint, the live-preview button and each hand's look. */
    private void glintEditor(GuiCanvas c, dev.cobalmoon.core.modules.CustomGlint g) {
        section(c, Tr.of("cobalmoon.menu.preview"));
        int bh = d(110);
        if (!measuring) glintSwatch(c, rx, cy, rw, bh, g, g.hand(glintHand));
        cy += bh + d(10);
        buttonRow(c, Tr.of("cobalmoon.glint.live"), true, () -> setGlintLive(true));
        glintBody(c, g);
    }

    private void glintBody(GuiCanvas c, dev.cobalmoon.core.modules.CustomGlint g) {
        section(c, Tr.of("cobalmoon.glint.hands"));
        cy = vmChips(c, new String[]{Tr.of("cobalmoon.vm.hand.main"), Tr.of("cobalmoon.vm.hand.off")},
                glintHand == InteractionHand.MAIN_HAND ? 0 : 1, i -> {
                    commitNumber();
                    glintHand = i == 0 ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
                });
        var h = g.hand(glintHand);
        settingRow(c, h.enabled, g);
        if (h.enabled.get()) glintHandBody(c, g, h);
        glowBody(c, g);
    }

    /** Glow Outline: its own switches and look, and a reset that leaves the glint alone. */
    private void glowBody(GuiCanvas c, dev.cobalmoon.core.modules.CustomGlint g) {
        var o = g.glow;
        section(c, Tr.of("cobalmoon.glow.title"));
        infoRow(c, Tr.of("cobalmoon.glow.help"), MUTED);
        settingRow(c, o.arm, g);
        settingRow(c, o.item, g);
        if (o.any()) {
            settingRow(c, o.color, g);
            hexRow(c, Tr.of("cobalmoon.overlay.hex"), o.color, "glow.hex", o.color::get);
            settingRow(c, o.thickness, g);
            settingRow(c, o.intensity, g);
            settingRow(c, o.softness, g);
            settingRow(c, o.opacity, g);
            settingRow(c, o.pulse, g);
            if (o.pulse.get()) settingRow(c, o.pulseSpeed, g);
            if (g.blockedByShaders()) noteBox(c, Tr.of("cobalmoon.glow.shaders"), WARN);
            else if (!g.isEnabled()) noteBox(c, Tr.of("cobalmoon.glow.module_off"), WARN);
        }
        buttonRow(c, Tr.of("cobalmoon.glow.reset"), false, () -> {
            o.reset();
            modules.markDirty(g);
        });
    }

    private void glintHandBody(GuiCanvas c, dev.cobalmoon.core.modules.CustomGlint g, dev.cobalmoon.core.modules.CustomGlint.Hand h) {
        section(c, Tr.of("cobalmoon.attack.appearance"));
        settingRow(c, h.style, g);
        String hk = glintHand == InteractionHand.MAIN_HAND ? "main" : "off";
        if (h.usesColours()) {
            settingRow(c, h.gradient, g);
            settingRow(c, h.color, g);
            hexRow(c, Tr.of(h.gradient.get() ? "cobalmoon.glint.hex1" : "cobalmoon.overlay.hex"), h.color, "glint." + hk + ".hex1", h.color::get);
            if (h.gradient.get()) {
                settingRow(c, h.color2, g);
                hexRow(c, Tr.of("cobalmoon.glint.hex2"), h.color2, "glint." + hk + ".hex2", h.color2::get);
            }
        }
        settingRow(c, h.opacity, g);
        settingRow(c, h.intensity, g);
        section(c, Tr.of("cobalmoon.glint.motion"));
        settingRow(c, h.speed, g);
        settingRow(c, h.direction, g);
        settingRow(c, h.scale, g);
    }

    /**
     * The hand's glint texture tiled in a dark card and scrolled the way it moves on the item: the texture is
     * added light, so over black it looks just like the shine itself.
     */
    private void glintSwatch(GuiCanvas c, int x, int y, int w, int h, dev.cobalmoon.core.modules.CustomGlint g,
                             dev.cobalmoon.core.modules.CustomGlint.Hand hand) {
        RoundRect.fill(c, x, y, w, h, d(10), 0xF0050810);
        if (!g.isEnabled() || !hand.enabled.get() || !dev.cobalmoon.core.glint.GlintRender.ready(hand.hand) || !c.canDrawTextures()) {
            String s = Tr.of(g.isEnabled() && hand.enabled.get() ? "cobalmoon.glint.preparing" : "cobalmoon.menu.preview_off");
            int sw = Math.min(w - d(20), c.uiWidth(s, fs(12), false));
            c.uiText(Glass.ellipsize(c, s, w - d(20), fs(12), false), x + (w - sw) / 2, y + (h - fs(12)) / 2, fs(12), false, FAINT);
        } else {
            int tile = Math.max(8, Math.round(d(96) * hand.scale.get().floatValue()));
            double a = Math.toRadians(hand.direction.get());
            double off = ((System.currentTimeMillis() * hand.speed.get()) % 6000.0) / 6000.0 * tile;
            int ox = Math.floorMod((int) Math.round(-Math.cos(a) * off), tile), oy = Math.floorMod((int) Math.round(Math.sin(a) * off), tile);
            c.clip(x + 1, y + 1, x + w - 1, y + h - 1);
            String path = dev.cobalmoon.core.glint.GlintRender.texturePath(hand.hand);
            for (int ty = y - tile + oy; ty < y + h; ty += tile) {
                for (int tx = x - tile + ox; tx < x + w; tx += tile) {
                    c.imageRegion(path, tx, ty, tile, tile, 0, 0, 1, 1, 1, 1, 0xFFFFFFFF);
                }
            }
            c.endClip();
        }
        RoundRect.ring(c, x, y, w, h, d(10), BORDER);
    }

    /** The live preview: a narrow glass panel beside the hand being edited, the rest of the screen clear. */
    private void drawGlintDock(GuiCanvas c, dev.cobalmoon.core.modules.CustomGlint g) {
        int m = Math.max(d(14), Math.round(Math.min(W, H) * 0.03f));
        int w = Math.min(Math.max(d(360), Math.round(W * 0.3f)), W / 2);
        var player = Minecraft.getInstance().player;
        boolean editingRight = (glintHand == InteractionHand.MAIN_HAND) == (player == null || player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT);
        int x = editingRight ? m : W - m - w, y = m, h = H - 2 * m;
        RoundRect.glow(c, x, y, w, h, d(16), COBALT, 0.35f, Math.max(3, d(7)));
        Glass.panel(c, x, y, w, h, d(16), 0xB80C1530, BORDER_STRONG);
        int p = d(16), ix = x + p, iw = w - 2 * p, ty = y + p;
        text(c, Glass.ellipsize(c, Tr.of("cobalmoon.glint.live.title"), iw - d(40), fs(17), true), ix, ty, fs(17), true, TEXT);
        int xs = d(28), xx = ix + iw - xs;
        boolean xh = hover(xx, ty - d(4), xs, xs);
        if (xh) RoundRect.fill(c, xx, ty - d(4), xs, xs, d(8), 0x33A9C1FF);
        RoundRect.ring(c, xx, ty - d(4), xs, xs, d(8), xh ? BORDER_STRONG : BORDER);
        int xw = c.uiWidth("×", fs(17), false);
        text(c, "×", xx + (xs - xw) / 2, ty - d(4) + (xs - fs(17)) / 2 - d(1), fs(17), false, xh ? TEXT : MUTED);
        hit(xx, ty - d(4), xs, xs, () -> { setGlintLive(false); soundPositive = false; });
        ty += fs(17) + d(6);
        for (String l : Glass.wrap(c, Tr.of(g.isEnabled() ? "cobalmoon.glint.live.sub" : "cobalmoon.glint.live.off"), iw, fs(11), false, 3)) {
            text(c, l, ix, ty, fs(11), false, g.isEnabled() ? MUTED : WARN);
            ty += fs(11) + d(4);
        }
        ty += d(4);
        int footH = d(34) + d(16);
        int bodyH = y + h - p - footH - ty;
        float off = beginScroll(c, "glint", x + 1, ty, w - 2, bodyH);
        rx = ix;
        rw = iw;
        cy = ty - Math.round(off);
        int start = cy;
        rowChange = () -> modules.markDirty(g);
        glintBody(c, g);
        cy += d(6);
        endScroll(c, "glint", cy - start, ty, bodyH, x + w - d(6));
        rx = ix;
        rw = iw;
        cy = y + h - p - d(34) - d(8);
        buttonPair(c, Tr.of("cobalmoon.menu.reset"), false, () -> resetModule(g), Tr.of("cobalmoon.glint.live.done"), true, () -> setGlintLive(false));
    }

    // ---- ViewModel editor ------------------------------------------------------------------------

    private boolean vmLive;
    private InteractionHand vmHand = InteractionHand.MAIN_HAND;
    private SwingAnimations.ItemKind vmKind; // null = general
    private String numKey;
    private final StringBuilder numBuf = new StringBuilder();
    private java.util.function.Consumer<Float> numCommit;

    /** True while the world must stay sharp behind the menu (atmosphere page, ViewModel live preview). */
    public boolean clearView() {
        return page == Page.ATMOSPHERE || vmLive || glintLive || selected instanceof dev.cobalmoon.core.modules.Saturation;
    }

    public boolean viewModelLive() { return vmLive; }

    public void setViewModelLive(boolean on) {
        vmLive = on;
        ViewModel.setPreview(on, ViewModel.sample());
        jumpScroll("vm");
    }

    /** Called when the menu closes: the sample item must never stay in your hand. */
    public void onClose() {
        if (vmLive) setViewModelLive(false);
        if (glintLive) setGlintLive(false);
        commitNumber();
    }

    /** For text-like fields (the hex colour): receives the raw text instead of a number. */
    private java.util.function.Consumer<String> numRawCommit;
    /** For wide number settings: the typed value as a double (a float would lose digits). */
    private java.util.function.Consumer<Double> numDouble;

    private void commitNumber() {
        if (numKey == null) return;
        var commit = numCommit;
        var raw = numRawCommit;
        var dbl = numDouble;
        numDouble = null;
        String s = raw != null ? numBuf.toString().trim() : numBuf.toString().replace(',', '.').trim();
        numKey = null;
        numCommit = null;
        numRawCommit = null;
        numText = false;
        if (raw != null) {
            raw.accept(s);
            return;
        }
        try {
            if (s.isEmpty() || s.equals("-") || s.equals(".")) return;
            if (dbl != null) dbl.accept(Double.parseDouble(s));
            else commit.accept(Float.parseFloat(s));
        } catch (NumberFormatException ignored) {
            // not a number: keep the old value
        }
    }

    /** The transform being edited (the hand and item type chosen above it). */
    private ViewModel.Transform vmTarget(ViewModel vm) {
        var st = vm.state();
        ViewModel.Hands h = vmKind == null ? st.general : st.kinds.get(vmKind);
        return vmHand == InteractionHand.MAIN_HAND ? h.main : h.off;
    }

    /** Applies an edit with an undo step, keeps values safe and saves. */
    private void vmEdit(ViewModel vm, Runnable change) {
        vm.checkpoint();
        change.run();
        vmTarget(vm).clamp();
        vm.save();
    }

    /** The editor body (shared by the module panel and the live preview dock), drawn at rx/rw/cy. */
    private void vmBody(GuiCanvas c, ViewModel vm) {
        var st = vm.state();
        boolean offFollows = vmHand == InteractionHand.OFF_HAND && st.link != ViewModel.Link.INDEPENDENT;

        // which hand, how they are linked
        cy += d(4);
        cy = vmChips(c, new String[]{Tr.of("cobalmoon.vm.hand.main"), Tr.of("cobalmoon.vm.hand.off")},
                vmHand == InteractionHand.MAIN_HAND ? 0 : 1, i -> {
                    commitNumber();
                    vmHand = i == 0 ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
                    if (vmLive) jumpScroll("vm");
                });
        text(c, Tr.of("cobalmoon.vm.link").toUpperCase(Locale.ROOT), rx, cy + d(6), fs(10), true, FAINT);
        cy += fs(10) + d(12);
        ViewModel.Link[] links = ViewModel.Link.values();
        String[] linkNames = new String[links.length];
        for (int i = 0; i < links.length; i++) linkNames[i] = Tr.of("cobalmoon.vm.link." + links[i].name().toLowerCase(Locale.ROOT));
        cy = vmChips(c, linkNames, st.link.ordinal(), i -> vmEdit(vm, () -> st.link = links[i]));

        // item type
        text(c, Tr.of("cobalmoon.vm.kind").toUpperCase(Locale.ROOT), rx, cy + d(6), fs(10), true, FAINT);
        cy += fs(10) + d(12);
        SwingAnimations.ItemKind[] kinds = {null, SwingAnimations.ItemKind.WEAPONS, SwingAnimations.ItemKind.TOOLS, SwingAnimations.ItemKind.BLOCKS,
                SwingAnimations.ItemKind.FOOD, SwingAnimations.ItemKind.BOWS, SwingAnimations.ItemKind.SHIELDS};
        String[] kindNames = new String[kinds.length];
        int sel = 0;
        for (int i = 0; i < kinds.length; i++) {
            kindNames[i] = kinds[i] == null ? Tr.of("cobalmoon.vm.kind.general") : Tr.of("cobalmoon.swing.kind." + kinds[i].name().toLowerCase(Locale.ROOT));
            if (kinds[i] == vmKind) sel = i;
        }
        cy = vmChips(c, kindNames, sel, i -> {
            commitNumber();
            vmKind = kinds[i];
        });
        if (vmKind != null) {
            ViewModel.Hands h = st.kinds.get(vmKind);
            toggleRow(c, Tr.of("cobalmoon.vm.kind.own", kindNames[sel]), h.enabled, () -> vmEdit(vm, () -> {
                h.enabled = !h.enabled;
                if (h.enabled && h.main.isDefault() && h.off.isDefault()) { // start from the general look
                    h.main.copyFrom(st.general.main);
                    h.off.copyFrom(st.general.off);
                }
            }), "vm.kind." + vmKind);
            if (!h.enabled) {
                infoRow(c, Tr.of("cobalmoon.vm.kind.uses_general"), FAINT);
                return;
            }
        }
        if (offFollows) {
            infoRow(c, Tr.of(st.link == ViewModel.Link.MIRROR ? "cobalmoon.vm.off.mirror" : "cobalmoon.vm.off.same"), MUTED);
            buttonRow(c, Tr.of("cobalmoon.vm.off.separate"), false, () -> vmEdit(vm, () -> {
                ViewModel.Hands h = vmKind == null ? st.general : st.kinds.get(vmKind);
                h.off.copyFrom(st.link == ViewModel.Link.MIRROR ? h.main.mirrored() : h.main);
                st.link = ViewModel.Link.INDEPENDENT;
            }));
            return;
        }

        ViewModel.Transform t = vmTarget(vm);
        String key = (vmKind == null ? "g" : vmKind.name()) + "." + vmHand.name() + ".";
        section(c, Tr.of("cobalmoon.vm.position"));
        numRow(c, vm, "X", t.x, -2, 2, ViewModel.Transform.POS, 0.01f, 2, v -> t.x = v, key + "x");
        numRow(c, vm, "Y", t.y, -2, 2, ViewModel.Transform.POS, 0.01f, 2, v -> t.y = v, key + "y");
        numRow(c, vm, "Z", t.z, -2, 2, ViewModel.Transform.POS, 0.01f, 2, v -> t.z = v, key + "z");
        section(c, Tr.of("cobalmoon.vm.rotation"));
        numRow(c, vm, Tr.of("cobalmoon.vm.axis", "X"), t.rotX, -180, 180, 180, 1f, 0, v -> t.rotX = v, key + "rx");
        numRow(c, vm, Tr.of("cobalmoon.vm.axis", "Y"), t.rotY, -180, 180, 180, 1f, 0, v -> t.rotY = v, key + "ry");
        numRow(c, vm, Tr.of("cobalmoon.vm.axis", "Z"), t.rotZ, -180, 180, 180, 1f, 0, v -> t.rotZ = v, key + "rz");
        section(c, Tr.of("cobalmoon.vm.scale"));
        numRow(c, vm, Tr.of("cobalmoon.vm.size"), t.scale, 0.1f, 3f, ViewModel.Transform.SCALE_MAX, 0.01f, 2, v -> t.scale = v, key + "s");
        numRow(c, vm, "X", t.scaleX, 0.1f, 3f, ViewModel.Transform.SCALE_MAX, 0.01f, 2, v -> t.scaleX = v, key + "sx");
        numRow(c, vm, "Y", t.scaleY, 0.1f, 3f, ViewModel.Transform.SCALE_MAX, 0.01f, 2, v -> t.scaleY = v, key + "sy");
        numRow(c, vm, "Z", t.scaleZ, 0.1f, 3f, ViewModel.Transform.SCALE_MAX, 0.01f, 2, v -> t.scaleZ = v, key + "sz");
        section(c, Tr.of("cobalmoon.vm.stretch"));
        numRow(c, vm, Tr.of("cobalmoon.vm.stretch.x"), t.stretchX, 0.25f, 3f, ViewModel.Transform.SCALE_MAX, 0.01f, 2, v -> t.stretchX = v, key + "tx");
        numRow(c, vm, Tr.of("cobalmoon.vm.stretch.y"), t.stretchY, 0.25f, 3f, ViewModel.Transform.SCALE_MAX, 0.01f, 2, v -> t.stretchY = v, key + "ty");
        numRow(c, vm, Tr.of("cobalmoon.vm.stretch.z"), t.stretchZ, 0.25f, 3f, ViewModel.Transform.SCALE_MAX, 0.01f, 2, v -> t.stretchZ = v, key + "tz");
        section(c, Tr.of("cobalmoon.vm.perspective"));
        numRow(c, vm, Tr.of("cobalmoon.vm.fov"), t.fov, 20f, 140f, ViewModel.Transform.FOV_MAX, 1f, 0, v -> t.fov = v, key + "fov");
        numRow(c, vm, Tr.of("cobalmoon.vm.depth"), t.depth, -1f, 2f, ViewModel.Transform.DEPTH, 0.01f, 2, v -> t.depth = v, key + "depth");
        infoRow(c, Tr.of("cobalmoon.vm.perspective.note"), FAINT);
        if (st.link == ViewModel.Link.INDEPENDENT) {
            buttonRow(c, Tr.of(vmHand == InteractionHand.MAIN_HAND ? "cobalmoon.vm.mirror_to_off" : "cobalmoon.vm.mirror_to_main"), false,
                    () -> vmEdit(vm, () -> {
                        ViewModel.Hands h = vmKind == null ? st.general : st.kinds.get(vmKind);
                        if (vmHand == InteractionHand.MAIN_HAND) h.off.copyFrom(h.main.mirrored());
                        else h.main.copyFrom(h.off.mirrored());
                    }));
        }
    }

    /** A row of equal chips; returns the y below. */
    private int vmChips(GuiCanvas c, String[] labels, int active, IntConsumer pick) {
        int chH = d(28), x = rx, y = cy;
        for (int i = 0; i < labels.length; i++) {
            int cw = c.uiWidth(labels[i], fs(12), i == active) + Math.max(10, chH / 2) * 2;
            if (x + cw > rx + rw && x > rx) {
                x = rx;
                y += chH + d(6);
            }
            if (!measuring) Glass.chip(c, x, y, chH, labels[i], i == active, hover(x, y, cw, chH), fs(12));
            int idx = i;
            hit(x, y, cw, chH, () -> pick.accept(idx));
            x += cw + d(6);
        }
        return y + chH + d(10);
    }

    /**
     * A value with a slider for quick changes (over the usual range) and a number field for exact values,
     * which accepts the whole safe range (beyond the slider's).
     */
    private void numRow(GuiCanvas c, ViewModel vm, String label, float value, float smin, float smax, float hard, float step, int decimals,
                        java.util.function.Consumer<Float> set, String key) {
        int h = d(52);
        String shown = numKey != null && numKey.equals(key) ? numBuf.toString() : String.format(Locale.ROOT, "%." + decimals + "f", value);
        int fw = d(78), fh = d(26), fx = rx + rw - fw, fy = cy + d(2);
        text(c, Glass.ellipsize(c, label, rw - fw - d(10), fs(13), false), rx, cy + d(6), fs(13), false, TEXT);
        boolean focused = numKey != null && numKey.equals(key), fhov = hover(fx, fy, fw, fh);
        if (!measuring) {
            RoundRect.fill(c, fx, fy, fw, fh, d(7), FIELD);
            RoundRect.ring(c, fx, fy, fw, fh, d(7), focused ? COBALT_SOFT : fhov ? BORDER_STRONG : BORDER);
            int tw = c.uiWidth(shown, fs(12), focused);
            c.uiText(shown, fx + fw - d(8) - tw, fy + (fh - fs(12)) / 2, fs(12), focused, focused ? TEXT : SKY);
            if (focused && (System.currentTimeMillis() / 530) % 2 == 0) {
                c.fill(fx + fw - d(6), fy + (fh - fs(12)) / 2, fx + fw - d(6) + Math.max(1, d(1.5f)), fy + (fh + fs(12)) / 2 + d(2), SKY);
            }
        }
        float hardMin = smin < 0 ? -hard : Math.min(smin, ViewModel.Transform.SCALE_MIN), hardMax = hard;
        java.util.function.Consumer<Float> safe = v -> {
            float clamped = Math.max(hardMin, Math.min(hardMax, v));
            if (vm != null) vmEdit(vm, () -> set.accept(clamped));
            else set.accept(clamped);
        };
        hit(fx, fy, fw, fh, () -> {
            commitNumber();
            numKey = key;
            numBuf.setLength(0);
            numBuf.append(String.format(Locale.ROOT, "%." + decimals + "f", value));
            numCommit = safe;
            searchFocused = false;
            textFocus = null;
        });
        int sy = cy + d(30), sh = d(18), kx = d(8);
        double f = Math.max(0, Math.min(1, (value - smin) / (smax - smin)));
        boolean shov = hover(rx, sy - d(4), rw, sh + d(8));
        if (!measuring) Glass.slider(c, rx + kx, sy, rw - 2 * kx, sh, f, shov);
        slideHit(rx, sy - d(4), rw, sh + d(8), rx + kx, rw - 2 * kx, fr -> {
            float v = smin + (float) fr * (smax - smin);
            v = Math.round(v / step) * step;
            safe.accept(v);
        });
        cy += h;
    }

    /** Undo, reset this hand, reset everything (and, in the panel, the live preview). */
    private void vmActions(GuiCanvas c, ViewModel vm, boolean withPreviewButton) {
        int h = d(34), g = d(8), w3 = (rw - 2 * g) / 3;
        cy += d(4);
        String[] labels = {Tr.of("cobalmoon.vm.undo"), Tr.of("cobalmoon.vm.reset_hand"), Tr.of("cobalmoon.vm.reset_all")};
        for (int i = 0; i < 3; i++) {
            int x = rx + i * (w3 + g), w = i == 2 ? rw - 2 * (w3 + g) : w3;
            boolean enabled = i != 0 || vm.canUndo();
            if (!measuring) Glass.button(c, x, cy, w, h, Glass.ellipsize(c, labels[i], w - d(10), fs(12), true), false, hover(x, cy, w, h), enabled, fs(12));
            int idx = i;
            if (enabled) hit(x, cy, w, h, () -> {
                commitNumber();
                soundPositive = false;
                switch (idx) {
                    case 0 -> vm.undo();
                    case 1 -> vmEdit(vm, () -> vmTarget(vm).copyFrom(new ViewModel.Transform()));
                    default -> vm.resetAll();
                }
            });
        }
        cy += h + d(8);
        if (withPreviewButton) {
            if (!measuring) Glass.button(c, rx, cy, rw, h, Tr.of("cobalmoon.vm.live"), true, hover(rx, cy, rw, h), true, fs(13));
            hit(rx, cy, rw, h, () -> setViewModelLive(true));
            cy += h + d(8);
        }
    }

    /** Live preview: a slim editor docked on the side away from the hand being edited, the world sharp behind. */
    private void drawViewModelDock(GuiCanvas c, ViewModel vm) {
        int m = Math.max(d(14), Math.round(Math.min(W, H) * 0.03f));
        int w = Math.min(Math.max(d(360), Math.round(W * 0.3f)), W / 2);
        var player = Minecraft.getInstance().player;
        boolean editingRight = (vmHand == InteractionHand.MAIN_HAND) == (player == null || player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT);
        int x = editingRight ? m : W - m - w, y = m, h = H - 2 * m;
        RoundRect.glow(c, x, y, w, h, d(16), COBALT, 0.35f, Math.max(3, d(7)));
        Glass.panel(c, x, y, w, h, d(16), 0xB80C1530, BORDER_STRONG);
        int p = d(16), ix = x + p, iw = w - 2 * p, ty = y + p;
        text(c, Glass.ellipsize(c, Tr.of("cobalmoon.vm.live.title"), iw - d(40), fs(17), true), ix, ty, fs(17), true, TEXT);
        int xs = d(28), xx = ix + iw - xs;
        boolean xh = hover(xx, ty - d(4), xs, xs);
        if (xh) RoundRect.fill(c, xx, ty - d(4), xs, xs, d(8), 0x33A9C1FF);
        RoundRect.ring(c, xx, ty - d(4), xs, xs, d(8), xh ? BORDER_STRONG : BORDER);
        int xw = c.uiWidth("×", fs(17), false);
        text(c, "×", xx + (xs - xw) / 2, ty - d(4) + (xs - fs(17)) / 2 - d(1), fs(17), false, xh ? TEXT : MUTED);
        hit(xx, ty - d(4), xs, xs, () -> { setViewModelLive(false); soundPositive = false; });
        ty += fs(17) + d(6);
        for (String l : Glass.wrap(c, Tr.of("cobalmoon.vm.live.sub"), iw, fs(11), false, 3)) {
            text(c, l, ix, ty, fs(11), false, MUTED);
            ty += fs(11) + d(4);
        }
        ty += d(8);
        // sample item chips (fixed, above the scrolling controls)
        rx = ix;
        rw = iw;
        cy = ty;
        ViewModel.Sample[] samples = ViewModel.Sample.values();
        String[] names = new String[samples.length];
        for (int i = 0; i < samples.length; i++) names[i] = Tr.of("cobalmoon.vm.sample." + samples[i].name().toLowerCase(Locale.ROOT));
        text(c, Tr.of("cobalmoon.vm.sample").toUpperCase(Locale.ROOT), rx, cy, fs(10), true, FAINT);
        cy += fs(10) + d(8);
        cy = vmChips(c, names, ViewModel.sample().ordinal(), i -> ViewModel.setPreview(true, samples[i]));
        int bodyTop = cy;
        int footH = d(34) + d(16);
        int bodyH = y + h - p - footH - bodyTop;
        float off = beginScroll(c, "vm", x + 1, bodyTop, w - 2, bodyH);
        rx = ix;
        rw = iw;
        cy = bodyTop - Math.round(off);
        int start = cy;
        rowChange = vm::save;
        vmBody(c, vm);
        cy += d(6);
        endScroll(c, "vm", cy - start, bodyTop, bodyH, x + w - d(6));
        rx = ix;
        rw = iw;
        cy = y + h - p - d(34) - d(8);
        vmActions(c, vm, false);
    }

    /** Swing animations: the attack and use movements, looping with the current settings. */
    private void swingPreview(GuiCanvas c, dev.cobalmoon.core.modules.SwingAnimations sw) {
        section(c, Tr.of("cobalmoon.menu.preview"));
        int bh = d(140);
        int half = (rw - d(10)) / 2;
        swingBox(c, sw, dev.cobalmoon.core.modules.SwingAnimations.Action.ATTACK, rx, cy, half, bh);
        swingBox(c, sw, dev.cobalmoon.core.modules.SwingAnimations.Action.USE, rx + half + d(10), cy, rw - half - d(10), bh);
        cy += bh + d(10);
    }

    private void swingBox(GuiCanvas c, dev.cobalmoon.core.modules.SwingAnimations sw, dev.cobalmoon.core.modules.SwingAnimations.Action action,
                          int x, int y, int w, int h) {
        if (measuring) return;
        RoundRect.fill(c, x, y, w, h, d(10), 0xE6070C1C);
        RoundRect.ring(c, x, y, w, h, d(10), BORDER);
        boolean attack = action == dev.cobalmoon.core.modules.SwingAnimations.Action.ATTACK;
        text(c, Glass.ellipsize(c, Tr.of(attack ? "cobalmoon.swing.preview.attack" : "cobalmoon.swing.preview.use"), w - d(16), fs(11), true),
                x + d(10), y + d(8), fs(11), true, MUTED);
        var player = Minecraft.getInstance().player;
        net.minecraft.world.item.ItemStack held = player != null ? player.getMainHandItem() : net.minecraft.world.item.ItemStack.EMPTY;
        net.minecraft.world.item.ItemStack stack = !held.isEmpty() ? held
                : new net.minecraft.world.item.ItemStack(attack ? net.minecraft.world.item.Items.DIAMOND_SWORD : net.minecraft.world.item.Items.GOLDEN_APPLE);
        var s = sw.settings(action);
        float dur = s.durationMs();
        long cycle = (long) dur + 650; // the movement, then a short pause
        long now = System.currentTimeMillis();
        long loop = now / cycle;
        float t = Math.min(1f, (now % cycle) / dur);
        var anim = sw.previewAnim(action, loop, stack);
        org.joml.Matrix4f m = new org.joml.Matrix4f();
        dev.cobalmoon.core.modules.SwingAnimations.transform(m, anim, t, s.amplitude(), 1);
        org.joml.Vector3f o = m.transformPosition(new org.joml.Vector3f());
        org.joml.Vector3f up = m.transformPosition(new org.joml.Vector3f(0f, 0.4f, 0f)).sub(o);
        float angle = (float) Math.atan2(up.x, up.y);
        float k = d(150);
        float scale = Math.max(0.4f, 1f + o.z * 1.1f) * d(3.4f);
        float cxp = x + w / 2f + o.x * k, cyp = y + h / 2f + d(8) - o.y * k;
        c.pushRotated(cxp, cyp, scale, angle);
        c.item(stack, -8, -8);
        c.pop();
        String name = Tr.of("cobalmoon.swing.anim." + anim.name().toLowerCase(Locale.ROOT));
        if (!s.enabled()) name = Tr.of("cobalmoon.swing.off");
        int nw = c.uiWidth(name, fs(11), false);
        text(c, Glass.ellipsize(c, name, w - d(16), fs(11), false), x + Math.max(d(8), (w - nw) / 2), y + h - fs(11) - d(10), fs(11), false, SKY);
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
                        c.endClip(); // the scissor is a stack: this already brings back the enclosing clip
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
        int y0 = cy;
        settingRowBody(c, s, owner);
        if (s != focusSetting || measuring) return;
        long age = System.currentTimeMillis() - focusSince;
        if (focusPending && scrollId != null) {
            float target = y0 - scrollAreaY + scrollOff - d(48);
            scrollTarget.put(scrollId, Math.max(0f, target));
            focusPending = false;
        }
        if (age > 2600) {
            focusSetting = null;
            return;
        }
        float a = age < 2000 ? 1f : 1f - (age - 2000) / 600f;
        float pulse = 0.55f + 0.45f * (float) Math.abs(Math.sin(age / 260.0));
        int h = cy - y0;
        RoundRect.glow(c, rx - d(8), y0, rw + d(16), h, d(9), COBALT, 0.6f * a * pulse, Math.max(3, d(6)));
        RoundRect.ring(c, rx - d(8), y0, rw + d(16), h, d(9), withAlpha(SKY, Math.round(255 * a)));
    }

    private void settingRowBody(GuiCanvas c, Setting<?> s, Module owner) {
        Runnable changed = owner != null ? () -> modules.markDirty(owner) : () -> {};
        String label = Tr.of(s.name());
        if (s instanceof ActionSetting a) {
            buttonRow(c, label, false, () -> { a.run(); changed.run(); });
        } else if (s instanceof InfoSetting info) {
            infoRow(c, info.text(), MUTED);
        } else if (s instanceof BooleanSetting b) {
            toggleRow(c, label, b.get(), () -> { b.toggle(); changed.run(); }, b);
        } else if (s instanceof NumberSetting n && wide(n)) {
            wideNumberRow(c, label, n, changed);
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

    /** A number whose range is too wide for a plain slider (Larp values): a log slider and a typed field. */
    static boolean wide(NumberSetting n) {
        return n.min() >= 0 && (n.max() - n.min()) / Math.max(1e-9, n.step()) > 100_000;
    }

    /** Slider position to value on a logarithmic scale: 1, 10, 100... are evenly spaced. Tested. */
    static double logValue(double f, double min, double max) {
        double span = Math.log10(max - min + 1);
        return min + Math.pow(10, Math.max(0, Math.min(1, f)) * span) - 1;
    }

    static double logFraction(double v, double min, double max) {
        return Math.log10(Math.max(0, v - min) + 1) / Math.log10(max - min + 1);
    }

    private void wideNumberRow(GuiCanvas c, String label, NumberSetting n, Runnable changed) {
        int h = d(54);
        String key = "setting." + System.identityHashCode(n);
        boolean focused = key.equals(numKey);
        String shown = focused ? numBuf.toString() : formatNumber(n);
        int fw = Math.min(rw / 2, Math.max(d(96), c.uiWidth(shown, fs(12), true) + d(24))), fh = d(26), fx = rx + rw - fw, fy = cy + d(2);
        text(c, Glass.ellipsize(c, label, rw - fw - d(10), fs(13), false), rx, cy + d(6), fs(13), false, TEXT);
        boolean fhov = hover(fx, fy, fw, fh);
        if (!measuring) {
            RoundRect.fill(c, fx, fy, fw, fh, d(7), FIELD);
            RoundRect.ring(c, fx, fy, fw, fh, d(7), focused ? COBALT_SOFT : fhov ? BORDER_STRONG : BORDER);
            String v = Glass.ellipsize(c, shown, fw - d(16), fs(12), true);
            int tw = c.uiWidth(v, fs(12), true);
            c.uiText(v, fx + fw - d(8) - tw, fy + (fh - fs(12)) / 2, fs(12), true, focused ? TEXT : SKY);
            if (focused && (System.currentTimeMillis() / 530) % 2 == 0) {
                c.fill(fx + fw - d(6), fy + (fh - fs(12)) / 2, fx + fw - d(6) + Math.max(1, d(1.5f)), fy + (fh + fs(12)) / 2 + d(2), SKY);
            }
        }
        hit(fx, fy, fw, fh, () -> {
            commitNumber();
            numKey = key;
            numBuf.setLength(0);
            numBuf.append(formatNumber(n));
            numDouble = v -> { n.set(v); changed.run(); };
            searchFocused = false;
            textFocus = null;
        });
        int sy = cy + d(30), sh = d(18), kx = d(8);
        boolean shov = hover(rx, sy - d(4), rw, sh + d(8));
        if (!measuring) Glass.slider(c, rx + kx, sy, rw - 2 * kx, sh, logFraction(n.get(), n.min(), n.max()),
                shov || (sliding != null && sliding.y == clippedY(sy - d(4))));
        slideHit(rx, sy - d(4), rw, sh + d(8), rx + kx, rw - 2 * kx, f -> {
            double v = logValue(f, n.min(), n.max());
            double mag = Math.pow(10, Math.max(0, Math.floor(Math.log10(Math.max(1, v))) - 1)); // two significant digits
            n.set(Math.round(v / mag) * mag);
            changed.run();
        });
        cy += h;
    }

    private static String formatNumber(NumberSetting n) {
        if (n.step() >= 1) return String.valueOf(Math.round(n.get()));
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
        scrollId = id;
        scrollAreaY = y;
        scrollOff = scroll.getOrDefault(id, 0f);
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
        commitNumber(); // clicking elsewhere confirms a number being typed
        bindingModule = null;
        boolean wasSearch = searchFocused;
        StringSetting wasText = textFocus;
        searchFocused = false;
        textFocus = null;
        if (button == 0 || button == 1) {
            for (int i = paints.size() - 1; i >= 0; i--) {
                PaintArea a = paints.get(i);
                if (a.contains(px, py)) {
                    painting = a.paint();
                    painting.down(px, py, button == 1);
                    return true;
                }
            }
        }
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
        if (painting != null) {
            painting.drag(mxGui * gs, myGui * gs);
            return true;
        }
        if (sliding == null) return false;
        sliding.slide.accept(mxGui * gs);
        return true;
    }

    public void mouseReleased() {
        if (painting != null) {
            Paint p = painting;
            painting = null;
            p.up();
        }
        sliding = null;
    }

    public boolean mouseScrolled(double mxGui, double myGui, double amount) {
        double px = mxGui * gs, py = myGui * gs;
        for (ZoomArea z : zooms) {
            if (px >= z.x() && px < z.x() + z.w() && py >= z.y() && py < z.y() + z.h()) {
                z.zoom().accept(amount, new double[]{px, py});
                return true;
            }
        }
        for (Area a : areas) {
            if (px >= a.x && px < a.x + a.w && py >= a.y && py < a.y + a.h) {
                float max = scrollMax.getOrDefault(a.id, 0);
                float t = scrollTarget.getOrDefault(a.id, 0f) - (float) amount * d(90);
                scrollTarget.put(a.id, Math.max(0, Math.min(max, t)));
                return true;
            }
        }
        return false;
    }

    /** True while a text input (search or a text setting) has the keyboard, or a key is being assigned. */
    public boolean typing() { return searchFocused || textFocus != null || numKey != null || bindingMacro != null || bindingModule != null; }

    public boolean keyPressed(int key) {
        swallowChar = false;
        if (bindingModule != null) {
            swallowChar = true;
            if (modifierKey(key)) return true; // wait for the key that goes with it
            Module m = bindingModule;
            bindingModule = null;
            var mk = dev.cobalmoon.core.modules.ModuleKeys.module();
            if (mk == null || key == KEY_ESCAPE) return true;
            if (key == KEY_BACKSPACE || key == com.mojang.blaze3d.platform.InputConstants.KEY_DELETE) {
                mk.setCombo(m.id(), null);
                return true;
            }
            boolean ctrl = dev.cobalmoon.core.compat.Platform.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_LCONTROL)
                    || dev.cobalmoon.core.compat.Platform.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_RCONTROL);
            boolean shift = dev.cobalmoon.core.compat.Platform.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT)
                    || dev.cobalmoon.core.compat.Platform.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_RSHIFT);
            boolean alt = dev.cobalmoon.core.compat.Platform.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_LALT)
                    || dev.cobalmoon.core.compat.Platform.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_RALT);
            String name = dev.cobalmoon.core.compat.Platform.keyboardKey(key).getName();
            mk.setCombo(m.id(), new dev.cobalmoon.core.keys.KeyCombo(ctrl, shift, alt, name));
            modules.markDirty(mk);
            return true;
        }
        if (bindingMacro != null) {
            String id = bindingMacro;
            bindingMacro = null;
            swallowChar = true; // the character of this key press must not land in the search field
            ChatMacros cm = ChatMacros.module();
            ChatMacros.Macro mm = cm == null ? null : cm.find(id);
            if (key != KEY_ESCAPE && mm != null) cm.update(mm.withKey(dev.cobalmoon.core.compat.Platform.keyboardKey(key).getName()));
            return true;
        }
        if (bindingGamma != null) {
            net.minecraft.client.KeyMapping k = bindingGamma;
            bindingGamma = null;
            swallowChar = true;
            if (key != KEY_ESCAPE) {
                k.setKey(dev.cobalmoon.core.compat.Platform.keyboardKey(key));
                net.minecraft.client.KeyMapping.resetMapping();
                Minecraft.getInstance().options.save();
            }
            return true;
        }
        if (bindingFreeLook) {
            bindingFreeLook = false;
            var fl = dev.cobalmoon.core.modules.FreeLook.module();
            if (key != KEY_ESCAPE && fl != null) fl.rebind(key);
            return true;
        }
        if (numKey != null) {
            if (key == KEY_RETURN) commitNumber();
            else if (key == KEY_ESCAPE) { numKey = null; numCommit = null; numRawCommit = null; numDouble = null; numText = false; }
            else if (key == KEY_BACKSPACE && !numBuf.isEmpty()) numBuf.setLength(numBuf.length() - 1);
            return true;
        }
        if (vmLive && key == KEY_ESCAPE) {
            setViewModelLive(false);
            return true;
        }
        if (glintLive && key == KEY_ESCAPE) {
            setGlintLive(false);
            return true;
        }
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
            if (skyPanel) {
                skyPanel = false;
                return true;
            }
        }
        return false;
    }

    private static boolean modifierKey(int key) {
        return key == com.mojang.blaze3d.platform.InputConstants.KEY_LCONTROL || key == com.mojang.blaze3d.platform.InputConstants.KEY_RCONTROL
                || key == com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT || key == com.mojang.blaze3d.platform.InputConstants.KEY_RSHIFT
                || key == com.mojang.blaze3d.platform.InputConstants.KEY_LALT || key == com.mojang.blaze3d.platform.InputConstants.KEY_RALT;
    }

    /** For tests: start assigning a module's shortcut, as the panel's key button does. */
    public void startBinding(Module m) { bindingModule = m; }

    public boolean charTyped(String s) {
        if (swallowChar) {
            swallowChar = false;
            return true;
        }
        if (s.isEmpty() || s.chars().anyMatch(ch -> ch < 32 || ch == 127)) return false;
        if (numKey != null) {
            for (char ch : s.toCharArray()) {
                if (numRawCommit != null && numText) { // a name: any printable text
                    if (numBuf.length() < 32) numBuf.append(ch);
                } else if (numRawCommit != null) { // hex colour: 0-9, a-f and a leading #
                    boolean hex = Character.digit(ch, 16) >= 0 || (ch == '#' && numBuf.isEmpty());
                    if (hex && numBuf.length() < 7) numBuf.append(Character.toUpperCase(ch));
                } else if ((Character.isDigit(ch) || ch == '.' || ch == ',' || (ch == '-' && numBuf.isEmpty())) && numBuf.length() < (numDouble != null ? 18 : 10)) {
                    numBuf.append(ch);
                }
            }
            return true;
        }
        if (vmLive || glintLive) return false;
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
            case CONFIGS -> {
                // three stacked cards
                int tt = Math.max(2, t + 1), w = s - 2, hh = Math.max(3, s / 4);
                for (int k = 0; k < 3; k++) {
                    int yy = y + 1 + k * (hh + Math.max(1, s / 10));
                    stroke(c, x + 1 + k, yy, w - 2 * k, hh, Math.max(1, hh / 3), tt, col);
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
