/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudCanvas;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.theme.DefaultTokens;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.title.RoundRect;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.numbers.NumberFormat;
import net.minecraft.network.chat.numbers.StyledFormat;
import net.minecraft.util.StringDecomposer;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Scoreboard: the server's sidebar scoreboard drawn as a Cobalmoon glass card, in place of vanilla's. It shows
 * exactly what the server sends (the objective vanilla would pick, its title, its rows in vanilla's order, team
 * colours, formatting codes and the objective's own number format); only how it looks changes, and "show
 * numbers" can hide the value column. Nothing is changed or sent.
 */
public final class ScoreboardModule extends Module {
    // Content
    final BooleanSetting visible = setting(new BooleanSetting("visible", "cobalmoon.sb.visible", true));
    final BooleanSetting showNumbers = setting(new BooleanSetting("show_numbers", "cobalmoon.sb.show_numbers", true));
    // Appearance
    final BooleanSetting background = setting(new BooleanSetting("background", "cobalmoon.sb.background", true));
    final ColorSetting backgroundColor = setting(new ColorSetting("background_color", "cobalmoon.sb.background_color", 0xFF0C1530));
    final NumberSetting backgroundOpacity = setting(new NumberSetting("background_opacity", "cobalmoon.sb.background_opacity", 0.6, 0, 1, 0.05));
    final BooleanSetting border = setting(new BooleanSetting("border", "cobalmoon.thud.border", true));
    final BooleanSetting accentBar = setting(new BooleanSetting("accent_bar", "cobalmoon.thud.accent_bar", true));
    final BooleanSetting rounded = setting(new BooleanSetting("rounded", "cobalmoon.sb.rounded", true));
    final BooleanSetting customAccent = setting(new BooleanSetting("custom_accent", "cobalmoon.sb.custom_accent", false));
    final ColorSetting accent = setting(new ColorSetting("accent", "cobalmoon.sb.accent", DefaultTokens.ACCENT));
    final BooleanSetting customText = setting(new BooleanSetting("custom_text", "cobalmoon.sb.custom_text", false));
    final ColorSetting textColor = setting(new ColorSetting("text_color", "cobalmoon.sb.text_color", 0xFFE9EDF2));
    final BooleanSetting textShadow = setting(new BooleanSetting("text_shadow", "cobalmoon.sb.text_shadow", true));
    final NumberSetting textSize = setting(new NumberSetting("text_size", "cobalmoon.sb.text_size", 9, 6, 14, 0.5));
    final NumberSetting lineSpacing = setting(new NumberSetting("line_spacing", "cobalmoon.sb.line_spacing", 0.25, 0, 1, 0.05));
    // Larp Mode: decorations only, around the server's real title, rows and scores
    final BooleanSetting larp = setting(new BooleanSetting("larp", "cobalmoon.larp.sb", false));
    final dev.cobalmoon.api.setting.StringSetting header = setting(new dev.cobalmoon.api.setting.StringSetting("larp_header", "cobalmoon.larp.header", "", 40));
    final dev.cobalmoon.api.setting.StringSetting footer = setting(new dev.cobalmoon.api.setting.StringSetting("larp_footer", "cobalmoon.larp.footer", "", 40));
    final BooleanSetting separators = setting(new BooleanSetting("larp_separators", "cobalmoon.larp.separators", false));
    final BooleanSetting rowDots = setting(new BooleanSetting("larp_dots", "cobalmoon.larp.dots", false));

    /** Vanilla's sidebar order: highest score first, then by name. */
    static final Comparator<PlayerScoreEntry> ORDER = Comparator.comparing(PlayerScoreEntry::value).reversed()
            .thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER);
    static final int MAX_ROWS = 15;
    /** Cobalmoon's own accent and text colour, used while the custom switches are off. */
    static final int THEME_ACCENT = DefaultTokens.ACCENT, THEME_TEXT = 0xFFE9EDF2;

    /** A stretch of text in one colour (-1 = the default text colour) and weight. */
    public record Run(String text, int rgb, boolean bold) {}

    /** One sidebar line: the name (team-coloured) and its formatted value. */
    public record Row(List<Run> name, List<Run> value) {}

    public record Board(List<Run> title, List<Row> rows) {}

    private static volatile ScoreboardModule instance;

    public ScoreboardModule() {
        super("scoreboard", "cobalmoon.module.scoreboard", "cobalmoon.module.scoreboard.desc", Category.HUD);
        customAccent.onChange(v -> accent.setHidden(!v));
        customText.onChange(v -> textColor.setHidden(!v));
        background.onChange(v -> refresh());
        accent.setHidden(!customAccent.get());
        for (var s : List.of(header, footer, separators, rowDots)) {
            s.setHidden(!larp.get());
            larp.onChange(v -> s.setHidden(!v));
        }
        textColor.setHidden(!customText.get());
        refresh();
        HudLayout l = new HudLayout(Anchor.CENTER_RIGHT, 2, 0);
        l.background = false;
        hud(new Card(l));
        instance = this;
    }

    private void refresh() {
        backgroundColor.setHidden(!background.get());
        backgroundOpacity.setHidden(!background.get());
    }

    public static ScoreboardModule module() { return instance; }

    /** While on: hide vanilla's sidebar (ours replaces it, or "hidden" hides both). Off: vanilla as usual. */
    public static boolean hidesVanilla() {
        ScoreboardModule m = instance;
        return m != null && m.isEnabled();
    }

    public ColorSetting backgroundColorSetting() { return backgroundColor; }

    public ColorSetting accentSetting() { return accent; }

    public ColorSetting textColorSetting() { return textColor; }

    public boolean customAccent() { return customAccent.get(); }

    public boolean customText() { return customText.get(); }

    public boolean background() { return background.get(); }

    int accentColor() { return customAccent.get() ? accent.get() : THEME_ACCENT; }

    int baseText() { return customText.get() ? textColor.get() : THEME_TEXT; }

    // ---- reading the server's sidebar -------------------------------------------------------------------

    /** The sidebar the server shows you now (as vanilla picks it: your team colour's slot first), or null. */
    public static Board read() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return null;
        Scoreboard sb = mc.level.getScoreboard();
        Objective obj = null;
        PlayerTeam team = sb.getPlayersTeam(mc.player.getScoreboardName());
        if (team != null) {
            DisplaySlot slot = dev.cobalmoon.core.compat.Platform.teamSidebarSlot(team);
            if (slot != null) obj = sb.getDisplayObjective(slot);
        }
        if (obj == null) obj = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (obj == null) return null;
        NumberFormat format = obj.numberFormatOrDefault(StyledFormat.SIDEBAR_DEFAULT);
        List<Row> rows = new ArrayList<>();
        List<PlayerScoreEntry> entries = sb.listPlayerScores(obj).stream().filter(e -> !e.isHidden()).sorted(ORDER).limit(MAX_ROWS).toList();
        for (PlayerScoreEntry e : entries) {
            Component name = PlayerTeam.formatNameForTeam(sb.getPlayersTeam(e.owner()), e.ownerName());
            rows.add(new Row(runs(name), runs(e.formatValue(format))));
        }
        return new Board(runs(obj.getDisplayName()), rows);
    }

    /** Splits text into colour runs, following both styles and legacy § codes (as the game's font does). */
    public static List<Run> runs(FormattedText text) {
        List<Run> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int[] state = {-2, 0}; // rgb, bold
        StringDecomposer.iterateFormatted(text, Style.EMPTY, (index, style, cp) -> {
            int rgb = style.getColor() == null ? -1 : style.getColor().getValue();
            int bold = style.isBold() ? 1 : 0;
            if ((rgb != state[0] || bold != state[1]) && !cur.isEmpty()) {
                out.add(new Run(cur.toString(), state[0], state[1] == 1));
                cur.setLength(0);
            }
            state[0] = rgb;
            state[1] = bold;
            cur.appendCodePoint(cp);
            return true;
        });
        if (!cur.isEmpty()) out.add(new Run(cur.toString(), state[0], state[1] == 1));
        return out;
    }

    /** A clearly sample board for the HUD editor and the preview (never shown in game). */
    static Board sample() {
        List<Row> rows = new ArrayList<>();
        String[][] r = {{"Kills", "12"}, {"Deaths", "3"}, {"", ""}, {"Map", "Lighthouse"}, {"Players", "8/12"}};
        for (String[] x : r) {
            rows.add(new Row(List.of(new Run(x[0], -1, false)), List.of(new Run(x[1].isEmpty() ? "" : x[1], 0xFF5555, false))));
        }
        return new Board(List.of(new Run(Tr.of("cobalmoon.sb.sample_title"), 0xFFE066, true)), rows);
    }

    // ---- drawing ------------------------------------------------------------------------------------

    private static final float PAD = 4f;

    /**
     * Card size in GUI units for a board, measured with the font at the exact pixel size it is drawn at
     * ({@code k} physical pixels per unit), so the card always fits its text.
     */
    float[] size(GuiCanvas c, Board b, float k) {
        float ts = textSize.get().floatValue(), line = ts * (1 + lineSpacing.get().floatValue());
        int px = Math.max(4, Math.round(ts * k));
        float w = runsWidth(c, b.title(), px) / k;
        float dot = decorDots() ? ts * 0.8f : 0f;
        for (Row row : b.rows()) {
            float rw = dot + runsWidth(c, row.name(), px) / k + (showNumbers.get() ? runsWidth(c, row.value(), px) / k + ts : 0);
            w = Math.max(w, rw);
        }
        int extra = 0;
        for (List<Run> d : decorLines()) {
            w = Math.max(w, runsWidth(c, d, px) / k);
            extra++;
        }
        float bar = accentBar.get() ? 3f : 0f;
        return new float[]{w + PAD * 2 + bar, PAD * 2 + line * (1 + b.rows().size() + extra) + 2};
    }

    /** Draws the card at (0, 0) of the current space, {@code k} physical pixels per unit, in real pixels. */
    void draw(GuiCanvas c, Board b, float k) {
        float[] sz = size(c, b, k);
        int w = Math.round(sz[0] * k), h = Math.round(sz[1] * k), r = rounded.get() ? Math.round(5 * k) : 0;
        int accentArgb = 0xFF000000 | accentColor();
        if (background.get()) {
            int a = Math.round(backgroundOpacity.get().floatValue() * 255);
            if (a > 0) RoundRect.fill(c, 0, 0, w, h, r, (a << 24) | (backgroundColor.get() & 0xFFFFFF));
        }
        if (border.get()) RoundRect.ring(c, 0, 0, w, h, r, (0x70 << 24) | (accentColor() & 0xFFFFFF));
        int x0 = Math.round(PAD * k), right = w - Math.round(PAD * k);
        if (accentBar.get()) {
            int bw = Math.max(2, Math.round(2 * k));
            RoundRect.fill(c, Math.round(2 * k), Math.round(PAD * k), bw, h - Math.round(PAD * 2 * k), bw / 2, accentArgb);
            x0 += Math.round(3 * k);
        }
        float ts = textSize.get().floatValue();
        int px = Math.max(4, Math.round(ts * k)), line = Math.round(ts * (1 + lineSpacing.get().floatValue()) * k);
        int y = Math.round(PAD * k);
        List<Run> head = decor(header.get()), foot = decor(footer.get());
        if (head != null) { // Larp Mode header, above the server's title
            drawRuns(c, head, (x0 + right) / 2 - runsWidth(c, head, px) / 2, y, px);
            y += line;
        }
        // title, centred, with a hairline under it
        int tw = runsWidth(c, b.title(), px);
        drawRuns(c, b.title(), (x0 + right) / 2 - tw / 2, y, px);
        y += line;
        c.fill(x0, y - Math.max(1, line / 6), right, y - Math.max(1, line / 6) + Math.max(1, Math.round(k / 2)), (0x50 << 24) | (accentColor() & 0xFFFFFF));
        int hair = Math.max(1, Math.round(k / 2));
        for (int i = 0; i < b.rows().size(); i++) {
            Row row = b.rows().get(i);
            int nx = x0;
            if (decorDots()) { // a small accent dot before each row
                int ds = Math.max(2, px / 4);
                RoundRect.fill(c, nx, y + (px - ds) / 2, ds, ds, ds / 2, (0xC0 << 24) | (accentColor() & 0xFFFFFF));
                nx += Math.round(px * 0.8f);
            }
            drawRuns(c, row.name(), nx, y, px);
            if (showNumbers.get()) drawRuns(c, row.value(), right - runsWidth(c, row.value(), px), y, px);
            y += line;
            if (decorSeparators() && i < b.rows().size() - 1) {
                c.fill(x0, y - Math.max(1, line / 6), right, y - Math.max(1, line / 6) + hair, (0x26 << 24) | (accentColor() & 0xFFFFFF));
            }
        }
        if (foot != null) { // Larp Mode footer, under the rows
            drawRuns(c, foot, (x0 + right) / 2 - runsWidth(c, foot, px) / 2, y, px);
        }
    }

    // ---- Larp Mode decorations (the server's data itself is never changed) --------------------------

    private boolean decorDots() { return larp.get() && rowDots.get(); }

    private boolean decorSeparators() { return larp.get() && separators.get(); }

    /** A header or footer line in the accent colour (legacy & codes work), or null when unused. */
    private List<Run> decor(String text) {
        if (!larp.get() || text == null || text.isBlank()) return null;
        List<Run> runs = runs(Component.literal(text.replace('&', '\u00a7')));
        List<Run> out = new ArrayList<>();
        for (Run r : runs) out.add(new Run(r.text(), r.rgb() < 0 ? accentColor() & 0xFFFFFF : r.rgb(), r.bold()));
        return out;
    }

    private List<List<Run>> decorLines() {
        List<List<Run>> out = new ArrayList<>();
        for (String t : new String[]{header.get(), footer.get()}) {
            List<Run> d = decor(t);
            if (d != null) out.add(d);
        }
        return out;
    }

    private static int runsWidth(GuiCanvas c, List<Run> runs, int px) {
        int w = 0;
        for (Run r : runs) w += c.uiWidth(r.text(), px, r.bold());
        return w;
    }

    private void drawRuns(GuiCanvas c, List<Run> runs, int x, int y, int px) {
        int base = baseText();
        for (Run r : runs) {
            int argb = 0xFF000000 | (r.rgb() < 0 ? base : r.rgb());
            if (textShadow.get()) c.uiText(r.text(), x + Math.max(1, px / 10), y + Math.max(1, px / 10), px, r.bold(), 0xA0050810);
            c.uiText(r.text(), x, y, px, r.bold(), argb);
            x += c.uiWidth(r.text(), px, r.bold());
        }
    }

    private final class Card extends HudElement {
        Card(HudLayout l) {
            super("scoreboard", "cobalmoon.module.scoreboard", l);
        }

        @Override public boolean supportsBackground() { return false; }

        private Board board(boolean preview) {
            Board b = read();
            return b == null && preview ? sample() : b;
        }

        @Override
        protected boolean shouldRender() { return visible.get() && read() != null; }

        /** Pixels per unit where the card will be drawn: GUI scale, the canvas's transform and the HUD scale. */
        private float k(GuiCanvas g) {
            return Math.max(0.5f, (float) Minecraft.getInstance().getWindow().getGuiScale() * g.poseScale() * layout().scale);
        }

        @Override
        public int width(HudCanvas c, boolean preview) {
            Board b = board(preview);
            return b == null || !(c instanceof GuiCanvas g) ? 60 : (int) Math.ceil(size(g, b, k(g))[0]);
        }

        @Override
        public int height(HudCanvas c, boolean preview) {
            Board b = board(preview);
            return b == null || !(c instanceof GuiCanvas g) ? 40 : (int) Math.ceil(size(g, b, k(g))[1]);
        }

        @Override
        public void render(HudCanvas c, boolean preview) {
            if (!(c instanceof GuiCanvas g)) return;
            Board b = board(preview);
            if (b == null) return;
            float k = Math.max(0.5f, (float) Minecraft.getInstance().getWindow().getGuiScale() * g.poseScale());
            g.push(0, 0, 1f / k);
            try {
                draw(g, b, k);
            } finally {
                g.pop();
            }
        }
    }
}
