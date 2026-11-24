/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.editor;

import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.theme.DefaultTokens;
import dev.cobalmoon.core.ClientSettings;
import dev.cobalmoon.core.CobalmoonClient;
import dev.cobalmoon.core.module.ModuleManager;
import dev.cobalmoon.core.modules.CrosshairModule;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.render.HudRenderer;
import dev.cobalmoon.core.render.HudRenderer.Bounds;
import dev.cobalmoon.core.share.ConfigShare;
import dev.cobalmoon.core.ui.ColorPicker;
import dev.cobalmoon.core.ui.Theme;
import dev.cobalmoon.core.ui.Tr;
import dev.cobalmoon.core.ui.Widgets;
import dev.cobalmoon.core.ui.Glass;
import dev.cobalmoon.core.ui.UiFont;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Right Shift screen, independent of the Minecraft version: each version's screen class forwards drawing
 * and input here. It has two modes:
 *
 * <ul>
 *   <li>Menu (default): the cobalt-glass {@link ClientMenu} with sections, module cards and a contextual
 *       settings panel.</li>
 *   <li>Layout ("Editar HUD"): the live HUD alone; drag to move (with snapping), corner handle or mouse wheel
 *       to scale, shift-click to multi-select, arrow keys to nudge.</li>
 * </ul>
 */
public final class HudEditor {
    // Key codes differ per version (GLFW on 1.21.11, SDL scancodes on 26.x): always use InputConstants.
    private static final int KEY_LEFT = com.mojang.blaze3d.platform.InputConstants.KEY_LEFT, KEY_RIGHT = com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT,
            KEY_UP = com.mojang.blaze3d.platform.InputConstants.KEY_UP, KEY_DOWN = com.mojang.blaze3d.platform.InputConstants.KEY_DOWN,
            KEY_R = com.mojang.blaze3d.platform.InputConstants.KEY_R, KEY_TAB = com.mojang.blaze3d.platform.InputConstants.KEY_TAB;
    private boolean panelsVisible = true;

    private final ModuleManager modules;
    private final ClientSettings settings;
    private final CrosshairModule crosshair;
    private final ClientMenu menu;
    private final Set<HudElement> selected = new LinkedHashSet<>();
    private Module selectedModule;
    private int screenW, screenH;
    private final long openedAt = System.nanoTime();

    // drag state
    private boolean dragging;
    private double dragStartX, dragStartY;
    private HudElement dragLead;
    private final Map<HudElement, Bounds> dragOrigin = new HashMap<>();
    private List<Snapping.Guide> guides = List.of();
    private GuiCanvas lastCanvas;

    // colour picker popup
    private ColorPicker picker;
    private boolean pickerDrag;

    // "edit layout" / "back to settings" button at the top centre
    private Bounds modeButton = new Bounds(0, 0, 0, 0);

    // corner resize handle
    private static final int HANDLE = 6;
    private HudElement resizing;
    private Bounds resizeStart;
    private float resizeStartScale;

    public HudEditor(ModuleManager modules, ClientSettings settings, CrosshairModule crosshair) {
        this.modules = modules;
        this.settings = settings;
        this.crosshair = crosshair;
        this.menu = new ClientMenu(this, modules, settings);
    }

    public ClientMenu menu() { return menu; }

    public Set<HudElement> selection() { return selected; }

    public void init(int screenW, int screenH) {
        this.screenW = screenW;
        this.screenH = screenH;
        Widgets.setPickerOpener((title, get, set, rowY) -> openPicker(title, get, set, rowY));
        dev.cobalmoon.core.modules.FightAnalysisModule.setReplayOpener(this::openReplay);
    }

    /** Opens the colour wheel near the right side of the screen, level with {@code rowY}. */
    public void openPicker(String title, java.util.function.IntSupplier get, java.util.function.IntConsumer set, int rowY) {
        openPickerAt(title, get, set, screenW - ColorPicker.WIDTH - 130, rowY - 20);
    }

    /** Opens the colour wheel at a position in GUI units (clamped to the screen). */
    public void openPickerAt(String title, java.util.function.IntSupplier get, java.util.function.IntConsumer set, int x, int y) {
        picker = new ColorPicker(title, get, set);
        picker.position(Math.max(4, Math.min(screenW - ColorPicker.WIDTH - 4, x)), Math.max(4, Math.min(screenH - ColorPicker.HEIGHT - 4, y)));
    }

    public ColorPicker picker() { return picker; }

    // ---- fight replay -----------------------------------------------------------------------

    private dev.cobalmoon.core.ui.ReplayView replay;

    public void openReplay(List<dev.cobalmoon.core.fight.FightRecord> fights) {
        picker = null;
        replay = new dev.cobalmoon.core.ui.ReplayView(fights);
    }

    public dev.cobalmoon.core.ui.ReplayView replay() { return replay; }

    public void closeReplay() { replay = null; }

    /** Switches between the full editor and the clean "move and resize" view. */
    public void setLayoutMode(boolean layout) {
        boolean wasLayout = !panelsVisible;
        panelsVisible = !layout;
        picker = null;
        Widgets.TextField.blur();
        // Back in the menu, open the settings of the module last touched in the layout view.
        if (!layout && wasLayout && selectedModule != null) menu.select(selectedModule);
    }

    /** Leaves the menu for the layout view, with the given module's elements selected (or nothing). */
    public void editLayout(Module m) {
        if (m != null) {
            selectModule(m);
        } else {
            selected.clear();
            selectedModule = null;
        }
        setLayoutMode(true);
    }

    /** The menu's "Edit HUD" button, or the layout view's "Back to menu" button (GUI units). */
    public Bounds modeButton() { return panelsVisible ? menu.editHudButton() : modeButton; }

    /** On-screen bounds of an element as last drawn by the editor (null before the first frame). */
    public Bounds boundsOf(HudElement e) {
        return lastCanvas == null ? null : HudRenderer.bounds(e, lastCanvas, true);
    }

    private Bounds handleOf(Bounds b) {
        return new Bounds(b.right() - HANDLE + 2, b.bottom() - HANDLE + 2, HANDLE, HANDLE);
    }

    void selectModule(Module m) {
        selectedModule = m;
        selected.clear();
        if (m.isEnabled()) for (HudElement e : m.hudElements()) if (!e.locked()) selected.add(e);
    }

    /** Called after the menu switched a module on or off. */
    void moduleToggled(Module m) {
        if (!m.isEnabled()) selected.removeIf(e -> e.owner() == m);
        else if (m == selectedModule) selectModule(m);
    }

    // ---- theme ------------------------------------------------------------------------------

    public void copyTheme() {
        net.minecraft.client.Minecraft.getInstance().keyboardHandler.setClipboard(ConfigShare.encodeTheme(Theme.toJson()));
        shareStatus = Tr.of("cobalmoon.theme.copied");
    }

    public void pasteTheme() {
        try {
            int n = Theme.apply(ConfigShare.decodeTheme(net.minecraft.client.Minecraft.getInstance().keyboardHandler.getClipboard()));
            shareStatus = Tr.of("cobalmoon.theme.applied", n);
        } catch (IllegalArgumentException e) {
            shareStatus = Tr.of("cobalmoon.share.invalid", e.getMessage());
        }
    }

    /** "Readable" or the list of pairs below their WCAG minimum. */
    public String contrastText() {
        var warnings = Theme.contrastWarnings();
        if (warnings.isEmpty()) return Tr.of("cobalmoon.theme.contrast_ok");
        StringBuilder sb = new StringBuilder(Tr.of("cobalmoon.theme.contrast_low"));
        for (var w : warnings) {
            sb.append(" ").append(Tr.of("cobalmoon.theme." + w.fg())).append(" / ").append(Tr.of("cobalmoon.theme." + w.bg()))
                    .append(String.format(java.util.Locale.ROOT, " %.1f:1 (min %.1f).", w.ratio(), w.minimum()));
        }
        return sb.toString();
    }

    // ---- shareable configuration codes ----------------------------------------------------

    private String shareStatus = "";

    public String shareStatus() { return shareStatus; }

    public String currentCode(ConfigShare.Scope scope) {
        return ConfigShare.encode(ConfigShare.collect(modules.all(), scope, ConfigShare.NOT_SHARED));
    }

    public void copyCode(ConfigShare.Scope scope) {
        String code = currentCode(scope);
        net.minecraft.client.Minecraft.getInstance().keyboardHandler.setClipboard(code);
        shareStatus = Tr.of("cobalmoon.share.copied", code.length());
    }

    public void pasteCode() {
        importCode(net.minecraft.client.Minecraft.getInstance().keyboardHandler.getClipboard());
    }

    public void importCode(String code) {
        if (ConfigShare.kindOf(code) == ConfigShare.Kind.MODULE) {
            Module m = importModuleCode(code);
            shareStatus = moduleShareStatus;
            if (m != null) CobalmoonClient.flushConfig();
            return;
        }
        if (ConfigShare.kindOf(code) == ConfigShare.Kind.THEME) {
            pasteTheme();
            return;
        }
        try {
            var result = ConfigShare.apply(modules, ConfigShare.decode(code), ConfigShare.NOT_SHARED);
            shareStatus = Tr.of("cobalmoon.share.imported", result.applied())
                    + (result.unknownModules().isEmpty() ? "" : " " + Tr.of("cobalmoon.share.unknown", String.join(", ", result.unknownModules())));
            CobalmoonClient.flushConfig();
        } catch (IllegalArgumentException e) {
            shareStatus = Tr.of("cobalmoon.share.invalid", e.getMessage());
        }
    }

    // ---- one module ----------------------------------------------------------------------------------------

    private String moduleShareStatus = "";
    private Module moduleShareFor;

    /** The last message of a module's share buttons, for that module's panel only. */
    public String moduleShareStatus(Module m) { return m == moduleShareFor ? moduleShareStatus : ""; }

    private void moduleSay(Module m, String text) {
        moduleShareFor = m;
        moduleShareStatus = text;
    }

    public void copyModuleCode(Module m) {
        try {
            String code = ConfigShare.encodeModule(m, settings.sharePosition.get(), settings.shareEnabled.get());
            net.minecraft.client.Minecraft.getInstance().keyboardHandler.setClipboard(code);
            moduleSay(m, Tr.of("cobalmoon.share.module_copied", Tr.of(m.name()), code.length()));
        } catch (IllegalArgumentException e) {
            moduleSay(m, Tr.of("cobalmoon.share.invalid", e.getMessage()));
        }
    }

    /** Applies the module code on the clipboard; returns the module it was for (it may be another one), or null. */
    public Module pasteModuleCode(Module from) {
        Module m = importModuleCode(net.minecraft.client.Minecraft.getInstance().keyboardHandler.getClipboard());
        if (m == null) {
            moduleShareFor = from;
        } else {
            CobalmoonClient.flushConfig();
        }
        return m;
    }

    private Module importModuleCode(String code) {
        ConfigShare.Kind kind = ConfigShare.kindOf(code);
        if (kind == ConfigShare.Kind.CONFIG) {
            moduleSay(null, Tr.of("cobalmoon.share.module_is_config"));
            return null;
        }
        try {
            ConfigShare.ModuleCode mc = ConfigShare.decodeModule(code);
            Module m = modules.get(mc.module()).orElse(null);
            if (m == null) {
                moduleSay(null, Tr.of("cobalmoon.share.unknown", mc.module()));
                return null;
            }
            modules.importState(m, mc.state());
            moduleSay(m, Tr.of("cobalmoon.share.module_applied", Tr.of(m.name())));
            return m;
        } catch (IllegalArgumentException e) {
            moduleSay(null, Tr.of("cobalmoon.share.invalid", e.getMessage()));
            return null;
        }
    }

    public void saveModuleFile(Module m) {
        try {
            java.nio.file.Path dir = modules.store().root().resolve("exports");
            java.nio.file.Files.createDirectories(dir);
            String name = m.id().replace(':', '_') + "-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".cbm";
            java.nio.file.Files.writeString(dir.resolve(name), ConfigShare.encodeModule(m, settings.sharePosition.get(), settings.shareEnabled.get()) + System.lineSeparator());
            moduleSay(m, Tr.of("cobalmoon.share.saved", "config/cobalmoon/exports/" + name));
        } catch (java.io.IOException | IllegalArgumentException e) {
            moduleSay(m, Tr.of("cobalmoon.share.invalid", e.getMessage()));
        }
    }

    public void saveCodeFile() {
        try {
            java.nio.file.Path dir = modules.store().root().resolve("exports");
            java.nio.file.Files.createDirectories(dir);
            String name = "cobalmoon-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".cbm";
            java.nio.file.Files.writeString(dir.resolve(name), currentCode(ConfigShare.Scope.ALL) + System.lineSeparator());
            shareStatus = Tr.of("cobalmoon.share.saved", "config/cobalmoon/exports/" + name);
        } catch (java.io.IOException e) {
            shareStatus = Tr.of("cobalmoon.share.invalid", e.getMessage());
        }
    }

    private void resetLayout(HudElement e) {
        e.resetLayout();
        dirty(e);
    }

    private void dirty(HudElement e) {
        if (e.owner() != null) modules.markDirty(e.owner());
    }

    // ---- rendering ------------------------------------------------------------------------

    /** HUD elements that can be edited (those of enabled modules). */
    public List<HudElement> editableElements() { return editable(); }

    private List<HudElement> editable() {
        return modules.hudElements().stream().filter(e -> e.owner() == null || e.owner().isEnabled()).toList();
    }

    private float fade() {
        if (settings.reduceMotion.get()) return 1f;
        float t = (System.nanoTime() - openedAt) / 1_000_000f / DefaultTokens.MOTION_NORMAL_MS;
        t = Math.max(0f, Math.min(1f, t));
        return 1f - (1f - t) * (1f - t) * (1f - t); // ease-out cubic
    }

    public void render(GuiCanvas c, int mx, int my) {
        lastCanvas = c;
        float prev = c.setAlpha(fade());
        try {
            if (replay != null) {
                c.fill(0, 0, screenW, screenH, Theme.scrim());
                c.nextLayer();
                replay.render(c, mx, my, screenW, screenH);
                return;
            }
            if (panelsVisible) {
                menu.render(c, mx, my);
            } else {
                renderLayout(c, mx, my);
            }
            if (picker != null) {
                c.nextLayer();
                picker.render(c, mx, my);
            }
        } finally {
            c.setAlpha(prev);
        }
    }

    /** The clean "move and resize" view: the live HUD, selection outlines, guides and a glass top bar. */
    private void renderLayout(GuiCanvas c, int mx, int my) {
        c.fill(0, 0, screenW, screenH, Theme.scrim());
        if (dragging) {
            int faint = Theme.withAlpha(Theme.muted(), 0x30);
            c.fill(screenW / 2, 0, screenW / 2 + 1, screenH, faint);
            c.fill(0, screenH / 2, screenW, screenH / 2 + 1, faint);
        }
        if (crosshair.isEnabled()) crosshair.draw(c, screenW / 2, screenH / 2);

        HudElement hovered = dragging ? null : elementAt(c, mx, my);
        for (HudElement e : editable()) {
            HudRenderer.render(e, c, true, t -> CobalmoonClient.LOG.warn("HUD element {} failed to render", e.id(), t));
            Bounds b = HudRenderer.bounds(e, c, true);
            int color = selected.contains(e) ? Glass.SKY : e == hovered ? Glass.TEXT : Glass.withAlpha(Glass.MUTED, 0x99);
            c.outline(b.x() - 1, b.y() - 1, b.w() + 2, b.h() + 2, color);
            if (selected.size() == 1 && selected.contains(e)) {
                // resize handle (bottom-right corner)
                Bounds h = handleOf(b);
                c.fill(h.x(), h.y(), h.right(), h.bottom(), Glass.COBALT_SOFT);
                c.outline(h.x(), h.y(), h.w(), h.h(), 0xFFFFFFFF);
            }
        }
        for (Snapping.Guide g : guides) {
            if (g.vertical()) c.fill(g.pos(), 0, g.pos() + 1, screenH, Glass.SKY);
            else c.fill(0, g.pos(), screenW, g.pos() + 1, Glass.SKY);
        }
        if (dragging) return;
        c.nextLayer(); // the bar must cover the HUD's text, not only its backgrounds

        // Glass controls in real pixels, like the menu.
        int gs = Math.max(1, net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale());
        int W = screenW * gs, H = screenH * gs;
        float dp = Math.max(0.55f, Math.min(1.6f, Math.min(W / 1600f, H / 900f)));
        int size = UiFont.snap(Math.max(10f, 13 * dp));
        c.push(0, 0, 1f / gs);
        try {
            String label = "‹  " + Tr.of("cobalmoon.editor.back_to_settings");
            int bw = c.uiWidth(label, size, true) + Math.round(40 * dp), bh = Math.round(38 * dp);
            // below the brand badge, which is fixed at the top centre
            int bx = W / 2 - bw / 2, by = Math.max(Math.round(14 * dp), (dev.cobalmoon.core.modules.BrandHud.bottom() + 4) * gs);
            int pmx = mx * gs, pmy = my * gs;
            boolean hov = pmx >= bx && pmx < bx + bw && pmy >= by && pmy < by + bh;
            Glass.button(c, bx, by, bw, bh, label, true, hov, true, size);
            modeButton = new Bounds(bx / gs, by / gs, Math.max(1, (bw + gs - 1) / gs), Math.max(1, (bh + gs - 1) / gs));

            if (settings.editorHints.get()) {
                // Split the hint at " · " into as many lines as needed to fit the screen.
                int hs = UiFont.snap(Math.max(10f, 12 * dp));
                List<String> lines = new ArrayList<>();
                StringBuilder line = new StringBuilder();
                for (String part : Tr.of("cobalmoon.editor.hint").split(" · ")) {
                    String cand = line.isEmpty() ? part : line + " · " + part;
                    if (!line.isEmpty() && c.uiWidth(cand, hs, false) > W - Math.round(80 * dp)) {
                        lines.add(line.toString());
                        line.setLength(0);
                        line.append(part);
                    } else {
                        line.setLength(0);
                        line.append(cand);
                    }
                }
                lines.add(line.toString());
                int w = 0;
                for (String l : lines) w = Math.max(w, c.uiWidth(l, hs, false));
                int pad = Math.round(14 * dp), lh = hs + Math.round(6 * dp);
                w += pad * 2;
                int h = lines.size() * lh + pad * 2 - Math.round(6 * dp), x = W / 2 - w / 2, y = H - h - Math.round(16 * dp);
                Glass.panel(c, x, y, w, h, Math.round(12 * dp), Glass.WINDOW);
                for (int i = 0; i < lines.size(); i++) {
                    int lw = c.uiWidth(lines.get(i), hs, false);
                    c.uiText(lines.get(i), W / 2 - lw / 2, y + pad + i * lh, hs, false, Glass.MUTED);
                }
            }
        } finally {
            c.pop();
        }
    }

    private HudElement elementAt(GuiCanvas c, double mx, double my) {
        List<HudElement> list = editable();
        for (int i = list.size() - 1; i >= 0; i--) {
            HudElement e = list.get(i);
            if (e.locked()) continue; // fixed in place (the brand badge)
            if (HudRenderer.bounds(e, c, true).contains(mx, my)) return e;
        }
        return null;
    }

    // ---- input ----------------------------------------------------------------------------

    public boolean mouseClicked(double mx, double my, int button, boolean shift) {
        GuiCanvas c = lastCanvas;
        if (c == null) return false;
        Widgets.TextField.blur(); // a click on a text field focuses it again below
        if (replay != null) {
            replay.click(mx, my);
            return true;
        }
        if (picker != null) {
            if (picker.click(mx, my)) {
                pickerDrag = true;
                return true;
            }
            picker = null; // click outside (or "Done") closes it
            if (!panelsVisible) return true;
        }
        if (panelsVisible) return menu.mouseClicked(mx, my, button);
        if (modeButton.contains(mx, my)) {
            if (settings.menuSounds.get()) dev.cobalmoon.core.ui.MenuSound.click(true);
            setLayoutMode(false);
            return true;
        }
        if (selected.size() == 1 && button == 0) {
            HudElement only = selected.iterator().next();
            Bounds b = HudRenderer.bounds(only, c, true);
            Bounds h = handleOf(b);
            if (mx >= h.x() - 2 && mx < h.right() + 2 && my >= h.y() - 2 && my < h.bottom() + 2) {
                resizing = only;
                resizeStart = b;
                resizeStartScale = only.layout().scale;
                return true;
            }
        }
        HudElement hit = elementAt(c, mx, my);
        if (hit == null) {
            if (!shift) {
                selected.clear();
                selectedModule = null;
            }
            return true;
        }
        if (shift) {
            if (!selected.remove(hit)) selected.add(hit);
        } else if (!selected.contains(hit)) {
            selected.clear();
            selected.add(hit);
        }
        selectedModule = hit.owner();
        if (button == 0 && selected.contains(hit)) {
            dragging = true;
            dragLead = hit;
            dragStartX = mx;
            dragStartY = my;
            dragOrigin.clear();
            for (HudElement e : selected) dragOrigin.put(e, HudRenderer.bounds(e, c, true));
        }
        return true;
    }

    public boolean mouseDragged(double mx, double my) {
        if (replay != null) {
            replay.drag(mx);
            return true;
        }
        if (pickerDrag && picker != null) {
            picker.drag(mx, my);
            return true;
        }
        if (panelsVisible) return menu.mouseDragged(mx, my);
        if (resizing != null && lastCanvas != null) {
            // Scale so the bottom-right corner follows the mouse; the top-left corner stays put.
            double sx = (mx - resizeStart.x()) / Math.max(1.0, resizeStart.w());
            double sy = (my - resizeStart.y()) / Math.max(1.0, resizeStart.h());
            float factor = (float) Math.max(sx, sy);
            HudLayout l = resizing.layout();
            l.setScale(resizeStartScale * factor);
            Bounds now = HudRenderer.bounds(resizing, lastCanvas, true);
            l.moveTo(resizeStart.x(), resizeStart.y(), now.w(), now.h(), screenW, screenH);
            return true;
        }
        if (!dragging || lastCanvas == null) return false;
        int dx = (int) Math.round(mx - dragStartX), dy = (int) Math.round(my - dragStartY);
        Bounds lead = dragOrigin.get(dragLead);
        int nx = lead.x() + dx, ny = lead.y() + dy;
        guides = List.of();
        if (settings.snapping.get()) {
            List<Bounds> others = new ArrayList<>();
            for (HudElement e : editable()) if (!selected.contains(e)) others.add(HudRenderer.bounds(e, lastCanvas, true));
            Snapping.Result r = Snapping.snap(nx, ny, lead.w(), lead.h(), screenW, screenH, others, Snapping.DEFAULT_THRESHOLD);
            nx = r.x();
            ny = r.y();
            guides = r.guides();
        }
        int ddx = nx - lead.x(), ddy = ny - lead.y();
        for (var en : dragOrigin.entrySet()) {
            Bounds b = en.getValue();
            en.getKey().layout().moveTo(b.x() + ddx, b.y() + ddy, b.w(), b.h(), screenW, screenH);
        }
        return true;
    }

    public boolean mouseReleased(double mx, double my, int button) {
        if (replay != null) replay.release();
        if (pickerDrag) {
            pickerDrag = false;
            if (picker != null) picker.release();
        }
        menu.mouseReleased();
        if (resizing != null) {
            dirty(resizing);
            resizing = null;
        }
        if (dragging) {
            dragging = false;
            guides = List.of();
            for (HudElement e : dragOrigin.keySet()) dirty(e);
            dragOrigin.clear();
        }
        return true;
    }

    public boolean mouseScrolled(double mx, double my, double amount) {
        if (replay != null) return true;
        if (panelsVisible) return menu.mouseScrolled(mx, my, amount);
        GuiCanvas c = lastCanvas;
        if (c == null) return false;
        HudElement hit = elementAt(c, mx, my);
        if (hit == null) return false;
        Set<HudElement> targets = selected.contains(hit) ? selected : Set.of(hit);
        for (HudElement e : targets) {
            Bounds before = HudRenderer.bounds(e, c, true);
            e.layout().setScale(e.layout().scale + (amount > 0 ? 0.05f : -0.05f));
            // keep the element's centre in place while scaling
            Bounds after = HudRenderer.bounds(e, c, true);
            e.layout().moveTo(before.x() + before.w() / 2 - after.w() / 2, before.y() + before.h() / 2 - after.h() / 2,
                    after.w(), after.h(), screenW, screenH);
            dirty(e);
        }
        return true;
    }

    public boolean panelsVisible() { return panelsVisible; }

    /**
     * Whether typed characters are wanted: in the menu (typing searches, or fills a text setting) and while a
     * text field has focus. On 26.x the screen turns SDL text input on only while this is true; without it
     * SDL sends no characters at all.
     */
    public boolean wantsTextInput() {
        return replay == null && (panelsVisible || Widgets.TextField.active());
    }

    /** Characters typed while a text field has focus (or, in the menu, to search). */
    public boolean charTyped(String text) {
        if (Widgets.TextField.type(text)) return true;
        return replay == null && picker == null && panelsVisible && menu.charTyped(text);
    }

    public boolean keyPressed(int key, boolean shift) {
        if (Widgets.TextField.key(key)) return true;
        if (replay != null) {
            if (key == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE) replay = null; // Esc closes the replay, not the editor
            else replay.key(key);
            return true;
        }
        if (picker != null && (key == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE || key == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN)) { // Esc / Enter close the colour picker
            picker = null;
            return true;
        }
        if (panelsVisible) {
            if (menu.keyPressed(key)) return true;
            if (key == KEY_TAB) {
                editLayout(menu.selectedModule());
                return true;
            }
            return false;
        }
        if (key == KEY_TAB) {
            setLayoutMode(false);
            return true;
        }
        if (selected.isEmpty() || lastCanvas == null) return false;
        int step = shift ? 10 : 1;
        int dx = key == KEY_LEFT ? -step : key == KEY_RIGHT ? step : 0;
        int dy = key == KEY_UP ? -step : key == KEY_DOWN ? step : 0;
        if (key == KEY_R) {
            selected.forEach(this::resetLayout);
            return true;
        }
        if (dx == 0 && dy == 0) return false;
        for (HudElement e : selected) {
            Bounds b = HudRenderer.bounds(e, lastCanvas, true);
            e.layout().moveTo(b.x() + dx, b.y() + dy, b.w(), b.h(), screenW, screenH);
            dirty(e);
        }
        return true;
    }

    /** Called when the screen closes: persist everything now. */
    public void close() {
        menu.onClose();
        Widgets.TextField.blur();
        CobalmoonClient.flushConfig();
    }
}
