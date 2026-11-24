package dev.cobalmoon.core;

import dev.cobalmoon.api.event.EventBus;
import dev.cobalmoon.api.hud.HudCanvas;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.config.ConfigStore;
import dev.cobalmoon.core.editor.SettingSearch;
import dev.cobalmoon.core.keys.KeyCombo;
import dev.cobalmoon.core.module.ModuleManager;
import dev.cobalmoon.core.modules.ModuleKeys;
import dev.cobalmoon.core.modules.Waypoints;
import dev.cobalmoon.core.render.WorldCamera;
import dev.cobalmoon.core.share.ConfigShare;
import dev.cobalmoon.core.waypoints.Shapes;
import dev.cobalmoon.core.waypoints.Waypoint;
import dev.cobalmoon.core.waypoints.WaypointStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class QualityOfLifeTest {
    @TempDir Path dir;

    // ---- global settings search ---------------------------------------------------------------------------

    static final class M extends Module {
        final ColorSetting text = setting(new ColorSetting("text_color", "Text colour", 0xFFFFFFFF));
        final NumberSetting size = setting(new NumberSetting("font_size", "Fuente", 4, 1, 10, 1));
        final BooleanSetting shadow = setting(new BooleanSetting("shadow", "Sombra del texto", true));
        final dev.cobalmoon.api.hud.TextHudElement el;

        M(String id) {
            super(id, id, id, Category.HUD);
            el = hud(new dev.cobalmoon.api.hud.TextHudElement(id, id, dev.cobalmoon.api.hud.Anchor.TOP_LEFT, 4, 4) {
                @Override protected List<String> lines(boolean preview) { return List.of("x"); }
            });
        }
    }

    @Test
    void searchFindsSettingsAcrossModulesBestFirst() {
        M a = new M("keystrokes"), b = new M("coords");
        List<SettingSearch.Entry> all = List.of(
                new SettingSearch.Entry(a, a.text, "Text colour", "Keystrokes"),
                new SettingSearch.Entry(a, a.size, "Fuente", "Keystrokes"),
                new SettingSearch.Entry(b, b.shadow, "Sombra del texto", "Coordenadas"),
                new SettingSearch.Entry(b, b.text, "Colour of the text", "Coordenadas"));
        var color = SettingSearch.find(all, "colour", 10);
        assertEquals(2, color.size());
        assertEquals("Colour of the text", color.get(0).label(), "name starting with the word first");
        assertEquals(1, SettingSearch.find(all, "FUÉNTE", 10).size(), "case and accents do not matter");
        assertEquals(1, SettingSearch.find(all, "texto coord", 10).size(), "every word must match, module name too");
        assertEquals(2, SettingSearch.find(all, "color", 10).size(), "colour settings also answer to \"color\"");
        assertTrue(SettingSearch.find(all, "   ", 10).isEmpty());
        assertEquals("fuente", SettingSearch.fold("Fuénte"));
    }

    // ---- module codes ------------------------------------------------------------------------------------

    @Test
    void moduleCodeCarriesOneModuleAndLeavesThePlaceUnlessAsked() {
        M a = new M("trails"), other = new M("other");
        ModuleManager src = new ModuleManager(new EventBus((e, t) -> fail(t)), new ConfigStore(dir.resolve("src")));
        src.register(a);
        src.register(other);
        a.size.set(9.0);
        a.el.layout().moveTo(200, 120, 20, 10, 480, 270);
        a.el.layout().textColor = 0xFF112233;
        String code = ConfigShare.encodeModule(a, false, false);
        assertTrue(code.startsWith("CBMM1:"));
        assertEquals(ConfigShare.Kind.MODULE, ConfigShare.kindOf(code));
        assertEquals(ConfigShare.Kind.CONFIG, ConfigShare.kindOf("CBM1:abc"));
        var decoded = ConfigShare.decodeModule(code);
        assertEquals("trails", decoded.module());
        assertFalse(decoded.state().containsKey("enabled"), "on/off only when asked");

        M b = new M("trails");
        ModuleManager dst = new ModuleManager(new EventBus((e, t) -> fail(t)), new ConfigStore(dir.resolve("dst")));
        dst.register(b);
        int x0 = b.el.layout().offsetX;
        dst.importState(b, decoded.state());
        assertEquals(9.0, b.size.get(), 1e-9);
        assertEquals(0xFF112233, b.el.layout().textColor, "appearance travels");
        assertEquals(x0, b.el.layout().offsetX, "the place on screen stays");

        var withPlace = ConfigShare.decodeModule(ConfigShare.encodeModule(a, true, true));
        assertEquals(Boolean.FALSE, withPlace.state().get("enabled"));
        dst.importState(b, withPlace.state());
        assertEquals(a.el.layout().offsetX, b.el.layout().offsetX);

        assertThrows(IllegalArgumentException.class, () -> ConfigShare.decodeModule("CBM1:xyz"));
    }

    @Test
    void personalModulesAreNotShared() {
        Module sp = new Module("server_profiles", "p", "p", Category.OTHER) {};
        assertThrows(IllegalArgumentException.class, () -> ConfigShare.encodeModule(sp, false, false));
    }

    // ---- module shortcuts --------------------------------------------------------------------------------

    @Test
    void combosParseMatchAndShow() {
        KeyCombo k = KeyCombo.parse("ctrl+shift+key.keyboard.g");
        assertNotNull(k);
        assertTrue(k.ctrl() && k.shift() && !k.alt());
        assertEquals("ctrl+shift+key.keyboard.g", k.serialize());
        assertTrue(k.matches("key.keyboard.g", true, true, false));
        assertFalse(k.matches("key.keyboard.g", true, false, false), "modifiers must match exactly");
        assertFalse(KeyCombo.parse("key.keyboard.g").matches("key.keyboard.g", true, false, false), "G is not Ctrl+G");
        assertTrue(KeyCombo.parse("key.keyboard.left.alt").matches("key.keyboard.left.alt", false, false, true));
        assertEquals("Ctrl + Shift + G", k.display(n -> "G"));
        assertNull(KeyCombo.parse("hyper+key.keyboard.g"));
        assertNull(KeyCombo.parse("nonsense"));
        assertNull(KeyCombo.parse(""));
    }

    @Test
    void shortcutListSurvivesTheProfile() {
        var list = ModuleKeys.parse("zoom=ctrl+key.keyboard.z|TOGGLE;trails=key.keyboard.t|HOLD|s;broken;x=|ON;zoom=key.keyboard.x|BOGUS");
        assertEquals(2, list.size(), "broken entries skipped, one shortcut per module");
        var zoom = list.stream().filter(b -> b.module().equals("zoom")).findFirst().orElseThrow();
        assertEquals("key.keyboard.x", zoom.combo().key());
        assertEquals(ModuleKeys.Mode.TOGGLE, zoom.mode(), "unknown mode: toggle");
        var trails = list.stream().filter(b -> b.module().equals("trails")).findFirst().orElseThrow();
        assertTrue(trails.silent());
        assertEquals(ModuleKeys.Mode.HOLD, trails.mode());
        assertEquals(list, ModuleKeys.parse(ModuleKeys.format(list)));
        var shared = ModuleKeys.parse("a=key.keyboard.g;b=key.keyboard.g;c=ctrl+key.keyboard.g");
        assertEquals(List.of("b"), ModuleKeys.sharedWith(shared, shared.get(0)));
    }

    // ---- waypoints ---------------------------------------------------------------------------------------

    @Test
    void waypointsSaveLoadAndKeepFewDeaths() throws Exception {
        Path f = dir.resolve("waypoints.json");
        WaypointStore s = new WaypointStore(f);
        Waypoint home = new Waypoint(null, "Home", "chest by the door", 10, 64, -20, "overworld", 0xFF4ADE9B,
                Waypoint.Icon.HOUSE, true, Waypoint.Kind.NORMAL, 1);
        assertTrue(s.add("server:play.example.net", home));
        for (int i = 0; i < 5; i++) {
            s.add("server:play.example.net", new Waypoint(null, "Death " + i, "", i, 70, i, "nether", 0xFFFF0000,
                    Waypoint.Icon.CROSS, true, Waypoint.Kind.DEATH, 100 + i));
        }
        s.trimDeaths("server:play.example.net", 2);
        WaypointStore again = new WaypointStore(f);
        var pts = again.of("server:play.example.net");
        assertEquals(3, pts.size());
        assertTrue(pts.stream().anyMatch(p -> p.name().equals("Death 4")) && pts.stream().anyMatch(p -> p.name().equals("Death 3")),
                "the newest deaths are kept");
        Waypoint back = pts.stream().filter(p -> p.name().equals("Home")).findFirst().orElseThrow();
        assertEquals("chest by the door", back.note());
        assertEquals(Waypoint.Icon.HOUSE, back.icon());
        assertEquals(-20, back.z());
        assertTrue(again.of("local:Other").isEmpty(), "worlds are separate");

        Files.writeString(f, "{not json");
        WaypointStore broken = new WaypointStore(f);
        assertEquals(0, broken.total());
        assertTrue(Files.exists(dir.resolve("waypoints.json.bak")), "a broken file is kept aside");
    }

    @Test
    void waypointFieldsAreCleanedAndDimensionsConvert() {
        Waypoint w = Waypoint.fromJson(Map.of("x", 800, "y", 70, "z", -160, "dim", "overworld", "name", "a\nb", "color", "#zz", "icon", "nope"));
        assertNotNull(w);
        assertEquals("ab", w.name());
        assertEquals(Waypoint.Icon.DIAMOND, w.icon());
        assertArrayEquals(new double[]{100.5, 70.5, -19.5}, w.seenFrom("nether", true), 1e-9);
        assertNull(w.seenFrom("nether", false));
        assertNull(w.seenFrom("end", true));
        assertNull(Waypoint.fromJson(Map.of("name", "no position")));
    }

    @Test
    void distancesAndDirections() {
        assertEquals("34 m", Waypoints.distanceText(34.4));
        assertEquals("1.2 km", Waypoints.distanceText(1234));
        assertEquals("15 km", Waypoints.distanceText(15000));
        assertEquals(0f, Waypoints.relativeYaw(0, 0, 0, 0, 10), 1e-4f, "yaw 0 looks south (+z)");
        assertEquals(90f, Waypoints.relativeYaw(0, 0, 0, -10, 0), 1e-4f, "west is to the right when facing south");
        assertEquals(180f, Math.abs(Waypoints.relativeYaw(0, 0, 0, 0, -10)), 1e-4f);
        float[] e = WorldCamera.edgePoint(1, 0, 400, 200, 10);
        assertEquals(390, e[0], 1e-3);
        assertEquals(100, e[1], 1e-3);
        float[] behind = WorldCamera.edgePoint(0, 0, 400, 200, 10);
        assertEquals(190, behind[1], 1e-3, "straight behind points down");
    }

    @Test
    void iconsFillWithinTheirSize() {
        int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, 0};
        HudCanvas c = new HudCanvas() {
            @Override public int textWidth(String text) { return 0; }
            @Override public int fontHeight() { return 9; }
            @Override public void text(String text, int x, int y, int argb, boolean shadow) {}
            @Override public void fill(int x1, int y1, int x2, int y2, int argb) {
                box[0] = Math.min(box[0], x1); box[1] = Math.min(box[1], y1);
                box[2] = Math.max(box[2], x2); box[3] = Math.max(box[3], y2);
                box[4]++;
            }
            @Override public int screenWidth() { return 100; }
            @Override public int screenHeight() { return 100; }
        };
        for (Waypoint.Icon icon : Waypoint.Icon.values()) {
            box[4] = 0;
            Shapes.fill(c, Shapes.icon(icon), 50, 50, 10, 0, -1);
            assertTrue(box[4] > 5, icon + " draws");
        }
        assertTrue(box[0] >= 39 && box[2] <= 61 && box[1] >= 39 && box[3] <= 61, "inside the size");
    }
}
