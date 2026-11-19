package dev.cobalmoon.core.modules;

import dev.cobalmoon.core.modules.ChatMacros.Macro;
import dev.cobalmoon.core.modules.ChatMacros.Mode;
import dev.cobalmoon.core.modules.ChatMacros.Problem;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ChatMacrosTest {
    private static Macro macro(String text, String key) {
        return new Macro(null, "M", text, key, Mode.FILL, true);
    }

    @Test
    void validationExplainsWhatIsMissing() {
        assertEquals(List.of(), ChatMacros.problems(macro("gg", "key.keyboard.g")));
        assertEquals(List.of(Problem.NO_TEXT, Problem.NO_KEY), ChatMacros.problems(macro("   ", "")));
        assertEquals(List.of(Problem.SLASH_ONLY), ChatMacros.problems(macro(" / ", "key.keyboard.g")));
        assertEquals(List.of(Problem.BAD_CHARS), ChatMacros.problems(macro("§cred", "key.keyboard.g")));
        assertTrue(ChatMacros.isCommand(macro("  /spawn", "")));
        assertFalse(ChatMacros.isCommand(macro("hola /spawn", "")));
    }

    @Test
    void macroCleansItsFields() {
        Macro m = new Macro(null, "x".repeat(80), "a\nb\u0007c" + "y".repeat(400), null, null, true);
        assertEquals(ChatMacros.MAX_NAME, m.name().length());
        assertEquals(ChatMacros.MAX_TEXT, m.text().length());
        assertTrue(m.text().startsWith("abc"), "control characters are removed");
        assertEquals("", m.key());
        assertEquals(Mode.FILL, m.mode(), "the safe mode is the default");
        assertFalse(m.id().isBlank());
        assertEquals("a b", ChatMacros.normalize("  a    b "));
    }

    @Test
    void firstEnabledMacroOnAKeyWins() {
        Macro off = macro("one", "key.keyboard.g").withEnabled(false);
        Macro a = macro("two", "key.keyboard.g");
        Macro b = macro("three", "key.keyboard.g");
        Macro other = macro("four", "key.keyboard.h");
        List<Macro> all = List.of(off, a, b, other);
        assertSame(a, ChatMacros.forKey(all, "key.keyboard.g"));
        assertSame(other, ChatMacros.forKey(all, "key.keyboard.h"));
        assertNull(ChatMacros.forKey(all, "key.keyboard.j"));
        assertEquals(List.of(off, b), ChatMacros.sharingKey(all, a));
        assertEquals(List.of(), ChatMacros.sharingKey(all, macro("x", "")), "no key, no conflict");
    }

    @Test
    void cooldownBetweenActivations() {
        assertEquals(0, ChatMacros.waitLeft(10_000, Long.MIN_VALUE / 2, 2));
        assertEquals(1500, ChatMacros.waitLeft(10_500, 10_000, 2));
        assertEquals(0, ChatMacros.waitLeft(12_000, 10_000, 2));
    }

    @Test
    void listEditing() {
        ChatMacros cm = new ChatMacros(null);
        Macro a = cm.create("Macro");
        Macro b = cm.create("Macro");
        assertEquals("Macro 2", b.name());
        cm.update(a.withKey("key.keyboard.g").withText("gg"));
        Macro copy = cm.duplicate(a.id(), "(copy)");
        assertEquals(List.of(a.id(), copy.id(), b.id()), cm.macros().stream().map(Macro::id).toList());
        assertEquals("gg", copy.text());
        assertEquals("", copy.key(), "a copy does not take the key (it would be a conflict)");
        cm.move(b.id(), -1);
        assertEquals(List.of(a.id(), b.id(), copy.id()), cm.macros().stream().map(Macro::id).toList());
        cm.move(a.id(), -1); // already first: nothing happens
        assertEquals(a.id(), cm.macros().get(0).id());
        cm.delete(copy.id());
        assertEquals(2, cm.macros().size());
        for (int i = 0; i < 40; i++) cm.create("M");
        assertEquals(ChatMacros.MAX_MACROS, cm.macros().size());
        assertNull(cm.create("M"), "the list is full");
    }

    @Test
    void savedAndLoadedAsJson() {
        ChatMacros cm = new ChatMacros(null);
        cm.update(cm.create("M").withText("/spawn").withKey("key.keyboard.h").withMode(Mode.SEND));
        Object json = cm.macros.toJson();
        ChatMacros other = new ChatMacros(null);
        other.macros.fromJson(json);
        assertEquals(cm.macros(), other.macros());
        other.macros.fromJson("not a list");
        assertEquals(List.of(), other.macros(), "bad data falls back to no macros");
        Map<String, Object> bad = new LinkedHashMap<>();
        bad.put("text", "hi");
        bad.put("mode", "LOOP");
        other.macros.fromJson(List.of(bad, bad));
        assertEquals(Mode.FILL, other.macros().get(0).mode(), "an unknown mode becomes the safe one");
        assertEquals(2, other.macros().size());
        assertNotEquals(other.macros().get(0).id(), other.macros().get(1).id(), "ids stay unique");
    }

    @Test
    void loginCommandsArePrivate() {
        assertTrue(ChatMacros.isPrivate("/login hunter2"));
        assertTrue(ChatMacros.isPrivate("  /L hunter2"));
        assertTrue(ChatMacros.isPrivate("/authme:register a a"));
        assertFalse(ChatMacros.isPrivate("/spawn"));
        assertFalse(ChatMacros.isPrivate("login please"));
    }

    @Test
    void shareCodesDropPrivateMacros() {
        List<Object> macros = new ArrayList<>();
        macros.add(macro("/login secret", "key.keyboard.l").toJson());
        macros.add(macro("gg", "key.keyboard.g").toJson());
        Map<String, Object> settings = new LinkedHashMap<>(Map.of("macros", macros, "cooldown", 2.0));
        Map<String, Object> state = new LinkedHashMap<>(Map.of("enabled", true, "settings", settings));
        Map<String, Object> mods = new LinkedHashMap<>(Map.of("chat_macros", state, "fps", Map.of("enabled", true)));
        Map<String, Object> root = new LinkedHashMap<>(Map.of("v", 1, "modules", mods));

        Map<String, Object> out = ChatMacros.stripPrivate(root);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> kept = (List<Map<String, Object>>) ((Map<?, ?>) ((Map<?, ?>) ((Map<?, ?>) out.get("modules"))
                .get("chat_macros")).get("settings")).get("macros");
        assertEquals(1, kept.size());
        assertEquals("gg", kept.get(0).get("text"));
        assertEquals(2, macros.size(), "the original data (the local config) keeps it");
        Map<String, Object> plain = Map.of("v", 1);
        assertSame(plain, ChatMacros.stripPrivate(plain), "data without macros is untouched");
    }
}
