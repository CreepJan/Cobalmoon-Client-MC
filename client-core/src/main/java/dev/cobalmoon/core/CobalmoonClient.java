/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core;

import dev.cobalmoon.api.Cobalmoon;
import dev.cobalmoon.api.event.EventBus;
import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.core.combat.CombatTracker;
import dev.cobalmoon.core.compat.Platform;
import dev.cobalmoon.core.modules.CombatHudModules;
import dev.cobalmoon.core.modules.GameplayModules;
import dev.cobalmoon.core.modules.HitColorModule;
import dev.cobalmoon.core.modules.SafeServerModule;
import dev.cobalmoon.core.modules.StatusHudModules;
import dev.cobalmoon.core.modules.VisualModules;
import dev.cobalmoon.core.modules.ZoomModule;
import java.util.ArrayList;
import java.util.List;
import dev.cobalmoon.core.compat.TitleBranding;
import dev.cobalmoon.core.config.ConfigStore;
import dev.cobalmoon.core.editor.HudEditor;
import dev.cobalmoon.core.input.Clicks;
import dev.cobalmoon.core.module.ModuleManager;
import dev.cobalmoon.core.modules.CoordinatesModule;
import dev.cobalmoon.core.modules.CpsModule;
import dev.cobalmoon.core.modules.CrosshairModule;
import dev.cobalmoon.core.modules.FpsModule;
import dev.cobalmoon.core.modules.KeystrokesModule;
import dev.cobalmoon.core.render.HudRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Fabric client entrypoint of the Cobalmoon core. */
public final class CobalmoonClient implements ClientModInitializer {
    private static dev.cobalmoon.core.configs.Configs configs;

    /** Saved configurations (the menu's Configs page), or null before the client has started. */
    public static dev.cobalmoon.core.configs.Configs configs() { return configs; }

    public static final Logger LOG = LoggerFactory.getLogger("Cobalmoon");
    // Key codes come from InputConstants: GLFW codes on 1.21.11, SDL scancodes on 26.x.

    private static ConfigStore store;
    private static CombatTracker combat;
    private static ClientSettings settings;
    private static ModuleManager modules;
    private static CrosshairModule crosshair;
    private static final Set<String> reportedHudErrors = ConcurrentHashMap.newKeySet();
    private static int ticks;
    private static boolean startupProfileDone;

    @Override
    public void onInitializeClient() {
        FabricLoader loader = FabricLoader.getInstance();
        store = new ConfigStore(loader.getConfigDir().resolve("cobalmoon"));
        EventBus bus = new EventBus((event, error) ->
                LOG.error("Handler for {} failed", event.getClass().getSimpleName(), error));
        dev.cobalmoon.api.module.Module.setErrorHandler((m, t) -> {
            if (t instanceof dev.cobalmoon.core.script.ScriptModule.NotGranted) LOG.info(t.getMessage());
            else if (m instanceof dev.cobalmoon.core.script.ScriptModule) LOG.warn("Script '{}' was turned off: {}", m.id(), t.getMessage());
            else LOG.error("Module '{}' failed and was turned off; the game keeps running", m.id(), t);
        });
        settings = new ClientSettings(store);
        dev.cobalmoon.core.ui.Theme.init(store);
        modules = new ModuleManager(bus, store);
        CoreApi api = new CoreApi(CoreApi.clientVersion(loader), CoreApi.minecraftVersion(loader), modules, bus);
        Cobalmoon.install(api);
        LOG.info("{} v{} starting on Minecraft {}", Branding.NAME, api.clientVersion(), api.minecraftVersion());

        Clicks.install(bus);
        combat = new CombatTracker(bus);

        // HUD
        modules.register(new dev.cobalmoon.core.modules.BrandHud());
        modules.register(new dev.cobalmoon.core.modules.HudAppearance());
        modules.register(new FpsModule());
        modules.register(new CpsModule());
        modules.register(new KeystrokesModule());
        modules.register(new CoordinatesModule());
        modules.register(new CombatHudModules.Ping());
        modules.register(new CombatHudModules.Combo());
        modules.register(new CombatHudModules.Reach());
        modules.register(new CombatHudModules.Crits());
        modules.register(new StatusHudModules.Armor());
        modules.register(new StatusHudModules.Potions());
        modules.register(new dev.cobalmoon.core.modules.AttackIndicator());
        modules.register(new StatusHudModules.Timers());
        modules.register(new dev.cobalmoon.core.modules.ExtraHudModules.Inventory());
        modules.register(new dev.cobalmoon.core.modules.ExtraHudModules.Music());
        // Visual
        crosshair = modules.register(new CrosshairModule());
        ZoomModule zoom = modules.register(new ZoomModule());
        modules.register(new dev.cobalmoon.core.modules.TitleScreenModule());
        modules.register(new HitColorModule());
        modules.register(new VisualModules.LowFire());
        modules.register(new VisualModules.LowShield());
        modules.register(new VisualModules.NoFog());
        modules.register(new VisualModules.Particles());
        modules.register(new VisualModules.Hitsounds());
        modules.register(new dev.cobalmoon.core.modules.SwingAnimations());
        modules.register(new dev.cobalmoon.core.modules.ViewModel());
        modules.register(new dev.cobalmoon.core.modules.BlockOverlay());
        modules.register(new dev.cobalmoon.core.modules.CustomGlint());
        modules.register(new dev.cobalmoon.core.modules.TargetRing());
        modules.register(new dev.cobalmoon.core.modules.TargetEffects());
        modules.register(new dev.cobalmoon.core.modules.PlayerKillEffects());
        modules.register(new dev.cobalmoon.core.modules.Hitbox());
        modules.register(new dev.cobalmoon.core.modules.Saturation());
        modules.register(new dev.cobalmoon.core.modules.DamageNumbers());
        modules.register(new dev.cobalmoon.core.modules.TargetHud());
        var freeLook = new dev.cobalmoon.core.modules.FreeLook();
        modules.register(freeLook);
        modules.register(new dev.cobalmoon.core.modules.ItemPhysics());
        modules.register(new dev.cobalmoon.core.modules.MotionBlur());
        modules.register(new dev.cobalmoon.core.modules.ScoreboardModule());
        dev.cobalmoon.core.modules.CritSounds.init(new dev.cobalmoon.core.sound.CustomSounds(store.root().resolve("sounds")));
        modules.register(new dev.cobalmoon.core.modules.CritSounds());
        modules.register(new dev.cobalmoon.core.modules.Performance());
        Platform.registerBlockOverlay();
        Platform.registerTargetRing();
        Platform.registerTargetEffects();
        Platform.registerPlayerKillEffects();
        Platform.registerLandingFx();
        Platform.registerTrails();
        Platform.registerHitbox();
        Platform.registerDamageNumbers();
        Platform.registerScoreboard();
        configs = new dev.cobalmoon.core.configs.Configs(modules, store.root().resolve("configs"),
                net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("minecraft")
                        .map(mc -> mc.getMetadata().getVersion().getFriendlyString()).orElse("?"),
                "Fabric", () -> {
                    var mc = net.minecraft.client.Minecraft.getInstance();
                    return mc.getUser() == null ? "" : mc.getUser().getName();
                }, profileUi(), dev.cobalmoon.core.ui.Tr::of);
        modules.register(new dev.cobalmoon.core.modules.AtmosphereModules.TimeOfDay());
        modules.register(new dev.cobalmoon.core.modules.AtmosphereModules.Weather());
        modules.register(new dev.cobalmoon.core.atmosphere.Atmosphere());
        modules.register(new dev.cobalmoon.core.modules.AtmosphereModules.AmbientParticles());
        modules.register(new dev.cobalmoon.core.modules.KillEffectModules.Lightning());
        modules.register(new dev.cobalmoon.core.modules.KillEffectModules.Burst());
        modules.register(new dev.cobalmoon.core.modules.KillEffectModules.Sound());
        modules.register(new dev.cobalmoon.core.modules.KillEffectModules.Notice());
        // Gameplay
        modules.register(new GameplayModules.ToggleSprint());
        GameplayModules.HotbarBinds hotbar = modules.register(new GameplayModules.HotbarBinds());
        modules.register(new GameplayModules.AutoMessages());
        modules.register(new dev.cobalmoon.core.modules.ChatMacros(store.root()));
        modules.register(new dev.cobalmoon.core.modules.FireworkFixed());
        modules.register(new dev.cobalmoon.core.modules.MouseTweaks());
        modules.register(new dev.cobalmoon.core.modules.VisualRatio());
        dev.cobalmoon.core.modules.GammaUtils gamma = modules.register(new dev.cobalmoon.core.modules.GammaUtils());
        dev.cobalmoon.core.modules.ShulkerTooltips shulker = modules.register(new dev.cobalmoon.core.modules.ShulkerTooltips());
        modules.register(new dev.cobalmoon.core.modules.FoodSaturation());
        modules.register(new dev.cobalmoon.core.modules.MouseStrokes());
        dev.cobalmoon.core.modules.CustomBrightness brightness = modules.register(new dev.cobalmoon.core.modules.CustomBrightness());
        brightness.linkGammaUtils(gamma);
        modules.register(new dev.cobalmoon.core.modules.TotemFeatures());
        modules.register(new dev.cobalmoon.core.modules.CustomFog());
        dev.cobalmoon.core.modules.ChunkBorders chunkBorders = modules.register(new dev.cobalmoon.core.modules.ChunkBorders());
        modules.register(new dev.cobalmoon.core.modules.MenuBlur());
        modules.register(new dev.cobalmoon.core.modules.Waila());
        modules.register(new dev.cobalmoon.core.modules.ServerAddress());
        modules.register(new dev.cobalmoon.core.modules.HurtCam());
        modules.register(new dev.cobalmoon.core.modules.TwoDItems());
        modules.register(new dev.cobalmoon.core.modules.MobSize());
        modules.register(new dev.cobalmoon.core.modules.Shields());
        modules.register(new dev.cobalmoon.core.modules.F3Display());
        modules.register(new dev.cobalmoon.core.modules.FovChanger());
        modules.register(new dev.cobalmoon.core.modules.Cosmetics());
        modules.register(new dev.cobalmoon.core.modules.ChatPlus());
        modules.register(new dev.cobalmoon.core.modules.NickHider());
        modules.register(new dev.cobalmoon.core.modules.StreamerMode());
        modules.register(new dev.cobalmoon.core.modules.ModuleKeys());
        dev.cobalmoon.core.modules.Waypoints waypoints = modules.register(new dev.cobalmoon.core.modules.Waypoints(store.root()));
        Platform.registerWaypoints();
        Platform.registerLyrics();
        modules.register(new dev.cobalmoon.core.modules.TierTagger());
        modules.register(new dev.cobalmoon.core.modules.Skins3D(store.root().resolve("models3d")));
        modules.register(new dev.cobalmoon.core.modules.NameTags());
        modules.register(new dev.cobalmoon.core.modules.LandingFx());
        modules.register(new dev.cobalmoon.core.modules.Trails());
        modules.register(new dev.cobalmoon.core.modules.HitRegistration());
        modules.register(new dev.cobalmoon.core.modules.CombatInputs());
        modules.register(new dev.cobalmoon.core.modules.PvpItems());
        dev.cobalmoon.core.modules.InventoryTweaks invTweaks = modules.register(new dev.cobalmoon.core.modules.InventoryTweaks());
        dev.cobalmoon.core.modules.InventoryTweaks.register();
        dev.cobalmoon.core.modules.AudioSubtitles subtitles = modules.register(new dev.cobalmoon.core.modules.AudioSubtitles());
        modules.register(new dev.cobalmoon.core.modules.PlayerModel());
        dev.cobalmoon.core.modules.HealthIndicators health = modules.register(new dev.cobalmoon.core.modules.HealthIndicators());
        Platform.registerHealthIndicators();
        dev.cobalmoon.core.modules.ReplayModule replay = modules.register(new dev.cobalmoon.core.modules.ReplayModule(store.root()));
        // Training & analysis
        modules.register(new dev.cobalmoon.core.modules.FightAnalysisModule(store.root()));
        modules.register(new dev.cobalmoon.core.modules.TrainingModule());
        // Other
        modules.register(new SafeServerModule(() -> modules, () -> combat.server(), store.root()));
        var serverProfiles = modules.register(new dev.cobalmoon.core.modules.ServerProfilesModule(() -> modules, () -> combat.server(), store.root()));
        // Community scripts (config/cobalmoon/scripts); each one is isolated so a broken script cannot stop the others.
        for (var script : dev.cobalmoon.core.script.ScriptLoader.load(store.root())) {
            try {
                modules.register(script);
            } catch (RuntimeException e) {
                LOG.warn("Could not register script {}: {}", script.id(), e.getMessage());
            }
        }
        // Profiles: every module is registered now, so Default can be made from the current settings the first time,
        // and the old per-server snapshots become profiles with an address rule.
        configs.init();
        serverProfiles.migrateLegacy(configs);

        KeyMapping zoomKey = Platform.registerKey("key.cobalmoon.zoom", com.mojang.blaze3d.platform.InputConstants.KEY_C);
        zoom.bindKey(zoomKey);
        KeyMapping freeLookKey = Platform.registerKey("key.cobalmoon.freelook", com.mojang.blaze3d.platform.InputConstants.KEY_LALT);
        freeLook.bindKey(freeLookKey);
        brightness.bindKey(Platform.registerKey("key.cobalmoon.brightness_cycle", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()));
        health.bindKey(Platform.registerKey("key.cobalmoon.health_show_all", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()));
        replay.bindKeys(
                Platform.registerKey("key.cobalmoon.replay_record", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()),
                Platform.registerKey("key.cobalmoon.replay_clip", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()),
                Platform.registerKey("key.cobalmoon.replay_pause", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()));
        shulker.bindKey(Platform.registerKey("key.cobalmoon.shulker_preview", com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT));
        chunkBorders.bindKey(Platform.registerKey("key.cobalmoon.chunk_borders", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()));
        subtitles.bindKey(Platform.registerKey("key.cobalmoon.subtitles_toggle", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()));
        invTweaks.bindKey(Platform.registerKey("key.cobalmoon.slot_lock", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()));
        var totems = dev.cobalmoon.core.modules.TotemFeatures.module();
        if (totems != null) totems.bindKey(Platform.registerKey("key.cobalmoon.totem_reset", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()));
        Platform.registerTooltipPictures();
        gamma.bindKeys(
                Platform.registerKey("key.cobalmoon.gamma_toggle", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()), // G is taken in 26.x
                Platform.registerKey("key.cobalmoon.gamma_up", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()),
                Platform.registerKey("key.cobalmoon.gamma_down", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()));
        List<KeyMapping> slotKeys = new ArrayList<>();
        for (GameplayModules.HotbarBinds.Kind k : GameplayModules.HotbarBinds.Kind.values()) {
            slotKeys.add(Platform.registerKey(GameplayModules.HotbarBinds.keyName(k), com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()));
        }
        hotbar.bindKeys(slotKeys);
        waypoints.bindKeys(Platform.registerKey("key.cobalmoon.waypoint_add", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()), // unbound: B is taken in 26.x
                Platform.registerKey("key.cobalmoon.waypoints_toggle", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue()));

        TitleBranding.register(api);
        Platform.registerHud(c -> {
            dev.cobalmoon.core.modules.Performance.frame(); // frame measurement, if one is running
            var perf = dev.cobalmoon.core.modules.Performance.module();
            if (perf != null && perf.measuring()) {
                String m = dev.cobalmoon.core.ui.Tr.of("cobalmoon.perf.measuring", Math.round(perf.measureProgress() * 100));
                c.text(m, (c.screenWidth() - c.textWidth(m)) / 2, c.screenHeight() - 70, 0xFF9DB6FF, true);
            }
            if (Platform.isEditorOpen()) return;
            var dmg = dev.cobalmoon.core.modules.DamageNumbers.module();
            if (dmg != null) dmg.drawHud(c); // under the HUD elements, so it never covers them
            var wps = dev.cobalmoon.core.modules.Waypoints.module();
            if (wps != null) wps.drawHud(c);
            var hi = dev.cobalmoon.core.modules.HealthIndicators.module();
            if (hi != null) hi.drawHud(c);
            var it = dev.cobalmoon.core.modules.InventoryTweaks.module();
            if (it != null) it.drawHotbar(c);
            var pvpItems = dev.cobalmoon.core.modules.PvpItems.module();
            if (pvpItems != null) pvpItems.drawHotbar(c);
            dev.cobalmoon.core.modules.ZoomModule.drawOverlay(c);
            dev.cobalmoon.core.editor.FreeLookBadge.draw(c);
            for (HudElement e : modules.hudElements()) {
                if (e.isVisible()) HudRenderer.render(e, c, false, t -> reportHudError(e, t));
            }
        });
        Platform.registerCrosshair(c -> {
            if (!crosshair.isEnabled()) return false; // vanilla crosshair
            if (!Platform.isEditorOpen() && Platform.firstPerson()) {
                crosshair.draw(c, c.screenWidth() / 2, c.screenHeight() / 2);
            }
            return true;
        });

        KeyMapping editorKey = Platform.registerKey("key.cobalmoon.editor", com.mojang.blaze3d.platform.InputConstants.KEY_RSHIFT);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            combat.tick(client);
            dev.cobalmoon.core.glint.GlintRender.tick();
            dev.cobalmoon.core.combat.HealthWatch.nextTick();
            var dmg = dev.cobalmoon.core.modules.DamageNumbers.module();
            if (dmg != null) dmg.tick();
            var thud = dev.cobalmoon.core.modules.TargetHud.module();
            if (thud != null) thud.tick();
            bus.post(Events.ClientTick.INSTANCE);
            while (editorKey.consumeClick()) {
                if (!Platform.isScreenOpen()) openEditor();
            }
            if (!startupProfileDone) {
                startupProfileDone = true; // once the game is running, so applying settings can reach it safely
                try {
                    String id = configs.applyStartup();
                    if (id != null) LOG.info("Loaded start-up profile {}", id);
                } catch (IOException | RuntimeException e) {
                    LOG.warn("Could not load the start-up profile", e);
                }
            }
            if (++ticks % 20 == 0) flushConfig();
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> flushConfig());
        List<KeyMapping> ownKeys = new ArrayList<>(slotKeys);
        ownKeys.add(editorKey);
        ownKeys.add(zoomKey);
        ownKeys.add(freeLookKey);
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
            repairSdlKeys(client, ownKeys);
            dev.cobalmoon.core.atmosphere.ColorGrade.init(); // before any post effect can load
        });

        if (!store.failedReads().isEmpty()) {
            LOG.warn("Could not read config {}; defaults used, broken files kept as .bak", store.failedReads());
        }

        AddonLoader.Result addons = AddonLoader.run(loader, api);
        LOG.info("Cobalmoon ready: {} modules, {} addon(s) initialised, {} failed",
                modules.all().size(), addons.loaded(), addons.failed());
    }

    /**
     * Cobalmoon 1.0.0 registered its keys with GLFW codes on every version, but 26.x uses SDL scancodes:
     * there "unbound" (-1) crashed {@code KeyMapping.setAll} when entering a world, Right Shift (344) was no
     * key and C (67) became F10. Those values are already saved in options.txt, so on SDL versions reset
     * Cobalmoon's own keys to their (now correct) defaults once.
     */
    private static void repairSdlKeys(net.minecraft.client.Minecraft client, List<KeyMapping> keys) {
        if (com.mojang.blaze3d.platform.InputConstants.KEY_RSHIFT == 344) return; // GLFW codes: nothing to repair
        java.util.Map<String, Object> done = new java.util.LinkedHashMap<>(store.read("migrations"));
        if (Boolean.TRUE.equals(done.get("sdl_keys"))) return;
        for (KeyMapping k : keys) k.setKey(k.getDefaultKey());
        KeyMapping.resetMapping();
        client.options.save();
        done.put("sdl_keys", true);
        try {
            store.write("migrations", done);
        } catch (IOException e) {
            LOG.warn("Could not record the key repair; it will run again next start", e);
        }
        LOG.info("Reset Cobalmoon key bindings to their defaults (1.0.0 saved GLFW codes on an SDL version)");
    }

    /** What a profile carries besides modules: the menu preferences and the theme. */
    private static dev.cobalmoon.core.configs.Configs.UiState profileUi() {
        return new dev.cobalmoon.core.configs.Configs.UiState() {
            @Override
            public java.util.Map<String, Object> snapshot() {
                java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
                m.put("client", settings.profileState());
                m.put("theme", dev.cobalmoon.core.ui.Theme.toJson());
                return m;
            }

            @Override
            public void apply(java.util.Map<?, ?> state) {
                if (state.get("client") instanceof java.util.Map<?, ?> c) settings.applyProfileState(c);
                if (state.get("theme") instanceof java.util.Map<?, ?> th) {
                    dev.cobalmoon.core.ui.Theme.reset();
                    dev.cobalmoon.core.ui.Theme.apply(th);
                }
            }

            @Override
            public java.util.Map<String, Object> defaults() {
                java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
                m.put("client", settings.profileDefaults());
                java.util.Map<String, Object> theme = new java.util.LinkedHashMap<>();
                dev.cobalmoon.api.theme.DefaultTokens.COLORS.forEach((k, v) -> theme.put(k, dev.cobalmoon.api.setting.ColorSetting.toHex(v)));
                m.put("theme", theme);
                return m;
            }
        };
    }

    private static void reportHudError(HudElement e, Throwable t) {
        if (reportedHudErrors.add(e.id())) LOG.error("HUD element '{}' failed to render (further errors hidden)", e.id(), t);
    }

    public static void openEditor() {
        Platform.openEditor(new HudEditor(modules, settings, crosshair));
    }

    /** Combat event source; null before initialisation. */
    public static CombatTracker combat() {
        return combat;
    }

    public static boolean reduceMotion() {
        return settings != null && settings.reduceMotion.get();
    }

    public static ModuleManager modules() {
        return modules;
    }

    public static void flushConfig() {
        if (store == null || !store.hasPending()) return;
        try {
            store.flush();
        } catch (IOException e) {
            LOG.error("Could not save Cobalmoon config", e);
        }
    }
}
