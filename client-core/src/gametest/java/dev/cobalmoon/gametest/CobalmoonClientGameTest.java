/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.gametest;

import dev.cobalmoon.api.Cobalmoon;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.core.CobalmoonClient;
import dev.cobalmoon.core.compat.Platform;
import dev.cobalmoon.core.editor.HudEditor;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * End-to-end test in the real game: modules load with their defaults, can be toggled hot, the HUD
 * editor opens with its key, dragging an element moves it, and everything is saved to disk.
 * Screenshots land in the run directory's {@code screenshots/} folder.
 */
public final class CobalmoonClientGameTest implements FabricClientGameTest {
    private static final int RIGHT_SHIFT = com.mojang.blaze3d.platform.InputConstants.KEY_RSHIFT;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        // Silent: the test plays music, hits and menu sounds that nobody needs to hear (it never checks audio).
        ctx.runOnClient(mc -> mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0));
        // Spanish has the longest UI strings: run the visual checks in it.
        java.util.concurrent.CompletableFuture<?> reload = ctx.computeOnClient(mc -> {
            mc.getLanguageManager().setSelected("es_es");
            return mc.reloadResourcePacks();
        });
        ctx.waitFor(mc -> reload.isDone(), 20 * 60);

        if (!filtered()) titleScreenChecks(ctx);

        // Compatibility run (-Pcompat): every pinned third-party mod must actually be loaded.
        if (System.getProperty("cobalmoon.compat") != null) {
            List<String> loaded = checkCompatModsLoaded();
            dev.cobalmoon.core.CobalmoonClient.LOG.info("Compatibility test running alongside: {}", loaded);
        }

        // CI machines render in software (no GPU) and Fabric gives the world 1200 ticks to load. Render
        // distance 2 (25 chunks instead of 121) is plenty for these checks and makes that limit easier to meet.
        ctx.runOnClient(mc -> mc.options.renderDistance().set(2));

        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            ctx.waitTicks(40);
            // Grabbing the mouse in a world runs KeyMapping.setAll(), which reads every bound key. The test
            // window is never focused, so call it directly: an invalid key code (1.0.0 used GLFW codes on
            // 26.x) must not crash. Also check Cobalmoon's keys carry this version's codes.
            ctx.runOnClient(mc -> net.minecraft.client.KeyMapping.setAll());
            String editorKey = ctx.computeOnClient(mc -> java.util.Arrays.stream(mc.options.keyMappings)
                    .filter(k -> k.getName().equals("key.cobalmoon.editor")).findFirst().orElseThrow().saveString());
            check(editorKey.equals("key.keyboard.right.shift"), "editor key is Right Shift, got " + editorKey);
            if (System.getProperty("cobalmoon.compat") != null) {
                ctx.takeScreenshot("cobalmoon-compat-world");
            }

            if (!filtered()) {
            // 1. Defaults: all built-in modules registered; FPS/CPS/keystrokes (and zoom) on, the rest off.
            List<String> ids = ctx.computeOnClient(mc -> Cobalmoon.api().modules().all().stream().map(Module::id).toList());
            check(ids.containsAll(List.of("fps", "cps", "keystrokes", "coordinates", "crosshair", "ping", "combo", "reach", "crits",
                    "armor", "potions", "cooldown", "timers", "zoom", "hit_color", "low_fire", "low_shield", "no_fog", "particles",
                    "hitsounds", "toggle_sprint", "hotbar_binds", "auto_messages", "safe_server")), "modules: " + ids);
            if (Boolean.getBoolean("cobalmoon.test.enableAllModules")) {
                // Every module was enabled during startup: all must still be on (none failed) and the game is running.
                // Scripts are the exception: without granted permissions they must refuse to start, even when forced.
                List<String> off = ctx.computeOnClient(mc -> Cobalmoon.api().modules().all().stream()
                        .filter(m -> !m.isEnabled() && m.category() != Category.SCRIPTS).map(Module::id).toList());
                check(off.isEmpty(), "modules that failed to start enabled: " + off);
                List<String> forcedScripts = ctx.computeOnClient(mc -> Cobalmoon.api().modules().all().stream()
                        .filter(m -> m.isEnabled() && m.category() == Category.SCRIPTS).map(Module::id).toList());
                check(forcedScripts.isEmpty(), "scripts without granted permissions must stay off: " + forcedScripts);
                ctx.takeScreenshot("cobalmoon-all-modules");
                return;
            }
            check(!enabled(ctx, "safe_server") && !enabled(ctx, "auto_messages"), "Safe Server Mode and auto messages are off by default");
            check(enabled(ctx, "fps") && enabled(ctx, "cps") && enabled(ctx, "keystrokes"), "HUD modules on by default");
            check(!enabled(ctx, "coordinates") && !enabled(ctx, "crosshair"), "coordinates/crosshair off by default");

            // 2. Hot toggle + live input: hold W and click so keystrokes/CPS have something to show.
            ctx.runOnClient(mc -> {
                module("coordinates").setEnabled(true);
                module("crosshair").setEnabled(true);
            });
            ctx.getInput().holdKey(o -> o.keyUp);
            for (int i = 0; i < 6; i++) {
                ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
                ctx.waitTick();
            }
            ctx.waitTicks(2);
            ctx.takeScreenshot("cobalmoon-hud");
            ctx.getInput().releaseKey(o -> o.keyUp);

            // 3. Editor opens with Right Shift.
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.waitTicks(10); // let the fade-in finish
            ctx.takeScreenshot("cobalmoon-editor");

            // 3a. Menu cost: draw calls and CPU time per frame (logged as MENU-PERF), with the settings panel open.
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.select(module("fps"));
                CountingCanvas counter = new CountingCanvas(mc);
                for (int i = 0; i < 5; i++) menu.render(counter, 100, 100); // warm up
                counter.reset();
                long t0 = System.nanoTime();
                int frames = 60;
                for (int i = 0; i < frames; i++) menu.render(counter, 100, 100);
                double ms = (System.nanoTime() - t0) / 1e6 / frames;
                dev.cobalmoon.core.CobalmoonClient.LOG.info("MENU-PERF fills/frame={} texts/frame={} images/frame={} cpu={} ms/frame",
                        counter.fills / frames, counter.texts / frames, counter.images / frames, String.format(java.util.Locale.ROOT, "%.2f", ms));
                menu.select(null);
            });
            // 3b. The glass client menu: contextual panel, sections, pending pages and search.
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                check(menu.page() == dev.cobalmoon.core.editor.ClientMenu.Page.MODULES, "menu opens on Modules");
                check(menu.selectedModule() == null, "no settings panel until a module is selected");
                menu.select(module("fps"));
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-module");
            for (var pg : new dev.cobalmoon.core.editor.ClientMenu.Page[]{dev.cobalmoon.core.editor.ClientMenu.Page.HUD,
                    dev.cobalmoon.core.editor.ClientMenu.Page.COMBAT, dev.cobalmoon.core.editor.ClientMenu.Page.ATMOSPHERE,
                    dev.cobalmoon.core.editor.ClientMenu.Page.SETTINGS}) {
                ctx.runOnClient(mc -> {
                    Platform.currentEditor().menu().select(null);
                    Platform.currentEditor().menu().setPage(pg);
                });
                ctx.waitTicks(8);
                ctx.takeScreenshot("cobalmoon-menu-" + pg.name().toLowerCase(java.util.Locale.ROOT));
            }
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.ATMOSPHERE);
                menu.selectSky(dev.cobalmoon.core.atmosphere.SkyPreset.COBALMOON);
            });
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> Platform.currentEditor().menu().skyPanelOpen()), "picking a sky opens its controls");
            ctx.takeScreenshot("cobalmoon-menu-sky-panel");
            ctx.runOnClient(mc -> Platform.currentEditor().menu().setAtmosphereTab("colors"));
            ctx.waitTicks(6);
            ctx.takeScreenshot("cobalmoon-menu-world-colours");
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.VISUAL);
                menu.select(module("swing_animations"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-swing");
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.select(null);
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.ATMOSPHERE);
                menu.setAtmosphereTab("sky");
                menu.selectSky(dev.cobalmoon.core.atmosphere.SkyPreset.VANILLA);
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
            });
            ctx.waitTicks(2);
            // On 26.x SDL sends typed characters only while text input is on: the menu must turn it on.
            check(ctx.computeOnClient(CobalmoonClientGameTest::textInputOn), "text input is on while the menu is open");
            ctx.getInput().typeChars("sprint"); // through Minecraft's keyboard handling, like real typing
            ctx.waitTicks(2);
            check(ctx.computeOnClient(mc -> Platform.currentEditor().menu().searchText().equals("sprint")),
                    "typing goes to the search box: " + ctx.computeOnClient(mc -> Platform.currentEditor().menu().searchText()));
            ctx.waitTicks(4);
            ctx.takeScreenshot("cobalmoon-menu-search");
            ctx.runOnClient(mc -> {
                HudEditor ed = Platform.currentEditor();
                check(ed.keyPressed(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE, false) && ed.menu().searchText().isEmpty(),
                        "Esc clears the search without closing the menu");
                ed.keyPressed(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE, false); // leaves search focus
            });
            check(ctx.computeOnClient(mc -> Platform.currentEditor() != null), "menu still open after clearing the search");

            // 4. Drag the FPS element to the middle of the screen through the editor's input handling.
            HudElement fps = module("fps").hudElements().get(0);
            String before = ctx.computeOnClient(mc -> fps.layout().anchor.name());
            // The "Edit HUD" button at the top switches to the clean layout view (no panels).
            ctx.runOnClient(mc -> {
                HudEditor ed = Platform.currentEditor();
                var b = ed.modeButton();
                check(b.w() > 0 && ed.mouseClicked(b.x() + b.w() / 2.0, b.y() + b.h() / 2.0, 0, false) && !ed.panelsVisible(),
                        "Edit HUD button enters the clean layout view");
                int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
                double startX = fps.layout().x(sw, 10) + 4, startY = fps.layout().y(sh, 10) + 4;
                check(ed.mouseClicked(startX, startY, 0, false), "click on FPS element");
                check(ed.selection().contains(fps), "FPS element selected");
                ed.mouseDragged(sw / 2.0 + 30, sh / 2.0 + 25);
                ed.mouseReleased(sw / 2.0 + 30, sh / 2.0 + 25, 0);
            });
            ctx.waitTicks(2);
            String after = ctx.computeOnClient(mc -> fps.layout().anchor.name());
            check(!before.equals(after), "anchor changed after drag: " + before + " -> " + after);

            // Resize with the corner handle: drag it right/down and the element grows.
            float scaleBefore = ctx.computeOnClient(mc -> fps.layout().scale);
            ctx.runOnClient(mc -> {
                HudEditor ed = Platform.currentEditor();
                var b = ed.boundsOf(fps);
                // the handle sits on the bottom-right corner
                check(ed.mouseClicked(b.right() - 1, b.bottom() - 1, 0, false), "press on resize handle");
                ed.mouseDragged(b.x() + b.w() * 2.0, b.y() + b.h() * 2.0);
                ed.mouseReleased(b.x() + b.w() * 2.0, b.y() + b.h() * 2.0, 0);
            });
            ctx.waitTicks(2);
            ctx.takeScreenshot("cobalmoon-editor-moved");
            float scaleAfter = ctx.computeOnClient(mc -> fps.layout().scale);
            check(scaleAfter > scaleBefore * 1.4f, "corner handle resized FPS: " + scaleBefore + " -> " + scaleAfter);

            // Back to the settings view; open the colour wheel for the FPS text colour and pick a colour.
            ctx.runOnClient(mc -> {
                HudEditor ed = Platform.currentEditor();
                var b = ed.modeButton();
                ed.mouseClicked(b.x() + b.w() / 2.0, b.y() + b.h() / 2.0, 0, false);
                check(ed.panelsVisible(), "Back to settings shows the panels");
                ed.openPicker("Color de texto", () -> fps.layout().textColor, v -> fps.layout().textColor = v, 120);
            });
            ctx.waitTicks(2);
            int colourBefore = ctx.computeOnClient(mc -> fps.layout().textColor);
            ctx.runOnClient(mc -> {
                var p = Platform.currentEditor().picker();
                check(p != null, "colour picker open");
                // Click on the wheel: left edge = cyan-ish hue (180°), fully saturated.
                double cx = pickerX(p) + 8 + 42, cy = pickerY(p) + 20 + 42;
                Platform.currentEditor().mouseClicked(cx - 40, cy, 0, false);
                Platform.currentEditor().mouseReleased(cx - 40, cy, 0);
            });
            ctx.waitTicks(2);
            ctx.takeScreenshot("cobalmoon-color-picker");
            int colourAfter = ctx.computeOnClient(mc -> fps.layout().textColor);
            check(colourAfter != colourBefore && ((colourAfter >> 16) & 0xFF) < 0x40 && (colourAfter & 0xFF) > 0xC0,
                    "wheel picked a cyan colour: " + Integer.toHexString(colourAfter));
            ctx.runOnClient(mc -> Platform.currentEditor().keyPressed(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE, false)); // Esc closes the picker only
            check(ctx.computeOnClient(mc -> Platform.currentEditor() != null && Platform.currentEditor().picker() == null),
                    "Esc closes the picker but not the editor");
            ctx.takeScreenshot("cobalmoon-editor-selected");

            // 5. Closing the editor saves to disk (the anchor may have changed again while resizing).
            String finalAnchor = ctx.computeOnClient(mc -> fps.layout().anchor.name());
            ctx.runOnClient(mc -> Platform.closeScreen());
            ctx.waitTicks(2);
            Path cfg = FabricLoader.getInstance().getConfigDir().resolve("cobalmoon/modules/fps.json");
            String saved = read(cfg);
            check(saved.contains("\"anchor\": \"" + finalAnchor + "\""), "fps.json has the new anchor:\n" + saved);

            // 6. Disabling a module is saved too and hides it.
            ctx.runOnClient(mc -> module("cps").setEnabled(false));
            ctx.runOnClient(mc -> CobalmoonClient.flushConfig());
            check(read(FabricLoader.getInstance().getConfigDir().resolve("cobalmoon/modules/cps.json")).contains("\"enabled\": false"),
                    "cps.json saved as disabled");
            check(!module("cps").hudElements().get(0).isVisible(), "disabled module hidden");
            ctx.waitTicks(2);
            ctx.takeScreenshot("cobalmoon-hud-after");
            }

            if (filtered()) phase5Checks(ctx, world); // only the chosen module blocks
            else pvpChecks(ctx, world);
        }
    }

    /** Phase 4: combat events, PvP HUD, zoom and auto messages in a real world. */
    private static void pvpChecks(ClientGameTestContext ctx, TestSingleplayerContext world) {
        ctx.runOnClient(mc -> {
            for (String id : List.of("cps", "ping", "combo", "reach", "crits", "armor", "potions", "cooldown", "hit_color",
                    "hitsounds", "particles", "toggle_sprint", "no_fog")) {
                module(id).setEnabled(true);
            }
            module("cooldown").setting("hide_ready").fromJson(false);
        });
        var hits = new java.util.concurrent.CopyOnWriteArrayList<dev.cobalmoon.api.event.Events.HitConfirmed>();
        var chat = new java.util.concurrent.CopyOnWriteArrayList<String>();
        ctx.runOnClient(mc -> {
            Cobalmoon.api().events().subscribe(dev.cobalmoon.api.event.Events.HitConfirmed.class, hits::add);
            Cobalmoon.api().events().subscribe(dev.cobalmoon.api.event.Events.ChatMessage.class, e -> chat.add(e.text()));
        });

        var server = world.getServer();
        server.runCommand("gamemode survival @a");
        server.runCommand("item replace entity @a armor.chest with minecraft:diamond_chestplate");
        server.runCommand("item replace entity @a armor.feet with minecraft:iron_boots");
        server.runCommand("item replace entity @a weapon.mainhand with minecraft:diamond_sword");
        server.runCommand("effect give @a minecraft:speed 90 1");
        // A target 2 blocks in front of the player, at eye level of the crosshair.
        server.runCommand("execute as @p at @s run summon minecraft:villager ^ ^ ^2 {NoAI:1b,Silent:1b,Invulnerable:0b}");
        ctx.waitTicks(10);

        var attacks = new java.util.concurrent.CopyOnWriteArrayList<dev.cobalmoon.api.event.Events.Attack>();
        ctx.runOnClient(mc -> Cobalmoon.api().events().subscribe(dev.cobalmoon.api.event.Events.Attack.class, attacks::add));
        ctx.takeScreenshot("cobalmoon-before-attack");
        for (int i = 0; i < 3 && attacks.isEmpty(); i++) {
            ctx.getInput().holdMouseFor(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 3);
            ctx.waitTicks(15); // let the weapon recharge and the hurt animation start
        }
        int clickAttacks = attacks.size();
        String aim = ctx.computeOnClient(mc -> String.valueOf(mc.hitResult == null ? null : mc.hitResult.getType())
                + (mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult ehr ? " " + ehr.getEntity().getType() : "")
                + " missTime=" + mc.gameMode.hasMissTime()
                + " mouseGrabbed=" + mc.mouseHandler.isMouseGrabbed()
                + " windowActive=" + mc.isWindowActive()
                + " cannotAttack=" + mc.player.cannotAttackWithItem(mc.player.getMainHandItem(), 0)
                + " strength=" + mc.player.getAttackStrengthScale(0f));
        if (attacks.isEmpty()) {
            // On 26.x the test framework's simulated clicks do not reach Minecraft#startAttack (verified
            // with Cobalmoon's mouse mixins disabled too). Real clicks are verified on 1.21.11; here the
            // game's own attack method is called so the rest of the pipeline is still exercised.
            ctx.runOnClient(mc -> {
                if (mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult ehr) mc.gameMode.attack(mc.player, ehr.getEntity());
            });
            ctx.waitTicks(10);
            aim += " | direct attack -> attacks=" + attacks.size() + " hits=" + hits.size();
        }
        dev.cobalmoon.core.CobalmoonClient.LOG.info("PVP-DIAG clickAttacks={} attacks={} hits={} aim={}", clickAttacks, attacks.size(), hits.size(), aim);
        check(!hits.isEmpty(), "attacking the villager produced a confirmed hit (attacks sent: " + attacks.size() + ", aiming at: " + aim + ")");
        // hitsounds play on every confirmed hit, mobs included (this one is not a crit)
        check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.VisualModules.Hitsounds.played()) > 0, "a hitsound played on hitting the villager");
        check(ctx.computeOnClient(mc -> java.util.stream.Stream.of("tick", "ding", "shield", "pop", "punch", "chime", "zap").allMatch(n ->
                mc.getSoundManager().getSoundEvent(net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", "hitsound." + n)) != null)),
                "Cobalmoon's own hitsounds are loaded");
        double reach = hits.get(0).distance();
        check(reach > 0.5 && reach < 3.5, "reach measured to the hitbox: " + reach);
        ctx.takeScreenshot("cobalmoon-pvp-hud");

        // Zoom: hold C.
        ctx.getInput().holdKey(com.mojang.blaze3d.platform.InputConstants.KEY_C);
        ctx.waitTicks(10);
        check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.ZoomModule.isZooming()), "zoom active while C is held");
        ctx.takeScreenshot("cobalmoon-zoom");
        ctx.getInput().releaseKey(com.mojang.blaze3d.platform.InputConstants.KEY_C);
        ctx.waitTicks(5);
        check(!ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.ZoomModule.isZooming()), "zoom ends on release");

        // Auto messages: a server line containing a trigger makes the player send its message.
        ctx.runOnClient(mc -> {
            module("auto_messages").setting("delay").fromJson(0.0);
            module("auto_messages").setEnabled(true);
        });
        server.runCommand("say Winner: Player0");
        ctx.waitTicks(30);
        check(chat.stream().anyMatch(l -> l.contains("gg") && !l.contains("Winner")), "auto message sent; chat seen: " + chat);
        ctx.takeScreenshot("cobalmoon-auto-message");

        visualChecks(ctx, world);
    }

    /** Before/after screenshots of the visual modules (inspected by a person; the mixins are checked by loading). */
    private static void visualChecks(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var server = world.getServer();
        ctx.runOnClient(mc -> {
            for (String id : List.of("armor", "potions", "combo", "reach", "crits", "ping", "coordinates", "cooldown", "cps", "keystrokes")) {
                module(id).setEnabled(false);
            }
            module("hit_color").setting("color").fromJson("#FF0000FF"); // pure blue at 100 %: the villager must turn fully blue
            module("hit_color").setting("opacity").fromJson(100);
            module("hit_color").setting("duration").fromJson(1.5);
        });
        // Hit colour: hurt the villager and capture while its hurt overlay is visible.
        ctx.runOnClient(mc -> {
            if (mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult ehr) mc.gameMode.attack(mc.player, ehr.getEntity());
        });
        ctx.waitTicks(3);
        ctx.takeScreenshot("cobalmoon-hit-color");
        ctx.getInput().pressKey(RIGHT_SHIFT);
        ctx.waitFor(mc -> Platform.currentEditor() != null);
        ctx.runOnClient(mc -> {
            var menu = Platform.currentEditor().menu();
            menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.COMBAT);
            menu.select(module("hit_color"));
        });
        ctx.waitTicks(8);
        ctx.takeScreenshot("cobalmoon-menu-hit-color");
        ctx.runOnClient(mc -> Platform.closeScreen());
        server.runCommand("kill @e[type=minecraft:villager]");

        // Fire overlay: vanilla height, then lowered.
        // Resistance V instead of fire resistance: some versions hide the fire overlay when fire-resistant.
        server.runCommand("effect give @a minecraft:resistance 60 4 true");
        server.runCommand("effect give @a minecraft:regeneration 60 4 true");
        server.runCommand("execute at @p run setblock ~ ~ ~ minecraft:fire");
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> module("low_fire").setEnabled(false));
        ctx.waitTicks(2);
        ctx.takeScreenshot("cobalmoon-fire-vanilla");
        ctx.runOnClient(mc -> {
            module("low_fire").setting("height").fromJson(0.5);
            module("low_fire").setEnabled(true);
        });
        ctx.waitTicks(2);
        ctx.takeScreenshot("cobalmoon-fire-low");
        server.runCommand("execute at @p run fill ~-1 ~ ~-1 ~1 ~1 ~1 minecraft:air replace minecraft:fire");
        server.runCommand("effect clear @a");

        // Shield: vanilla position, then lowered.
        server.runCommand("item replace entity @a weapon.offhand with minecraft:shield");
        ctx.waitTicks(30);
        ctx.runOnClient(mc -> module("low_shield").setEnabled(false));
        ctx.waitTicks(2);
        ctx.takeScreenshot("cobalmoon-shield-vanilla");
        ctx.runOnClient(mc -> {
            module("low_shield").setting("height").fromJson(0.5);
            module("low_shield").setEnabled(true);
        });
        ctx.waitTicks(2);
        ctx.takeScreenshot("cobalmoon-shield-low");

        phase5Checks(ctx, world);
    }

    /** Phase 5: fight analysis + replay, shareable codes, server profiles, training. */
    private static void phase5Checks(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var server = world.getServer();
        var fights = (dev.cobalmoon.core.modules.FightAnalysisModule) module("fight_analysis");

        // --- Atmosphere: locked sunset, cobalt sky, stardust; then a visual storm (client only).
        if (runs("Atmosphere: locked sunset, cobalt sky, stardust; then a visual storm (client only).")) {
            ctx.runOnClient(mc -> {
                module("time_of_day").setting("preset").fromJson("SUNSET");
                module("visual_weather").setting("mode").fromJson("CLEAR");
                for (String id : List.of("time_of_day", "visual_weather", "ambient_particles")) module(id).setEnabled(true);
            });
            ctx.waitTicks(40);
            ctx.takeScreenshot("cobalmoon-atmosphere");
            ctx.runOnClient(mc -> module("visual_weather").setting("mode").fromJson("STORM"));
            ctx.waitTicks(20);
            check(ctx.computeOnClient(mc -> mc.level.getRainLevel(1f) == 1f && mc.level.getThunderLevel(1f) == 1f),
                    "visual storm on the client world");
            check(ctx.computeOnClient(mc -> !mc.getSingleplayerServer().overworld().isRaining()), "server weather untouched");
            ctx.takeScreenshot("cobalmoon-atmosphere-storm");
            // ambient particles seen from above: spread over the 3 x 3 chunks around the player, thinning at the edge
            ctx.runOnClient(mc -> {
                module("visual_weather").setting("mode").fromJson("CLEAR");
                module("time_of_day").setting("preset").fromJson("MIDNIGHT");
                module("ambient_particles").setting("style").fromJson("COBALT");
                module("ambient_particles").setting("density").fromJson(8);
            });
            double[] here = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.getYRot(), mc.player.getXRot()});
            String mode = ctx.computeOnClient(mc -> mc.gameMode.getPlayerMode().getName());
            server.runCommand("gamemode spectator @p");
            server.runCommand(String.format(java.util.Locale.ROOT, "tp @p %.3f %.3f %.3f 0 70", here[0], here[1] + 10, here[2]));
            ctx.waitTicks(3); // the area is filled at once, not over seconds
            ctx.takeScreenshot("cobalmoon-ambient-wide");
            ctx.runOnClient(mc -> {
                for (String id : List.of("time_of_day", "visual_weather", "ambient_particles")) {
                    for (var st : module(id).settings()) st.reset();
                    module(id).setEnabled(false);
                }
            });
            server.runCommand(String.format(java.util.Locale.ROOT, "tp @p %.3f %.3f %.3f %.1f %.1f", here[0], here[1], here[2], here[3], here[4]));
            server.runCommand("gamemode " + mode + " @p");
            ctx.waitTicks(20);
        }

        // --- Skies: each preset in the Overworld (looking up a little so the sky fills the shot), then the world colours.
        if (runs("Skies: each preset in the Overworld (looking up a little so the sky fills the shot), then the world colours.")) {
            ctx.runOnClient(mc -> {
                mc.player.setYRot(180f); // north: the featured moon, the eclipse and the auroras are there
                mc.player.setXRot(-22f);
            });
            for (var preset : new dev.cobalmoon.core.atmosphere.SkyPreset[]{dev.cobalmoon.core.atmosphere.SkyPreset.COBALMOON,
                    dev.cobalmoon.core.atmosphere.SkyPreset.AURORA, dev.cobalmoon.core.atmosphere.SkyPreset.NEBULA,
                    dev.cobalmoon.core.atmosphere.SkyPreset.ECLIPSE, dev.cobalmoon.core.atmosphere.SkyPreset.ASTRAL_SUNSET}) {
                ctx.runOnClient(mc -> {
                    var sky = dev.cobalmoon.core.atmosphere.Atmosphere.get();
                    preset.applyTo(sky.state().of(dev.cobalmoon.core.atmosphere.AtmosphereState.Dim.OVERWORLD));
                    sky.save();
                });
                ctx.waitTicks(10);
                check(ctx.computeOnClient(mc -> dev.cobalmoon.core.atmosphere.SkyPainter.wantsLayers(dev.cobalmoon.core.atmosphere.AtmosphereState.Dim.OVERWORLD)),
                        preset.id + " draws its layers");
                check(ctx.computeOnClient(mc -> dev.cobalmoon.core.atmosphere.Atmosphere.hideSun()), preset.id + " hides the sun");
                check(ctx.computeOnClient(mc -> dev.cobalmoon.core.atmosphere.Atmosphere.skyLightFactor(1f) < 1f), preset.id + " lights the world less than full day");
                ctx.takeScreenshot("cobalmoon-sky-" + preset.id);
                checkShadersCompiled();
            }
            ctx.runOnClient(mc -> {
                var sky = dev.cobalmoon.core.atmosphere.Atmosphere.get();
                var c = sky.state().of(dev.cobalmoon.core.atmosphere.AtmosphereState.Dim.OVERWORLD);
                dev.cobalmoon.core.atmosphere.SkyPreset.VANILLA.applyTo(c);
                c.saturation = 0.15f;
                c.temperature = 1f;
                c.contrast = 1.25f;
                sky.save();
            });
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.atmosphere.ColorGrade.active()), "world colour grade runs");
            ctx.takeScreenshot("cobalmoon-world-colours");
            ctx.runOnClient(mc -> {
                var sky = dev.cobalmoon.core.atmosphere.Atmosphere.get();
                sky.state().of(dev.cobalmoon.core.atmosphere.AtmosphereState.Dim.OVERWORLD).resetGrade();
                sky.save();
                mc.player.setXRot(0f);
                mc.player.setYRot(0f);
            });
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> !dev.cobalmoon.core.atmosphere.ColorGrade.active()), "neutral colours: no post pass");
        }

        // --- Swing animations: item categories, vanilla swing replaced only while on, first person mid-swing.
        if (runs("Swing animations: item categories, vanilla swing replaced only while on, first person mid-swing.")) {
            ctx.runOnClient(mc -> {
                java.util.function.Function<net.minecraft.world.item.Item, dev.cobalmoon.core.modules.SwingAnimations.ItemKind> kind =
                        i -> dev.cobalmoon.core.modules.SwingAnimations.kindOf(new net.minecraft.world.item.ItemStack(i));
                check(kind.apply(net.minecraft.world.item.Items.DIAMOND_SWORD) == dev.cobalmoon.core.modules.SwingAnimations.ItemKind.WEAPONS, "sword is a weapon");
                check(kind.apply(net.minecraft.world.item.Items.IRON_PICKAXE) == dev.cobalmoon.core.modules.SwingAnimations.ItemKind.TOOLS, "pickaxe is a tool");
                check(kind.apply(net.minecraft.world.item.Items.COBBLESTONE) == dev.cobalmoon.core.modules.SwingAnimations.ItemKind.BLOCKS, "cobblestone is a block");
                check(kind.apply(net.minecraft.world.item.Items.GOLDEN_APPLE) == dev.cobalmoon.core.modules.SwingAnimations.ItemKind.FOOD, "golden apple is food");
                check(kind.apply(net.minecraft.world.item.Items.BOW) == dev.cobalmoon.core.modules.SwingAnimations.ItemKind.BOWS, "bow");
                check(kind.apply(net.minecraft.world.item.Items.CROSSBOW) == dev.cobalmoon.core.modules.SwingAnimations.ItemKind.BOWS, "crossbow");
                check(kind.apply(net.minecraft.world.item.Items.SHIELD) == dev.cobalmoon.core.modules.SwingAnimations.ItemKind.SHIELDS, "shield");
                dev.cobalmoon.core.modules.SwingAnimations.onSwing(net.minecraft.world.InteractionHand.MAIN_HAND);
                check(!dev.cobalmoon.core.modules.SwingAnimations.hidesVanillaSwing(net.minecraft.world.InteractionHand.MAIN_HAND), "off: vanilla swing untouched");
                module("swing_animations").setEnabled(true);
                module("swing_animations").setting("attack_speed").fromJson(20.0); // slow and wide, for the screenshot
                module("swing_animations").setting("attack_amplitude").fromJson(2.0);
                mc.player.setXRot(10f);
            });
            ctx.waitTicks(12); // let the previous swing finish so a new one can start
            long framesBefore = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.SwingAnimations.animatedFrames());
            ctx.runOnClient(mc -> {
                check(!mc.player.getMainHandItem().isEmpty(), "holding something: " + mc.player.getMainHandItem());
                dev.cobalmoon.core.modules.SwingAnimations.onSwing(net.minecraft.world.InteractionHand.MAIN_HAND);
                check(dev.cobalmoon.core.modules.SwingAnimations.hidesVanillaSwing(net.minecraft.world.InteractionHand.MAIN_HAND), "custom attack takes over the swing");
            });
            ctx.waitTicks(3);
            ctx.takeScreenshot("cobalmoon-swing-attack");
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.SwingAnimations.animatedFrames()) > framesBefore,
                    "the first-person hand was animated");
            ctx.runOnClient(mc -> {
                module("swing_animations").setting("attack_speed").fromJson(7.0);
                module("swing_animations").setting("attack_amplitude").fromJson(1.0);
                module("swing_animations").setEnabled(false);
                mc.player.setXRot(0f);
            });
            check(ctx.computeOnClient(mc -> !dev.cobalmoon.core.modules.SwingAnimations.hidesVanillaSwing(net.minecraft.world.InteractionHand.MAIN_HAND)),
                    "off again: vanilla swing back");
        }

        // --- ViewModel: first person with a transform, the editor panel, the live preview with a sample item.
        if (runs("ViewModel: first person with a transform, the editor panel, the live preview with a sample item.")) {
            ctx.runOnClient(mc -> {
                module("viewmodel").setEnabled(true);
                var vm = dev.cobalmoon.core.modules.ViewModel.module();
                var t = vm.state().general.main;
                t.x = -0.25f;
                t.y = 0.12f;
                t.rotZ = 35f;
                t.scale = 1.3f;
                t.fov = 100f;
                vm.save();
            });
            ctx.waitTicks(3);
            ctx.takeScreenshot("cobalmoon-viewmodel");
            // The item must stay put on screen whatever way you look (it follows the camera).
            for (float[] look : new float[][]{{90f, 0f}, {200f, -50f}, {300f, 45f}}) {
                ctx.runOnClient(mc -> {
                    mc.player.setYRot(look[0]);
                    mc.player.setXRot(look[1]);
                });
                ctx.waitTicks(4);
                ctx.takeScreenshot("cobalmoon-viewmodel-look-" + (int) look[0]);
            }
            ctx.runOnClient(mc -> {
                mc.player.setYRot(0f);
                mc.player.setXRot(0f);
            });
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.VISUAL);
                menu.select(module("viewmodel"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-viewmodel");
            ctx.runOnClient(mc -> {
                Platform.currentEditor().menu().setViewModelLive(true);
                dev.cobalmoon.core.modules.ViewModel.setPreview(true, dev.cobalmoon.core.modules.ViewModel.Sample.SWORD);
                check(dev.cobalmoon.core.modules.ViewModel.drawnMainHand(net.minecraft.world.item.ItemStack.EMPTY).is(net.minecraft.world.item.Items.DIAMOND_SWORD),
                        "live preview draws the sample item");
                check(Platform.currentEditor().menu().clearView(), "the world stays sharp during the live preview");
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-viewmodel-live");
            ctx.runOnClient(mc -> {
                HudEditor ed = Platform.currentEditor();
                check(ed.keyPressed(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE, false) && !ed.menu().viewModelLive(),
                        "Esc leaves the live preview, not the menu");
                check(dev.cobalmoon.core.modules.ViewModel.drawnMainHand(net.minecraft.world.item.ItemStack.EMPTY).isEmpty(), "sample gone after the preview");
                Platform.closeScreen();
                dev.cobalmoon.core.modules.ViewModel.module().resetAll();
                module("viewmodel").setEnabled(false);
            });
        }

        // --- Block Overlay: a block right in front of the crosshair gets the custom highlight instead of vanilla's.
        // Fixed coordinates (2 blocks ahead, at eye height), so the same block is removed afterwards.
        if (runs("Block Overlay: a block right in front of the crosshair gets the custom highlight instead of vanilla's.")) {
            var stonePos = ctx.computeOnClient(mc -> mc.player.blockPosition().relative(mc.player.getDirection(), 2).above());
            server.runCommand("setblock " + stonePos.getX() + " " + stonePos.getY() + " " + stonePos.getZ() + " minecraft:stone");
            ctx.runOnClient(mc -> {
                mc.player.setXRot(20f);
                module("block_overlay").setEnabled(true);
                module("block_overlay").setting("style").fromJson("BOTH");
                module("block_overlay").setting("thickness").fromJson(4.0);
            });
            ctx.waitTicks(5);
            long overlaysBefore = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.BlockOverlay.drawn());
            ctx.waitTicks(5);
            String aimed = ctx.computeOnClient(mc -> String.valueOf(mc.hitResult == null ? null : mc.hitResult.getType()));
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.BlockOverlay.drawn()) > overlaysBefore,
                    "the targeted block is highlighted (aiming at: " + aimed + ")");
            ctx.takeScreenshot("cobalmoon-block-overlay");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.VISUAL);
                menu.select(module("block_overlay"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-block-overlay");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("block_overlay").setEnabled(false);
                mc.player.setXRot(0f);
            });
            server.runCommand("setblock " + stonePos.getX() + " " + stonePos.getY() + " " + stonePos.getZ() + " minecraft:air");
        }

        // --- Attack indicator: each style while the sword recharges; vanilla's indicator is hidden meanwhile.
        if (runs("Attack indicator: each style while the sword recharges; vanilla's indicator is hidden meanwhile.")) {
            ctx.runOnClient(mc -> {
                module("cooldown").setEnabled(true);
                module("cooldown").setting("hide_ready").fromJson(false);
                module("cooldown").hudElements().get(0).layout().setScale(2f);
            });
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.AttackIndicator.hidesVanilla()), "vanilla's attack indicator is hidden");
            for (String st : List.of("DEFAULT", "RING", "BAR", "MINIMAL")) {
                ctx.runOnClient(mc -> {
                    module("cooldown").setting("style").fromJson(st);
                    mc.player.resetAttackStrengthTicker(); // client-side display only: the next swing starts charging
                });
                ctx.waitTicks(4);
                var reading = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.AttackIndicator.module().read());
                check(reading.charging() && reading.progress() > 0f && reading.progress() < 1f, st + " shows the real charge: " + reading);
                ctx.takeScreenshot("cobalmoon-attack-" + st.toLowerCase(java.util.Locale.ROOT));
            }
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.HUD);
                menu.select(module("cooldown"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-attack-indicator");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("cooldown").hudElements().get(0).resetLayout();
                module("cooldown").setting("style").fromJson("DEFAULT");
            });
        }

        // --- Custom Glint: an unenchanted sword gets the custom shine in first person; menu panel and live dock.
        if (runs("Custom Glint: an unenchanted sword gets the custom shine in first person; menu panel and live dock.")) {
            server.runCommand("item replace entity @a weapon.mainhand with minecraft:diamond_sword");
            server.runCommand("item replace entity @a weapon.offhand with minecraft:book");
            ctx.runOnClient(mc -> mc.player.setXRot(0f));
            ctx.waitTicks(30); // let the equip animation settle, so both shots show the same pose
            ctx.takeScreenshot("cobalmoon-glint-off");
            ctx.runOnClient(mc -> {
                module("custom_glint").setEnabled(true);
                module("custom_glint").setting("main_intensity").fromJson(3.0);
                module("custom_glint").setting("main_opacity").fromJson(1.0);
                module("custom_glint").setting("main_speed").fromJson(0.0); // still, for a stable picture
            });
            ctx.waitTicks(5);
            long glintsBefore = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.CustomGlint.drawn());
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.CustomGlint.drawn()) > glintsBefore,
                    "the held, unenchanted sword gets the custom glint");
            ctx.takeScreenshot("cobalmoon-glint-cobalt");
            ctx.runOnClient(mc -> module("custom_glint").setting("main_style").fromJson("PRISM"));
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-glint-prism");
            ctx.runOnClient(mc -> module("custom_glint").setting("enchanted_only").fromJson(true));
            ctx.waitTicks(3);
            long onlyEnchanted = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.CustomGlint.drawn());
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.CustomGlint.drawn()) == onlyEnchanted,
                    "with 'enchanted only' the plain sword keeps no glint");
            ctx.runOnClient(mc -> module("custom_glint").setting("enchanted_only").fromJson(false));
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.VISUAL);
                menu.select(module("custom_glint"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-custom-glint");
            ctx.runOnClient(mc -> Platform.currentEditor().menu().setGlintLive(true));
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-glint-live");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("custom_glint").setEnabled(false);
            });
            server.runCommand("item replace entity @a weapon.offhand with minecraft:air");
        }

        // --- Target Ring: a ring spins under the targeted mob; effects, a custom drawing, hidden behind walls.
        if (runs("Target Ring: a ring spins under the targeted mob; effects, a custom drawing, hidden behind walls.")) {
            server.runCommand("kill @e[type=minecraft:villager]");
            ctx.runOnClient(mc -> { mc.player.setXRot(0f); });
            server.runCommand("execute as @p at @s run summon minecraft:villager ^ ^ ^2.5 {NoAI:1b,Silent:1b,Invulnerable:1b}");
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                mc.player.setXRot(12f); // look at the villager's body
                module("target_ring").setEnabled(true);
            });
            ctx.waitTicks(10);
            long ringsBefore = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.TargetRing.drawn());
            ctx.waitTicks(10);
            String ringAim = ctx.computeOnClient(mc -> String.valueOf(mc.hitResult == null ? null : mc.hitResult.getType()));
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.TargetRing.drawn()) > ringsBefore,
                    "the targeted villager gets a ring (aiming at: " + ringAim + ")");
            ctx.takeScreenshot("cobalmoon-ring-circle");
            ctx.runOnClient(mc -> {
                var tr = module("target_ring");
                tr.setting("shape").fromJson("STAR");
                tr.setting("rainbow").fromJson(true);
                tr.setting("fill").fromJson(true);
                tr.setting("pillars").fromJson(true);
                tr.setting("repetitions").fromJson(2);
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-ring-star-effects");
            ctx.runOnClient(mc -> {
                var tr = module("target_ring");
                tr.setting("placement").fromJson("BODY");
                tr.setting("shape").fromJson("HEXAGRAM");
                tr.setting("rainbow").fromJson(false);
                tr.setting("fill").fromJson(false);
                tr.setting("pillars").fromJson(false);
                tr.setting("repetitions").fromJson(1);
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-ring-body-hexagram");
            ctx.runOnClient(mc -> module("target_ring").setting("shape").fromJson("CIRCLE"));
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-ring-body-circle");
            ctx.runOnClient(mc -> module("target_ring").setting("placement").fromJson("GROUND"));
            ctx.runOnClient(mc -> {
                var tr = dev.cobalmoon.core.modules.TargetRing.module();
                tr.setting("shape").fromJson("CUSTOM");
                tr.setting("rainbow").fromJson(false);
                tr.setting("pillars").fromJson(false);
                tr.setting("repetitions").fromJson(1);
                var ed = tr.editor();
                ed.setTool(dev.cobalmoon.core.targetring.ShapeEditor.Tool.LINE);
                ed.setBrush(2);
                ed.begin(4, 4);
                ed.drag(27, 27);
                ed.end();
                ed.begin(27, 4);
                ed.drag(4, 27);
                ed.end();
                tr.editorChanged();
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-ring-custom");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.VISUAL);
                menu.select(module("target_ring"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-target-ring");
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                double gx = mc.getWindow().getGuiScaledWidth() * 0.82, gy = mc.getWindow().getGuiScaledHeight() * 0.5;
                menu.mouseScrolled(gx, gy, -2.4); // down to the shape editor
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-ring-editor");
            ctx.runOnClient(mc -> Platform.closeScreen());
            // Hitbox: the villager's real box is outlined; with "players only" it is not.
            ctx.runOnClient(mc -> {
                module("target_ring").setEnabled(false);
                module("hitbox").setEnabled(true);
                module("hitbox").setting("thickness").fromJson(3.0);
            });
            ctx.waitTicks(5);
            long boxesBefore = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.Hitbox.drawn());
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.Hitbox.drawn()) > boxesBefore, "the villager's hitbox is outlined");
            ctx.takeScreenshot("cobalmoon-hitbox");
            ctx.runOnClient(mc -> {
                module("hitbox").setting("rainbow").fromJson(true);
                module("hitbox").setting("opacity").fromJson(0.6);
            });
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-hitbox-rainbow");
            ctx.runOnClient(mc -> module("hitbox").setting("targets").fromJson("PLAYERS"));
            ctx.waitTicks(3);
            long playersOnly = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.Hitbox.drawn());
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.Hitbox.drawn()) == playersOnly,
                    "players only: no box for the villager (nor yourself in first person)");
            ctx.runOnClient(mc -> module("hitbox").setting("targets").fromJson("BOTH"));
            // the "legit ESP" options: a see-through fill with the outline, mobs in their own colour, fading with distance
            ctx.runOnClient(mc -> {
                module("hitbox").setting("rainbow").fromJson(false);
                module("hitbox").setting("opacity").fromJson(1.0);
                module("hitbox").setting("style").fromJson("BOTH");
                module("hitbox").setting("separate_mobs").fromJson(true);
                module("hitbox").setting("fade").fromJson(true);
            });
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-hitbox-filled");
            // a line to the villager in view (from the bottom of the screen); none when it is behind you
            ctx.runOnClient(mc -> {
                module("hitbox").setting("tracers").fromJson(true);
                module("hitbox").setting("tracer_origin").fromJson("BOTTOM");
            });
            ctx.waitTicks(3);
            long linesBefore = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.Hitbox.tracersDrawn());
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.Hitbox.tracersDrawn()) > linesBefore, "a line goes to the villager you see");
            ctx.takeScreenshot("cobalmoon-hitbox-lines");
            float yawBefore = ctx.computeOnClient(mc -> mc.player.getYRot());
            ctx.runOnClient(mc -> mc.player.setYRot(yawBefore + 180f));
            ctx.waitTicks(3);
            long behindBefore = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.Hitbox.tracersDrawn());
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.Hitbox.tracersDrawn()) == behindBefore, "behind you: no line");
            ctx.runOnClient(mc -> {
                mc.player.setYRot(yawBefore);
                module("hitbox").setting("tracers").fromJson(false);
            });
            // closer than the villager: nothing is drawn for it
            ctx.runOnClient(mc -> module("hitbox").setting("max_distance").fromJson(8.0));
            double villagerAt = ctx.computeOnClient(mc -> mc.level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                    mc.player.getBoundingBox().inflate(64), e -> net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath().equals("villager")).stream().mapToDouble(v -> v.distanceTo(mc.player)).min().orElse(0));
            if (villagerAt > 8.5) {
                ctx.waitTicks(3);
                long farBefore = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.Hitbox.drawn());
                ctx.waitTicks(5);
                check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.Hitbox.drawn()) == farBefore, "beyond the maximum distance: nothing drawn");
            }
            ctx.runOnClient(mc -> {
                module("hitbox").setting("max_distance").fromJson(64.0);
                module("hitbox").setting("style").fromJson("OUTLINE");
                module("hitbox").setting("separate_mobs").fromJson(false);
                module("hitbox").setting("fade").fromJson(false);
            });
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.VISUAL);
                menu.select(module("hitbox"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-hitbox");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("target_ring").setEnabled(true);
            });
            // a wall between: the crosshair hits the wall, so there is no target and no ring (and none through it)
            var wallPos = ctx.computeOnClient(mc -> mc.player.blockPosition().relative(mc.player.getDirection(), 1).above());
            server.runCommand("fill " + wallPos.getX() + " " + (wallPos.getY() - 1) + " " + wallPos.getZ() + " "
                    + wallPos.getX() + " " + (wallPos.getY() + 1) + " " + wallPos.getZ() + " minecraft:stone");
            ctx.waitTicks(15);
            long behindWall = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.TargetRing.drawn());
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.TargetRing.drawn()) == behindWall, "no ring for a mob behind a wall");
            ctx.takeScreenshot("cobalmoon-ring-wall"); // the hitbox outline is on too: the wall hides it as well
            server.runCommand("fill " + wallPos.getX() + " " + (wallPos.getY() - 1) + " " + wallPos.getZ() + " "
                    + wallPos.getX() + " " + (wallPos.getY() + 1) + " " + wallPos.getZ() + " minecraft:air");
            ctx.runOnClient(mc -> {
                module("target_ring").setEnabled(false);
                module("hitbox").setEnabled(false);
                mc.player.setXRot(0f);
            });
            server.runCommand("kill @e[type=minecraft:villager]");
        }

        // --- Damage Numbers: a pig loses exactly 3 health (the server's /damage) and gets it back with a heal.
        if (runs("Damage Numbers: a pig loses exactly 3 health (the server's /damage) and gets it back with a heal.")) {
            server.runCommand("kill @e[type=minecraft:pig]");
            ctx.runOnClient(mc -> {
                mc.player.setXRot(10f);
                module("damage_numbers").setEnabled(true);
                module("damage_numbers").setting("show_heals").fromJson(true);
                module("damage_numbers").setting("duration").fromJson(3.0);
            });
            server.runCommand("execute as @p at @s run summon minecraft:pig ^ ^ ^3 {NoAI:1b,Silent:1b,Health:10f}");
            ctx.waitTicks(10);
            long numbersBefore = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.DamageNumbers.spawned());
            server.runCommand("damage @e[type=minecraft:pig,limit=1] 3 minecraft:generic");
            ctx.waitTicks(4);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.DamageNumbers.spawned()) > numbersBefore, "a number appears for the damage");
            String shown = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.DamageNumbers.lastShown());
            check("3.0".equals(shown), "the number is the health the client saw go: " + shown);
            ctx.waitTicks(6);
            ctx.takeScreenshot("cobalmoon-damage-number");
            server.runCommand("effect give @e[type=minecraft:pig,limit=1] minecraft:instant_health 1 0");
            ctx.waitTicks(4);
            String healed = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.DamageNumbers.lastShown());
            check(healed.startsWith("+"), "a heal shows with a plus: " + healed);
            ctx.waitTicks(4);
            ctx.takeScreenshot("cobalmoon-heal-number");
            // Target HUD: aiming at the pig shows its card (mobs included by default); "players only" hides it.
            ctx.runOnClient(mc -> {
                // look straight at the pig's body (it is short and at the edge of reach)
                var pig = mc.level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, mc.player.getBoundingBox().inflate(6),
                        e -> net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath().equals("pig")).stream().findFirst().orElse(null);
                if (pig != null) mc.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, pig.getBoundingBox().getCenter());
                module("target_hud").setEnabled(true);
            });
            ctx.waitTicks(8);
            String thudAim = ctx.computeOnClient(mc -> mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult ehr
                    ? ehr.getEntity().getType().toString() : String.valueOf(mc.hitResult == null ? null : mc.hitResult.getType()));
            check(ctx.computeOnClient(mc -> module("target_hud").hudElements().get(0).isVisible()), "Target HUD for the pig (aiming at " + thudAim + ")");
            ctx.takeScreenshot("cobalmoon-target-hud-mob");
            ctx.runOnClient(mc -> module("target_hud").setting("targets").fromJson("PLAYERS"));
            ctx.waitTicks(10);
            check(!ctx.computeOnClient(mc -> module("target_hud").hudElements().get(0).isVisible()), "players only: no card for the pig");
            ctx.runOnClient(mc -> module("target_hud").setting("targets").fromJson("BOTH"));
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.HUD);
                menu.select(module("target_hud"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-target-hud");
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.VISUAL);
                menu.select(module("damage_numbers"));
                module("target_hud").setEnabled(false);
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-damage-numbers");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("damage_numbers").setEnabled(false);
                mc.player.setXRot(0f);
            });
            server.runCommand("kill @e[type=minecraft:pig]");
        }

        // --- Saturation: 0 % turns the world grey, 200 % makes it more vivid; the HUD keeps its colours.
        if (runs("Saturation: 0 % turns the world grey, 200 % makes it more vivid; the HUD keeps its colours.")) {
            ctx.runOnClient(mc -> mc.player.setXRot(0f));
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-saturation-100");
            ctx.runOnClient(mc -> {
                module("saturation").setEnabled(true);
                ((dev.cobalmoon.core.modules.Saturation) module("saturation")).setPercent(0);
            });
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.atmosphere.ColorGrade.active()), "the colour pass runs for the saturation");
            ctx.takeScreenshot("cobalmoon-saturation-0");
            ctx.runOnClient(mc -> ((dev.cobalmoon.core.modules.Saturation) module("saturation")).setPercent(200));
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-saturation-200");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                ((dev.cobalmoon.core.modules.Saturation) module("saturation")).setPercent(40);
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.VISUAL);
                menu.select(module("saturation"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-saturation");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                ((dev.cobalmoon.core.modules.Saturation) module("saturation")).setPercent(100);
                module("saturation").setEnabled(false);
            });
            ctx.waitTicks(3);
            check(!ctx.computeOnClient(mc -> dev.cobalmoon.core.atmosphere.ColorGrade.active()), "off again: no colour pass");
        }

        // --- FreeLook: hold Left Alt, the camera turns, the player does not; release glides back; toggle; screens end it.
        if (runs("FreeLook: hold Left Alt, the camera turns, the player does not; release glides back; toggle; screens end it.")) {
            ctx.runOnClient(mc -> {
                mc.player.setYRot(0f);
                mc.player.setXRot(0f);
                module("freelook").setEnabled(true);
            });
            ctx.waitTicks(2);
            ctx.getInput().holdKey(com.mojang.blaze3d.platform.InputConstants.KEY_LALT);
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.FreeLook.capturing()), "holding Left Alt frees the camera");
            ctx.runOnClient(mc -> dev.cobalmoon.core.modules.FreeLook.turn(900, -150)); // as if the mouse moved
            ctx.waitTicks(3);
            float[] yaws = ctx.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot(),
                    dev.cobalmoon.core.modules.FreeLook.cameraYaw(mc.player.getYRot()), dev.cobalmoon.core.modules.FreeLook.cameraPitch(mc.player.getXRot())});
            check(yaws[0] == 0f && yaws[1] == 0f, "the player did not turn: " + yaws[0] + ", " + yaws[1]);
            check(Math.abs(yaws[2] - 135f) < 0.01f && Math.abs(yaws[3] + 22.5f) < 0.01f, "the camera did: " + yaws[2] + ", " + yaws[3]);
            check(ctx.computeOnClient(mc -> !mc.options.getCameraType().isFirstPerson()), "third person while free");
            ctx.takeScreenshot("cobalmoon-freelook");
            ctx.getInput().releaseKey(com.mojang.blaze3d.platform.InputConstants.KEY_LALT);
            ctx.waitTicks(15); // the glide back takes 0.25 s
            check(ctx.computeOnClient(mc -> !dev.cobalmoon.core.modules.FreeLook.overridesCamera() && mc.options.getCameraType().isFirstPerson()),
                    "released: back to the player's view and first person");
            ctx.runOnClient(mc -> module("freelook").setting("mode").fromJson("TOGGLE"));
            ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_LALT);
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.FreeLook.capturing()), "toggle: one press frees the camera");
            ctx.getInput().pressKey(RIGHT_SHIFT); // a screen opens: it must end at once
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.waitTicks(2);
            check(ctx.computeOnClient(mc -> !dev.cobalmoon.core.modules.FreeLook.overridesCamera()), "opening a screen ends FreeLook");
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MOVEMENT);
                menu.select(module("freelook"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-freelook");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("freelook").setting("mode").fromJson("HOLD");
                module("freelook").setEnabled(false);
            });
        }

        // --- Item Physics: dropped items lie flat (on), stand and bob (off), and tumble while falling.
        if (runs("Item Physics: dropped items lie flat (on), stand and bob (off), and tumble while falling.")) {
            server.runCommand("kill @e[type=minecraft:item]");
            ctx.runOnClient(mc -> { mc.player.setYRot(0f); mc.player.setXRot(55f); });
            for (String drop : new String[]{"^-0.6 ^ ^2 {Item:{id:\"minecraft:diamond_sword\",count:1},PickupDelay:32767}",
                    "^ ^ ^2.4 {Item:{id:\"minecraft:cobblestone\",count:24},PickupDelay:32767}",
                    "^0.6 ^ ^2 {Item:{id:\"minecraft:apple\",count:3},PickupDelay:32767}"}) {
                server.runCommand("execute as @p at @s run summon minecraft:item " + drop);
            }
            ctx.waitTicks(30); // all on the ground
            ctx.takeScreenshot("cobalmoon-items-vanilla");
            ctx.runOnClient(mc -> module("item_physics").setEnabled(true));
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-items-physics");
            ctx.runOnClient(mc -> mc.player.setXRot(10f));
            server.runCommand("execute as @p at @s run summon minecraft:item ^ ^5 ^3 {Item:{id:\"minecraft:golden_sword\",count:1},PickupDelay:32767}");
            ctx.waitTicks(9); // mid-fall
            ctx.takeScreenshot("cobalmoon-items-falling");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.VISUAL);
                menu.select(module("item_physics"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-item-physics");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("item_physics").setEnabled(false);
                mc.player.setXRot(0f);
            });
            server.runCommand("kill @e[type=minecraft:item]");
        }

        // --- Motion Blur: turning fast at 100 % leaves a trail (HUD stays sharp); at 0 % the pass does not run.
        if (runs("Motion Blur: turning fast at 100 % leaves a trail (HUD stays sharp); at 0 % the pass does not run.")) {
            ctx.runOnClient(mc -> {
                mc.player.setXRot(20f);
                module("motion_blur").setEnabled(true);
                ((dev.cobalmoon.core.modules.MotionBlur) module("motion_blur")).setPercent(100);
            });
            for (int i = 0; i < 12; i++) {
                ctx.runOnClient(mc -> mc.player.setYRot(mc.player.getYRot() + 12f));
                ctx.waitTicks(1);
            }
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.MotionBlur.update()), "the blur pass runs at 100 %");
            ctx.takeScreenshot("cobalmoon-motion-blur");
            ctx.runOnClient(mc -> ((dev.cobalmoon.core.modules.MotionBlur) module("motion_blur")).setPercent(0));
            check(!ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.MotionBlur.update()), "at 0 % nothing is processed");
            ctx.runOnClient(mc -> ((dev.cobalmoon.core.modules.MotionBlur) module("motion_blur")).setPercent(35));
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.VISUAL);
                menu.select(module("motion_blur"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-motion-blur");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("motion_blur").setEnabled(false);
                mc.player.setXRot(0f);
            });
        }

        // --- Scoreboard: a real sidebar from the server, drawn by Cobalmoon in vanilla's order and colours.
        if (runs("Scoreboard: a real sidebar from the server, drawn by Cobalmoon in vanilla's order and colours.")) {
            server.runCommand("scoreboard objectives add cbtest dummy {\"text\":\"Cobalmoon\",\"color\":\"gold\",\"bold\":true}");
            server.runCommand("scoreboard objectives setdisplay sidebar cbtest");
            server.runCommand("scoreboard players set Alpha cbtest 5");
            server.runCommand("scoreboard players set Bravo cbtest 12");
            server.runCommand("team add cbred");
            server.runCommand("team modify cbred color red");
            server.runCommand("team join cbred Bravo");
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-scoreboard-vanilla");
            ctx.runOnClient(mc -> module("scoreboard").setEnabled(true));
            ctx.waitTicks(3);
            String rows = ctx.computeOnClient(mc -> {
                var b = dev.cobalmoon.core.modules.ScoreboardModule.read();
                if (b == null) return "none";
                StringBuilder sbt = new StringBuilder();
                for (var r : b.rows()) {
                    for (var run : r.name()) sbt.append(run.text()).append('#').append(Integer.toHexString(run.rgb())).append(' ');
                    for (var run : r.value()) sbt.append(run.text());
                    sbt.append('|');
                }
                return sbt.toString();
            });
            check(rows.startsWith("Bravo#ff5555 12|Alpha#ffffffff 5|"), "server's rows, vanilla order, team colour: " + rows);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.ScoreboardModule.hidesVanilla()
                    && module("scoreboard").hudElements().get(0).isVisible()), "ours replaces vanilla's sidebar");
            ctx.takeScreenshot("cobalmoon-scoreboard");
            ctx.runOnClient(mc -> {
                module("scoreboard").setting("show_numbers").fromJson(false);
                module("scoreboard").setting("custom_accent").fromJson(true);
                module("scoreboard").setting("accent").fromJson("#FF4ADE9B");
            });
            ctx.waitTicks(3);
            ctx.takeScreenshot("cobalmoon-scoreboard-no-numbers");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.HUD);
                menu.select(module("scoreboard"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-scoreboard");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("scoreboard").setting("show_numbers").fromJson(true);
                module("scoreboard").setting("custom_accent").fromJson(false);
                module("scoreboard").setEnabled(false);
            });
            server.runCommand("scoreboard objectives remove cbtest");
            server.runCommand("team remove cbred");
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.ScoreboardModule.read() == null), "no sidebar: nothing to show");
        }

        // --- Profiles: Default and the 20 modes exist, templates name only real modules and settings, a mode is
        // applied without touching Default, unsaved changes show, and the page draws with a mode selected.
        if (runs("Profiles: Default and the 20 modes exist, templates name only real modules and settings, a mode is applied without touching Default, unsaved changes show, and the page draws with a mode selected.")) {
            String[] keep = new String[1];
            ctx.runOnClient(mc -> {
                var cfgs = dev.cobalmoon.core.CobalmoonClient.configs();
                try {
                    keep[0] = cfgs.create("Game test").id(); // the live state before this test, to put back
                    check(cfgs.builtins().size() == 21, "Default and 20 modes: " + cfgs.builtins().size());
                    for (var tpl : dev.cobalmoon.core.configs.ProfileTemplates.ALL) {
                        for (var d : tpl.diff().entrySet()) {
                            var m = module(d.getKey());
                            if (d.getValue().get("settings") instanceof java.util.Map<?, ?> st) {
                                for (Object k : st.keySet()) check(m.setting(String.valueOf(k)) != null, tpl.id() + ": no setting " + d.getKey() + "." + k);
                            }
                        }
                        check(!tpl.diff().isEmpty(), tpl.id() + " changes something");
                    }
                    boolean defaultArmor = (Boolean) ((java.util.Map<?, ?>) cfgs.find("default").modules().get("armor")).get("enabled");
                    cfgs.apply("mode-nodebuff");
                    check(module("armor").isEnabled() && module("potions").isEnabled() && module("pvp_items").isEnabled(), "NoDebuff turns on its HUD");
                    check("POTION".equals(module("pvp_items").setting("kit").toJson()), "NoDebuff counts potions: " + module("pvp_items").setting("kit").toJson());
                    check(!cfgs.hasChangesNow(), "nothing unsaved right after switching");
                    module("fps").setEnabled(!module("fps").isEnabled());
                    check(cfgs.hasChangesNow(), "a change shows as unsaved");
                    cfgs.apply("mode-nodebuff");
                    check(cfgs.changedModules().isEmpty(), "reloaded: back to the profile, but differs in " + cfgs.changedModules());
                    check(((java.util.Map<?, ?>) cfgs.find("default").modules().get("armor")).get("enabled").equals(defaultArmor), "Default untouched");
                    check(keep[0].equals(cfgs.previousId()), "previous profile remembered");
                    var preview = cfgs.preview(cfgs.export("mode-nodebuff"));
                    check(!preview.modules().isEmpty() && !preview.otherVersion(), "its own code previews cleanly");
                    var file = cfgs.exportFile("mode-nodebuff");
                    check(cfgs.previewFile(file).modules().size() == preview.modules().size(), "its own file previews cleanly");
                    java.nio.file.Files.deleteIfExists(file);
                } catch (Exception ex) {
                    throw new AssertionError(ex);
                }
            });
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.CONFIGS);
                menu.selectProfile("mode-nodebuff");
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-profiles");
            ctx.runOnClient(mc -> Platform.closeScreen());
            ctx.runOnClient(mc -> {
                try {
                    dev.cobalmoon.core.CobalmoonClient.configs().apply(keep[0]);
                } catch (java.io.IOException ex) {
                    throw new AssertionError(ex);
                }
            });
        }

        // --- Crit Sounds: a real crit (attacking while falling) plays the sound; a normal hit on the ground does not.
        if (runs("Crit Sounds: a real crit (attacking while falling) plays the sound; a normal hit on the ground does not.")) {
            server.runCommand("item replace entity @a weapon.mainhand with minecraft:diamond_sword");
            server.runCommand("execute as @p at @s run summon minecraft:iron_golem ^ ^ ^2.2 {NoAI:1b,Silent:1b}");
            ctx.runOnClient(mc -> module("crit_sounds").setEnabled(true));
            ctx.waitTicks(25); // a full attack charge
            java.util.function.Consumer<net.minecraft.client.Minecraft> aimAndHit = mc -> {
                var golem = mc.level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, mc.player.getBoundingBox().inflate(5),
                        e -> net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath().equals("iron_golem")).stream().findFirst().orElse(null);
                if (golem == null) return;
                mc.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, golem.getBoundingBox().getCenter());
                CRIT_STATE[0] = "atAttack: ground=" + mc.player.onGround() + " dy=" + mc.player.getDeltaMovement().y + " fall=" + mc.player.fallDistance
                        + " strength=" + mc.player.getAttackStrengthScale(0.5f) + " sprint=" + mc.player.isSprinting() + " dist=" + mc.player.distanceTo(golem);
                mc.gameMode.attack(mc.player, golem);
            };
            long beforeNormal = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.CritSounds.played());
            ctx.runOnClient(aimAndHit::accept); // on the ground: a normal hit
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.CritSounds.played()) == beforeNormal, "a normal hit plays nothing");
            ctx.waitTicks(25);
            ctx.runOnClient(mc -> { mc.player.setSprinting(false); mc.player.jumpFromGround(); });
            ctx.waitFor(mc -> mc.player.getDeltaMovement().y < -0.2 && !mc.player.onGround(), 40); // well into the fall (not its first tick)
            long beforeCrit = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.CritSounds.played());
            ctx.runOnClient(aimAndHit::accept);
            ctx.waitTicks(10);
            String critDiag = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.CritSounds.diagnostics()
                    + " fall=" + mc.player.fallDistance + " ground=" + mc.player.onGround() + " strength=" + mc.player.getAttackStrengthScale(0f));
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.CritSounds.played()) > beforeCrit, "a confirmed crit plays the sound: " + critDiag + " " + CRIT_STATE[0]);
            ctx.takeScreenshot("cobalmoon-crit");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.COMBAT);
                menu.select(module("crit_sounds"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-crit-sounds");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("crit_sounds").setEnabled(false);
                mc.player.setXRot(0f);
            });
            server.runCommand("kill @e[type=minecraft:iron_golem]");
        }

        // --- Performance: far mobs, armour stands and extra particles are not drawn; no rain on screen; off = as before.
        if (runs("Performance: far mobs, armour stands and extra particles are not drawn; no rain on screen; off = as before.")) {
            server.runCommand("execute as @p at @s run summon minecraft:pig ^ ^ ^20 {NoAI:1b,Silent:1b}");
            server.runCommand("execute as @p at @s run summon minecraft:armor_stand ^1 ^ ^3");
            server.runCommand("weather rain");
            ctx.runOnClient(mc -> {
                mc.player.setXRot(0f);
                var pf = module("performance");
                pf.setEnabled(true);
                pf.setting("entity_distance").fromJson(8);
                pf.setting("hide_armor_stands").fromJson(true);
                pf.setting("no_weather").fromJson(true);
                pf.setting("max_particles").fromJson(250);
            });
            ctx.waitTicks(20);
            long[] before = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.Performance.skipped());
            server.runCommand("execute as @p at @s run particle minecraft:flame ^ ^1 ^3 1 1 1 0 2000 force");
            ctx.waitTicks(10);
            long[] after = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.Performance.skipped());
            check(after[0] > before[0], "the far pig and the armour stand are not drawn");
            check(after[2] > before[2], "particles over the cap are not added");
            check(ctx.computeOnClient(mc -> mc.level.getRainLevel(1f)) == 0f, "no rain on screen while it rains on the server");
            check(ctx.computeOnClient(mc -> mc.level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand.class,
                    mc.player.getBoundingBox().inflate(6)).size()) == 1, "the armour stand is still in the world");
            ctx.takeScreenshot("cobalmoon-performance");
            ctx.runOnClient(mc -> module("performance").setEnabled(false));
            ctx.waitTicks(40);
            check(ctx.computeOnClient(mc -> mc.level.getRainLevel(1f)) > 0f, "off: the rain is back");
            ctx.takeScreenshot("cobalmoon-performance-off");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.VISUAL);
                menu.select(module("performance"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-performance");
            ctx.runOnClient(mc -> Platform.closeScreen());
            // profiles may set the game's video options only when allowed; undo puts yours back
            int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
            ctx.runOnClient(mc -> {
                var pf = (dev.cobalmoon.core.modules.Performance) module("performance");
                pf.setEnabled(true);
                pf.chooseProfile(dev.cobalmoon.core.modules.Performance.Profile.BALANCED);
                pf.chooseProfile(dev.cobalmoon.core.modules.Performance.Profile.QUALITY);
            });
            check(ctx.computeOnClient(mc -> mc.options.renderDistance().get()) == renderBefore, "not allowed: the video options stay yours");
            ctx.runOnClient(mc -> {
                var pf = (dev.cobalmoon.core.modules.Performance) module("performance");
                pf.chooseProfile(dev.cobalmoon.core.modules.Performance.Profile.CUSTOM); // Custom never touches video
                pf.setAppliesVideo(true);
                pf.chooseProfile(dev.cobalmoon.core.modules.Performance.Profile.MAX_FPS);
            });
            check(ctx.computeOnClient(mc -> mc.options.renderDistance().get() == 8
                    && mc.options.cloudStatus().get() == net.minecraft.client.CloudStatus.OFF), "allowed: Max FPS sets the video options");
            ctx.runOnClient(mc -> ((dev.cobalmoon.core.modules.Performance) module("performance")).undo());
            check(ctx.computeOnClient(mc -> mc.options.renderDistance().get()) == renderBefore, "undo brings your video options back");
            // a real frame measurement
            ctx.runOnClient(mc -> {
                var pf = (dev.cobalmoon.core.modules.Performance) module("performance");
                pf.setAppliesVideo(false);
                pf.clearResults();
                pf.startMeasure("test", 1.0);
            });
            ctx.waitTicks(40);
            // Dynamic FPS (compat run) slows or stops drawing while the window is not focused, as in tests: no frames to count
            if (!FabricLoader.getInstance().isModLoaded("dynamic_fps")) check(ctx.computeOnClient(mc -> {
                var r = ((dev.cobalmoon.core.modules.Performance) module("performance")).results();
                return !r.isEmpty() && r.get(0).frames() > 5 && r.get(0).avgFps() > 0 && r.get(0).onePercentLowFps() <= r.get(0).avgFps();
            }), "the measurement counts real frames");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.VISUAL);
                menu.select(module("performance"));
                menu.openSetting(new dev.cobalmoon.core.editor.SettingSearch.Entry(module("performance"),
                        module("performance").setting("apply_video"), "", ""));
            });
            ctx.waitTicks(12);
            ctx.takeScreenshot("cobalmoon-menu-performance-measure");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                var pf = (dev.cobalmoon.core.modules.Performance) module("performance");
                pf.chooseProfile(dev.cobalmoon.core.modules.Performance.Profile.BALANCED);
                pf.setEnabled(false);
            });
            server.runCommand("weather clear");
            server.runCommand("kill @e[type=minecraft:pig]");
            server.runCommand("kill @e[type=minecraft:armor_stand]");
        }

        // --- Larp Mode: FPS, CPS and Ping show simulated numbers; the scoreboard gets decorations over the real data.
        if (runs("Larp Mode: FPS, CPS and Ping show simulated numbers; the scoreboard gets decorations over the real data.")) {
            server.runCommand("scoreboard objectives add cblarp dummy {\"text\":\"Cobalmoon\",\"color\":\"aqua\"}");
            server.runCommand("scoreboard objectives setdisplay sidebar cblarp");
            server.runCommand("scoreboard players set Kills cblarp 7");
            ctx.runOnClient(mc -> {
                for (String id : java.util.List.of("fps", "cps", "ping", "scoreboard")) module(id).setEnabled(true);
                module("fps").setting("larp").fromJson(true);
                module("fps").setting("larp_kind").fromJson("FIXED");
                module("fps").setting("larp_fixed").fromJson(1337);
                module("cps").setting("larp").fromJson(true);
                module("ping").setting("larp").fromJson(true);
                module("ping").setting("larp_format").fromJson("~{value}");
                var sb = module("scoreboard");
                sb.setting("larp").fromJson(true);
                sb.setting("larp_header").fromJson("&bplay.cobalmoon");
                sb.setting("larp_footer").fromJson("cobalmoon.dev");
                sb.setting("larp_separators").fromJson(true);
                sb.setting("larp_dots").fromJson(true);
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-larp");
            check(ctx.computeOnClient(mc -> mc.getFps() != 1337), "the real frame rate is untouched");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                module("target_hud").setEnabled(true);
                module("target_hud").setting("larp").fromJson(true);
                module("target_hud").setting("sample_name").fromJson("Rival_01");
                module("target_hud").setting("sample_health").fromJson(7.5);
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.HUD);
                menu.select(module("target_hud"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-larp-target-hud");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                for (String id : java.util.List.of("fps", "cps", "ping", "scoreboard", "target_hud")) module(id).setting("larp").fromJson(false);
                for (String id : java.util.List.of("cps", "ping", "scoreboard", "target_hud")) module(id).setEnabled(false);
            });
            server.runCommand("scoreboard objectives remove cblarp");
        }

        // --- Chat Macros: one press = one activation, fill opens the chat, send uses the normal chat, never in screens.
        if (runs("Chat Macros: one press = one activation, fill opens the chat, send uses the normal chat, never in screens.")) {
            int keyG = com.mojang.blaze3d.platform.InputConstants.KEY_G, keyJ = com.mojang.blaze3d.platform.InputConstants.KEY_J;
            List<String> heard = new java.util.concurrent.CopyOnWriteArrayList<>();
            ctx.runOnClient(mc -> {
                Cobalmoon.api().events().subscribe(dev.cobalmoon.api.event.Events.ChatMessage.class, e -> heard.add(e.text()));
                var cm = (dev.cobalmoon.core.modules.ChatMacros) module("chat_macros");
                cm.setEnabled(true);
                cm.setting("history").fromJson(true);
                cm.setting("cooldown").fromJson(3.0);
                var fill = cm.create("Macro").withName("GG").withText("gg wp").withKey(Platform.keyboardKey(keyG).getName());
                cm.update(fill);
                var send = cm.create("Macro").withName("Hola").withText("cobalmoon macro test").withKey(Platform.keyboardKey(keyJ).getName())
                        .withMode(dev.cobalmoon.core.modules.ChatMacros.Mode.SEND);
                cm.update(send);
                cm.update(cm.create("Macro").withName("Login").withText("/login secreto"));
            });
            // Fill chat: the chat opens with the text, nothing is sent.
            ctx.getInput().pressKey(keyG);
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> Platform.screen() instanceof net.minecraft.client.gui.screens.ChatScreen), "fill mode opens the chat");
            ctx.takeScreenshot("cobalmoon-macro-fill");
            check(heard.stream().noneMatch(t -> t.contains("gg wp")), "fill mode sends nothing by itself");
            ctx.runOnClient(mc -> Platform.closeScreen());
            ctx.waitTicks(70); // past the cooldown
            // Send on press, held for a second: exactly one message.
            ctx.getInput().holdKey(keyJ);
            ctx.waitTicks(20);
            ctx.getInput().releaseKey(keyJ);
            ctx.waitTicks(10);
            check(heard.stream().filter(t -> t.contains("cobalmoon macro test")).count() == 1, "holding the key sends once: " + heard);
            // Again at once: blocked by the minimum time.
            ctx.getInput().pressKey(keyJ);
            ctx.waitTicks(10);
            check(heard.stream().filter(t -> t.contains("cobalmoon macro test")).count() == 1, "the minimum time blocks a second send");
            // With a screen open nothing happens.
            ctx.waitTicks(70);
            ctx.runOnClient(mc -> Platform.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
            ctx.waitTicks(2);
            ctx.getInput().pressKey(keyJ);
            ctx.waitTicks(10);
            check(heard.stream().filter(t -> t.contains("cobalmoon macro test")).count() == 1, "no macro while a screen is open");
            ctx.runOnClient(mc -> Platform.closeScreen());
            check(ctx.computeOnClient(mc -> ((dev.cobalmoon.core.modules.ChatMacros) module("chat_macros")).history().size()) == 2, "history has the two activations");
            check(ctx.computeOnClient(mc -> {
                String code = dev.cobalmoon.core.share.ConfigShare.encode(dev.cobalmoon.core.share.ConfigShare.collect(java.util.List.of(module("chat_macros")), dev.cobalmoon.core.share.ConfigShare.Scope.ALL, java.util.Set.of()));
                String json = new com.google.gson.Gson().toJson(dev.cobalmoon.core.share.ConfigShare.decode(code));
                return json.contains("gg wp") && !json.contains("secreto");
            }), "share codes keep macros but never the login one");
            // HUD list and the editor panel.
            ctx.runOnClient(mc -> module("chat_macros").setting("show_list").fromJson(true));
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-macro-list");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("chat_macros"));
                menu.editMacro(((dev.cobalmoon.core.modules.ChatMacros) module("chat_macros")).macros().get(1).id());
            });
            ctx.waitTicks(4);
            ctx.runOnClient(mc -> Platform.currentEditor().menu().mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.86, mc.getWindow().getGuiScaledHeight() * 0.5, -3));
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-chat-macros");
            ctx.runOnClient(mc -> Platform.currentEditor().menu().mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.86, mc.getWindow().getGuiScaledHeight() * 0.5, -3));
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-chat-macros-2");
            ctx.runOnClient(mc -> Platform.currentEditor().menu().mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.86, mc.getWindow().getGuiScaledHeight() * 0.5, -3));
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-chat-macros-3");
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                var cm = (dev.cobalmoon.core.modules.ChatMacros) module("chat_macros");
                var g = cm.macros().get(0);
                cm.update(g.withKey(Platform.keyboardKey(com.mojang.blaze3d.platform.InputConstants.KEY_Q).getName()).withText(""));
                menu.editMacro(g.id());
                menu.mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.86, mc.getWindow().getGuiScaledHeight() * 0.5, 30);
                menu.mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.86, mc.getWindow().getGuiScaledHeight() * 0.5, -4);
            });
            ctx.waitTicks(12);
            ctx.takeScreenshot("cobalmoon-menu-chat-macros-conflict");
            check(ctx.computeOnClient(mc -> {
                String q = Platform.keyboardKey(com.mojang.blaze3d.platform.InputConstants.KEY_Q).getName();
                String t = Platform.keyboardKey(com.mojang.blaze3d.platform.InputConstants.KEY_T).getName();
                return !dev.cobalmoon.core.modules.ChatMacros.gameConflicts(q).names().isEmpty()
                        && dev.cobalmoon.core.modules.ChatMacros.gameConflicts(t).chatKey();
            }), "conflicts with Minecraft keys are found (Q drops, T opens the chat)");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                var cm = (dev.cobalmoon.core.modules.ChatMacros) module("chat_macros");
                cm.setting("macros").reset();
                cm.setting("history").fromJson(false);
                cm.setting("show_list").fromJson(false);
                cm.setEnabled(false);
            });
        }

        // --- Firework Fixed: gliding with a rocket in front of a block, with and without the module.
        if (runs("Firework Fixed: gliding with a rocket in front of a block, with and without the module.")) {
            server.runCommand("gamemode survival @a");
            server.runCommand("effect give @a minecraft:resistance 60 4 true");
            server.runCommand("effect give @a minecraft:slow_falling 60 0 true");
            server.runCommand("item replace entity @a armor.chest with minecraft:elytra");
            server.runCommand("item replace entity @a weapon.offhand with minecraft:air");
            // one attempt: up in the air, a block 3 blocks ahead at eye height, glide, right click; returns {rockets used, chest screen open}
            int[] base = ctx.computeOnClient(mc -> new int[]{mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ()});
            String high = base[0] + " " + (base[1] + 40) + " " + base[2];
            java.util.function.Function<String, boolean[]> attempt = block -> {
                server.runCommand("item replace entity @a armor.chest with minecraft:elytra");
                server.runCommand("item replace entity @a weapon.mainhand with minecraft:firework_rocket 16");
                server.runCommand("tp @p " + high + " 0 0");
                ctx.waitTicks(4);
                ctx.getInput().holdKey(o -> o.keyJump);
                ctx.waitTicks(2);
                ctx.getInput().releaseKey(o -> o.keyJump);
                ctx.waitTicks(3);
                check(ctx.computeOnClient(mc -> mc.player.isFallFlying()), "the player glides with the elytra");
                String at = ctx.computeOnClient(mc -> {
                    var eye = mc.player.getEyePosition().add(mc.player.getLookAngle().scale(3.2));
                    return (int) Math.floor(eye.x) + " " + (int) Math.floor(eye.y) + " " + (int) Math.floor(eye.z);
                });
                server.runCommand("setblock " + at + " " + block);
                ctx.waitFor(mc -> mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult b
                        && b.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK && !mc.level.getBlockState(b.getBlockPos()).isAir(), 20);
                int rocketsBefore = ctx.computeOnClient(mc -> mc.player.getMainHandItem().getCount());
                String aim = ctx.computeOnClient(mc -> mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult b
                        ? mc.level.getBlockState(b.getBlockPos()).toString() : String.valueOf(mc.hitResult == null ? null : mc.hitResult.getType()));
                System.out.println("[firework test] " + block + " aim=" + aim);
                ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT);
                ctx.waitTicks(6);
                boolean used = ctx.computeOnClient(mc -> mc.player.getMainHandItem().getCount()) < rocketsBefore;
                boolean chest = ctx.computeOnClient(mc -> Platform.screen() instanceof net.minecraft.client.gui.screens.inventory.ContainerScreen);
                System.out.println("[firework test] " + block + " used=" + used + " screen=" + ctx.computeOnClient(mc -> String.valueOf(Platform.screen())));
                ctx.runOnClient(mc -> Platform.closeScreen());
                server.runCommand("execute as @p at @s run fill ~-6 ~-6 ~-6 ~6 ~6 ~8 minecraft:air");
                // stop gliding and let the rocket burn out before the next attempt
                server.runCommand("item replace entity @a armor.chest with minecraft:air");
                server.runCommand("kill @e[type=minecraft:firework_rocket]");
                server.runCommand("tp @p " + high + " 0 0");
                ctx.waitTicks(30);
                return new boolean[]{used, chest};
            };
            ctx.runOnClient(mc -> module("firework_fixed").setEnabled(false));
            boolean[] plain = attempt.apply("minecraft:stone");
            check(plain[0] && !plain[1], "vanilla already boosts in front of a plain block");
            boolean[] vanillaChest = attempt.apply("minecraft:chest");
            check(!vanillaChest[0] && vanillaChest[1], "vanilla opens the chest instead of boosting");
            ctx.runOnClient(mc -> module("firework_fixed").setEnabled(true));
            boolean[] fixed = attempt.apply("minecraft:chest");
            check(fixed[0] && !fixed[1], "with Firework Fixed the rocket boosts and the chest stays closed");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("firework_fixed"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-firework-fixed");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("firework_fixed").setEnabled(false);
            });
            server.runCommand("effect clear @a minecraft:slow_falling");
            server.runCommand("item replace entity @a armor.chest with minecraft:air");
            server.runCommand("item replace entity @a weapon.mainhand with minecraft:diamond_sword");
            server.runCommand("tp @p " + base[0] + " " + base[1] + " " + base[2]);
            ctx.waitTicks(20);
        }

        // --- Mouse Tweaks: real mouse input in the survival inventory (wheel: hotbar <-> main inventory).
        if (runs("Mouse Tweaks: real mouse input in the survival inventory (wheel: hotbar <-> main inventory).")) {
            server.runCommand("gamemode survival @a");
            server.runCommand("clear @a");
            ctx.runOnClient(mc -> {
                var mt = (dev.cobalmoon.core.modules.MouseTweaks) module("mouse_tweaks");
                mt.setEnabled(true);
                for (String k : java.util.List.of("rmb", "lmb_item", "lmb_empty", "wheel")) mt.setting(k).fromJson(true);
            });
            server.runCommand("item replace entity @a hotbar.0 with minecraft:cobblestone 10");
            server.runCommand("item replace entity @a inventory.0 with minecraft:oak_planks 5");
            server.runCommand("item replace entity @a inventory.1 with minecraft:oak_planks 6");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> Platform.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
            ctx.waitTicks(5);
            // cursor position (window pixels) of an inventory index: 0-8 hotbar, 9-35 main
            java.util.function.IntFunction<double[]> at = k -> ctx.computeOnClient(mc -> {
                var scr = (net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) Platform.screen();
                int left, top;
                try {
                    var lf = net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class.getDeclaredField("leftPos");
                    var tf = net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class.getDeclaredField("topPos");
                    lf.setAccessible(true);
                    tf.setAccessible(true);
                    left = lf.getInt(scr);
                    top = tf.getInt(scr);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
                var slot = scr.getMenu().slots.stream().filter(x -> x.container instanceof net.minecraft.world.entity.player.Inventory
                        && x.getContainerSlot() == k).findFirst().orElseThrow();
                double g = mc.getWindow().getGuiScale();
                return new double[]{(left + slot.x + 8) * g, (top + slot.y + 8) * g};
            });
            java.util.function.IntFunction<Integer> count = k -> ctx.computeOnClient(mc -> mc.player.getInventory().getItem(k).getCount());
            java.util.function.Consumer<Integer> point = k -> {
                double[] xy = at.apply(k);
                ctx.getInput().setCursorPos(xy[0], xy[1]);
                ctx.waitTicks(1);
            };
            // Wheel: down sends one item from the hotbar to the last free main slot, three steps at once send three.
            point.accept(0);
            ctx.getInput().scroll(-1);
            ctx.waitTicks(2);
            check(count.apply(0) == 9 && count.apply(35) == 1, "a wheel step down sends one item: " + count.apply(0) + "/" + count.apply(35));
            ctx.getInput().scroll(-3);
            ctx.waitTicks(2);
            check(count.apply(0) == 6 && count.apply(35) == 4, "three steps send three: " + count.apply(0) + "/" + count.apply(35));
            point.accept(35);
            ctx.getInput().scroll(1);
            ctx.waitTicks(2);
            check(count.apply(35) == 5 && count.apply(0) == 5, "a wheel step up brings one back: " + count.apply(0) + "/" + count.apply(35));
            // LMB with an empty cursor: pick up the planks and drag over the other stack to gather it.
            point.accept(9);
            ctx.getInput().holdMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
            ctx.waitTicks(2);
            point.accept(10);
            ctx.waitTicks(2);
            int gathered = ctx.computeOnClient(mc -> mc.player.containerMenu.getCarried().getCount());
            ctx.getInput().releaseMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
            check(gathered == 11 && count.apply(10) == 0, "dragging gathers the same item into the cursor: " + gathered);
            // RMB: with the 11 planks on the cursor, each slot passed gets one at once.
            point.accept(20);
            ctx.getInput().holdMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.waitTicks(2);
            point.accept(21);
            point.accept(22);
            ctx.waitTicks(2);
            boolean instant = count.apply(20) == 1 && count.apply(21) == 1 && count.apply(22) == 1;
            ctx.getInput().releaseMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.waitTicks(2);
            check(instant && ctx.computeOnClient(mc -> mc.player.containerMenu.getCarried().getCount()) == 8, "right drag places one per slot at once");
            ctx.takeScreenshot("cobalmoon-mouse-tweaks-inventory");
            // put the cursor down, then Shift + drag with an empty cursor moves each slot passed to the hotbar
            point.accept(30);
            ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
            ctx.waitTicks(2);
            ctx.getInput().holdKey(com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT);
            point.accept(20);
            ctx.getInput().holdMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
            ctx.waitTicks(2);
            point.accept(21);
            point.accept(22);
            ctx.getInput().releaseMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
            ctx.getInput().releaseKey(com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT);
            ctx.waitTicks(3);
            check(count.apply(20) == 0 && count.apply(21) == 0 && count.apply(22) == 0, "Shift + drag moves every slot passed");
            // Off: the wheel does nothing (vanilla).
            ctx.runOnClient(mc -> module("mouse_tweaks").setEnabled(false));
            point.accept(0);
            ctx.getInput().scroll(-1);
            ctx.waitTicks(2);
            check(count.apply(0) == 5, "with the module off the wheel moves nothing");
            ctx.runOnClient(mc -> Platform.closeScreen());
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("mouse_tweaks"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-mouse-tweaks");
            ctx.runOnClient(mc -> Platform.currentEditor().menu().mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.86, mc.getWindow().getGuiScaledHeight() * 0.5, -4));
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-mouse-tweaks-2");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                var mt = module("mouse_tweaks");
                for (var st : mt.settings()) st.reset();
            });
            server.runCommand("clear @a");
            server.runCommand("item replace entity @a weapon.mainhand with minecraft:diamond_sword");
        }

        // --- Visual Ratio: the 3D projection is stretched by exactly window aspect / chosen ratio; y stays the same.
        if (runs("Visual Ratio: the 3D projection is stretched by exactly window aspect / chosen ratio; y stays the same.")) {
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 0 0");
            server.runCommand("execute as @p at @s run summon minecraft:armor_stand ~ ~ ~4 {NoGravity:1b,ShowArms:1b,Tags:[\"cbratio\"]}");
            ctx.waitTicks(10);
            // a point one block right and one up of the view centre, 5 blocks ahead, projected by the game itself
            java.util.function.Supplier<double[]> project = () -> ctx.computeOnClient(mc -> {
                var eye = mc.player.getEyePosition();
                var fwd = mc.player.getViewVector(1f);
                var right = fwd.cross(new net.minecraft.world.phys.Vec3(0, 1, 0)).normalize();
                var p = mc.gameRenderer.projectPointToScreen(eye.add(fwd.scale(5)).add(right).add(0, 1, 0));
                return new double[]{p.x, p.y};
            });
            ctx.runOnClient(mc -> module("visual_ratio").setEnabled(false));
            ctx.waitTicks(3);
            double[] off = project.get();
            ctx.takeScreenshot("cobalmoon-ratio-off");
            ctx.runOnClient(mc -> {
                module("visual_ratio").setting("ratio").fromJson(4.0 / 3.0);
                module("visual_ratio").setEnabled(true);
            });
            ctx.waitTicks(3);
            double[] on = project.get();
            ctx.takeScreenshot("cobalmoon-ratio-4-3");
            double expected = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.VisualRatio.windowAspect()) / (4.0 / 3.0);
            System.out.println("[ratio test] off=" + off[0] + "," + off[1] + " on=" + on[0] + "," + on[1] + " expected x" + expected);
            check(Math.abs(Math.abs(on[0] / off[0]) - expected) < 0.02 * expected, "the world is stretched horizontally by window/ratio");
            check(Math.abs(on[1] - off[1]) < 1e-3 * Math.max(1, Math.abs(off[1])), "vertical positions do not change");
            ctx.runOnClient(mc -> module("visual_ratio").setting("ratio").fromJson(2.2));
            ctx.waitTicks(3);
            check(Math.abs(project.get()[0]) < Math.abs(off[0]), "a wider ratio than the window makes it narrower");
            ctx.takeScreenshot("cobalmoon-ratio-narrow");
            ctx.runOnClient(mc -> module("visual_ratio").setting("ratio").fromJson(4.0 / 3.0));
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("visual_ratio"));
            });
            ctx.waitTicks(8);
            ctx.runOnClient(mc -> Platform.currentEditor().menu().mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.86, mc.getWindow().getGuiScaledHeight() * 0.5, -2));
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-visual-ratio");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("visual_ratio").setEnabled(false);
                module("visual_ratio").setting("ratio").reset();
            });
            server.runCommand("kill @e[tag=cbratio]");
        }

        // --- Gamma Utils: at night the picture gets brighter with 1500%, G switches values, Minecraft's option is untouched.
        if (runs("Gamma Utils: at night the picture gets brighter with 1500%, G switches values, Minecraft's option is untouched.")) {
            server.runCommand("time set midnight");
            server.runCommand("weather clear");
            server.runCommand("effect clear @a minecraft:night_vision");
            float[] look = ctx.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ ~ 60");
            ctx.waitTicks(20);
            double optionBefore = ctx.computeOnClient(mc -> mc.options.gamma().get());
            java.util.function.Function<String, Double> luma = name -> {
                java.nio.file.Path shot = ctx.takeScreenshot(name);
                try {
                    var img = javax.imageio.ImageIO.read(shot.toFile());
                    long sum = 0;
                    int n = 0;
                    for (int y = 0; y < img.getHeight(); y += 4) {
                        for (int x = 0; x < img.getWidth(); x += 4) {
                            int rgb = img.getRGB(x, y);
                            sum += ((rgb >> 16) & 255) * 299 + ((rgb >> 8) & 255) * 587 + (rgb & 255) * 114;
                            n++;
                        }
                    }
                    return sum / (n * 1000.0);
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
            };
            ctx.runOnClient(mc -> module("gamma_utils").setEnabled(false));
            ctx.waitTicks(5);
            double off = luma.apply("cobalmoon-gamma-off");
            ctx.runOnClient(mc -> {
                module("gamma_utils").setting("message").fromJson(true);
                module("gamma_utils").setEnabled(true);
                ((dev.cobalmoon.core.modules.GammaUtils) module("gamma_utils")).toggleKey()
                        .setKey(Platform.keyboardKey(com.mojang.blaze3d.platform.InputConstants.KEY_G));
                net.minecraft.client.KeyMapping.resetMapping();
            });
            ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_G);
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> ((dev.cobalmoon.core.modules.GammaUtils) module("gamma_utils")).toggled()), "G switches to the alternate value");
            double bright = luma.apply("cobalmoon-gamma-1500");
            ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_G);
            ctx.waitTicks(5);
            double back = luma.apply("cobalmoon-gamma-100");
            ctx.runOnClient(mc -> module("gamma_utils").setEnabled(false));
            ctx.waitTicks(5);
            double offAgain = luma.apply("cobalmoon-gamma-off-again");
            System.out.println("[gamma test] off=" + off + " 1500=" + bright + " 100=" + back + " offAgain=" + offAgain);
            check(bright > off * 1.5 + 5, "1500% makes the night clearly brighter");
            check(back < bright, "switching back lowers it again");
            check(Math.abs(offAgain - off) < 3, "turning the module off brings Minecraft's brightness back");
            check(ctx.computeOnClient(mc -> mc.options.gamma().get()) == optionBefore, "Minecraft's saved brightness option never changes");
            server.runCommand("time set day");
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ " + look[0] + " " + look[1]);
            ctx.waitTicks(5);
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                module("gamma_utils").setEnabled(true);
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("gamma_utils"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-gamma");
            ctx.runOnClient(mc -> Platform.currentEditor().menu().mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.86, mc.getWindow().getGuiScaledHeight() * 0.5, -4));
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-gamma-2");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                var g = module("gamma_utils");
                g.setEnabled(false);
                for (var st : g.settings()) st.reset();
                ((dev.cobalmoon.core.modules.GammaUtils) g).toggleKey().setKey(com.mojang.blaze3d.platform.InputConstants.UNKNOWN);
                net.minecraft.client.KeyMapping.resetMapping();
            });
        }

        // --- Shulkerbox Tooltips: the preview reads the item's own container data, never changes it, and says when there is none.
        if (runs("Shulkerbox Tooltips: the preview reads the item's own container data, never changes it, and says when there is none.")) {
            server.runCommand("gamemode survival @a");
            server.runCommand("clear @a");
            server.runCommand("item replace entity @a hotbar.0 with minecraft:shulker_box[minecraft:container=[{slot:0,item:{id:\"minecraft:diamond\",count:5}},{slot:4,item:{id:\"minecraft:ender_pearl\",count:16}},{slot:26,item:{id:\"minecraft:diamond\",count:3}}]]");
            server.runCommand("item replace entity @a hotbar.1 with minecraft:blue_shulker_box");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> module("shulker_tooltips").setEnabled(true));
            var boxBefore = ctx.computeOnClient(mc -> mc.player.getInventory().getItem(0).copy());
            check(ctx.computeOnClient(mc -> {
                var p = (dev.cobalmoon.core.modules.ShulkerTooltips.Preview) dev.cobalmoon.core.modules.ShulkerTooltips
                        .preview(mc.player.getInventory().getItem(0)).orElseThrow();
                return p.grid() && p.cells().size() == 27 && p.cells().get(0).is(net.minecraft.world.item.Items.DIAMOND)
                        && p.cells().get(4).getCount() == 16 && p.cells().get(26).getCount() == 3 && p.cells().get(1).isEmpty();
            }), "normal mode shows every slot in its place");
            check(ctx.computeOnClient(mc -> {
                var p = (dev.cobalmoon.core.modules.ShulkerTooltips.Preview) dev.cobalmoon.core.modules.ShulkerTooltips
                        .preview(mc.player.getInventory().getItem(1)).orElseThrow();
                return !p.grid() && p.note() != null;
            }), "a box without data gets a short note, not a guess");
            ctx.runOnClient(mc -> module("shulker_tooltips").setting("mode").fromJson("COMPACT"));
            check(ctx.computeOnClient(mc -> {
                var p = (dev.cobalmoon.core.modules.ShulkerTooltips.Preview) dev.cobalmoon.core.modules.ShulkerTooltips
                        .preview(mc.player.getInventory().getItem(0)).orElseThrow();
                return p.cells().size() == 2 && p.cells().get(0).is(net.minecraft.world.item.Items.ENDER_PEARL) && "8".equals(p.counts().get(1));
            }), "compact mode groups equal items with their total");
            ctx.runOnClient(mc -> module("shulker_tooltips").setting("mode").fromJson("NORMAL"));
            // hover the box in the inventory
            ctx.runOnClient(mc -> Platform.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
            ctx.waitTicks(5);
            double[] slotPos = ctx.computeOnClient(mc -> {
                var scr = (net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) Platform.screen();
                try {
                    var lf = net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class.getDeclaredField("leftPos");
                    var tf = net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class.getDeclaredField("topPos");
                    lf.setAccessible(true);
                    tf.setAccessible(true);
                    var slot = scr.getMenu().slots.stream().filter(x -> x.container instanceof net.minecraft.world.entity.player.Inventory
                            && x.getContainerSlot() == 0).findFirst().orElseThrow();
                    double g = mc.getWindow().getGuiScale();
                    return new double[]{(lf.getInt(scr) + slot.x + 8) * g, (tf.getInt(scr) + slot.y + 8) * g};
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            });
            ctx.getInput().setCursorPos(slotPos[0], slotPos[1]);
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-shulker-normal");
            ctx.runOnClient(mc -> {
                var m = module("shulker_tooltips");
                m.setting("style").fromJson("CUSTOM");
                m.setting("mode").fromJson("COMPACT");
                m.setting("scale").fromJson(1.5);
            });
            ctx.waitTicks(3);
            ctx.takeScreenshot("cobalmoon-shulker-compact-custom");
            ctx.runOnClient(mc -> {
                var m = module("shulker_tooltips");
                m.setting("style").fromJson("VANILLA");
                m.setting("mode").fromJson("NORMAL");
                m.setting("scale").fromJson(1.0);
                m.setting("trigger").fromJson("KEY");
            });
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> !((dev.cobalmoon.core.modules.ShulkerTooltips.Preview) dev.cobalmoon.core.modules.ShulkerTooltips
                    .preview(mc.player.getInventory().getItem(0)).orElseThrow()).grid()), "key mode: only a note until the key is held");
            ctx.takeScreenshot("cobalmoon-shulker-key-hint");
            ctx.getInput().holdKey(com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT);
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> ((dev.cobalmoon.core.modules.ShulkerTooltips.Preview) dev.cobalmoon.core.modules.ShulkerTooltips
                    .preview(mc.player.getInventory().getItem(0)).orElseThrow()).grid()), "holding the key shows the preview");
            ctx.getInput().releaseKey(com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT);
            check(ctx.computeOnClient(mc -> net.minecraft.world.item.ItemStack.matches(boxBefore, mc.player.getInventory().getItem(0))),
                    "the box is never changed");
            ctx.runOnClient(mc -> Platform.closeScreen());
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                module("shulker_tooltips").setting("trigger").fromJson("HOVER");
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("shulker_tooltips"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-shulker");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                var m = module("shulker_tooltips");
                for (var st : m.settings()) st.reset();
                m.setEnabled(false);
            });
            server.runCommand("clear @a");
            server.runCommand("item replace entity @a weapon.mainhand with minecraft:diamond_sword");
        }

        // --- Food Saturation: values come from the item's food and consumable components.
        if (runs("Food Saturation: values come from the item's food and consumable components.")) {
            check(ctx.computeOnClient(mc -> {
                var apple = dev.cobalmoon.core.modules.FoodSaturation.info(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLDEN_APPLE));
                var gapple = dev.cobalmoon.core.modules.FoodSaturation.info(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ENCHANTED_GOLDEN_APPLE));
                var beef = dev.cobalmoon.core.modules.FoodSaturation.info(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COOKED_BEEF));
                var none = dev.cobalmoon.core.modules.FoodSaturation.info(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE));
                System.out.println("[food test] apple=" + apple + " gapple=" + gapple + " beef=" + beef);
                return apple.nutrition() == 4 && Math.abs(apple.saturation() - 9.6f) < 0.01 && apple.effectHp() == 4
                        && gapple.effectHp() == 16 && beef.nutrition() == 8 && Math.abs(beef.saturation() - 12.8f) < 0.01
                        && beef.effectHp() == 0 && none == null;
            }), "food values: golden apple 4/9.6 and 4 health from Regeneration II 5 s, cooked beef 8/12.8");
            server.runCommand("gamemode survival @a");
            server.runCommand("clear @a");
            server.runCommand("item replace entity @a hotbar.0 with minecraft:golden_apple 3");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                var m = module("food_saturation");
                m.setEnabled(true);
                m.setting("health").fromJson(true);
                Platform.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
            });
            ctx.waitTicks(5);
            double[] foodSlot = ctx.computeOnClient(mc -> {
                var scr = (net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) Platform.screen();
                try {
                    var lf = net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class.getDeclaredField("leftPos");
                    var tf = net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class.getDeclaredField("topPos");
                    lf.setAccessible(true);
                    tf.setAccessible(true);
                    var slot = scr.getMenu().slots.stream().filter(x -> x.container instanceof net.minecraft.world.entity.player.Inventory
                            && x.getContainerSlot() == 0).findFirst().orElseThrow();
                    double g = mc.getWindow().getGuiScale();
                    return new double[]{(lf.getInt(scr) + slot.x + 8) * g, (tf.getInt(scr) + slot.y + 8) * g};
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            });
            ctx.getInput().setCursorPos(foodSlot[0], foodSlot[1]);
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-food-background");
            ctx.runOnClient(mc -> module("food_saturation").setting("style").fromJson("BRACKETS"));
            ctx.waitTicks(3);
            ctx.takeScreenshot("cobalmoon-food-brackets");
            ctx.runOnClient(mc -> module("food_saturation").setting("style").fromJson("TEXT"));
            ctx.waitTicks(3);
            ctx.takeScreenshot("cobalmoon-food-text");
            ctx.runOnClient(mc -> Platform.closeScreen());
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                module("food_saturation").setting("style").fromJson("BACKGROUND");
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("food_saturation"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-food");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                var m = module("food_saturation");
                for (var st : m.settings()) st.reset();
                m.setEnabled(false);
            });
            server.runCommand("clear @a");
            server.runCommand("item replace entity @a weapon.mainhand with minecraft:diamond_sword");
        }

        // --- Mouse Strokes: real relative mouse movement in game draws a trail; a screen clears it.
        if (runs("Mouse Strokes: real relative mouse movement in game draws a trail; a screen clears it.")) {
            ctx.runOnClient(mc -> module("mouse_strokes").setEnabled(true));
            ctx.waitTicks(2);
            for (int i = 0; i < 8; i++) {
                ctx.getInput().moveCursor(30, 0);
                ctx.waitTicks(1);
            }
            float[] st = ctx.computeOnClient(mc -> ((dev.cobalmoon.core.modules.MouseStrokes) module("mouse_strokes")).state());
            check(st[0] > 2 && st[1] > 0, "moving the mouse right draws a trail to the right: " + st[0] + " points, x " + st[1]);
            ctx.takeScreenshot("cobalmoon-mouse-strokes");
            ctx.runOnClient(mc -> Platform.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> ((dev.cobalmoon.core.modules.MouseStrokes) module("mouse_strokes")).state()[0]) == 0,
                    "opening a screen clears the trail");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("mouse_strokes").setEnabled(false);
            });
        }

        // --- Custom Brightness: modes and visual night vision change the picture only; Gamma Utils and it are exclusive.
        if (runs("Custom Brightness: modes and visual night vision change the picture only; Gamma Utils and it are exclusive.")) {
            server.runCommand("time set midnight");
            server.runCommand("effect clear @a minecraft:night_vision");
            float[] look2 = ctx.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ ~ 60");
            ctx.waitTicks(80); // messages from earlier checks fade first
            java.util.function.Function<String, Double> luma2 = name -> {
                java.nio.file.Path shot = ctx.takeScreenshot(name);
                try {
                    var img = javax.imageio.ImageIO.read(shot.toFile());
                    long sum = 0;
                    int n = 0;
                    for (int y = 0; y < img.getHeight(); y += 4) {
                        for (int x = 0; x < img.getWidth(); x += 4) {
                            int rgb = img.getRGB(x, y);
                            sum += ((rgb >> 16) & 255) * 299 + ((rgb >> 8) & 255) * 587 + (rgb & 255) * 114;
                            n++;
                        }
                    }
                    return sum / (n * 1000.0);
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
            };
            double optionBefore2 = ctx.computeOnClient(mc -> mc.options.gamma().get());
            double dark = luma2.apply("cobalmoon-brightness-normal");
            ctx.runOnClient(mc -> {
                module("custom_brightness").setting("mode").fromJson("FULLBRIGHT");
                module("custom_brightness").setEnabled(true);
            });
            ctx.waitTicks(5);
            double full = luma2.apply("cobalmoon-brightness-fullbright");
            ctx.runOnClient(mc -> {
                module("custom_brightness").setting("mode").fromJson("NORMAL");
                module("custom_brightness").setting("night_vision").fromJson(true);
            });
            ctx.waitTicks(5);
            double nv = luma2.apply("cobalmoon-brightness-night-vision");
            System.out.println("[brightness test] normal=" + dark + " fullbright=" + full + " nightVision=" + nv);
            check(full > dark * 1.5 + 5, "Fullbright brightens the night");
            check(nv > dark + 5, "visual night vision brightens the night");
            check(ctx.computeOnClient(mc -> !mc.player.hasEffect(net.minecraft.world.effect.MobEffects.NIGHT_VISION)), "no real effect is given");
            ctx.runOnClient(mc -> module("gamma_utils").setEnabled(true));
            ctx.waitTicks(2);
            check(ctx.computeOnClient(mc -> !module("custom_brightness").isEnabled()), "turning Gamma Utils on turns Custom Brightness off");
            ctx.runOnClient(mc -> module("custom_brightness").setEnabled(true));
            ctx.waitTicks(2);
            check(ctx.computeOnClient(mc -> !module("gamma_utils").isEnabled()), "and the other way round");
            ctx.runOnClient(mc -> module("custom_brightness").setEnabled(false));
            ctx.waitTicks(80); // the "Gamma Utils was turned off" message fades first (its text would count as light)
            double back = luma2.apply("cobalmoon-brightness-off");
            check(Math.abs(back - dark) < 3, "off: Minecraft's brightness again (" + back + " vs " + dark + ")");
            check(ctx.computeOnClient(mc -> mc.options.gamma().get()) == optionBefore2, "Minecraft's saved brightness never changes");
            server.runCommand("time set day");
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ " + look2[0] + " " + look2[1]);
            ctx.waitTicks(5);
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("custom_brightness"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-brightness");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                for (var st : module("custom_brightness").settings()) st.reset();
                for (var st : module("gamma_utils").settings()) st.reset();
            });
        }

        // --- Totem Features: a real totem activation is counted once; particles take the custom look.
        if (runs("Totem Features: a real totem activation is counted once; particles take the custom look.")) {
            server.runCommand("gamemode survival @a");
            server.runCommand("effect clear @a");
            server.runCommand("item replace entity @a weapon.offhand with minecraft:totem_of_undying");
            ctx.runOnClient(mc -> {
                var t = (dev.cobalmoon.core.modules.TotemFeatures) module("totem_features");
                t.setEnabled(true);
                t.resetCounts();
                t.setting("custom_colors").fromJson(true);
                t.setting("particle_size").fromJson(1.6);
                t.setting("anim_scale").fromJson(0.6);
                t.setting("anim_x").fromJson(0.6);
            });
            ctx.waitTicks(5);
            server.runCommand("damage @p 1000 minecraft:generic");
            ctx.waitTicks(6);
            ctx.takeScreenshot("cobalmoon-totem-pop");
            check(ctx.computeOnClient(mc -> {
                var t = (dev.cobalmoon.core.modules.TotemFeatures) module("totem_features");
                return t.own() == 1 && t.seen() == 1 && mc.player.isAlive();
            }), "one real activation is counted once");
            check(ctx.computeOnClient(mc -> {
                var t = (dev.cobalmoon.core.modules.TotemFeatures) module("totem_features");
                var tag = dev.cobalmoon.core.modules.TotemFeatures.nameTag(mc.player, mc.player.getName());
                return t.countFor(mc.player.getUUID()) == 1 && tag.getString().endsWith("✦1");
            }), "the player's count is added to an existing name tag");
            check(ctx.computeOnClient(mc -> mc.player.getOffhandItem().isEmpty()), "the totem itself works exactly as in Minecraft");
            ctx.waitTicks(40);
            ctx.takeScreenshot("cobalmoon-totem-counter");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("totem_features"));
            });
            ctx.waitTicks(8);
            ctx.runOnClient(mc -> Platform.currentEditor().menu().mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.86, mc.getWindow().getGuiScaledHeight() * 0.5, -3));
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-totem");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                var t = module("totem_features");
                for (var st : t.settings()) st.reset();
                t.setEnabled(false);
            });
            server.runCommand("effect give @a minecraft:instant_health 1 4 true");
            server.runCommand("effect clear @a");
            server.runCommand("effect give @a minecraft:resistance 60 4 true");
        }

        // --- Custom Fog: the fog colour in open air and under water takes the tint; off is vanilla again.
        if (runs("Custom Fog: the fog colour in open air and under water takes the tint; off is vanilla again.")) {
            java.util.function.Function<String, double[]> rgbMean = name -> {
                java.nio.file.Path shot = ctx.takeScreenshot(name);
                try {
                    var img = javax.imageio.ImageIO.read(shot.toFile());
                    double r = 0, g = 0, b = 0;
                    int n = 0;
                    for (int y = 0; y < img.getHeight() / 2; y += 4) { // upper half: sky and fog, not the HUD
                        for (int x = 0; x < img.getWidth(); x += 4) {
                            int c = img.getRGB(x, y);
                            r += (c >> 16) & 255;
                            g += (c >> 8) & 255;
                            b += c & 255;
                            n++;
                        }
                    }
                    return new double[]{r / n, g / n, b / n};
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
            };
            server.runCommand("time set day");
            server.runCommand("weather clear");
            ctx.waitTicks(10);
            double[] airOff = rgbMean.apply("cobalmoon-fog-off");
            ctx.runOnClient(mc -> {
                var f = module("custom_fog");
                f.setEnabled(true);
                f.setting("air_color").fromJson(true);
                f.setting("air_tint").fromJson("#FFFF3030");
                f.setting("air_distance").fromJson(0.5);
                f.setting("water_tint").fromJson("#FFFF3030");
            });
            ctx.waitTicks(5);
            double[] airOn = rgbMean.apply("cobalmoon-fog-air");
            server.runCommand("execute as @p at @s run fill ~-3 ~-1 ~-3 ~3 ~3 ~3 minecraft:water");
            ctx.waitTicks(10);
            double[] waterOn = rgbMean.apply("cobalmoon-fog-water");
            ctx.runOnClient(mc -> module("custom_fog").setEnabled(false));
            ctx.waitTicks(5);
            double[] waterOff = rgbMean.apply("cobalmoon-fog-water-off");
            server.runCommand("execute as @p at @s run fill ~-3 ~-1 ~-3 ~3 ~3 ~3 minecraft:air");
            System.out.println("[fog test] airOff=" + java.util.Arrays.toString(airOff) + " airOn=" + java.util.Arrays.toString(airOn)
                    + " waterOn=" + java.util.Arrays.toString(waterOn) + " waterOff=" + java.util.Arrays.toString(waterOff));
            check(airOn[0] - airOn[2] > airOff[0] - airOff[2] + 20, "the open-air fog takes the red tint");
            check(waterOn[0] - waterOn[2] > waterOff[0] - waterOff[2] + 20, "the underwater fog takes the red tint");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("custom_fog"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-fog");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                for (var st : module("custom_fog").settings()) st.reset();
            });
        }

        // --- Player Model: the real player drawn on the HUD (and in the panel preview), no extra entity.
        if (runs("Player Model: the real player drawn on the HUD (and in the panel preview), no extra entity.")) {
            int entitiesBefore = ctx.computeOnClient(mc -> {
                int n = 0;
                for (var e : mc.level.entitiesForRendering()) if (e instanceof net.minecraft.world.entity.player.Player) n++;
                return n;
            });
            ctx.runOnClient(mc -> {
                var m = module("player_model");
                m.setEnabled(true);
                m.setting("border").fromJson(true);
            });
            double[] spot = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.getYRot(), mc.player.getXRot()});
            ctx.getInput().holdKey(o -> o.keyUp);
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-player-model-walking");
            ctx.getInput().releaseKey(o -> o.keyUp);
            ctx.waitTicks(5);
            server.runCommand(String.format(java.util.Locale.ROOT, "tp @p %.3f %.3f %.3f %.2f %.2f", spot[0], spot[1], spot[2], spot[3], spot[4]));
            ctx.waitTicks(5);
            int entitiesAfter = ctx.computeOnClient(mc -> {
                int n = 0;
                for (var e : mc.level.entitiesForRendering()) if (e instanceof net.minecraft.world.entity.player.Player) n++;
                return n;
            });
            check(entitiesAfter == entitiesBefore, "no extra player entity is created (players before " + entitiesBefore + ", after " + entitiesAfter + ")");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("player_model"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-player-model");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                var m = module("player_model");
                for (var st : m.settings()) st.reset();
                m.setEnabled(false);
            });
        }

        // --- Health Indicators: a visible, hurt mob gets an indicator; a wall hides it.
        if (runs("Health Indicators: a visible, hurt mob gets an indicator; a wall hides it.")) {
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 0 0");
            server.runCommand("execute as @p at @s run fill ~-3 ~ ~-1 ~3 ~3 ~6 minecraft:air");
            server.runCommand("execute as @p at @s run fill ~-3 ~-1 ~-1 ~3 ~-1 ~6 minecraft:grass_block");
            server.runCommand("execute as @p at @s run summon minecraft:pig ~ ~ ~3 {NoAI:1b,Tags:[\"cbhealth\"]}");
            server.runCommand("execute as @e[tag=cbhealth] run damage @s 3 minecraft:generic");
            ctx.runOnClient(mc -> module("health_indicators").setEnabled(true));
            ctx.waitTicks(10);
            System.out.println("[health test] " + ctx.computeOnClient(mc -> {
                StringBuilder b = new StringBuilder();
                for (var en : mc.level.entitiesForRendering()) {
                    if (en instanceof net.minecraft.world.entity.animal.Animal a) {
                        b.append(a.getType()).append(" d=").append(String.format("%.1f", Math.sqrt(a.distanceToSqr(mc.player))))
                                .append(" los=").append(mc.player.hasLineOfSight(a)).append(" hp=").append(a.getHealth()).append("; ");
                    }
                }
                return b.toString();
            }));
            check(ctx.computeOnClient(mc -> ((dev.cobalmoon.core.modules.HealthIndicators) module("health_indicators")).shownCount()) >= 1,
                    "the pig in front gets an indicator");
            ctx.takeScreenshot("cobalmoon-health-hearts");
            ctx.runOnClient(mc -> {
                var m = module("health_indicators");
                m.setting("custom_color").fromJson(true);
                m.setting("heart_size").fromJson(1.5);
            });
            ctx.waitTicks(3);
            ctx.takeScreenshot("cobalmoon-health-hearts-color");
            ctx.runOnClient(mc -> {
                var m = module("health_indicators");
                m.setting("custom_color").fromJson(false);
                m.setting("heart_size").fromJson(1.0);
            });
            ctx.runOnClient(mc -> module("health_indicators").setting("style").fromJson("NUMBERS"));
            ctx.waitTicks(3);
            ctx.takeScreenshot("cobalmoon-health-numbers");
            server.runCommand("execute as @p at @s run fill ~-2 ~ ~2 ~2 ~2 ~2 minecraft:stone");
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> ((dev.cobalmoon.core.modules.HealthIndicators) module("health_indicators")).shownCount()) == 0,
                    "a wall between: no indicator");
            server.runCommand("execute as @p at @s run fill ~-2 ~ ~2 ~2 ~2 ~2 minecraft:air");
            server.runCommand("kill @e[tag=cbhealth]");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("health_indicators"));
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-health");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                var m = module("health_indicators");
                for (var st : m.settings()) st.reset();
                m.setEnabled(false);
            });
        }

        // --- Replay Mod: FFmpeg (downloaded once into the test folder), an instant replay clip and a full recording.
        if (runs("Replay Mod: FFmpeg (downloaded once into the test folder), an instant replay clip and a full recording.")) {
            var rm = ctx.computeOnClient(mc -> (dev.cobalmoon.core.modules.ReplayModule) module("replay_mod"));
            var ff = rm.ffmpeg();
            ctx.waitFor(mc -> ff.state() != dev.cobalmoon.core.replay.Ffmpeg.State.DOWNLOADING, 600);
            if (ff.state() != dev.cobalmoon.core.replay.Ffmpeg.State.READY) {
                Thread t = new Thread(() -> ff.download(""));
                t.start();
                ctx.waitFor(mc -> ff.state() != dev.cobalmoon.core.replay.Ffmpeg.State.DOWNLOADING
                        && ff.state() != dev.cobalmoon.core.replay.Ffmpeg.State.MISSING, 20 * 60 * 8);
            }
            System.out.println("[replay test] ffmpeg=" + ff.state() + " encoder=" + ff.encoder() + " error=" + ff.error() + " at " + ff.executable());
            check(ff.state() == dev.cobalmoon.core.replay.Ffmpeg.State.READY, "FFmpeg is ready: " + ff.error());
            java.nio.file.Path out = ctx.computeOnClient(mc -> rm.outputDir());
            ctx.runOnClient(mc -> {
                rm.setEnabled(true);
                rm.setting("buffer").fromJson(true);
                rm.setting("buffer_seconds").fromJson(10);
            });
            ctx.waitTicks(20 * 7);
            check(ctx.computeOnClient(mc -> rm.ringRecorder() != null && rm.ringRecorder().frames() > 60), "the buffer is recording");
            ctx.takeScreenshot("cobalmoon-replay-buffer");
            ctx.runOnClient(mc -> rm.saveClip());
            ctx.runOnClient(mc -> rm.startFull());
            ctx.waitTicks(20 * 4);
            ctx.runOnClient(mc -> rm.stopFull(true));
            ctx.waitTicks(20 * 4);
            java.util.List<java.nio.file.Path> videos;
            try (var files = java.nio.file.Files.list(out)) {
                videos = files.filter(f -> f.toString().endsWith(".mp4")).sorted().toList();
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
            System.out.println("[replay test] videos=" + videos);
            check(videos.stream().anyMatch(f -> f.getFileName().toString().contains("_clip")), "a clip was saved");
            check(videos.stream().anyMatch(f -> f.getFileName().toString().contains("_recording")), "a full recording was saved");
            for (var v : videos) {
                try {
                    Process pr = new ProcessBuilder(ff.executable().toString(), "-v", "error", "-i", v.toString(), "-f", "null", "-")
                            .redirectErrorStream(true).start();
                    String log = new String(pr.getInputStream().readAllBytes());
                    pr.waitFor();
                    check(pr.exitValue() == 0 && v.toFile().length() > 10_000, "video decodes: " + v.getFileName() + " " + log);
                    Process fr = new ProcessBuilder(ff.executable().toString(), "-v", "error", "-y", "-sseof", "-1", "-i", v.toString(),
                            "-frames:v", "1", v.resolveSibling(v.getFileName() + ".png").toString()).redirectErrorStream(true).start();
                    fr.getInputStream().readAllBytes();
                    fr.waitFor();
                } catch (java.io.IOException | InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(rm);
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-menu-replay");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                for (var st : rm.settings()) st.reset();
                rm.setEnabled(false);
            });
        }

        // --- Chunk Borders: Minecraft's own borders, restyled; no second grid, and off again afterwards.
        if (runs("Chunk Borders: Minecraft's own borders, restyled; no second grid, and off again afterwards.")) {
            ctx.runOnClient(mc -> {
                var cb = (dev.cobalmoon.core.modules.ChunkBorders) module("chunk_borders");
                cb.setEnabled(true);
                cb.setting("grid_color").fromJson(0xFF4DD8FF);
                cb.setting("grid_width").fromJson(2.0);
                cb.setting("outer").fromJson(false);
                if (!dev.cobalmoon.core.modules.ChunkBorders.vanillaShown()) dev.cobalmoon.core.modules.ChunkBorders.toggleVanilla();
            });
            server.runCommand("tp @p 72 -60 72 -135 10"); // open ground, looking at the corner of the chunk
            ctx.waitTicks(20);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.ChunkBorders.vanillaShown()), "the module turns on Minecraft's own chunk borders");
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.ChunkBorders.linesSeen > 0), "Minecraft draws the borders through the module");
            ctx.takeScreenshot("cobalmoon-chunk-borders");
            ctx.runOnClient(mc -> module("chunk_borders").setEnabled(false));
            ctx.waitTicks(3);
            ctx.takeScreenshot("cobalmoon-chunk-borders-vanilla");
            ctx.runOnClient(mc -> {
                dev.cobalmoon.core.modules.ChunkBorders.toggleVanilla();
                var cb = module("chunk_borders");
                for (var st : cb.settings()) st.reset();
                cb.setEnabled(false);
            });
            ctx.waitTicks(2);
            check(ctx.computeOnClient(mc -> !dev.cobalmoon.core.modules.ChunkBorders.vanillaShown()), "and turns them off again");
        }

        // --- Menu Blur: the inventory is blurred with the coloured layer; closing it leaves the world untouched.
        if (runs("Menu Blur: the inventory is blurred with the coloured layer; closing it leaves the world untouched.")) {
            ctx.runOnClient(mc -> {
                var mb = module("menu_blur");
                mb.setEnabled(true);
                mb.setting("strength").fromJson(8);
                mb.setting("containers_color").fromJson(0x553D6BFF);
                Platform.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-blur-inventory");
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.MenuBlur.blurs(dev.cobalmoon.core.modules.MenuBlur.Kind.CONTAINER)
                    && dev.cobalmoon.core.modules.MenuBlur.radius(5) == 8), "the inventory is blurred with the chosen strength");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("menu_blur").setting("low_cost").fromJson(true);
                Platform.setScreen(new net.minecraft.client.gui.screens.PauseScreen(true));
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-blur-lowcost-pause");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                var mb = module("menu_blur");
                for (var st : mb.settings()) st.reset();
                mb.setEnabled(false);
            });
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-menu-blur-closed");
        }

        // --- Waila: the block under the crosshair is described; Server Address hides in single player.
        if (runs("Waila: the block under the crosshair is described; Server Address hides in single player.")) {
            server.runCommand("setblock 100 -60 106 minecraft:iron_ore");
            ctx.runOnClient(mc -> {
                module("waila").setEnabled(true);
                module("waila").setting("break_time").fromJson(true);
                module("server_address").setEnabled(true);
            });
            server.runCommand("tp @p 100.5 -60 103.5 0 30");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                mc.player.setYRot(0f);
                mc.player.setXRot(30f);
            });
            ctx.waitFor(mc -> ((dev.cobalmoon.core.modules.Waila) module("waila")).shown() != null);
            ctx.takeScreenshot("cobalmoon-waila");
            check(ctx.computeOnClient(mc -> {
                var info = ((dev.cobalmoon.core.modules.Waila) module("waila")).shown();
                return info.name().equals(net.minecraft.world.level.block.Blocks.IRON_ORE.getName().getString())
                        && info.lines().contains("Minecraft");
            }), "the looked-at block is named, translated");
            check(ctx.computeOnClient(mc -> !module("server_address").hudElements().get(0).isVisible()), "hidden in single player");
            ctx.runOnClient(mc -> {
                for (var id : new String[]{"waila", "server_address"}) {
                    for (var st : module(id).settings()) st.reset();
                    module(id).setEnabled(false);
                }
            });
            server.runCommand("setblock 100 -60 106 minecraft:air");
        }

        // --- Hurt Cam: classic tilt, softer; the damage itself is untouched.
        if (runs("Hurt Cam: classic tilt, softer; the damage itself is untouched.")) {
            ctx.runOnClient(mc -> {
                var hc = module("hurt_cam");
                hc.setEnabled(true);
                hc.setting("intensity").fromJson(0.5);
                hc.setting("classic").fromJson(true);
            });
            server.runCommand("gamemode survival @a");
            server.runCommand("effect give @a minecraft:resistance 5 4 true");
            server.runCommand("damage @p 2 minecraft:generic");
            ctx.waitTicks(3);
            ctx.takeScreenshot("cobalmoon-hurt-cam");
            check(ctx.computeOnClient(mc -> mc.player.hurtTime > 0 && dev.cobalmoon.core.modules.HurtCam.tilt(1.0) == 0.5),
                    "the hit still counts; only the camera tilt changes");
            ctx.runOnClient(mc -> {
                var hc = module("hurt_cam");
                for (var st : hc.settings()) st.reset();
                hc.setEnabled(false);
            });
            server.runCommand("effect clear @a");
            server.runCommand("gamemode creative @a");
        }

        // --- 2D Items: dropped items become sprites facing the camera; the entities themselves are untouched.
        if (runs("2D Items: dropped items become sprites facing the camera; the entities themselves are untouched.")) {
            server.runCommand("tp @p 40.5 -60 40.5 0 25");
            server.runCommand("summon item 41.2 -60 44.0 {Item:{id:\"minecraft:diamond_sword\",count:1},PickupDelay:32767}");
            server.runCommand("summon item 40.5 -60 42.5 {Item:{id:\"minecraft:grass_block\",count:1},PickupDelay:32767}");
            server.runCommand("summon item 41.5 -60 42.5 {Item:{id:\"minecraft:apple\",count:5},PickupDelay:32767}");
            ctx.runOnClient(mc -> module("items_2d").setEnabled(true));
            ctx.waitTicks(20);
            ctx.takeScreenshot("cobalmoon-2d-items");
            ctx.runOnClient(mc -> module("items_2d").setEnabled(false));
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-2d-items-vanilla");
            check(ctx.computeOnClient(mc -> mc.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    mc.player.getBoundingBox().inflate(6)).size() == 3), "the dropped items themselves are untouched");
            server.runCommand("kill @e[type=item]");
            ctx.runOnClient(mc -> {
                for (var st : module("items_2d").settings()) st.reset();
            });
        }

        // --- Mob Size: a pig is drawn twice as big; its hitbox stays the same.
        if (runs("Mob Size: a pig is drawn twice as big; its hitbox stays the same.")) {
            server.runCommand("tp @p 140.5 -60 140.5 0 15");
            ctx.waitTicks(20);
            server.runCommand("execute at @p run summon pig ~ ~ ~4 {NoAI:1b,PersistenceRequired:1b}");
            ctx.waitFor(mc -> cobalmoon$pigWidth(mc) > 0, 200);
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-mob-size-before");
            double width = ctx.computeOnClient(CobalmoonClientGameTest::cobalmoon$pigWidth);
            ctx.runOnClient(mc -> {
                var ms = module("mob_size");
                ms.setEnabled(true);
                ms.setting("mobs_scale").fromJson(2.0);
            });
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-mob-size-after");
            check(ctx.computeOnClient(CobalmoonClientGameTest::cobalmoon$pigWidth) == width, "the hitbox is the pig's own");
            ctx.runOnClient(mc -> {
                var ms = module("mob_size");
                for (var st : ms.settings()) st.reset();
                ms.setEnabled(false);
            });
            server.runCommand("kill @e[type=pig]");
        }

        // --- Audio Subtitles: Minecraft's own subtitle for a real sound, drawn bigger, top left, in cobalt.
        if (runs("Audio Subtitles: Minecraft's own subtitle for a real sound, drawn bigger, top left, in cobalt.")) {
            ctx.runOnClient(mc -> {
                mc.options.showSubtitles().set(true);
                var as = module("audio_subtitles");
                as.setEnabled(true);
                as.setting("scale").fromJson(1.5);
                as.setting("side").fromJson("LEFT");
                as.setting("vertical").fromJson("TOP");
                as.setting("text_color").fromJson(0xFF9DB6FF);
            });
            ctx.waitTicks(2);
            server.runCommand("execute at @p run playsound minecraft:entity.pig.ambient master @a ~3 ~ ~");
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-subtitles");
            ctx.runOnClient(mc -> {
                var as = module("audio_subtitles");
                for (var st : as.settings()) st.reset();
                as.setEnabled(false);
                mc.options.showSubtitles().set(false);
            });
        }

        // --- Shields: your first-person shield in the active colour (visual only).
        if (runs("Shields: your first-person shield in the active colour (visual only).")) {
            server.runCommand("item replace entity @a weapon.offhand with minecraft:shield");
            ctx.waitTicks(20);
            ctx.takeScreenshot("cobalmoon-shield-before");
            ctx.runOnClient(mc -> module("shields").setEnabled(true));
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-shield-active");
            ctx.runOnClient(mc -> {
                var sh = module("shields");
                for (var st : sh.settings()) st.reset();
                sh.setEnabled(false);
            });
            server.runCommand("item replace entity @a weapon.offhand with minecraft:air");
        }

        // --- Inventory Tweaks: search dims what does not match; hotbar keys show; locked slot stops the drop key.
        if (runs("Inventory Tweaks: search dims what does not match; hotbar keys show; locked slot stops the drop key.")) {
            server.runCommand("gamemode survival @a");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                var it = module("inventory_tweaks");
                it.setEnabled(true);
                it.setting("hotbar_keys").fromJson(true);
                it.setting("selected_color").fromJson(true);
                it.setting("locked_slots").fromJson("0");
                dev.cobalmoon.core.modules.InventoryTweaks.setQuery("sword");
                Platform.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-inventory-search");
            ctx.runOnClient(mc -> Platform.closeScreen());
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-hotbar-keys");
            check(ctx.computeOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                return !dev.cobalmoon.core.modules.InventoryTweaks.allowDrop();
            }), "a locked slot keeps its item when the drop key is pressed");
            ctx.runOnClient(mc -> {
                var it = module("inventory_tweaks");
                for (var st : it.settings()) st.reset();
                it.setEnabled(false);
                dev.cobalmoon.core.modules.InventoryTweaks.setQuery("");
            });
            server.runCommand("gamemode creative @a");
        }

        // --- F3 Display: Minecraft's debug screen, smaller, cobalt values, no background.
        if (runs("F3 Display: Minecraft's debug screen, smaller, cobalt values, no background.")) {
            ctx.runOnClient(mc -> {
                var f3 = module("f3_display");
                f3.setEnabled(true);
                f3.setting("scale").fromJson(0.75);
                f3.setting("value_color").fromJson(0xFF9DB6FF);
                f3.setting("background").fromJson(false);
                f3.setting("shadow").fromJson(true);
                mc.debugEntries.toggleDebugOverlay();
            });
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-f3-display");
            ctx.runOnClient(mc -> {
                mc.debugEntries.toggleDebugOverlay();
                var f3 = module("f3_display");
                for (var st : f3.settings()) st.reset();
                f3.setEnabled(false);
            });
        }

        // --- FOV Changer: sprinting changes the view by the chosen strength; static FOV keeps it still.
        if (runs("FOV Changer: sprinting changes the view by the chosen strength; static FOV keeps it still.")) {
            ctx.runOnClient(mc -> {
                var fc = module("fov_changer");
                fc.setEnabled(true);
                fc.setting("static").fromJson(true);
            });
            check(ctx.computeOnClient(mc -> mc.player.getFieldOfViewModifier(true, 1f) == 1f), "static FOV keeps the view still");
            ctx.runOnClient(mc -> {
                var fc = module("fov_changer");
                for (var st : fc.settings()) st.reset();
                fc.setEnabled(false);
            });
        }

        // --- Chat Plus + Nick Hider + Shiny Pots: your name highlighted (shown as the alias), the time, a shiny potion.
        if (runs("Chat Plus + Nick Hider + Shiny Pots: your name highlighted (shown as the alias), the time, a shiny potion.")) {
            server.runCommand("item replace entity @a hotbar.2 with minecraft:potion[potion_contents={potion:\"minecraft:swiftness\"}]");
            ctx.runOnClient(mc -> {
                var cp = module("chat_plus");
                cp.setEnabled(true);
                cp.setting("highlight").fromJson(true);
                cp.setting("bold").fromJson(true);
                cp.setting("timestamps").fromJson(true);
                var nh = module("nick_hider");
                nh.setEnabled(true);
                nh.setting("alias").fromJson("Cobalto");
                module("custom_glint").setEnabled(true);
                module("custom_glint").setting("shiny_pots").fromJson(true);
            });
            server.runCommand("tellraw @a \"<Alex> hola Player0, ¿jugamos?\"");
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-chat-plus");
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.CustomGlint.shinyPot(mc.player.getInventory().getItem(2))
                    && mc.player.getInventory().getItem(2).hasFoil()), "potions shine with Shiny Pots");
            ctx.runOnClient(mc -> {
                for (var id : new String[]{"chat_plus", "nick_hider", "custom_glint"}) {
                    for (var st : module(id).settings()) st.reset();
                    module(id).setEnabled(false);
                }
            });
            server.runCommand("item replace entity @a hotbar.2 with minecraft:air");
        }

        // --- Tier Tagger: with "connect" off nothing is asked and name tags stay as they are.
        if (runs("Tier Tagger: with \"connect\" off nothing is asked and name tags stay as they are.")) {
            ctx.runOnClient(mc -> {
                var tt = module("tier_tagger");
                tt.setEnabled(true);
                tt.setting("connect").fromJson(false);
            });
            ctx.waitTicks(20);
            check(ctx.computeOnClient(mc -> {
                var tag = dev.cobalmoon.core.modules.TierTagger.nameTag(mc.player, mc.player.getName());
                return tag.getString().equals(mc.player.getName().getString())
                        && dev.cobalmoon.core.modules.TierTagger.module().status().contains(": 0 ");
            }), "no connection and no invented tier while disconnected");
            ctx.runOnClient(mc -> {
                var tt = module("tier_tagger");
                for (var st : tt.settings()) st.reset();
                tt.setEnabled(false);
            });
        }

        // --- 3D Skins: Verity instead of the player in third person; first person and the player's box untouched.
        if (runs("3D Skins: Verity instead of the player in third person; first person and the player's box untouched.")) {
            server.runCommand("tp @p 160.5 -60 160.5 0 0");
            ctx.runOnClient(mc -> module("skins_3d").setEnabled(true));
            ctx.waitFor(mc -> ((dev.cobalmoon.core.modules.Skins3D) module("skins_3d")).library().current() != null, 200);
            ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-skins3d-front");
            ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-skins3d-back");
            ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-skins3d-first-person");
            check(ctx.computeOnClient(mc -> Math.abs(mc.player.getBbHeight() - 1.8f) < 0.01f), "the player's box is unchanged");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("skins_3d"));
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-skins3d");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                var sk = module("skins_3d");
                for (var st : sk.settings()) st.reset();
                sk.setEnabled(false);
            });
            ctx.waitTicks(3);
        }

        // --- Name Tags: your own name above you in third person (style, LARP text), never in first person; nothing else changes.
        if (runs("Name Tags: your own name above you in third person (style, LARP text), never in first person; nothing else changes.")) {
            server.runCommand("tp @p 170.5 -60 170.5 0 0");
            String account = ctx.computeOnClient(mc -> mc.player.getGameProfile().name());
            String user = ctx.computeOnClient(mc -> mc.getUser().getName());
            ctx.runOnClient(mc -> {
                module("name_tags").setEnabled(true);
                mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            });
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.NameTags.showOwn(mc.player)), "your own tag is shown in third person");
            ctx.takeScreenshot("cobalmoon-nametags-front");
            // a wall between the camera and the tag (not the player's eyes): the tag must be hidden, not drawn through it
            server.runCommand("fill 169 -58 172 171 -57 172 minecraft:stone");
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-nametags-wall");
            server.runCommand("fill 169 -58 172 171 -57 172 minecraft:air");
            ctx.runOnClient(mc -> {
                var nt = module("name_tags");
                nt.setting("font").fromJson("INTER_BOLD");
                nt.setting("color").fromJson("#FFD54A");
                nt.setting("size").fromJson(1.6);
                nt.setting("height").fromJson(0.3);
                nt.setting("larp").fromJson(true);
                nt.setting("larp_name").fromJson("Sir\u0007 Cobalt\u00a7k  the Bold");
            });
            check(ctx.computeOnClient(mc -> "Sir Cobalt the Bold".equals(((dev.cobalmoon.core.modules.NameTags) module("name_tags")).larpText())),
                    "LARP text cleaned");
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-nametags-larp");
            check(ctx.computeOnClient(mc -> mc.player.getGameProfile().name().equals(account) && mc.getUser().getName().equals(user)
                    && mc.player.getName().getString().equals(account)), "account and player name untouched by LARP Mode");
            check(ctx.computeOnClient(mc -> {
                var info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
                return info != null && info.getProfile().name().equals(account);
            }), "tab list keeps the real name");
            ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-nametags-back");
            ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> !dev.cobalmoon.core.modules.NameTags.showOwn(mc.player)), "no own tag in first person");
            // with 3D Skins the model replaces the player, the tag stays
            ctx.runOnClient(mc -> {
                module("skins_3d").setEnabled(true);
                mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            });
            ctx.waitFor(mc -> ((dev.cobalmoon.core.modules.Skins3D) module("skins_3d")).library().current() != null, 200);
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-nametags-skins3d");
            ctx.runOnClient(mc -> {
                module("skins_3d").setEnabled(false);
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            });
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("name_tags"));
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-nametags");
            ctx.runOnClient(mc -> {
                ((dev.cobalmoon.api.setting.ActionSetting) module("name_tags").setting("real_name")).run();
            });
            check(ctx.computeOnClient(mc -> ((dev.cobalmoon.core.modules.NameTags) module("name_tags")).larpText() == null),
                    "\"use my real name\" brings the real name back at once");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                var nt = module("name_tags");
                for (var st : nt.settings()) st.reset();
                nt.setEnabled(false);
            });
            ctx.waitTicks(3);
        }

        // --- Brand badge: always on, centred at the top, fixed in the editor; boss bars and the player list go below it.
        if (runs("Brand badge: always on, centred at the top, fixed in the editor; boss bars and the player list go below it.")) {
            server.runCommand("tp @p 180.5 -60 180.5 0 0");
            var brand = module("brand_hud");
            HudElement badge = brand.hudElements().get(0);
            ctx.runOnClient(mc -> {
                brand.setEnabled(false);
                brand.toggle();
                badge.layout().anchor = dev.cobalmoon.api.hud.Anchor.BOTTOM_LEFT; // as a bad saved layout would
                badge.layout().offsetX = 40;
            });
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> brand.isEnabled() && badge.isVisible()), "the badge cannot be turned off");
            check(ctx.computeOnClient(mc -> badge.layout().anchor == dev.cobalmoon.api.hud.Anchor.TOP_CENTER && badge.layout().offsetX == 0),
                    "the badge stays centred at the top");
            int savedScale = ctx.computeOnClient(mc -> mc.options.guiScale().get());
            for (int gs : new int[]{1, 2, 4}) {
                ctx.runOnClient(mc -> {
                    mc.options.guiScale().set(gs);
                    Platform.resizeGui();
                });
                ctx.waitTicks(4);
                ctx.takeScreenshot("cobalmoon-brand-gui" + gs);
            }
            ctx.runOnClient(mc -> {
                mc.options.guiScale().set(savedScale);
                Platform.resizeGui();
            });
            // a boss bar and the player list: both start below the badge
            server.runCommand("bossbar add cobalmoon:test \"Boss bar\"");
            server.runCommand("bossbar set cobalmoon:test players @a");
            server.runCommand("scoreboard objectives add cobalmoon_t dummy");
            server.runCommand("scoreboard objectives setdisplay list cobalmoon_t");
            ctx.waitTicks(5);
            ctx.getInput().holdKey(o -> o.keyPlayerList);
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-brand-boss-tab");
            ctx.getInput().releaseKey(o -> o.keyPlayerList);
            server.runCommand("bossbar remove cobalmoon:test");
            server.runCommand("scoreboard objectives remove cobalmoon_t");
            // bigger, other colours, slow pulse
            ctx.runOnClient(mc -> {
                brand.setting("size").fromJson(1.35);
                brand.setting("text_color").fromJson("#FFFFFF");
                brand.setting("glow_color").fromJson("#7A5BFF");
                brand.setting("glow").fromJson("PULSE");
            });
            ctx.waitTicks(3);
            ctx.takeScreenshot("cobalmoon-brand-custom");
            check(ctx.computeOnClient(mc -> Math.abs(badge.layout().scale - 1.35f) < 0.01f), "size follows the setting");
            // the HUD editor shows it but never picks it up
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                HudEditor ed = Platform.currentEditor();
                var b = ed.modeButton();
                ed.mouseClicked(b.x() + b.w() / 2.0, b.y() + b.h() / 2.0, 0, false);
            });
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> {
                HudEditor ed = Platform.currentEditor();
                var bb = ed.boundsOf(badge);
                check(bb != null, "the badge is drawn in the editor");
                check(!ed.modeButton().contains(bb.x() + bb.w() / 2.0, bb.y() + bb.h() / 2.0), "the editor's button does not cover the badge");
                ed.mouseClicked(bb.x() + bb.w() / 2.0, bb.y() + bb.h() / 2.0, 0, false);
                check(!ed.panelsVisible(), "still in the layout view");
                check(!ed.selection().contains(badge), "the badge cannot be selected in the editor");
                ed.mouseDragged(bb.x() + 60, bb.y() + 80);
                ed.mouseReleased(bb.x() + 60, bb.y() + 80, 0);
            });
            ctx.takeScreenshot("cobalmoon-brand-editor");
            check(ctx.computeOnClient(mc -> badge.layout().anchor == dev.cobalmoon.api.hud.Anchor.TOP_CENTER && badge.layout().offsetX == 0),
                    "dragging does not move it");
            ctx.runOnClient(mc -> {
                HudEditor ed = Platform.currentEditor();
                ed.setLayoutMode(false);
                var menu = ed.menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(brand);
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-brand");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                for (var st : brand.settings()) st.reset();
            });
            ctx.waitTicks(3);
        }

        // --- Landing FX: walking never triggers it; a real jump does (three presets); a fall only when asked.
        if (runs("Landing FX: walking never triggers it; a real jump does (three presets); a fall only when asked.")) {
            server.runCommand("tp @p 190.5 -60 190.5 0 25");
            var lf = (dev.cobalmoon.core.modules.LandingFx) module("landing_fx");
            ctx.runOnClient(mc -> {
                lf.setEnabled(true);
                mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            });
            ctx.waitTicks(10);
            long start = ctx.computeOnClient(mc -> lf.landings());
            ctx.getInput().holdKey(o -> o.keyUp);
            ctx.waitTicks(20);
            ctx.getInput().releaseKey(o -> o.keyUp);
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> lf.landings()) == start, "walking does not trigger Landing FX");
            // some uneven ground for the shock wave: a one-block step and a slab
            server.runCommand("fill 193 -60 187 194 -60 193 minecraft:stone");
            server.runCommand("setblock 187 -60 191 minecraft:smooth_stone_slab");
            String[] presets = {"COBALT_RING", "STAR_IMPACT", "BLOCK_BURST", "SHOCK_WAVE"};
            for (String preset : presets) {
                ctx.runOnClient(mc -> lf.apply(dev.cobalmoon.core.modules.LandingFx.Preset.valueOf(preset)));
                long jumpsBefore = ctx.computeOnClient(mc -> lf.landings());
                ctx.getInput().holdKey(o -> o.keyJump);
                ctx.waitTicks(2);
                ctx.getInput().releaseKey(o -> o.keyJump);
                ctx.waitFor(mc -> lf.landings() > jumpsBefore, 60);
                ctx.waitTicks(preset.equals("SHOCK_WAVE") ? 9 : 3);
                ctx.takeScreenshot("cobalmoon-landing-" + preset.toLowerCase(java.util.Locale.ROOT));
                check(ctx.computeOnClient(mc -> lf.quadsDrawn()) > 0, "the wave is drawn: " + preset);
                ctx.waitTicks(20);
            }
            // more symbols, spinning, started directly where the player stands
            ctx.runOnClient(mc -> {
                lf.apply(dev.cobalmoon.core.modules.LandingFx.Preset.COBALT_RING);
                lf.setting("spin").fromJson("CLOCKWISE");
                lf.setting("duration").fromJson(1.2);
            });
            for (String shape : new String[]{"MOON", "HEART", "SNOWFLAKE", "SPIRAL"}) {
                ctx.runOnClient(mc -> {
                    lf.setting("shape").fromJson(shape);
                    lf.trigger(mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.getYRot());
                });
                ctx.waitTicks(6);
                ctx.takeScreenshot("cobalmoon-landing-shape-" + shape.toLowerCase(java.util.Locale.ROOT));
            }
            ctx.runOnClient(mc -> lf.apply(dev.cobalmoon.core.modules.LandingFx.Preset.COBALT_RING));
            server.runCommand("fill 187 -60 187 194 -60 193 minecraft:air");
            ctx.waitTicks(25);
            // a fall of five blocks: nothing while falls are off, a wave once they are on
            double[] landAt = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
            long beforeFall = ctx.computeOnClient(mc -> lf.landings());
            server.runCommand(String.format(java.util.Locale.ROOT, "tp @p %.3f %.3f %.3f 0 25", landAt[0], landAt[1] + 5, landAt[2]));
            ctx.waitFor(mc -> mc.player.onGround() && mc.player.getY() < landAt[1] + 0.1, 100);
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> lf.landings()) == beforeFall, "falls are off by default");
            ctx.runOnClient(mc -> lf.setting("on_fall").fromJson(true));
            server.runCommand(String.format(java.util.Locale.ROOT, "tp @p %.3f %.3f %.3f 0 25", landAt[0], landAt[1] + 5, landAt[2]));
            ctx.waitFor(mc -> lf.landings() > beforeFall, 100);
            ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(lf);
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-landing");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                for (var st : lf.settings()) st.reset();
                lf.setEnabled(false);
            });
            ctx.waitTicks(3);
        }

        // --- Trails: a trail behind the walking player for each preset; standing still adds nothing; off clears it.
        if (runs("Trails: a trail behind the walking player for each preset; standing still adds nothing; off clears it.")) {
            var trails = (dev.cobalmoon.core.modules.Trails) module("trails");
            ctx.runOnClient(mc -> {
                trails.setEnabled(true);
                mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            });
            String[] trailPresets = {"COBALT_RIBBON", "NEON_TRAIL", "FOOTSTEPS", "STARDUST", "PRISM"};
            for (String preset : trailPresets) {
                server.runCommand("tp @p 210.5 -60 210.5 0 30");
                ctx.runOnClient(mc -> trails.apply(dev.cobalmoon.core.modules.Trails.Preset.valueOf(preset)));
                ctx.waitTicks(5);
                ctx.getInput().holdKey(o -> o.keyLeft);
                ctx.waitTicks(preset.equals("FOOTSTEPS") ? 30 : 22);
                ctx.takeScreenshot("cobalmoon-trails-" + preset.toLowerCase(java.util.Locale.ROOT));
                ctx.getInput().releaseKey(o -> o.keyLeft);
                check(ctx.computeOnClient(mc -> trails.samples()) > 10, "the trail follows the player: " + preset);
                check(ctx.computeOnClient(mc -> trails.drawnQuads()) > 0, "the trail is drawn: " + preset);
            }
            ctx.waitTicks(10);
            int still = ctx.computeOnClient(mc -> trails.samples());
            ctx.waitTicks(20);
            check(ctx.computeOnClient(mc -> trails.samples()) <= still, "standing still adds no points");
            ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(trails);
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-trails");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                trails.setEnabled(false);
            });
            check(ctx.computeOnClient(mc -> trails.samples()) == 0, "turning Trails off clears the trail");
            ctx.runOnClient(mc -> { for (var st : trails.settings()) st.reset(); });
            ctx.waitTicks(3);
        }

        // --- HUD Appearance: the same HUDs in each base style, one with its own look; the controls change the real HUD.
        if (runs("HUD Appearance: the same HUDs in each base style, one with its own look; the controls change the real HUD.")) {
            server.runCommand("tp @p 220.5 -60 220.5 0 10");
            String[] ids = {"fps", "cps", "coordinates", "ping", "keystrokes", "potions", "timers"};
            boolean[] wasOn = new boolean[ids.length];
            ctx.runOnClient(mc -> {
                for (int i = 0; i < ids.length; i++) {
                    wasOn[i] = module(ids[i]).isEnabled();
                    module(ids[i]).setEnabled(true);
                }
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            });
            var app = module("hud_appearance");
            check(ctx.computeOnClient(mc -> app.isEnabled()), "the shared appearance is always on");
            for (String base : new String[]{"COBALT_GLASS", "SOFT_ROUNDED", "MINIMAL", "VANILLA"}) {
                ctx.runOnClient(mc -> app.setting("base").fromJson(base));
                ctx.waitTicks(4);
                ctx.takeScreenshot("cobalmoon-appearance-" + base.toLowerCase(java.util.Locale.ROOT));
            }
            ctx.runOnClient(mc -> app.setting("base").fromJson("COBALT_GLASS"));
            // the shared values reach the real HUD: a wider padding makes the FPS panel wider
            HudElement fpsEl = module("fps").hudElements().get(0);
            ctx.runOnClient(mc -> app.setting("padding").fromJson(10));
            ctx.waitTicks(2);
            check(ctx.computeOnClient(mc -> {
                return dev.cobalmoon.core.render.HudStyles.resolve(fpsEl).padding() == 10;
            }), "the FPS element follows the shared padding");
            ctx.runOnClient(mc -> app.setting("padding").fromJson(4));
            // one element with its own look: yellow text, square, Minecraft font
            ctx.runOnClient(mc -> {
                var l = fpsEl.layout();
                l.setStyle(dev.cobalmoon.core.render.HudStyles.resolve(fpsEl));
                l.customStyle = true;
                l.textColor = 0xFFFFD54A;
                l.font = dev.cobalmoon.api.hud.HudStyle.Font.MINECRAFT;
                l.styleBase = dev.cobalmoon.api.hud.HudStyle.Base.SOFT_ROUNDED;
                l.radius = 8;
                app.setting("base").fromJson("COBALT_GLASS");
            });
            ctx.waitTicks(4);
            ctx.takeScreenshot("cobalmoon-appearance-own");
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.render.HudStyles.resolve(fpsEl).text() == 0xFFFFD54A),
                    "an element's own appearance wins over the shared one");
            ctx.runOnClient(mc -> fpsEl.resetStyle());
            check(ctx.computeOnClient(mc -> !fpsEl.layout().customStyle), "reset: it follows the shared look again");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(app);
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-appearance");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                ((dev.cobalmoon.core.modules.HudAppearance) app).resetAll();
                for (int i = 0; i < ids.length; i++) module(ids[i]).setEnabled(wasOn[i]);
            });
            ctx.waitTicks(3);
        }

        // --- PvP tools: crosshair on a target, hit registration, combat inputs, PvP items on the hotbar, zoom, free look.
        if (runs("PvP tools: crosshair on a target, hit registration, combat inputs, PvP items on the hotbar, zoom, free look.")) {
            server.runCommand("fill 228 -60 228 234 -58 236 minecraft:air");
            server.runCommand("tp @p 231.5 -60 230.5 0 20");
            server.runCommand("summon minecraft:pig 231.5 -60 232.8 {NoAI:1b,Health:200f,Attributes:[{id:\"minecraft:max_health\",base:200d}]}");
            ctx.runOnClient(mc -> {
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                for (String id : new String[]{"crosshair", "hit_registration", "combat_inputs", "pvp_items"}) module(id).setEnabled(true);
                ((dev.cobalmoon.core.modules.CrosshairModule) module("crosshair")).apply(dev.cobalmoon.core.modules.CrosshairModule.Preset.SWORD);
            });
            ctx.waitTicks(10);
            ctx.waitFor(mc -> mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult, 60);
            ctx.takeScreenshot("cobalmoon-pvp-crosshair-target");
            // hits with a W-tap after the first one
            ctx.getInput().holdKey(o -> o.keyUp);
            ctx.waitTicks(2);
            ctx.getInput().releaseKey(o -> o.keyUp);
            for (int i = 0; i < 4; i++) {
                ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
                if (i == 0) {
                    ctx.waitTicks(1);
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.waitTicks(2);
                    ctx.getInput().releaseKey(o -> o.keyUp);
                    ctx.waitTicks(3);
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.waitTicks(1);
                    ctx.getInput().releaseKey(o -> o.keyUp);
                }
                ctx.waitTicks(14);
            }
            server.runCommand("tp @p 231.5 -60 230.5 0 20"); // back where it was, in case it walked
            ctx.waitTicks(10);
            var hr = (dev.cobalmoon.core.modules.HitRegistration) module("hit_registration");
            check(ctx.computeOnClient(mc -> hr.stats().registered()) > 0, "hits are registered and timed: " + ctx.computeOnClient(mc -> hr.stats().attacks()));
            check(ctx.computeOnClient(mc -> !Float.isNaN(hr.stats().lastDelay()) && hr.stats().lastDelay() < 1000), "a delay was measured");
            ctx.takeScreenshot("cobalmoon-pvp-hitreg-inputs");
            // an ender pearl thrown: its cooldown on the hotbar
            server.runCommand("item replace entity @p hotbar.2 with minecraft:ender_pearl 16");
            server.runCommand("give @p minecraft:ender_pearl 16");
            ctx.getInput().pressKey(o -> o.keyHotbarSlots[2]);
            ctx.waitTicks(2);
            ctx.runOnClient(mc -> mc.player.setXRot(-40f));
            ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.waitTicks(6);
            check(ctx.computeOnClient(mc -> mc.player.getCooldowns().getCooldownPercent(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ENDER_PEARL), 0f) > 0f),
                    "the pearl is on cooldown");
            ctx.takeScreenshot("cobalmoon-pvp-items-hotbar");
            ctx.waitTicks(30);
            ctx.runOnClient(mc -> mc.player.setXRot(20f));
            // zoom: wheel within its limits, slower mouse while zoomed
            ctx.runOnClient(mc -> {
                module("zoom").setting("vignette").fromJson(0.5);
                module("zoom").setting("mode").fromJson("TOGGLE");
            });
            ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_C);
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.ZoomModule.isZooming()), "zoom on");
            ctx.runOnClient(mc -> { for (int i = 0; i < 3; i++) dev.cobalmoon.core.modules.ZoomModule.consumeScroll(1); });
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.ZoomModule.mouseScale() < 0.3), "the mouse turns slower when zoomed in");
            ctx.takeScreenshot("cobalmoon-pvp-zoom");
            ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_C);
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.ZoomModule.mouseScale() == 1.0), "normal speed again");
            // free look in front of the player, the view locked while looking
            ctx.runOnClient(mc -> {
                module("freelook").setEnabled(true);
                module("freelook").setting("mode").fromJson("TOGGLE");
                module("freelook").setting("perspective").fromJson("THIRD_FRONT");
            });
            ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_LALT);
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> mc.options.getCameraType() == net.minecraft.client.CameraType.THIRD_PERSON_FRONT), "free look in front");
            ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK)); // as if F5 were pressed
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> mc.options.getCameraType() == net.minecraft.client.CameraType.THIRD_PERSON_FRONT), "the view stays locked while looking");
            ctx.takeScreenshot("cobalmoon-pvp-freelook-front");
            ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_LALT);
            ctx.waitTicks(15);
            check(ctx.computeOnClient(mc -> mc.options.getCameraType() == net.minecraft.client.CameraType.FIRST_PERSON), "back to first person");
            // the crosshair panel (previews, presets, drawing grid)
            ctx.runOnClient(mc -> module("crosshair").setting("style").fromJson("CUSTOM"));
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES);
                menu.select(module("crosshair"));
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-crosshair");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                for (String id : new String[]{"crosshair", "hit_registration", "combat_inputs", "pvp_items", "zoom", "freelook"}) {
                    for (var st : module(id).settings()) st.reset();
                }
                for (String id : new String[]{"hit_registration", "combat_inputs", "pvp_items", "freelook"}) module(id).setEnabled(false);
            });
            server.runCommand("kill @e[type=minecraft:pig]");
            server.runCommand("clear @p minecraft:ender_pearl");
            ctx.waitTicks(3);
        }

        // --- Quality of life: waypoints, streamer mode, module shortcuts with their notice, the global settings search.
        if (runs("Quality of life: waypoints, streamer mode, module shortcuts with their notice, the global settings search.")) {
            server.runCommand("fill 228 -60 228 234 -58 250 minecraft:air");
            server.runCommand("tp @p 231.5 -60 230.5 0 0");
            ctx.waitTicks(10);
            var wps = (dev.cobalmoon.core.modules.Waypoints) module("waypoints");
            ctx.runOnClient(mc -> {
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                for (var p : wps.here()) wps.remove(p.id());
                String w = dev.cobalmoon.core.modules.Waypoints.worldKey();
                wps.store().add(w, new dev.cobalmoon.core.waypoints.Waypoint(null, "Base", "Cofre con perlas", 231, -60, 246, "overworld",
                        0xFF4ADE9B, dev.cobalmoon.core.waypoints.Waypoint.Icon.HOUSE, true, dev.cobalmoon.core.waypoints.Waypoint.Kind.NORMAL, 1));
                wps.store().add(w, new dev.cobalmoon.core.waypoints.Waypoint(null, "Mina", "", 260, -58, 236, "overworld",
                        0xFFFFB84D, dev.cobalmoon.core.waypoints.Waypoint.Icon.STAR, true, dev.cobalmoon.core.waypoints.Waypoint.Kind.NORMAL, 2));
                wps.store().add(w, new dev.cobalmoon.core.waypoints.Waypoint(null, "Detrás", "", 231, -60, 190, "overworld",
                        0xFFFF7AD9, dev.cobalmoon.core.waypoints.Waypoint.Icon.DIAMOND, true, dev.cobalmoon.core.waypoints.Waypoint.Kind.NORMAL, 3));
            });
            check(ctx.computeOnClient(mc -> wps.here().size()) == 3, "waypoints saved for this world");
            ctx.runOnClient(mc -> {
                wps.addKey().setKey(Platform.keyboardKey(com.mojang.blaze3d.platform.InputConstants.KEY_K));
                net.minecraft.client.KeyMapping.resetMapping();
            });
            ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_K);
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> wps.here().size()) == 4, "the add key marks where you stand");
            ctx.runOnClient(mc -> { for (var p : wps.here()) if (p.y() == -60 && p.x() == 231 && p.z() == 230) wps.remove(p.id()); });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-waypoints-world");
            check(ctx.computeOnClient(mc -> "Base".equals(wps.here().stream().filter(p -> p.id().equals(wps.focused())).map(p -> p.name()).findFirst().orElse(null))),
                    "the point straight ahead is the focused one");

            // streamer mode: coordinates masked, own name replaced
            ctx.runOnClient(mc -> {
                module("coordinates").setEnabled(true);
                module("streamer_mode").setEnabled(true);
                module("streamer_mode").setting("indicator").fromJson("BADGE");
            });
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.StreamerMode.coordsHidden()), "streamer mode hides coordinates");
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.NickHider.chat(net.minecraft.network.chat.Component.literal("<"
                    + mc.player.getGameProfile().name() + "> hola")).getString().startsWith("<Player>")), "own name shown as the alias");
            ctx.takeScreenshot("cobalmoon-streamer-mode");

            // a shortcut: J switches FPS, with its notice
            var mk = dev.cobalmoon.core.modules.ModuleKeys.module();
            ctx.runOnClient(mc -> {
                mk.setEnabled(true);
                mk.set("fps", dev.cobalmoon.core.keys.KeyCombo.parse(dev.cobalmoon.core.compat.Platform.keyboardKey(com.mojang.blaze3d.platform.InputConstants.KEY_J).getName()),
                        dev.cobalmoon.core.modules.ModuleKeys.Mode.TOGGLE, false);
                mk.setting("layout").fromJson("DETAILED");
            });
            boolean fpsBefore = ctx.computeOnClient(mc -> module("fps").isEnabled());
            ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_J);
            ctx.waitTicks(4);
            check(ctx.computeOnClient(mc -> module("fps").isEnabled()) != fpsBefore, "the shortcut switched the module");
            ctx.takeScreenshot("cobalmoon-module-shortcut-notice");
            ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_J);
            ctx.waitTicks(2);
            check(ctx.computeOnClient(mc -> module("fps").isEnabled()) == fpsBefore, "and back again");

            // the global search finds single settings and opens the module at one
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> Platform.currentEditor().menu().setPage(dev.cobalmoon.core.editor.ClientMenu.Page.MODULES));
            ctx.waitTicks(3);
            ctx.getInput().typeChars("sombra");
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> !Platform.currentEditor().menu().foundSettings().isEmpty()), "settings found by name");
            ctx.takeScreenshot("cobalmoon-menu-search-settings");
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.openSetting(menu.foundSettings().stream().filter(e -> e.module() != null && e.module().id().equals("coordinates")).findFirst()
                        .orElse(menu.foundSettings().get(0)));
            });
            ctx.waitTicks(25);
            ctx.takeScreenshot("cobalmoon-menu-search-opened");
            ctx.runOnClient(mc -> Platform.currentEditor().menu().select(module("streamer_mode")));
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-streamer");
            ctx.runOnClient(mc -> Platform.currentEditor().menu().mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.85, mc.getWindow().getGuiScaledHeight() * 0.6, -5));
            ctx.waitTicks(20);
            ctx.takeScreenshot("cobalmoon-menu-streamer-options");
            ctx.runOnClient(mc -> Platform.currentEditor().menu().select(module("waypoints")));
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-waypoints");
            ctx.runOnClient(mc -> Platform.currentEditor().menu().mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.85, mc.getWindow().getGuiScaledHeight() * 0.6, -5));
            ctx.waitTicks(20);
            ctx.takeScreenshot("cobalmoon-menu-waypoints-list");
            ctx.runOnClient(mc -> Platform.currentEditor().menu().mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.85, mc.getWindow().getGuiScaledHeight() * 0.6, -5));
            ctx.waitTicks(20);
            ctx.takeScreenshot("cobalmoon-menu-waypoints-more");
            ctx.runOnClient(mc -> Platform.currentEditor().menu().select(module("module_keys")));
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> Platform.currentEditor().menu().mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.85, mc.getWindow().getGuiScaledHeight() * 0.6, -4));
            ctx.waitTicks(20);
            ctx.takeScreenshot("cobalmoon-menu-module-keys");
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.select(module("trails"));
                menu.startBinding(module("trails"));
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-shortcut-binding");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                for (String id : new String[]{"streamer_mode", "module_keys", "waypoints", "coordinates"}) {
                    for (var st : module(id).settings()) st.reset();
                }
                module("streamer_mode").setEnabled(false);
                for (var p : wps.here()) wps.remove(p.id());
                wps.addKey().setKey(com.mojang.blaze3d.platform.InputConstants.UNKNOWN);
                net.minecraft.client.KeyMapping.resetMapping();
            });
            ctx.waitTicks(3);
        }

        // --- Larp Mode without a practical limit: a huge FPS and CPS, typed exactly, with thousands separators.
        if (runs("Larp Mode without a practical limit: a huge FPS and CPS, typed exactly, with thousands separators.")) {
            ctx.runOnClient(mc -> {
                for (String id : new String[]{"fps", "cps"}) {
                    var m = module(id);
                    m.setEnabled(true);
                    m.setting("larp").fromJson(true);
                    m.setting("larp_kind").fromJson("FIXED");
                    m.setting("larp_grouping").fromJson("DOT");
                }
                module("fps").setting("larp_fixed").fromJson(123456789012d);
                module("cps").setting("larp_fixed").fromJson(987654d);
            });
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> ((Number) module("fps").setting("larp_fixed").toJson()).doubleValue()) == 123456789012d,
                    "FPS larp keeps a value far beyond 2000");
            ctx.takeScreenshot("cobalmoon-larp-huge-hud");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var fps = module("fps");
                Platform.currentEditor().menu().openSetting(new dev.cobalmoon.core.editor.SettingSearch.Entry(fps, fps.setting("larp_fixed"), "", ""));
            });
            ctx.waitTicks(25);
            ctx.takeScreenshot("cobalmoon-larp-huge-panel");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                for (String id : new String[]{"fps", "cps"}) {
                    for (var st : module(id).settings()) if (st.key().startsWith("larp")) st.reset();
                }
            });
            ctx.waitTicks(3);
        }

        // --- Glow Outline (Custom Glint): the first-person arm and held item get an outline in pure magenta (a colour the
        // world never has), counted in the screenshot; off, there is none.
        if (runs("Glow Outline (Custom Glint): the first-person arm and held item get an outline in pure magenta (a colour the")) {
            server.runCommand("tp @p 231.5 -60 230.5 0 10");
            server.runCommand("item replace entity @p weapon.mainhand with minecraft:air");
            var cg = (dev.cobalmoon.core.modules.CustomGlint) module("custom_glint");
            boolean keysOn = ctx.computeOnClient(mc -> module("keystrokes").isEnabled());
            ctx.runOnClient(mc -> {
                module("keystrokes").setEnabled(false); // it may sit over the hand, hiding part of the outline
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                cg.setEnabled(true);
                cg.glow.reset();
                cg.glow.color.set(0xFFFF00FF);
                cg.glow.softness.set(0.0);
                cg.glow.intensity.set(2.0);
                cg.glow.opacity.set(1.0);
                cg.glow.thickness.set(3.0);
            });
            ctx.waitTicks(10);
            long glowOff = magenta(ctx.takeScreenshot("cobalmoon-glow-off"));
            ctx.runOnClient(mc -> cg.glow.arm.set(true));
            ctx.waitTicks(5);
            long arm = magenta(ctx.takeScreenshot("cobalmoon-glow-arm"));
            check(glowOff < 20 && arm > 200, "the arm is outlined (" + glowOff + " -> " + arm + " magenta pixels)");
            server.runCommand("item replace entity @p weapon.mainhand with minecraft:diamond_sword");
            ctx.runOnClient(mc -> {
                cg.glow.arm.set(false);
                cg.glow.item.set(true);
            });
            ctx.waitTicks(12);
            long sword = magenta(ctx.takeScreenshot("cobalmoon-glow-item"));
            check(sword > 150, "the held item is outlined (" + sword + " magenta pixels)");
            checkShadersCompiled();
            ctx.runOnClient(mc -> cg.glow.item.set(false));
            ctx.waitTicks(3);
            long none = magenta(ctx.takeScreenshot("cobalmoon-glow-item-off"));
            check(none < 20, "turned off, no outline is left (" + none + ")");
            // the look of the reference: turquoise, soft, on the arm
            server.runCommand("item replace entity @p weapon.mainhand with minecraft:air");
            ctx.runOnClient(mc -> {
                cg.glow.reset();
                cg.glow.arm.set(true);
                cg.glow.item.set(true);
            });
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-glow-reference");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.openSetting(new dev.cobalmoon.core.editor.SettingSearch.Entry(cg, cg.glow.arm, "", ""));
            });
            ctx.waitTicks(25);
            ctx.takeScreenshot("cobalmoon-menu-glow");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                cg.glow.reset();
                cg.setEnabled(false);
                module("keystrokes").setEnabled(keysOn);
            });
            server.runCommand("item replace entity @p weapon.mainhand with minecraft:air");
            ctx.waitTicks(3);
        }

        // --- Custom Skies: every new sky at night, looking up a little, then the gallery and the panel.
        if (runs("Custom Skies: every new sky at night, looking up a little, then the gallery and the panel.")) {
            server.runCommand("time set 18000");
            server.runCommand("tp @p 231.5 -60 230.5 30 -25");
            var sky = dev.cobalmoon.core.atmosphere.Atmosphere.get();
            dev.cobalmoon.core.atmosphere.SkyPreset[] skies = {
                    dev.cobalmoon.core.atmosphere.SkyPreset.COBALMOON, dev.cobalmoon.core.atmosphere.SkyPreset.ELECTRIC_WEB,
                    dev.cobalmoon.core.atmosphere.SkyPreset.AMBER_PLASMA, dev.cobalmoon.core.atmosphere.SkyPreset.AURORA,
                    dev.cobalmoon.core.atmosphere.SkyPreset.NEBULA, dev.cobalmoon.core.atmosphere.SkyPreset.STARFALL,
                    dev.cobalmoon.core.atmosphere.SkyPreset.VOID_MOON, dev.cobalmoon.core.atmosphere.SkyPreset.VANILLA_ENHANCED};
            String skyBefore = ctx.computeOnClient(mc -> sky.state().toJson());
            ctx.runOnClient(mc -> {
                sky.setEnabled(true);
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            });
            for (var preset : skies) {
                ctx.runOnClient(mc -> {
                    var cfg = sky.state().of(dev.cobalmoon.core.atmosphere.AtmosphereState.Dim.OVERWORLD);
                    preset.applyTo(cfg);
                    cfg.custom = "";
                    sky.save();
                });
                ctx.waitTicks(40); // the background painter makes this sky's images; they fade in
                check(ctx.computeOnClient(mc -> dev.cobalmoon.core.atmosphere.Atmosphere.shown()) > 0.99f, preset.id + " shows");
                ctx.takeScreenshot("cobalmoon-sky-" + preset.id);
                if (preset.featuredMoon()) { // look round for the moon
                    for (int yaw = 0; yaw < 360; yaw += 90) {
                        int y = yaw;
                        ctx.runOnClient(mc -> { mc.player.setYRot(y); mc.player.setXRot(-32f); });
                        ctx.waitTicks(3);
                        ctx.takeScreenshot("cobalmoon-sky-" + preset.id + "-yaw" + y);
                    }
                    ctx.runOnClient(mc -> { mc.player.setYRot(30f); mc.player.setXRot(-25f); });
                }
            }
            // at night only: by day the sky is Minecraft's again
            ctx.runOnClient(mc -> {
                var cfg = sky.state().of(dev.cobalmoon.core.atmosphere.AtmosphereState.Dim.OVERWORLD);
                dev.cobalmoon.core.atmosphere.SkyPreset.ELECTRIC_WEB.applyTo(cfg);
                cfg.when = dev.cobalmoon.core.atmosphere.SkyConfig.When.NIGHT;
                sky.save();
            });
            server.runCommand("time set 6000");
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.atmosphere.Atmosphere.shown()) < 0.01f, "night-only sky is hidden at noon");
            ctx.takeScreenshot("cobalmoon-sky-night-only-at-noon");
            server.runCommand("time set 18000");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> Platform.currentEditor().menu().select(sky));
            ctx.waitTicks(20);
            check(ctx.computeOnClient(mc -> Platform.currentEditor().menu().page() == dev.cobalmoon.core.editor.ClientMenu.Page.ATMOSPHERE
                    && Platform.currentEditor().menu().skyPanelOpen()), "Custom Skies opens its editor");
            ctx.takeScreenshot("cobalmoon-menu-custom-skies");
            ctx.runOnClient(mc -> Platform.currentEditor().menu().mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.85, mc.getWindow().getGuiScaledHeight() * 0.6, -6));
            ctx.waitTicks(20);
            ctx.takeScreenshot("cobalmoon-menu-custom-skies-controls");
            ctx.runOnClient(mc -> {
                Platform.currentEditor().menu().setPage(dev.cobalmoon.core.editor.ClientMenu.Page.VISUAL);
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-menu-visuals-custom-skies");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                sky.state().of(dev.cobalmoon.core.atmosphere.AtmosphereState.Dim.OVERWORLD)
                        .copySky(dev.cobalmoon.core.atmosphere.AtmosphereState.fromJson(skyBefore).of(dev.cobalmoon.core.atmosphere.AtmosphereState.Dim.OVERWORLD));
                sky.save();
            });
            server.runCommand("time set 6000");
            ctx.waitTicks(3);
        }

        // --- Floating Lyrics (Music HUD): a test .lrc for a known song; the line follows the position, a pause and a seek.
        if (runs("Floating Lyrics")) {
            var mu = (dev.cobalmoon.core.modules.ExtraHudModules.Music) module("music_hud");
            java.nio.file.Path folder = FabricLoader.getInstance().getConfigDir().resolve("cobalmoon/lyrics");
            try {
                java.nio.file.Files.createDirectories(folder);
                java.nio.file.Files.writeString(folder.resolve("Cobalmoon Test - Moonlight Check.lrc"),
                        "[ti:Moonlight Check]\n[ar:Cobalmoon Test]\n[00:00.00]Testing the floating lyrics\n[00:04.00]Second test line here\n"
                                + "[00:08.00]Third test line here\n[00:12.00]Fourth test line here\n");
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
            server.runCommand("tp @p 231.5 -60 230.5 0 0");
            java.util.function.LongFunction<String> song = pos -> "{\"ok\":true,\"title\":\"Moonlight Check\",\"artist\":\"Cobalmoon Test\",\"album\":\"\","
                    + "\"app\":\"Spotify.exe\",\"pos\":" + pos + ",\"dur\":60000,\"updated\":" + System.currentTimeMillis() + ",\"playing\":true}";
            ctx.runOnClient(mc -> {
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                mu.setEnabled(true);
                dev.cobalmoon.core.music.NowPlaying.get().holdForTest(true); // the real music app must not change the song
                mu.lyrics.set(true);
                mu.lyricsNext.set(true);
                dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(song.apply(5000)).getAsJsonObject());
            });
            ctx.waitTicks(25);
            ctx.runOnClient(mc -> dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(song.apply(5000)).getAsJsonObject()));
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> mu.floating().status() == dev.cobalmoon.core.music.FloatingLyrics.Status.OK), "lyrics found for the song");
            check("Second test line here".equals(ctx.computeOnClient(mc -> {
                        dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(song.apply(5000)).getAsJsonObject());
                        String[] now = mu.floating().preview(dev.cobalmoon.core.music.NowPlaying.get().track(), 0);
                        return now == null ? null : now[1];
                    })),
                    "the line at 5 s is the second one");
            ctx.runOnClient(mc -> dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(song.apply(5000)).getAsJsonObject()));
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-lyrics-front");
            // a seek to 13 s: the fourth line
            ctx.runOnClient(mc -> dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(song.apply(13000)).getAsJsonObject()));
            ctx.waitTicks(10);
            check("Fourth test line here".equals(ctx.computeOnClient(mc -> {
                        dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(song.apply(13000)).getAsJsonObject());
                        String[] now = mu.floating().preview(dev.cobalmoon.core.music.NowPlaying.get().track(), 0);
                        return now == null ? null : now[1];
                    })),
                    "a seek moves to the right line");
            ctx.runOnClient(mc -> {
                mu.lyricsPlace.set(dev.cobalmoon.core.modules.ExtraHudModules.Music.LyricsPlace.ABOVE);
                mu.lyricsPrevious.set(true);
                mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(song.apply(9000)).getAsJsonObject());
            });
            ctx.waitTicks(8);
            ctx.runOnClient(mc -> dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(song.apply(9000)).getAsJsonObject()));
            ctx.waitTicks(4);
            ctx.takeScreenshot("cobalmoon-lyrics-above");
            // stacking: each new line stays, taking the next place of the cycle around the player
            ctx.runOnClient(mc -> {
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                mu.lyricsPlace.set(dev.cobalmoon.core.modules.ExtraHudModules.Music.LyricsPlace.FRONT);
                mu.lyricsStack.set(true);
                mu.lyricsMode.set(dev.cobalmoon.core.music.FloatingLyrics.Mode.CYCLE);
                dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(song.apply(500)).getAsJsonObject());
            });
            for (long pos : new long[] {500, 5000, 9000, 13000}) {
                ctx.runOnClient(mc -> dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(song.apply(pos)).getAsJsonObject()));
                ctx.waitTicks(8);
            }
            ctx.runOnClient(mc -> dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(song.apply(13000)).getAsJsonObject()));
            ctx.waitTicks(10);
            check(java.util.List.of("Testing the floating lyrics@LEFT", "Second test line here@RIGHT", "Third test line here@UP_LEFT",
                            "Fourth test line here@UP_RIGHT").equals(ctx.computeOnClient(mc -> mu.floating().stacked())),
                    "lines stack in the cycle's places: " + ctx.computeOnClient(mc -> mu.floating().stacked()));
            ctx.takeScreenshot("cobalmoon-lyrics-stack");
            ctx.runOnClient(mc -> {
                mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(song.apply(13000)).getAsJsonObject());
            });
            ctx.waitTicks(6);
            ctx.takeScreenshot("cobalmoon-lyrics-stack-third");
            // a new song clears the old lines
            ctx.runOnClient(mc -> dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(
                    song.apply(1000).replace("Moonlight Check", "No Such Song")).getAsJsonObject()));
            ctx.waitTicks(4);
            check(ctx.computeOnClient(mc -> mu.floating().stacked().isEmpty()), "a new song starts with no lines");
            // a song without lyrics says so
            ctx.runOnClient(mc -> {
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                mu.lyricsPlace.set(dev.cobalmoon.core.modules.ExtraHudModules.Music.LyricsPlace.FRONT);
                dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(
                        song.apply(1000).replace("Moonlight Check", "No Such Song")).getAsJsonObject());
            });
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> mu.floating().status() == dev.cobalmoon.core.music.FloatingLyrics.Status.NO_LYRICS), "no lyrics, said clearly");
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(song.apply(5000)).getAsJsonObject());
                mu.lyricsMode.set(dev.cobalmoon.core.music.FloatingLyrics.Mode.CUSTOM);
                var menu = Platform.currentEditor().menu();
                menu.openSetting(new dev.cobalmoon.core.editor.SettingSearch.Entry(mu, mu.lyricsMode, "", ""));
            });
            ctx.waitTicks(25);
            ctx.runOnClient(mc -> Platform.currentEditor().menu().mouseScrolled(mc.getWindow().getGuiScaledWidth() * 0.85, mc.getWindow().getGuiScaledHeight() * 0.6, -6));
            ctx.waitTicks(20);
            ctx.takeScreenshot("cobalmoon-menu-lyrics");
            checkShadersCompiled();
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                mu.resetLyrics();
                mu.setEnabled(false);
                dev.cobalmoon.core.music.NowPlaying.get().holdForTest(false);
            });
            ctx.waitTicks(3);
        }

        // --- Loading screen: vanilla's LevelLoadingScreen with a real tracker, without and with progress, and a portal.
        if (runs("Loading Screen")) {
            var tracker = new net.minecraft.client.multiplayer.LevelLoadTracker();
            ctx.runOnClient(mc -> Platform.setScreen(new net.minecraft.client.gui.screens.LevelLoadingScreen(tracker,
                    net.minecraft.client.gui.screens.LevelLoadingScreen.Reason.OTHER)));
            ctx.waitTicks(20);
            ctx.takeScreenshot("cobalmoon-loading-indeterminate");
            ctx.runOnClient(mc -> {
                tracker.start(net.minecraft.server.level.progress.LevelLoadListener.Stage.LOAD_INITIAL_CHUNKS, 100);
                tracker.update(net.minecraft.server.level.progress.LevelLoadListener.Stage.LOAD_INITIAL_CHUNKS, 40, 100);
            });
            ctx.waitTicks(20);
            check(ctx.computeOnClient(mc -> Platform.screen() instanceof net.minecraft.client.gui.screens.LevelLoadingScreen), "the loading screen stays until the world is ready");
            ctx.takeScreenshot("cobalmoon-loading-progress");
            ctx.runOnClient(mc -> Platform.setScreen(new net.minecraft.client.gui.screens.LevelLoadingScreen(new net.minecraft.client.multiplayer.LevelLoadTracker(),
                    net.minecraft.client.gui.screens.LevelLoadingScreen.Reason.NETHER_PORTAL)));
            ctx.waitTicks(15);
            ctx.takeScreenshot("cobalmoon-loading-nether");
            // the message screens of opening a world ("Preparing resources…") and the progress screen
            ctx.runOnClient(mc -> Platform.setScreen(new net.minecraft.client.gui.screens.GenericMessageScreen(
                    net.minecraft.network.chat.Component.translatable("selectWorld.resource_load"))));
            ctx.waitTicks(15);
            ctx.takeScreenshot("cobalmoon-loading-message");
            ctx.runOnClient(mc -> {
                var ps = new net.minecraft.client.gui.screens.ProgressScreen(false);
                Platform.setScreen(ps);
                ps.progressStartNoAbort(net.minecraft.network.chat.Component.translatable("menu.savingLevel"));
                ps.progressStage(net.minecraft.network.chat.Component.literal("Test stage"));
                ps.progressStagePercentage(60);
            });
            ctx.waitTicks(15);
            ctx.takeScreenshot("cobalmoon-loading-progress-screen");
            ctx.runOnClient(mc -> Platform.closeScreen());
            ctx.waitTicks(3);
            check(ctx.computeOnClient(mc -> Platform.screen() == null), "nothing of the loading screen stays in game");
        }

        // --- Target Effects: the six styles on a mob under the crosshair; it fades when you look away; mobs can be turned off.
        if (runs("Target Effects")) {
            server.runCommand("time set 18000");
            server.runCommand("tp @p 240.5 -60 240.5 0 15");
            server.runCommand("summon minecraft:zombie 240.5 -60 243.2 {NoAI:1b,Silent:1b,PersistenceRequired:1b,Rotation:[180f,0f]}");
            ctx.runOnClient(mc -> {
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                mc.player.setYRot(0f);
                mc.player.setXRot(28f);
                var te = (dev.cobalmoon.core.modules.TargetEffects) module("target_effects");
                te.setEnabled(true);
            });
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult), "the zombie is under the crosshair");
            for (var style : dev.cobalmoon.core.target.TargetFx.Style.values()) {
                long before = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.TargetEffects.quadsDrawn());
                ctx.runOnClient(mc -> ((dev.cobalmoon.core.modules.TargetEffects) module("target_effects")).setStyle(style));
                ctx.waitTicks(style == dev.cobalmoon.core.target.TargetFx.Style.SCAN ? 5 : 14);
                ctx.takeScreenshot("cobalmoon-tfx-" + style.name().toLowerCase(java.util.Locale.ROOT));
                long after = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.TargetEffects.quadsDrawn());
                check(after > before, style + " draws around the target");
            }
            checkShadersCompiled();
            // looking away: it fades out and nothing is left
            ctx.runOnClient(mc -> mc.player.setYRot(180f));
            ctx.waitTicks(15);
            check(ctx.computeOnClient(mc -> !((dev.cobalmoon.core.modules.TargetEffects) module("target_effects")).busy()), "gone after looking away");
            // mobs off: the zombie gets nothing
            ctx.runOnClient(mc -> {
                var te = (dev.cobalmoon.core.modules.TargetEffects) module("target_effects");
                te.setting("mobs").fromJson(false);
                mc.player.setYRot(0f);
            });
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> !((dev.cobalmoon.core.modules.TargetEffects) module("target_effects")).busy()), "mobs off: no effect on the zombie");
            // the panel, with the preview
            ctx.runOnClient(mc -> {
                var te = (dev.cobalmoon.core.modules.TargetEffects) module("target_effects");
                te.setting("mobs").fromJson(true);
                te.setStyle(dev.cobalmoon.core.target.TargetFx.Style.ORBIT);
            });
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.VISUAL);
                menu.select(module("target_effects"));
            });
            ctx.waitTicks(20);
            ctx.takeScreenshot("cobalmoon-menu-tfx");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                var te = (dev.cobalmoon.core.modules.TargetEffects) module("target_effects");
                te.resetAll();
                te.setEnabled(false);
            });
            server.runCommand("kill @e[type=minecraft:zombie]");
            server.runCommand("time set 6000");
            ctx.waitTicks(3);
        }

        // --- Hitsound file: an MP3 attached to the module is decoded and played through the game's sound engine.
        if (runs("Hitsound file")) {
            java.nio.file.Path folder = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.CritSounds.sounds().folder());
            try {
                java.nio.file.Files.createDirectories(folder);
                java.nio.file.Path src = null;
                for (java.nio.file.Path d = java.nio.file.Path.of("").toAbsolutePath(); d != null && src == null; d = d.getParent()) {
                    java.nio.file.Path f = d.resolve("client-core/src/test/resources/sounds/tone.mp3");
                    if (java.nio.file.Files.exists(f)) src = f;
                }
                java.nio.file.Files.copy(src, folder.resolve("test-hit.mp3"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
            ctx.runOnClient(mc -> {
                var hs = module("hitsounds");
                hs.setEnabled(true);
                hs.setting("file").fromJson("test-hit.mp3");
                hs.setting("sound").fromJson("FILE");
            });
            ctx.waitFor(mc -> dev.cobalmoon.core.sound.UserSound.state() != dev.cobalmoon.core.sound.UserSound.State.LOADING, 200);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.sound.UserSound.state()) == dev.cobalmoon.core.sound.UserSound.State.READY,
                    "the MP3 is decoded: " + ctx.computeOnClient(mc -> dev.cobalmoon.core.sound.UserSound.error()));
            check(ctx.computeOnClient(mc -> Math.abs(dev.cobalmoon.core.sound.UserSound.seconds() - 0.5) < 0.1), "its length is right");
            long before = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.VisualModules.Hitsounds.played());
            ctx.runOnClient(mc -> ((dev.cobalmoon.api.setting.ActionSetting) module("hitsounds").setting("test")).run());
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.VisualModules.Hitsounds.played()) > before, "the attached sound played");
            // the engine got the decoded file, not the silent placeholder
            check(ctx.computeOnClient(mc -> {
                var lib = new net.minecraft.client.sounds.SoundBufferLibrary(mc.getResourceManager());
                return lib.getCompleteBuffer(dev.cobalmoon.core.sound.UserSound.PLACEHOLDER).getNow(null) == dev.cobalmoon.core.sound.UserSound.buffer();
            }), "the sound engine gets the attached file");
            ctx.runOnClient(mc -> {
                var hs = module("hitsounds");
                hs.setting("sound").fromJson("ORB");
                hs.setting("file").fromJson("");
            });
        }

        // --- Player kill effects (Drone Hit): the preview runs the whole sequence; death messages; mobs never fire it.
        if (runs("Player kill effects")) {
            server.runCommand("time set 6000");
            server.runCommand("tp @p 250.5 -60 250.5 0 5");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                var pk = (dev.cobalmoon.core.modules.PlayerKillEffects) module("player_kill_effects");
                pk.setEnabled(true);
                pk.previewInWorld();
            });
            check(ctx.computeOnClient(mc -> ((dev.cobalmoon.core.modules.PlayerKillEffects) module("player_kill_effects")).runningCount()) == 1, "the preview runs");
            ctx.waitTicks(6);
            ctx.takeScreenshot("cobalmoon-dronehit-1-run");
            ctx.waitTicks(14);
            ctx.takeScreenshot("cobalmoon-dronehit-2-drone");
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-dronehit-3-close");
            ctx.waitTicks(5);
            ctx.takeScreenshot("cobalmoon-dronehit-4-blast");
            ctx.waitTicks(6);
            ctx.takeScreenshot("cobalmoon-dronehit-5-fire");
            ctx.waitTicks(12);
            ctx.takeScreenshot("cobalmoon-dronehit-6-smoke");
            ctx.waitTicks(40);
            // a close look at the drone: a slow runner, the drone coming head-on
            ctx.runOnClient(mc -> {
                var pk = (dev.cobalmoon.core.modules.PlayerKillEffects) module("player_kill_effects");
                pk.setting("drone_hit_run_speed").fromJson(2.0);
                pk.setting("drone_hit_entry").fromJson("HEAD_ON");
                pk.previewInWorld();
            });
            // the runner's arms, up close, at a few moments of the stride
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-dronehit-arms-a");
            ctx.waitTicks(3);
            ctx.takeScreenshot("cobalmoon-dronehit-arms-b");
            ctx.waitTicks(3);
            ctx.takeScreenshot("cobalmoon-dronehit-arms-c");
            ctx.waitTicks(8);
            ctx.takeScreenshot("cobalmoon-dronehit-7-closeup");
            ctx.waitTicks(90); // the explosion lingers (4.6 s by default)
            ctx.runOnClient(mc -> ((dev.cobalmoon.core.modules.PlayerKillEffects) module("player_kill_effects")).resetEffect());
            check(ctx.computeOnClient(mc -> ((dev.cobalmoon.core.modules.PlayerKillEffects) module("player_kill_effects")).runningCount()) == 0, "it ends on its own");
            checkShadersCompiled();
            // every other effect: plays in the world, two moments of it, and ends on its own
            for (var fx : dev.cobalmoon.core.modules.PlayerKillEffects.Effect.values()) {
                if (fx == dev.cobalmoon.core.modules.PlayerKillEffects.Effect.DRONE_HIT) continue;
                ctx.runOnClient(mc -> {
                    var pk = (dev.cobalmoon.core.modules.PlayerKillEffects) module("player_kill_effects");
                    pk.choose(fx);
                    pk.previewInWorld();
                });
                int len = Math.round(ctx.computeOnClient(mc -> ((dev.cobalmoon.core.modules.PlayerKillEffects) module("player_kill_effects")).currentDuration()) * 20);
                String name = fx.name().toLowerCase(java.util.Locale.ROOT);
                ctx.waitTicks(Math.max(4, Math.round(len * 0.3f)));
                ctx.takeScreenshot("cobalmoon-pkfx-" + name + "-a");
                ctx.waitTicks(Math.max(4, Math.round(len * 0.3f)));
                ctx.takeScreenshot("cobalmoon-pkfx-" + name + "-b");
                ctx.waitTicks(len);
                check(ctx.computeOnClient(mc -> ((dev.cobalmoon.core.modules.PlayerKillEffects) module("player_kill_effects")).runningCount()) == 0, name + " ends on its own");
            }
            ctx.runOnClient(mc -> ((dev.cobalmoon.core.modules.PlayerKillEffects) module("player_kill_effects")).choose(dev.cobalmoon.core.modules.PlayerKillEffects.Effect.DRONE_HIT));
            checkShadersCompiled();
            // a death message naming you confirms a kill; another killer does not
            ctx.runOnClient(mc -> {
                Platform.showChat(net.minecraft.network.chat.Component.translatable("death.attack.player", "Rival", mc.player.getName()));
                Platform.showChat(net.minecraft.network.chat.Component.translatable("death.attack.player", "Other", "Someone"));
            });
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.combat.DeathMessages.verdict("Rival", mc.player.getName().getString(),
                    mc.player.getDisplayName().getString(), System.currentTimeMillis(), 3000)) == dev.cobalmoon.core.combat.DeathMessages.Verdict.BY_YOU,
                    "a death message naming you is your kill");
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.combat.DeathMessages.verdict("Other", mc.player.getName().getString(),
                    mc.player.getDisplayName().getString(), System.currentTimeMillis(), 3000)) == dev.cobalmoon.core.combat.DeathMessages.Verdict.BY_OTHER,
                    "someone else's kill is not yours");
            // a mob kill never starts it
            long before = ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.PlayerKillEffects.started());
            ctx.runOnClient(mc -> Cobalmoon.api().events().post(new dev.cobalmoon.api.event.Events.Kill(12345, "Zombie", 250, -60, 255, false)));
            ctx.waitTicks(40);
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.PlayerKillEffects.started()) == before, "a mob kill does not start it");
            // turning it off mid-way clears everything
            ctx.runOnClient(mc -> ((dev.cobalmoon.core.modules.PlayerKillEffects) module("player_kill_effects")).previewInWorld());
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> module("player_kill_effects").setEnabled(false));
            check(ctx.computeOnClient(mc -> ((dev.cobalmoon.core.modules.PlayerKillEffects) module("player_kill_effects")).runningCount()) == 0, "off: nothing left");
            // the panel
            ctx.runOnClient(mc -> module("player_kill_effects").setEnabled(true));
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                var menu = Platform.currentEditor().menu();
                menu.setPage(dev.cobalmoon.core.editor.ClientMenu.Page.KILL_EFFECTS);
                menu.select(module("player_kill_effects"));
            });
            ctx.waitTicks(20);
            ctx.takeScreenshot("cobalmoon-menu-player-kill");
            ctx.runOnClient(mc -> {
                Platform.closeScreen();
                module("player_kill_effects").setEnabled(false);
            });
        }

        // --- RGB mode: the HUD cycles through the rainbow while drawing, but the saved colours never change.
        if (runs("RGB mode: the HUD cycles through the rainbow while drawing, but the saved colours never change.")) {
            HudElement rgbFps = module("fps").hudElements().get(0);
            int savedAccent = ctx.computeOnClient(mc -> {
                rgbFps.layout().rgb = true;
                rgbFps.layout().rgbText = true;
                rgbFps.layout().setRgbSpeed(2f);
                module("crosshair").setting("rgb").fromJson(true);
                return rgbFps.layout().accentColor;
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("cobalmoon-rgb");
            check(ctx.computeOnClient(mc -> rgbFps.layout().accentColor == savedAccent), "RGB mode leaves the saved accent colour alone");
            ctx.runOnClient(mc -> {
                rgbFps.layout().rgb = false;
                rgbFps.layout().rgbText = false;
                module("crosshair").setting("rgb").fromJson(false);
            });
        }

        // --- Inventory HUD and music HUD (fed a known track so the result is the same on every machine).
        if (runs("Inventory HUD and music HUD (fed a known track so the result is the same on every machine).")) {
            server.runCommand("give @p minecraft:golden_apple 12");
            server.runCommand("give @p minecraft:ender_pearl 16");
            server.runCommand("give @p minecraft:cobblestone 128");
            server.runCommand("give @p minecraft:bow");
            ctx.runOnClient(mc -> {
                module("inventory_hud").setEnabled(true);
                module("music_hud").setEnabled(true);
            });
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> dev.cobalmoon.core.music.NowPlaying.get().accept(com.google.gson.JsonParser.parseString(
                    "{\"ok\":true,\"title\":\"A very long song title that has to scroll sideways\",\"artist\":\"Cobalmoon\",\"album\":\"\","
                            + "\"app\":\"Spotify.exe\",\"pos\":84000,\"dur\":215000,\"updated\":0,\"playing\":true,\"key\":\"t\",\"cover\":\"\"}")
                    .getAsJsonObject()));
            ctx.waitTicks(2);
            check(ctx.computeOnClient(mc -> module("music_hud").hudElements().get(0).isVisible()), "music HUD shows the playing track");
            check(ctx.computeOnClient(mc -> module("inventory_hud").hudElements().get(0).isVisible()), "inventory HUD visible");
            ctx.takeScreenshot("cobalmoon-inventory-music");
            ctx.runOnClient(mc -> {
                module("inventory_hud").setEnabled(false);
                module("music_hud").setEnabled(false);
            });
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.music.NowPlaying.get().track() == null), "music reader stops with the module");
        }

        // --- Kill effects (for mobs too, in the test) and fight analysis: a fight against a mob, ended by the target dying.
        if (runs("Kill effects (for mobs too, in the test) and fight analysis: a fight against a mob, ended by the target dying.")) {
            var kills = new java.util.concurrent.CopyOnWriteArrayList<dev.cobalmoon.api.event.Events.Kill>();
            ctx.runOnClient(mc -> {
                Cobalmoon.api().events().subscribe(dev.cobalmoon.api.event.Events.Kill.class, kills::add);
                for (String id : List.of("kill_lightning", "kill_burst", "kill_sound", "kill_notice")) {
                    module(id).setting("players_only").fromJson(false);
                    module(id).setEnabled(true);
                }
                fights.setting("mobs").fromJson(true);
                fights.setting("timeout").fromJson(3.0);
            });
            server.runCommand("execute as @p at @s run summon minecraft:villager ^ ^ ^2 {NoAI:1b,Silent:1b}");
            ctx.waitTicks(10);
            for (int i = 0; i < 3; i++) {
                ctx.runOnClient(mc -> {
                    if (mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult ehr) mc.gameMode.attack(mc.player, ehr.getEntity());
                });
                ctx.waitTicks(12);
            }
            server.runCommand("kill @e[type=minecraft:villager]");
            ctx.waitTicks(2);
            check(!kills.isEmpty(), "killing the hit villager posted a Kill event");
            // The bolt lives only a few ticks (vanilla picks how many at random), so check that it was spawned.
            check(ctx.computeOnClient(mc -> dev.cobalmoon.core.modules.KillEffectModules.lastBoltId() != 0), "visual lightning bolt spawned");
            check(ctx.computeOnClient(mc -> module("kill_notice").hudElements().get(0).isVisible()), "kill notice shown");
            ctx.takeScreenshot("cobalmoon-kill-effects");
            ctx.runOnClient(mc -> {
                for (String id : List.of("kill_lightning", "kill_burst", "kill_sound", "kill_notice")) module(id).setEnabled(false);
            });
            ctx.waitTicks(77); // death animation or timeout ends the fight
            var latest = ctx.computeOnClient(mc -> fights.history().latest());
            check(latest != null && latest.hits() >= 1 && latest.track().size() > 2,
                    "fight recorded with hits and a replay track: " + latest);
            ctx.takeScreenshot("cobalmoon-fight-summary");

            // Replay viewer inside the editor.
            ctx.getInput().pressKey(RIGHT_SHIFT);
            ctx.waitFor(mc -> Platform.currentEditor() != null);
            ctx.runOnClient(mc -> {
                HudEditor ed = Platform.currentEditor();
                ed.openReplay(fights.history().replays());
                ed.replay().seek(latest.durationMs() / 2000f);
            });
            ctx.waitTicks(3);
            ctx.takeScreenshot("cobalmoon-replay");
            ctx.runOnClient(mc -> Platform.currentEditor().keyPressed(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE, false));
            check(ctx.computeOnClient(mc -> Platform.currentEditor() != null && Platform.currentEditor().replay() == null),
                    "Esc closes the replay but not the editor");
        }

        // --- Shareable code: copy, change something, paste back.
        HudElement fps = module("fps").hudElements().get(0); // also used by the server profile check
        if (runs("Shareable code: copy, change something, paste back.")) {
            ctx.runOnClient(mc -> {
                HudEditor ed = Platform.currentEditor();
                float scale = fps.layout().scale;
                ed.copyCode(dev.cobalmoon.core.share.ConfigShare.Scope.ALL);
                String code = mc.keyboardHandler.getClipboard();
                check(code.startsWith("CBM1:"), "clipboard has a Cobalmoon code");
                fps.layout().setScale(0.5f);
                module("crosshair").setEnabled(false);
                ed.pasteCode();
                check(fps.layout().scale == scale, "pasted code restored the FPS scale: " + fps.layout().scale + " vs " + scale);
                check(module("crosshair").isEnabled(), "pasted code restored module state");
                check(ed.shareStatus().length() > 0, "status shown");
                ed.importCode("not a code");
                check(ed.shareStatus().length() > 0, "bad code reported, not crashed");
            });
            ctx.runOnClient(mc -> Platform.closeScreen());
        }

        // --- Server profiles: off by default; with a rule, joining a matching address switches, leaving goes back,
        // unsaved changes are never dropped, and an address with no rule keeps the active profile.
        if (runs("Server profiles: off by default; with a rule, joining a matching address switches, leaving goes back, unsaved changes are never dropped, and an address with no rule keeps the active profile.")) {
            var profiles = (dev.cobalmoon.core.modules.ServerProfilesModule) module("server_profiles");
            ctx.runOnClient(mc -> {
                var cfgs = dev.cobalmoon.core.CobalmoonClient.configs();
                try {
                    // earlier tests left the live settings changed; start from a saved profile so nothing is "unsaved"
                    String home = cfgs.create("Server test").id();
                    check(!profiles.autoSwitch().get(), "automatic switching starts off");
                    profiles.addRule("example.net", "mode-uhc");
                    profiles.simulateJoin("mc.example.net:25565");
                    check(home.equals(cfgs.activeId()), "off: nothing switches");
                    profiles.autoSwitch().set(true);
                    profiles.simulateJoin("mc.example.net:25565");
                    check("mode-uhc".equals(cfgs.activeId()), "the rule's profile loaded: " + cfgs.activeId() + " (" + profiles.lastNotice() + ")");
                    check(module("coordinates").isEnabled(), "UHC shows coordinates");
                    profiles.simulateLeave();
                    check(home.equals(cfgs.activeId()), "back to the previous profile on leave: " + cfgs.activeId());
                    profiles.simulateJoin("play.other.org");
                    check(home.equals(cfgs.activeId()), "no rule: the active profile stays");
                    profiles.simulateLeave();
                    module("fps").setEnabled(!module("fps").isEnabled()); // an unsaved change
                    profiles.simulateJoin("mc.example.net");
                    check(home.equals(cfgs.activeId()), "unsaved changes: no switch");
                    module("fps").setEnabled(!module("fps").isEnabled());
                    profiles.simulateLeave();
                    profiles.removeRule(0);
                    profiles.autoSwitch().set(false);
                } catch (Exception ex) {
                    throw new AssertionError(ex);
                }
            });
        }

        // --- Training: CPS (clicks counted) and strafe aim (practice target spawned, aim measured).
        if (runs("Training: CPS (clicks counted) and strafe aim (practice target spawned, aim measured).")) {
            var training = (dev.cobalmoon.core.modules.TrainingModule) module("training");
            ctx.runOnClient(mc -> {
                training.setEnabled(true);
                training.configure(dev.cobalmoon.core.modules.TrainingModule.Exercise.CPS, 5);
                training.start();
            });
            ctx.waitTicks(65); // 3 s countdown
            for (int i = 0; i < 12; i++) {
                ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
                ctx.waitTicks(2);
            }
            ctx.waitTicks(90);
            List<String> cpsResult = ctx.computeOnClient(mc -> training.lastResult());
            check(cpsResult.size() >= 3 && cpsResult.stream().anyMatch(l -> l.matches(".*\\D(2|3)\\.\\d.*")),
                    "CPS result around 12 clicks / 5 s: " + cpsResult);
            ctx.takeScreenshot("cobalmoon-training-cps");

            ctx.runOnClient(mc -> {
                training.configure(dev.cobalmoon.core.modules.TrainingModule.Exercise.AIM, 5);
                training.start();
            });
            ctx.waitTicks(65 + 110);
            List<String> aimResult = ctx.computeOnClient(mc -> training.lastResult());
            check(aimResult.size() >= 3 && aimResult.get(1).matches(".*\\D(\\d\\d|100)%.*"),
                    "aim result measured the practice target in front of the player: " + aimResult);
            ctx.takeScreenshot("cobalmoon-training-aim");
            ctx.waitTicks(10);
        }
        if (runs("scripts and theme")) phase6Checks(ctx);
        check(ctx.computeOnClient(mc -> mc.level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                mc.player.getBoundingBox().inflate(10), e -> e.getType().getDescriptionId().equals("entity.minecraft.villager")).isEmpty()),
                "practice target removed afterwards");
    }

    /** Phase 6: example scripts need a grant, then run and draw; theme editor flags unreadable colours. */
    /** The Cobalmoon title screen replaces the vanilla one; the player model turns towards the cursor. */
    private static void titleScreenChecks(ClientGameTestContext ctx) {
        ctx.waitFor(mc -> Platform.screen() instanceof net.minecraft.client.gui.screens.TitleScreen, 20 * 30);
        String type = ctx.computeOnClient(mc -> Platform.screen().getClass().getSimpleName());
        check(type.equals("CobalmoonTitleScreen"), "Cobalmoon title screen is shown, got " + type);
        int buttons = ctx.computeOnClient(mc -> ((dev.cobalmoon.core.compat.CobalmoonTitleScreen) Platform.screen()).menu().buttonBounds().size());
        check(buttons == 5, "title screen has 5 main buttons, got " + buttons);
        double scale = ctx.computeOnClient(mc -> mc.getWindow().getGuiScale());
        int guiW = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth());
        int guiH = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
        ctx.waitTicks(100); // let the Mojang loading overlay fade out
        ctx.getInput().setCursorPos(guiW * 0.05 * scale, guiH * 0.1 * scale);
        ctx.waitTicks(30);
        ctx.takeScreenshot("cobalmoon-title-left");
        ctx.getInput().setCursorPos(guiW * 0.95 * scale, guiH * 0.85 * scale);
        ctx.waitTicks(30);
        ctx.takeScreenshot("cobalmoon-title-right");

        // The rest of the menus share the look: space background, cobalt buttons and sliders.
        ctx.runOnClient(mc -> dev.cobalmoon.core.title.TitleMenu.perform(Platform.screen(), dev.cobalmoon.core.title.TitleMenu.Action.OPTIONS));
        ctx.getInput().setCursorPos(guiW * 0.5 * scale, guiH * 0.18 * scale);
        ctx.waitTicks(20);
        ctx.takeScreenshot("cobalmoon-menu-options");
        ctx.runOnClient(mc -> dev.cobalmoon.core.title.TitleMenu.perform(Platform.screen(), dev.cobalmoon.core.title.TitleMenu.Action.MULTIPLAYER));
        ctx.waitTicks(20);
        ctx.takeScreenshot("cobalmoon-menu-multiplayer");
        ctx.runOnClient(mc -> Platform.setScreen(new net.minecraft.client.gui.screens.TitleScreen()));
        ctx.waitTicks(5);
        String back = ctx.computeOnClient(mc -> Platform.screen().getClass().getSimpleName());
        check(back.equals("CobalmoonTitleScreen"), "back on the Cobalmoon title screen, got " + back);
    }

    private static void phase6Checks(ClientGameTestContext ctx) {
        var script = (dev.cobalmoon.core.script.ScriptModule) module("script.session-timer");
        check(!ctx.computeOnClient(mc -> script.isEnabled()), "example script starts off");
        ctx.runOnClient(mc -> script.setEnabled(true));
        check(!ctx.computeOnClient(mc -> script.isEnabled()), "a script cannot run before its permissions are granted");
        ctx.runOnClient(mc -> script.grantAndEnable());
        ctx.waitTicks(10);
        check(ctx.computeOnClient(mc -> script.isEnabled()), "granted script runs: " + ctx.computeOnClient(mc -> script.status()));
        List<String> lines = ctx.computeOnClient(mc -> script.hudElements().get(0).isVisible()
                ? List.of("visible") : List.of());
        check(!lines.isEmpty(), "script draws its HUD element");
        ctx.takeScreenshot("cobalmoon-script");

        // Theme: an unreadable choice is flagged; reset restores the palette.
        ctx.getInput().pressKey(RIGHT_SHIFT);
        ctx.waitFor(mc -> Platform.currentEditor() != null);
        ctx.runOnClient(mc -> {
            dev.cobalmoon.core.ui.Theme.set("accent", 0xFFFF8A3D);
            dev.cobalmoon.core.ui.Theme.set("night-raised", 0xFF2A1A3A);
        });
        ctx.waitTicks(5);
        ctx.takeScreenshot("cobalmoon-theme");
        ctx.runOnClient(mc -> {
            dev.cobalmoon.core.ui.Theme.set("stone", 0xFF3A3040);
            check(Platform.currentEditor().contrastText().contains("⚠"), "low contrast flagged: " + Platform.currentEditor().contrastText());
            dev.cobalmoon.core.ui.Theme.reset();
            check(!Platform.currentEditor().contrastText().contains("⚠"), "default theme is readable");
            Platform.closeScreen();
        });
    }

    /** Each jar passed through fabric.addMods must belong to a loaded mod. Returns "id version" strings. */
    private static List<String> checkCompatModsLoaded() {
        String prop = System.getProperty("fabric.addMods", "");
        List<Path> jars = java.util.Arrays.stream(prop.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator)))
                .filter(s -> !s.isBlank()).map(s -> Path.of(s).toAbsolutePath().normalize()).toList();
        check(!jars.isEmpty(), "no compatibility mods were passed");
        List<String> loaded = new java.util.ArrayList<>();
        for (Path jar : jars) {
            var match = FabricLoader.getInstance().getAllMods().stream()
                    .filter(m -> m.getOrigin().getKind() == net.fabricmc.loader.api.metadata.ModOrigin.Kind.PATH
                            && m.getOrigin().getPaths().stream().anyMatch(p -> p.toAbsolutePath().normalize().equals(jar)))
                    .findFirst();
            check(match.isPresent(), "compat mod not loaded: " + jar.getFileName());
            loaded.add(match.get().getMetadata().getId() + " " + match.get().getMetadata().getVersion().getFriendlyString());
        }
        return loaded;
    }

    private static int pickerX(dev.cobalmoon.core.ui.ColorPicker p) { return p.bounds()[0]; }

    private static int pickerY(dev.cobalmoon.core.ui.ColorPicker p) { return p.bounds()[1]; }

    /**
     * 26.x: whether SDL text input is on (TextInputManager.textInputEnabled). 1.21.11 (GLFW) always delivers
     * characters and has no such manager, so it counts as on there.
     */
    private static boolean textInputOn(net.minecraft.client.Minecraft mc) {
        try {
            Object manager = mc.getClass().getMethod("textInputManager").invoke(mc);
            var field = manager.getClass().getDeclaredField("textInputEnabled");
            field.setAccessible(true);
            return field.getBoolean(manager);
        } catch (NoSuchMethodException e) {
            return true;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot read text input state", e);
        }
    }

    private static final String[] CRIT_STATE = {""};

    private static Module module(String id) {
        return Cobalmoon.api().modules().get(id).orElseThrow(() -> new AssertionError("missing module " + id));
    }

    private static boolean enabled(ClientGameTestContext ctx, String id) {
        return ctx.computeOnClient(mc -> module(id).isEnabled());
    }

    private static String read(Path p) {
        try {
            return Files.readString(p);
        } catch (Exception e) {
            throw new AssertionError("cannot read " + p, e);
        }
    }

    /** Width of the nearest pig the client knows (0 when none). */
    private static double cobalmoon$pigWidth(net.minecraft.client.Minecraft mc) {
        for (var e : mc.level.entitiesForRendering()) {
            if (net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath().equals("pig")
                    && e.distanceTo(mc.player) < 10) return e.getBbWidth();
        }
        return 0;
    }

    /**
     * {@code -PtestOnly=skies,glow}: only the module blocks whose title contains one of the words run (case does not
     * matter), and the general checks before them are skipped. A quick run while working on one feature; the whole
     * test still runs without it.
     */
    private static final List<String> ONLY = java.util.Arrays.stream(System.getProperty("cobalmoon.test.only", "").split(","))
            .map(s -> s.trim().toLowerCase(java.util.Locale.ROOT)).filter(s -> !s.isEmpty()).toList();

    private static boolean filtered() { return !ONLY.isEmpty(); }

    private static boolean runs(String title) {
        if (ONLY.isEmpty()) return true;
        String t = title.toLowerCase(java.util.Locale.ROOT);
        for (String w : ONLY) if (t.contains(w)) return true;
        return false;
    }

    /** Fails if one of Cobalmoon's shaders did not compile (the game only logs it and draws nothing). */
    private static void checkShadersCompiled() {
        try {
            var log = FabricLoader.getInstance().getGameDir().resolve("logs/latest.log");
            for (String l : java.nio.file.Files.readAllLines(log)) {
                check(!(l.contains("Couldn't compile") && l.contains("cobalmoon:")), "a Cobalmoon shader failed to compile: " + l);
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("Cobalmoon game test failed: " + what);
    }

    /** Pixels of pure magenta (the Glow Outline test colour) in a screenshot. */
    private static long magenta(java.nio.file.Path png) {
        try (var in = java.nio.file.Files.newInputStream(png); var img = com.mojang.blaze3d.platform.NativeImage.read(in)) {
            long n = 0;
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int c = img.getPixel(x, y);
                    int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                    if (r > 230 && g < 30 && b > 230) n++;
                }
            }
            return n;
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }
}
