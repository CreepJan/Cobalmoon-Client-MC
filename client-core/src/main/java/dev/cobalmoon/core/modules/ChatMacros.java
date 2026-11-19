/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mojang.blaze3d.platform.InputConstants;
import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.TextHudElement;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.compat.Platform;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Chat Macros: a key that prepares (default) or sends one chat message or command you wrote yourself.
 *
 * <p>Safe by design: one physical key press gives at most one activation (key repeat and holding are ignored),
 * nothing runs in a loop or on its own, no clicks, attacks, movement or item use. A macro only reacts while no
 * screen is open (so never while typing, in the controls menu or in any other screen), and with a minimum time
 * between activations. "Fill chat" opens the normal chat with the text for you to send; "Send on press" goes
 * through the same calls the game's chat box uses, so the server sees an ordinary message or command.
 *
 * <p>Macros are saved with the module (per profile). Share codes never carry macros whose command looks like a
 * login or password command ({@link #stripPrivate}).
 */
public final class ChatMacros extends Module {
    public enum Mode { FILL, SEND }

    /** Problems that keep a macro from running, in the order the panel shows them. */
    public enum Problem { NO_TEXT, SLASH_ONLY, BAD_CHARS, TOO_LONG, NO_KEY }

    /** The chat box limit (a longer message is cut by the game). */
    public static final int MAX_TEXT = 256;
    public static final int MAX_NAME = 32;
    public static final int MAX_MACROS = 30;
    public static final int MAX_HISTORY = 50;

    /** One macro. {@code key} is the key's portable name ("key.keyboard.g"), empty when not assigned. */
    public record Macro(String id, String name, String text, String key, Mode mode, boolean enabled) {
        public Macro {
            id = id == null || id.isBlank() ? newId() : id;
            name = clean(name, MAX_NAME);
            text = clean(text, MAX_TEXT);
            key = key == null ? "" : key;
            mode = mode == null ? Mode.FILL : mode;
        }

        public Macro withName(String v) { return new Macro(id, v, text, key, mode, enabled); }
        public Macro withText(String v) { return new Macro(id, name, v, key, mode, enabled); }
        public Macro withKey(String v) { return new Macro(id, name, text, v, mode, enabled); }
        public Macro withMode(Mode v) { return new Macro(id, name, text, key, v, enabled); }
        public Macro withEnabled(boolean v) { return new Macro(id, name, text, key, mode, v); }

        Map<String, Object> toJson() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("name", name);
            m.put("text", text);
            m.put("key", key);
            m.put("mode", mode.name());
            m.put("enabled", enabled);
            return m;
        }

        static Macro fromJson(Object o) {
            if (!(o instanceof Map<?, ?> m)) return null;
            Mode mode = Mode.FILL;
            if (m.get("mode") instanceof String s) {
                try { mode = Mode.valueOf(s); } catch (IllegalArgumentException ignored) { /* unknown: the safe default */ }
            }
            return new Macro(str(m.get("id")), str(m.get("name")), str(m.get("text")), str(m.get("key")), mode,
                    !(m.get("enabled") instanceof Boolean b) || b);
        }

        private static String str(Object o) { return o instanceof String s ? s : ""; }
    }

    static String newId() { return UUID.randomUUID().toString().substring(0, 8); }

    /** No control characters and at most {@code max} characters. */
    static String clean(String s, int max) {
        if (s == null) return "";
        String c = s.replaceAll("\\p{Cntrl}", "");
        return c.length() > max ? c.substring(0, max) : c;
    }

    /** The list of macros, saved as a JSON array in the module's config (hidden: edited in the panel). */
    public static final class MacroList extends Setting<List<Macro>> {
        MacroList() {
            super("macros", "cobalmoon.macros.list", List.of());
            setHidden(true);
        }

        @Override
        protected List<Macro> sanitize(List<Macro> value) {
            List<Macro> out = new ArrayList<>();
            Set<String> ids = new java.util.HashSet<>();
            for (Macro m : value) {
                if (m == null || out.size() >= MAX_MACROS) continue;
                out.add(ids.add(m.id()) ? m : new Macro(null, m.name(), m.text(), m.key(), m.mode(), m.enabled()));
            }
            return List.copyOf(out);
        }

        @Override
        public Object toJson() {
            List<Object> out = new ArrayList<>();
            for (Macro m : get()) out.add(m.toJson());
            return out;
        }

        @Override
        public void fromJson(Object json) {
            if (!(json instanceof List<?> list)) {
                reset();
                return;
            }
            List<Macro> out = new ArrayList<>();
            for (Object o : list) {
                Macro m = Macro.fromJson(o);
                if (m != null) out.add(m);
            }
            set(out);
        }
    }

    /** One local history line. */
    public record HistoryEntry(long time, String name, String text, Mode mode) {}

    private static ChatMacros instance;

    final MacroList macros = setting(new MacroList());
    final NumberSetting cooldown = setting(new NumberSetting("cooldown", "cobalmoon.macros.cooldown", 2, 0.5, 30, 0.5));
    final BooleanSetting showList = setting(new BooleanSetting("show_list", "cobalmoon.macros.show_list", false));
    final BooleanSetting history = setting(new BooleanSetting("history", "cobalmoon.macros.history", false));

    private final Path historyFile;
    private final List<HistoryEntry> log = new ArrayList<>();
    /** Keys pressed since the last tick (their names), each one at most once: one press, one activation. */
    private final List<String> pressed = new ArrayList<>();
    private long lastActivation = Long.MIN_VALUE / 2;

    public ChatMacros(Path configRoot) {
        super("chat_macros", "cobalmoon.module.chat_macros", "cobalmoon.module.chat_macros.desc", Category.GAMEPLAY);
        instance = this;
        historyFile = configRoot == null ? null : configRoot.resolve("chat_macros_history.json");
        loadHistory();
        history.onChange(on -> {
            if (!on) clearHistory(); // off means nothing is kept, not just hidden
        });
        on(Events.ClientTick.class, e -> tick());
        on(Events.ServerLeave.class, e -> pressed.clear());
        hud(new TextHudElement("chat_macros", "cobalmoon.module.chat_macros", Anchor.TOP_LEFT, 4, 60) {
            @Override
            protected boolean shouldRender() {
                return showList.get() && !macros.get().isEmpty();
            }

            @Override
            protected List<String> lines(boolean preview) {
                List<String> out = new ArrayList<>();
                for (Macro m : macros.get()) {
                    if (!m.enabled() || m.key().isEmpty()) continue; // only macros you can actually use
                    out.add(labeled(keyLabel(m.key()), displayName(m)));
                }
                if (out.isEmpty() && preview) out.add(labeled("G", "gg"));
                return out;
            }
        });
    }

    public static ChatMacros module() { return instance; }

    public List<Macro> macros() { return macros.get(); }

    public NumberSetting cooldownSetting() { return cooldown; }

    public BooleanSetting historySetting() { return history; }

    // ---- editing (the panel) ---------------------------------------------------------------------------

    public Macro find(String id) {
        for (Macro m : macros.get()) if (m.id().equals(id)) return m;
        return null;
    }

    /** Adds a new empty macro ("Macro N", no key, fill mode) and returns it, or null when the list is full. */
    public Macro create(String baseName) {
        List<Macro> list = new ArrayList<>(macros.get());
        if (list.size() >= MAX_MACROS) return null;
        Macro m = new Macro(null, baseName + " " + (list.size() + 1), "", "", Mode.FILL, true);
        list.add(m);
        macros.set(list);
        return m;
    }

    public void update(Macro m) {
        List<Macro> list = new ArrayList<>(macros.get());
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id().equals(m.id())) {
                list.set(i, m);
                macros.set(list);
                return;
            }
        }
    }

    public void delete(String id) {
        List<Macro> list = new ArrayList<>(macros.get());
        if (list.removeIf(m -> m.id().equals(id))) macros.set(list);
    }

    /** A copy right after the original, without its key (two macros on one key would be a conflict). */
    public Macro duplicate(String id, String copySuffix) {
        List<Macro> list = new ArrayList<>(macros.get());
        if (list.size() >= MAX_MACROS) return null;
        for (int i = 0; i < list.size(); i++) {
            Macro m = list.get(i);
            if (m.id().equals(id)) {
                Macro copy = new Macro(null, m.name() + " " + copySuffix, m.text(), "", m.mode(), m.enabled());
                list.add(i + 1, copy);
                macros.set(list);
                return copy;
            }
        }
        return null;
    }

    /** Moves a macro up ({@code -1}) or down ({@code +1}); the order also decides which macro wins a shared key. */
    public void move(String id, int dir) {
        List<Macro> list = new ArrayList<>(macros.get());
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id().equals(id)) {
                int j = i + dir;
                if (j < 0 || j >= list.size()) return;
                Collections.swap(list, i, j);
                macros.set(list);
                return;
            }
        }
    }

    // ---- validation ----------------------------------------------------------------------------------

    /** What keeps a macro from running (empty when it is ready). Tested. */
    public static List<Problem> problems(Macro m) {
        List<Problem> out = new ArrayList<>();
        String t = normalize(m.text());
        if (t.isEmpty()) out.add(Problem.NO_TEXT);
        else if (t.equals("/")) out.add(Problem.SLASH_ONLY);
        if (!allowedChars(m.text())) out.add(Problem.BAD_CHARS);
        if (t.length() > MAX_TEXT) out.add(Problem.TOO_LONG);
        if (m.key().isEmpty()) out.add(Problem.NO_KEY);
        return out;
    }

    /** The game refuses § and control characters in chat (the server would disconnect you). */
    static boolean allowedChars(String s) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '§' || ch < ' ' || ch == 127) return false;
        }
        return true;
    }

    /** Like the chat box: trimmed, runs of spaces collapsed. */
    public static String normalize(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ");
    }

    public static boolean isCommand(Macro m) {
        return normalize(m.text()).startsWith("/");
    }

    /** Other macros on the same key (only the first one in the list runs). Tested. */
    public static List<Macro> sharingKey(List<Macro> all, Macro m) {
        List<Macro> out = new ArrayList<>();
        if (m.key().isEmpty()) return out;
        for (Macro o : all) if (o != m && !o.id().equals(m.id()) && o.key().equals(m.key())) out.add(o);
        return out;
    }

    /** Minecraft key bindings on the macro's key: their translated names, and whether one of them opens the chat. */
    public record KeyConflicts(List<String> names, boolean chatKey) {}

    public static KeyConflicts gameConflicts(String keyName) {
        List<String> names = new ArrayList<>();
        boolean chat = false;
        Minecraft mc = Minecraft.getInstance();
        if (keyName.isEmpty() || mc == null || mc.options == null) return new KeyConflicts(names, false);
        for (KeyMapping k : mc.options.keyMappings) {
            if (k.isUnbound() || !keyName.equals(k.saveString())) continue;
            names.add(Tr.of(k.getName()));
            if (k.getName().equals("key.chat") || k.getName().equals("key.command")) chat = true;
        }
        return new KeyConflicts(names, chat);
    }

    // ---- activation ----------------------------------------------------------------------------------

    /** Called by the keyboard mixin for a key that went down (not a repeat) while no screen was open. */
    public static void keyDown(InputConstants.Key key) {
        ChatMacros m = instance;
        if (m == null || !m.isEnabled() || key == null) return;
        String name = key.getName();
        // Remembered and handled on the next tick: opening the chat during the key event would type the key's letter.
        if (!m.pressed.contains(name)) m.pressed.add(name);
    }

    /** The first enabled macro on the key, whatever its state (the caller reports problems). Tested. */
    public static Macro forKey(List<Macro> all, String keyName) {
        for (Macro m : all) if (m.enabled() && m.key().equals(keyName)) return m;
        return null;
    }

    /** Milliseconds still to wait before another activation, 0 when allowed. Tested. */
    static long waitLeft(long now, long last, double cooldownSeconds) {
        long left = last + Math.round(cooldownSeconds * 1000) - now;
        return Math.max(0, left);
    }

    private void tick() {
        if (pressed.isEmpty()) return;
        List<String> keys = new ArrayList<>(pressed);
        pressed.clear();
        Minecraft mc = Minecraft.getInstance();
        // Re-checked here: the same key may have opened a screen (the chat, the inventory) in the meantime.
        if (mc.player == null || mc.getConnection() == null || Platform.isScreenOpen()) return;
        for (String k : keys) {
            Macro m = forKey(macros.get(), k);
            if (m == null) continue;
            activate(m);
        }
    }

    private void activate(Macro m) {
        List<Problem> problems = problems(m);
        if (!problems.isEmpty()) {
            notice(Tr.of("cobalmoon.macros.notice.invalid", displayName(m), Tr.of(problemKey(problems.get(0)))));
            return;
        }
        long now = System.currentTimeMillis();
        long left = waitLeft(now, lastActivation, cooldown.get());
        if (left > 0) {
            notice(Tr.of("cobalmoon.macros.notice.wait", String.format(Locale.ROOT, "%.1f", left / 1000.0)));
            return;
        }
        lastActivation = now;
        String text = normalize(m.text());
        if (m.mode() == Mode.FILL) {
            // The normal chat box with the text ready: you read it and press Enter yourself.
            Platform.setScreen(new net.minecraft.client.gui.screens.ChatScreen(text, false));
        } else {
            send(text);
        }
        record(m, text);
    }

    /** Exactly what the chat box does when you press Enter: history, then a command or a chat message. */
    private static void send(String text) {
        Minecraft mc = Minecraft.getInstance();
        var connection = mc.getConnection();
        if (connection == null || text.isEmpty()) return;
        Platform.addRecentChat(text);
        if (text.startsWith("/")) connection.sendCommand(text.substring(1));
        else connection.sendChat(text);
    }

    private static void notice(String text) {
        Platform.overlayMessage(Component.literal(text));
    }

    public static String problemKey(Problem p) {
        return "cobalmoon.macros.problem." + p.name().toLowerCase(Locale.ROOT);
    }

    public static String displayName(Macro m) {
        if (!m.name().isBlank()) return m.name();
        String t = normalize(m.text());
        return t.isEmpty() ? "-" : t;
    }

    /** The key's name as the game shows it ("G", "Left Alt"), or "-" when not assigned. */
    public static String keyLabel(String keyName) {
        if (keyName == null || keyName.isEmpty()) return "-";
        try {
            return InputConstants.getKey(keyName).getDisplayName().getString();
        } catch (RuntimeException e) {
            return keyName;
        }
    }

    // ---- history (local only) --------------------------------------------------------------------------

    private static final Gson GSON = new Gson();

    public List<HistoryEntry> history() { return Collections.unmodifiableList(log); }

    private void record(Macro m, String text) {
        if (!history.get()) return;
        log.add(0, new HistoryEntry(System.currentTimeMillis(), displayName(m), text, m.mode()));
        while (log.size() > MAX_HISTORY) log.remove(log.size() - 1);
        saveHistory();
    }

    public void clearHistory() {
        log.clear();
        if (historyFile != null) {
            try {
                Files.deleteIfExists(historyFile);
            } catch (IOException ignored) {
                // nothing kept is the goal; a file that cannot be removed is overwritten empty next time
            }
        }
    }

    private void loadHistory() {
        if (historyFile == null || !Files.isRegularFile(historyFile)) return;
        try {
            List<Map<String, Object>> rows = GSON.fromJson(Files.readString(historyFile, StandardCharsets.UTF_8),
                    new TypeToken<List<Map<String, Object>>>() {}.getType());
            if (rows == null) return;
            for (Map<String, Object> r : rows) {
                if (log.size() >= MAX_HISTORY) break;
                Mode mode = "SEND".equals(r.get("mode")) ? Mode.SEND : Mode.FILL;
                long time = r.get("time") instanceof Number n ? n.longValue() : 0;
                log.add(new HistoryEntry(time, String.valueOf(r.get("name")), String.valueOf(r.get("text")), mode));
            }
        } catch (IOException | RuntimeException ignored) {
            // a damaged history is simply empty
        }
    }

    private void saveHistory() {
        if (historyFile == null) return;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (HistoryEntry e : log) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("time", e.time());
            r.put("name", e.name());
            r.put("text", e.text());
            r.put("mode", e.mode().name());
            rows.add(r);
        }
        try {
            Files.createDirectories(historyFile.getParent());
            Files.writeString(historyFile, GSON.toJson(rows), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // the in-memory history still works for this session
        }
    }

    // ---- share codes ---------------------------------------------------------------------------------

    /** Commands that carry a password or a code: macros with them stay on this computer. */
    private static final Set<String> PRIVATE_COMMANDS = Set.of("login", "l", "log", "logon", "register", "reg",
            "unregister", "changepassword", "changepass", "changepw", "password", "pass", "passwd", "2fa", "totp",
            "auth", "authme", "premium", "setpassword", "email");

    /** True when the macro's text is a login / password style command. Tested. */
    public static boolean isPrivate(String text) {
        String t = normalize(text);
        if (!t.startsWith("/")) return false;
        String cmd = t.substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        int colon = cmd.indexOf(':'); // "/authme:login"
        if (colon >= 0) cmd = cmd.substring(colon + 1);
        return PRIVATE_COMMANDS.contains(cmd);
    }

    /**
     * A copy of share-code data without private macros (login and password commands). Everything else is untouched;
     * local saved configs keep them, codes never carry them. Tested.
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> stripPrivate(Map<String, Object> data) {
        if (!(data.get("modules") instanceof Map<?, ?> mods) || !(mods.get("chat_macros") instanceof Map<?, ?> state)
                || !(state.get("settings") instanceof Map<?, ?> settings) || !(settings.get("macros") instanceof List<?> list)) {
            return data;
        }
        List<Object> kept = new ArrayList<>();
        for (Object o : list) {
            if (o instanceof Map<?, ?> m && m.get("text") instanceof String t && isPrivate(t)) continue;
            kept.add(o);
        }
        if (kept.size() == list.size()) return data;
        Map<String, Object> s2 = new LinkedHashMap<>((Map<String, Object>) settings);
        s2.put("macros", kept);
        Map<String, Object> st2 = new LinkedHashMap<>((Map<String, Object>) state);
        st2.put("settings", s2);
        Map<String, Object> m2 = new LinkedHashMap<>((Map<String, Object>) mods);
        m2.put("chat_macros", st2);
        Map<String, Object> root = new LinkedHashMap<>(data);
        root.put("modules", m2);
        return root;
    }
}
