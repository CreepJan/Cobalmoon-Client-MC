package dev.cobalmoon.core;

import dev.cobalmoon.api.event.EventBus;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.config.ConfigStore;
import dev.cobalmoon.core.configs.Configs;
import dev.cobalmoon.core.module.ModuleManager;
import dev.cobalmoon.core.share.ConfigShare;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ConfigsTest {
    @TempDir Path dir;

    static final class M extends Module {
        final BooleanSetting flag = setting(new BooleanSetting("flag", "Flag", false));
        final NumberSetting size = setting(new NumberSetting("size", "Size", 4, 1, 10, 1));

        M(String id) { super(id, id, id, Category.VISUAL); }
    }

    private M a, b;

    private Configs configs(String mc) {
        ModuleManager mm = new ModuleManager(new EventBus((e, t) -> fail(t)), new ConfigStore(dir.resolve("store")));
        a = mm.register(new M("a"));
        b = mm.register(new M("b"));
        return new Configs(mm, dir.resolve("configs"), mc, "Fabric", () -> "SomePlayer");
    }

    @Test
    void createApplyAndNoticeChanges() throws Exception {
        Configs c = configs("26.3");
        a.setEnabled(true);
        a.size.set(7.0);
        var saved = c.create("PvP");
        assertEquals(saved.id(), c.activeId(), "a new config is the active one");
        assertFalse(c.activeHasChanges());

        a.size.set(2.0);
        b.flag.set(true);
        Thread.sleep(600); // the check runs at most twice a second
        assertTrue(c.activeHasChanges(), "edits show as unsaved changes");

        c.apply(saved.id());
        assertEquals(7.0, a.size.get());
        assertTrue(a.isEnabled());
        assertFalse(b.flag.get(), "a setting the config has goes back to its saved value");
        assertFalse(c.activeHasChanges());
    }

    @Test
    void renameDuplicateDeleteNeverTouchLiveSettings() throws Exception {
        Configs c = configs("26.3");
        var e = c.create("One");
        c.rename(e.id(), "  Main\u0007 config  ");
        assertEquals("Main config", c.find(e.id()).name(), "names are cleaned");
        var copy = c.duplicate(e.id(), "(copy)");
        assertEquals(2, c.custom().size());
        a.size.set(9.0);
        c.delete(copy.id());
        assertEquals(1, c.custom().size());
        assertEquals(9.0, a.size.get(), "deleting a profile leaves the live settings alone");
        c.delete(e.id());
        assertEquals(Configs.DEFAULT_ID, c.activeId(), "deleting the active profile falls back to Default");
        assertEquals(9.0, a.size.get());
        assertTrue(c.hasChangesNow(), "the live settings now show as unsaved changes over Default");
    }

    @Test
    void codesCarryOnlyModuleSettings() throws Exception {
        Configs c = configs("26.3");
        var e = c.create("Share me");
        String code = c.export(e.id());
        Map<String, Object> data = ConfigShare.decode(code);
        assertFalse(data.toString().contains("SomePlayer"), "the account name never goes into a code");
        assertEquals("26.3", data.get("mc"));
        assertTrue(Files.readString(dir.resolve("configs").resolve(e.id() + ".json")).contains("SomePlayer"), "it stays in the local file");
    }

    @Test
    void importFromAnotherVersionPreviewsThenUsesDefaults() throws Exception {
        Configs c = configs("1.21.11");
        Map<String, Object> mods = new LinkedHashMap<>();
        mods.put("a", Map.of("enabled", true, "settings", Map.of("size", 6, "gone_setting", 1)));
        mods.put("removed_module", Map.of("enabled", true));
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("v", 1);
        root.put("scope", "ALL");
        root.put("name", "From 26.3");
        root.put("mc", "26.3");
        root.put("loader", "Fabric");
        root.put("modules", mods);
        a.flag.set(true);
        var p = c.preview(ConfigShare.encode(root));
        assertTrue(p.otherVersion());
        assertEquals(java.util.List.of("removed_module"), p.unknownModules());
        assertEquals(1, p.unknownSettings());
        assertEquals(1, p.defaultedSettings(), "a.flag is not in the code");
        assertTrue(a.flag.get(), "previewing changes nothing");
        var imported = c.importAsNew(p);
        assertEquals(Configs.DEFAULT_ID, c.activeId(), "importing does not make it active");
        c.apply(imported.id());
        assertEquals(6.0, a.size.get());
        assertFalse(a.flag.get(), "missing settings take their default");
        assertFalse(b.isEnabled(), "a module the config does not mention goes back to its default");
    }

    @Test
    void badCodesAreRejectedAsData() {
        Configs c = configs("26.3");
        assertThrows(IllegalArgumentException.class, () -> c.preview("hello"));
        assertThrows(IllegalArgumentException.class, () -> c.preview("CBM1:!!!"));
    }
}
