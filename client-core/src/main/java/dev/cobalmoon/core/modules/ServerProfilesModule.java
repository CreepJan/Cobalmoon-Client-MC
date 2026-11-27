/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.hud.TextHudElement;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.ActionSetting;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.InfoSetting;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.api.theme.DefaultTokens;
import dev.cobalmoon.core.CobalmoonClient;
import dev.cobalmoon.core.configs.Configs;
import dev.cobalmoon.core.module.ModuleManager;
import dev.cobalmoon.core.ui.Tr;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Automatic profile switching by server (off until you switch it on). You write address rules yourself ("hypixel.net",
 * "*.minemen.club", "eu.example.org") and pick a profile for each; when you join a server whose address matches, that
 * profile is applied, and leaving can bring back the one you had. Only the address you typed is used: nothing is read
 * from the world or the server, and nothing extra is sent. With no match the active profile stays. If you have unsaved
 * changes the switch is skipped (with a notice) so they are not lost.
 *
 * <p>The rules are your own, so they are not part of any profile (see {@code ConfigShare.NOT_SHARED}). Before profiles
 * existed this module saved one snapshot per server in {@code profiles/<host>.json}; those become profiles of your own
 * with a rule each, once, and the old files are left where they are.
 */
public final class ServerProfilesModule extends Module {
    private static final Gson GSON = new Gson();

    /** What to do when an address matches rules for different profiles. */
    public enum Multiple { MOST_SPECIFIC, FIRST, KEEP }

    /** One rule: an address pattern and the profile it loads. */
    public record Rule(String pattern, String profile) {}

    /** The chosen profile (null: keep the active one) and whether rules for different profiles matched. */
    public record Choice(String profile, boolean ambiguous) {}

    private final BooleanSetting auto = setting(new BooleanSetting("auto_switch", "cobalmoon.setting.profiles.auto", false));
    private final BooleanSetting restore = setting(new BooleanSetting("restore", "cobalmoon.setting.profiles.restore", true));
    private final EnumSetting<Multiple> multiple = setting(new EnumSetting<>("multiple", "cobalmoon.setting.profiles.multiple",
            Multiple.MOST_SPECIFIC, v -> "cobalmoon.profiles.multiple." + v.name().toLowerCase(Locale.ROOT)));
    private final StringSetting rules = setting(new StringSetting("rules", "cobalmoon.setting.profiles.rules", "", 8000));
    private final Supplier<String> currentServer;
    private final Path legacyDir;
    private Supplier<Configs> configs = CobalmoonClient::configs;
    private String switchedFrom, switchedTo;
    private String notice = "";
    private long noticeUntil;

    public ServerProfilesModule(Supplier<ModuleManager> modules, Supplier<String> currentServer, Path configDir) {
        super("server_profiles", "cobalmoon.module.server_profiles", "cobalmoon.module.server_profiles.desc", Category.OTHER);
        this.currentServer = currentServer;
        this.legacyDir = configDir.resolve("profiles");
        rules.setHidden(true); // edited as a list on the Profiles page
        setting(new InfoSetting("where", () -> Tr.of("cobalmoon.setting.profiles.where")));
        setting(new ActionSetting("assign_current", "cobalmoon.setting.profiles.assign_current", this::assignCurrentServer));

        HudLayout l = new HudLayout(Anchor.TOP_CENTER, 0, 24);
        l.backgroundColor = (0xE6 << 24) | (DefaultTokens.NIGHT_RAISED & 0xFFFFFF);
        hud(new TextHudElement("profile_notice", "cobalmoon.module.server_profiles", l) {
            @Override protected boolean shouldRender() { return !notice.isEmpty() && System.nanoTime() < noticeUntil; }

            @Override
            protected List<String> lines(boolean preview) {
                return List.of(labeled(Tr.of("cobalmoon.profiles.label"), notice.isEmpty() && preview ? "BedWars" : notice));
            }
        });
        on(Events.ServerJoin.class, e -> onJoin(SafeServerModule.hostOf(e.address())));
        on(Events.ServerLeave.class, e -> onLeave());
    }

    @Override
    public boolean enabledByDefault() {
        return true; // it does nothing until "switch automatically" is on and you have rules
    }

    public BooleanSetting autoSwitch() { return auto; }

    public BooleanSetting restoreOnLeave() { return restore; }

    public EnumSetting<Multiple> multipleMatches() { return multiple; }

    // ---- rules --------------------------------------------------------------------------------

    public List<Rule> rules() {
        return parseRules(rules.get());
    }

    static List<Rule> parseRules(String json) {
        List<Rule> out = new ArrayList<>();
        if (json == null || json.isBlank()) return out;
        try {
            List<Map<String, Object>> list = GSON.fromJson(json, new TypeToken<List<Map<String, Object>>>() {}.getType());
            if (list != null) for (Map<String, Object> m : list) {
                if (m != null && m.get("pattern") instanceof String p && m.get("profile") instanceof String id) out.add(new Rule(p, id));
            }
        } catch (JsonParseException | ClassCastException e) {
            CobalmoonClient.LOG.warn("Server profile rules could not be read; none are used", e);
        }
        return out;
    }

    public void setRules(List<Rule> list) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Rule r : list) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("pattern", cleanPattern(r.pattern()));
            m.put("profile", r.profile());
            out.add(m);
        }
        rules.set(GSON.toJson(out));
    }

    public void addRule(String pattern, String profile) {
        List<Rule> list = rules();
        list.add(new Rule(pattern, profile));
        setRules(list);
    }

    public void setRule(int index, Rule rule) {
        List<Rule> list = rules();
        if (index < 0 || index >= list.size()) return;
        list.set(index, rule);
        setRules(list);
    }

    public void removeRule(int index) {
        List<Rule> list = rules();
        if (index < 0 || index >= list.size()) return;
        list.remove(index);
        setRules(list);
    }

    /** Lower case, no spaces, no scheme or port. */
    public static String cleanPattern(String p) {
        if (p == null) return "";
        String s = p.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        s = s.replaceFirst("^[a-z]+://", "");
        int colon = s.lastIndexOf(':');
        if (colon > 0 && s.substring(colon + 1).matches("\\d*")) s = s.substring(0, colon);
        return s.length() > 120 ? s.substring(0, 120) : s;
    }

    /**
     * Whether an address pattern covers a host. Without "*", the pattern is a host and covers it and its subdomains
     * ("example.net" covers "mc.example.net", never "otherexample.net"); with "*", it is matched as a whole, "*" being
     * any characters. Tested.
     */
    public static boolean matches(String pattern, String host) {
        String p = cleanPattern(pattern), h = cleanPattern(host);
        if (p.isEmpty() || h.isEmpty()) return false;
        if (p.indexOf('*') < 0) return h.equals(p) || h.endsWith("." + p);
        StringBuilder re = new StringBuilder();
        for (char ch : p.toCharArray()) re.append(ch == '*' ? ".*" : Pattern.quote(String.valueOf(ch)));
        return Pattern.compile(re.toString()).matcher(h).matches();
    }

    /** How specific a pattern is: more literal characters win, and an exact host beats any wildcard. */
    static int specificity(String pattern) {
        String p = cleanPattern(pattern);
        int literal = p.replace("*", "").length();
        return literal * 2 + (p.indexOf('*') < 0 ? 1 : 0);
    }

    /** Picks the profile for a host. Rules whose profile no longer exists are skipped. Tested. */
    public static Choice choose(List<Rule> list, String host, Multiple policy, Predicate<String> exists) {
        List<Rule> hits = new ArrayList<>();
        for (Rule r : list) if (exists.test(r.profile()) && matches(r.pattern(), host)) hits.add(r);
        if (hits.isEmpty()) return new Choice(null, false);
        boolean ambiguous = hits.stream().map(Rule::profile).distinct().count() > 1;
        if (!ambiguous) return new Choice(hits.get(0).profile(), false);
        return switch (policy) {
            case FIRST -> new Choice(hits.get(0).profile(), true);
            case KEEP -> new Choice(null, true);
            case MOST_SPECIFIC -> {
                Rule best = hits.get(0);
                for (Rule r : hits) if (specificity(r.pattern()) > specificity(best.pattern())) best = r;
                yield new Choice(best.profile(), true);
            }
        };
    }

    private void show(String text) {
        notice = text;
        noticeUntil = System.nanoTime() + 4_000_000_000L;
    }

    /** The last notice shown (for tests). */
    public String lastNotice() { return notice; }

    // ---- switching ----------------------------------------------------------------------------

    private String name(Configs cfgs, String id) {
        var e = cfgs.find(id);
        return e == null ? id : e.name();
    }

    private void onJoin(String host) {
        switchedFrom = null;
        switchedTo = null;
        Configs cfgs = configs.get();
        if (!auto.get() || host == null || cfgs == null) return;
        Choice ch = choose(rules(), host, multiple.get(), id -> cfgs.find(id) != null);
        if (ch.profile() == null) {
            if (ch.ambiguous()) show(Tr.of("cobalmoon.profiles.ambiguous"));
            return;
        }
        String from = cfgs.activeId();
        if (ch.profile().equals(from)) return;
        if (cfgs.hasChangesNow()) {
            show(Tr.of("cobalmoon.profiles.unsaved_skip", name(cfgs, ch.profile())));
            return;
        }
        try {
            cfgs.apply(ch.profile());
            switchedFrom = from;
            switchedTo = ch.profile();
            show(Tr.of("cobalmoon.profiles.loaded", name(cfgs, ch.profile())));
        } catch (IOException | RuntimeException e) {
            CobalmoonClient.LOG.warn("Could not switch to profile {}", ch.profile(), e);
        }
    }

    private void onLeave() {
        Configs cfgs = configs.get();
        String from = switchedFrom, to = switchedTo;
        switchedFrom = null;
        switchedTo = null;
        if (cfgs == null || to == null || !restore.get() || from == null || cfgs.find(from) == null) return;
        if (!to.equals(cfgs.activeId())) return; // you switched yourself meanwhile
        if (cfgs.hasChangesNow()) {
            show(Tr.of("cobalmoon.profiles.unsaved_kept", name(cfgs, to)));
            return;
        }
        try {
            cfgs.apply(from);
            CobalmoonClient.flushConfig();
        } catch (IOException | RuntimeException e) {
            CobalmoonClient.LOG.warn("Could not switch back to profile {}", from, e);
        }
    }

    /** Adds a rule for the server you are on, loading the active profile. */
    private void assignCurrentServer() {
        String host = SafeServerModule.hostOf(currentServer.get());
        Configs cfgs = configs.get();
        if (host == null || cfgs == null) {
            show(Tr.of("cobalmoon.profiles.no_server"));
            return;
        }
        addRule(host, cfgs.activeId());
        show(Tr.of("cobalmoon.profiles.assigned", host, name(cfgs, cfgs.activeId())));
    }

    /** The host of the server you are on, or null. */
    public String currentHost() {
        return SafeServerModule.hostOf(currentServer.get());
    }

    // ---- the old per-server snapshots ---------------------------------------------------------

    /** Safe file name for a host ("play.example.net" stays as is; anything odd becomes "_"). */
    public static String fileName(String host) {
        return host.replaceAll("[^a-z0-9.-]", "_") + ".json";
    }

    /** Profile host for a server: the exact host or the closest parent domain that has a profile. */
    public static String findProfileHost(String host, Set<String> profileHosts) {
        if (host == null) return null;
        String h = host;
        while (true) {
            if (profileHosts.contains(h)) return h;
            int dot = h.indexOf('.');
            if (dot < 0 || h.indexOf('.', dot + 1) < 0) return null; // stop at "example.net"
            h = h.substring(dot + 1);
        }
    }

    /**
     * Once: each old {@code profiles/<host>.json} becomes a profile of your own named after the host, with a rule for
     * that host, and switching stays on as it was. The old files are not touched.
     */
    public void migrateLegacy(Configs cfgs) {
        if (cfgs == null || cfgs.stateFlag("legacy_server_profiles") != null) return;
        int n = 0;
        if (Files.isDirectory(legacyDir)) {
            try (var files = Files.list(legacyDir)) {
                for (Path f : files.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList()) {
                    String host = f.getFileName().toString().replaceFirst("\\.json$", "");
                    try {
                        Map<String, Object> data = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8),
                                new TypeToken<LinkedHashMap<String, Object>>() {}.getType());
                        if (data == null) continue;
                        data.put("name", host);
                        var e = cfgs.importAsNew(cfgs.previewData(data));
                        addRule(host, e.id());
                        n++;
                    } catch (IOException | RuntimeException ex) {
                        CobalmoonClient.LOG.warn("Old server profile {} could not be moved to profiles", f.getFileName(), ex);
                    }
                }
            } catch (IOException e) {
                CobalmoonClient.LOG.warn("Could not list old server profiles", e);
            }
        }
        if (n > 0) {
            auto.set(true); // they were switching automatically before
            CobalmoonClient.LOG.info("Moved {} old server profile(s) to profiles with address rules", n);
        }
        try {
            cfgs.setStateFlag("legacy_server_profiles", n);
        } catch (IOException e) {
            CobalmoonClient.LOG.warn("Could not record the server profile migration", e);
        }
    }

    // ---- test hooks ---------------------------------------------------------------------------

    public String switchedTo() { return switchedTo; }

    public void simulateJoin(String address) { onJoin(SafeServerModule.hostOf(address)); }

    public void simulateLeave() { onLeave(); }
}
