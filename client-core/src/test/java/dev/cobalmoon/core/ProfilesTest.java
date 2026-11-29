package dev.cobalmoon.core;

import dev.cobalmoon.api.event.EventBus;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.config.ConfigStore;
import dev.cobalmoon.core.configs.Configs;
import dev.cobalmoon.core.configs.ProfileTemplates;
import dev.cobalmoon.core.module.ModuleManager;
import dev.cobalmoon.core.modules.ServerProfilesModule;
import dev.cobalmoon.core.modules.ServerProfilesModule.Multiple;
import dev.cobalmoon.core.modules.ServerProfilesModule.Rule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** PvP profiles: Default, the mode templates, independence, reset, files, migration and server rules. */
class ProfilesTest {
    @TempDir Path dir;

    static final class M extends Module {
        final BooleanSetting flag = setting(new BooleanSetting("flag", "Flag", false));
        final NumberSetting size = setting(new NumberSetting("size", "Size", 4, 1, 10, 1));

        M(String id) { super(id, id, id, Category.HUD); }
    }

    /** The interface part of a profile: one value standing for the menu preferences and theme. */
    static final class FakeUi implements Configs.UiState {
        String value = "light";

        @Override public Map<String, Object> snapshot() { return new LinkedHashMap<>(Map.of("look", value)); }
        @Override public void apply(Map<?, ?> state) { if (state.get("look") instanceof String s) value = s; }
        @Override public Map<String, Object> defaults() { return new LinkedHashMap<>(Map.of("look", "light")); }
    }

    private M armor, ping, other;
    private FakeUi ui;

    /** "armor" and "ping" are named by templates; "other" is not. */
    private Configs open() {
        ModuleManager mm = new ModuleManager(new EventBus((e, t) -> fail(t)), new ConfigStore(dir.resolve("store")));
        armor = mm.register(new M("armor"));
        ping = mm.register(new M("ping"));
        other = mm.register(new M("other"));
        ui = new FakeUi();
        return new Configs(mm, dir.resolve("configs"), "26.3", "Fabric", () -> "SomePlayer", ui, k -> k);
    }

    @Test
    void defaultIsMadeFromTheCurrentSettingsAndModesFollowIt() throws Exception {
        Configs c = open();
        other.size.set(7.0);
        ui.value = "dark";
        c.init();
        assertEquals(1 + ProfileTemplates.ALL.size(), c.builtins().size(), "Default and every mode");
        assertEquals(21, c.builtins().size(), "Default plus 20 modes");
        assertEquals(7.0, other.size.get(), "making Default changes nothing live");
        assertFalse(c.hasChangesNow(), "right after the first start nothing is unsaved");

        var uhc = c.find("mode-uhc");
        assertFalse(uhc.stored(), "a mode never saved has no file");
        c.apply("mode-uhc");
        assertTrue(armor.isEnabled() && ping.isEnabled(), "the template turns on its information modules");
        assertEquals(7.0, other.size.get(), "everything else comes from Default");
        assertEquals("dark", ui.value, "and so do the menu preferences");
        assertEquals(Configs.DEFAULT_ID, c.previousId());
    }

    @Test
    void editingAModeChangesNeitherDefaultNorOtherModes() throws Exception {
        Configs c = open();
        c.init();
        c.apply("mode-bedwars");
        other.size.set(9.0);
        assertTrue(c.hasChangesNow());
        c.saveCurrent("mode-bedwars");
        assertFalse(c.hasChangesNow());
        assertTrue(c.find("mode-bedwars").stored(), "saving a mode makes it a full copy");

        c.apply(Configs.DEFAULT_ID);
        assertEquals(4.0, other.size.get(), "Default kept its value");
        c.apply("mode-skywars");
        assertEquals(4.0, other.size.get(), "another mode follows Default, not BedWars");
        c.apply("mode-bedwars");
        assertEquals(9.0, other.size.get(), "BedWars kept its own value");

        var copy = c.duplicate("mode-bedwars", "(copy)");
        assertNull(copy.template(), "a copy is a profile of your own");
        c.apply(copy.id());
        other.size.set(2.0);
        c.saveCurrent(copy.id());
        c.apply("mode-bedwars");
        assertEquals(9.0, other.size.get(), "editing the copy leaves the original alone");
    }

    @Test
    void theListIsKeptUntilAProfileIsWritten() throws Exception {
        Configs c = open();
        c.init();
        var first = c.builtins();
        assertSame(first, c.builtins(), "the menu draws it every frame: it must not be rebuilt each time");
        c.apply(Configs.DEFAULT_ID);
        other.size.set(9.0);
        c.saveCurrent(Configs.DEFAULT_ID);
        assertNotSame(first, c.builtins(), "a write rebuilds it");
        c.apply("mode-uhc");
        assertEquals(9.0, other.size.get(), "an unsaved mode follows the Default just saved");
    }

    @Test
    void defaultAndModesAreProtected() throws Exception {
        Configs c = open();
        c.init();
        assertThrows(IllegalStateException.class, () -> c.delete(Configs.DEFAULT_ID));
        assertThrows(IllegalStateException.class, () -> c.delete("mode-crystal"));
        c.rename("mode-crystal", "My crystal");
        assertEquals("My crystal", c.find("mode-crystal").name(), "modes can be renamed");
        assertEquals(21, c.builtins().size());
    }

    @Test
    void resetBringsEachKindBackToHowItStarted() throws Exception {
        Configs c = open();
        c.init();
        // a mode: back to its template, live too when it is the active one
        c.apply("mode-sumo");
        other.size.set(8.0);
        c.saveCurrent("mode-sumo");
        assertTrue(c.canReset("mode-sumo"));
        c.reset("mode-sumo");
        assertFalse(c.find("mode-sumo").stored());
        assertEquals(4.0, other.size.get(), "the active mode was applied again after reset");
        assertFalse(c.canReset("mode-sumo"), "nothing to reset in a template");

        // your own: back to how it was created
        other.flag.set(true);
        var mine = c.create("Mine");
        other.flag.set(false);
        other.size.set(3.0);
        c.saveCurrent(mine.id());
        c.reset(mine.id());
        assertTrue(other.flag.get(), "reset to the state it was created with");
        assertEquals(4.0, other.size.get());

        // Default: every setting at its default, without touching other profiles
        c.apply(Configs.DEFAULT_ID);
        other.size.set(6.0);
        ui.value = "dark";
        c.saveCurrent(Configs.DEFAULT_ID);
        c.apply(mine.id());
        c.reset(Configs.DEFAULT_ID);
        assertTrue(other.flag.get(), "resetting a profile that is not active changes nothing live");
        c.apply(Configs.DEFAULT_ID);
        assertEquals(4.0, other.size.get());
        assertFalse(other.flag.get());
        assertEquals("light", ui.value, "the menu preferences go back too");
        assertFalse(c.hasChangesNow());
    }

    @Test
    void favouritesStartupAndPreviousSurviveARestart() throws Exception {
        Configs c = open();
        c.init();
        c.apply("mode-mace");
        c.apply("mode-crystal");
        c.toggleFavorite("mode-crystal");
        c.setStartup("mode-mace");

        Configs again = open();
        again.init();
        assertEquals("mode-crystal", again.activeId());
        assertEquals("mode-mace", again.previousId());
        assertTrue(again.isFavorite("mode-crystal"));
        assertEquals("mode-mace", again.startupId());
        assertEquals("mode-mace", again.applyStartup());
        assertEquals("mode-mace", again.activeId());
        again.back();
        assertEquals("mode-crystal", again.activeId(), "back goes to the one used before");
    }

    @Test
    void dataThisVersionDoesNotKnowIsKept() throws Exception {
        Configs c = open();
        c.init();
        var mine = c.create("Mine");
        Path f = dir.resolve("configs").resolve(mine.id() + ".json");
        String text = Files.readString(f)
                .replace("\"modules\": {", "\"modules\": {\n    \"from_an_addon\": {\"enabled\": true},")
                .replace("\"flag\": false", "\"flag\": false, \"from_a_newer_version\": 3");
        Files.writeString(f, text);
        Configs again = open();
        again.init();
        again.apply(mine.id());
        again.saveCurrent(mine.id());
        String saved = Files.readString(f);
        assertTrue(saved.contains("from_an_addon"), "a module that is not installed is kept");
        assertTrue(saved.contains("from_a_newer_version"), "a setting this version lacks is kept");
    }

    @Test
    void filesRoundTripAndBadOnesChangeNothing() throws Exception {
        Configs c = open();
        c.init();
        other.size.set(5.0);
        var mine = c.create("Bridge main");
        Path f = c.exportFile(mine.id());
        assertTrue(f.startsWith(dir.resolve("profile-files")));
        assertFalse(Files.readString(f).contains("SomePlayer"), "no account name in an exported file");
        assertNotEquals(f, c.exportFile(mine.id()), "exporting again never overwrites");

        int before = c.custom().size();
        var p = c.previewFile(f);
        assertEquals("Bridge main", p.name());
        var imported = c.importAsNew(p);
        assertEquals(before + 1, c.custom().size());
        assertEquals(mine.id(), c.activeId(), "importing does not switch");

        Path bad = dir.resolve("bad.json");
        for (String content : List.of("not json at all {", "{\"format\":\"something-else\",\"v\":2,\"modules\":{}}",
                "{\"format\":\"cobalmoon-profile\",\"v\":99,\"modules\":{\"a\":{}}}",
                "{\"format\":\"cobalmoon-profile\",\"v\":2,\"modules\":{\"a\":5}}",
                "{\"format\":\"cobalmoon-profile\",\"v\":2,\"modules\":{\"a\":{\"enabled\":\"yes\"}}}",
                "{\"format\":\"cobalmoon-profile\",\"v\":2}", "[1,2,3]")) {
            Files.writeString(bad, content);
            assertThrows(IllegalArgumentException.class, () -> c.previewFile(bad), content);
        }
        assertEquals(before + 1, c.custom().size(), "rejected files add nothing");
        assertEquals(5.0, other.size.get(), "and change nothing live");
        c.apply(imported.id());
        assertEquals(5.0, other.size.get());
    }

    @Test
    void configsFromBeforeProfilesStillLoad() throws Exception {
        Path cfg = dir.resolve("configs");
        Files.createDirectories(cfg);
        Files.writeString(cfg.resolve("config-old.json"), "{\"v\":1,\"name\":\"Old\",\"saved\":5,\"mc\":\"26.3\",\"loader\":\"Fabric\","
                + "\"profile\":\"SomePlayer\",\"modules\":{\"other\":{\"enabled\":true,\"settings\":{\"size\":8}}}}");
        Files.writeString(cfg.resolve("_active.json"), "{\"active\":\"config-old\"}");
        Configs c = open();
        c.init();
        assertEquals("config-old", c.activeId(), "the active config stays active");
        assertEquals(List.of("config-old"), c.custom().stream().map(Configs.Entry::id).toList());
        assertTrue(c.canReset("config-old"));
        c.apply("config-old");
        assertEquals(8.0, other.size.get());
        assertTrue(Files.exists(cfg.resolve("default.json")), "Default was made");
    }

    // ---- server rules ---------------------------------------------------------------------------

    @Test
    void addressPatterns() {
        assertTrue(ServerProfilesModule.matches("example.net", "example.net"));
        assertTrue(ServerProfilesModule.matches("example.net", "mc.eu.example.net"), "a host covers its subdomains");
        assertFalse(ServerProfilesModule.matches("example.net", "otherexample.net"));
        assertFalse(ServerProfilesModule.matches("mc.example.net", "example.net"), "never the parent");
        assertTrue(ServerProfilesModule.matches("*.example.net", "bw.example.net"));
        assertFalse(ServerProfilesModule.matches("*.example.net", "example.net"));
        assertTrue(ServerProfilesModule.matches("bw*.example.net", "bw2.example.net"));
        assertTrue(ServerProfilesModule.matches("Example.NET:25565", "example.net"), "case and port do not matter");
        assertFalse(ServerProfilesModule.matches("ex.mple.net", "exxmple.net"), "dots are dots, not 'any character'");
        assertFalse(ServerProfilesModule.matches("", "example.net"));
    }

    @Test
    void choosingWhenRulesOverlap() {
        Set<String> exist = Set.of("mode-bedwars", "mode-classic", "mode-uhc");
        List<Rule> rules = List.of(new Rule("example.net", "mode-classic"), new Rule("bw.example.net", "mode-bedwars"),
                new Rule("gone.net", "config-deleted"));
        assertNull(ServerProfilesModule.choose(rules, "other.org", Multiple.MOST_SPECIFIC, exist::contains).profile(), "no match: keep");
        assertEquals("mode-classic", ServerProfilesModule.choose(rules, "lobby.example.net", Multiple.MOST_SPECIFIC, exist::contains).profile());
        assertEquals("mode-bedwars", ServerProfilesModule.choose(rules, "bw.example.net", Multiple.MOST_SPECIFIC, exist::contains).profile());
        assertEquals("mode-classic", ServerProfilesModule.choose(rules, "bw.example.net", Multiple.FIRST, exist::contains).profile());
        var keep = ServerProfilesModule.choose(rules, "bw.example.net", Multiple.KEEP, exist::contains);
        assertNull(keep.profile());
        assertTrue(keep.ambiguous());
        assertNull(ServerProfilesModule.choose(rules, "gone.net", Multiple.FIRST, exist::contains).profile(), "a deleted profile is skipped");
        assertFalse(ServerProfilesModule.choose(List.of(new Rule("a.net", "mode-uhc"), new Rule("*.a.net", "mode-uhc")), "x.a.net",
                Multiple.KEEP, exist::contains).ambiguous(), "two rules for the same profile are no conflict");
    }

    @Test
    void templatesOnlyTurnOnInformation() {
        Set<String> allowed = Set.of("cps", "keystrokes", "reach", "combo", "armor", "ping", "potions", "timers", "coordinates",
                "cooldown", "pvp_items");
        assertEquals(20, ProfileTemplates.ALL.size());
        for (var t : ProfileTemplates.ALL) {
            for (var e : t.diff().entrySet()) {
                assertTrue(allowed.contains(e.getKey()), t.id() + " changes " + e.getKey());
                assertEquals(Boolean.TRUE, e.getValue().get("enabled"), t.id() + " only switches modules on");
            }
        }
    }
}
