// Development-only stand-in for the Tauri backend, so the UI can be opened in a normal browser
// (`npm run dev`, then http://localhost:1420). Never included in the app: main.ts only loads it
// in dev mode when the Tauri runtime is absent. All data below is fictional sample data.
import type { Detected, Instance, ModEntry, SearchHit } from "./api";

const instances: Instance[] = [
  {
    id: "pvp-26-3", name: "PvP 26.3", mcVersion: "26.3", loaderVersion: null, cobalmoon: true, gameDir: null,
    memoryMb: null, jvmArgs: [], server: "pvp.example.net", source: null, managed: true, unsupportedLoader: null,
    lastPlayed: Math.floor(Date.now() / 1000) - 3600,
  },
  {
    id: "immersed", name: "Immersed With Shaders", mcVersion: "1.21.11", loaderVersion: "0.18.4", cobalmoon: true,
    gameDir: "C:/Users/demo/curseforge/minecraft/Instances/Immersed", memoryMb: null, jvmArgs: [], server: null,
    source: { kind: "curseforge", path: "C:/Users/demo/curseforge/minecraft/Instances/Immersed" }, managed: false, unsupportedLoader: null,
    lastPlayed: Math.floor(Date.now() / 1000) - 86400 * 3,
  },
  {
    id: "craftoria", name: "Craftoria", mcVersion: "1.21.1", loaderVersion: null, cobalmoon: true,
    gameDir: "C:/Users/demo/curseforge/minecraft/Instances/Craftoria", memoryMb: null, jvmArgs: [], server: null,
    source: { kind: "curseforge", path: "C:/Users/demo/curseforge/minecraft/Instances/Craftoria" }, managed: false,
    unsupportedLoader: "NeoForge 21.1.215",
  },
];

const detected: Detected[] = [
  { kind: "vanilla", name: "fabric-loader-1.21.11", gameDir: "C:/Users/demo/AppData/Roaming/.minecraft", mcVersion: "1.21.11", loader: { kind: "fabric", version: "0.19.2" }, modCount: 5 },
  { kind: "curseforge", name: "Immersed With Shaders", gameDir: "C:/Users/demo/curseforge/minecraft/Instances/Immersed", mcVersion: "1.21.11", loader: { kind: "fabric", version: "0.18.4" }, modCount: 60 },
  { kind: "curseforge", name: "Better MC [NEOFORGE] BMC5", gameDir: "C:/Users/demo/curseforge/minecraft/Instances/BMC5", mcVersion: "1.21.1", loader: { kind: "neoforge", version: "21.1.228" }, modCount: 338 },
  { kind: "modrinth", name: "Fabric 26.3", gameDir: "C:/Users/demo/AppData/Roaming/ModrinthApp/profiles/Fabric 26.3", mcVersion: null, loader: { kind: "unknown" }, modCount: 0 },
  { kind: "prism", name: "Speedrun", gameDir: "C:/Users/demo/AppData/Roaming/PrismLauncher/instances/Speedrun/minecraft", mcVersion: "26.3", loader: { kind: "fabric", version: "0.20.1" }, modCount: 25 },
];

const mods: Record<string, ModEntry[]> = {
  "pvp-26-3": [
    { fileName: "sodium-fabric-0.9.2+mc26.3.jar", path: "/i/pvp/mods/sodium.jar", id: "sodium", name: "Sodium", version: "0.9.2+mc26.3", location: "instance", removable: true, enabled: true, fabric: true },
    { fileName: "lithium-fabric-0.26.3+mc26.3.jar", path: "/i/pvp/mods/lithium.jar", id: "lithium", name: "Lithium", version: "0.26.3+mc26.3", location: "instance", removable: true, enabled: true, fabric: true },
  ],
  immersed: [
    { fileName: "iris-fabric-1.10.8.jar", path: "/cf/immersed/mods/iris.jar", id: "iris", name: "Iris", version: "1.10.8+mc1.21.11", location: "instance", removable: false, enabled: true, fabric: true },
    { fileName: "old-forge-thing.jar", path: "/cf/immersed/mods/old.jar", id: null, name: null, version: null, location: "instance", removable: false, enabled: true, fabric: false },
    { fileName: "entityculling-1.12.1.jar", path: "/extra/immersed/entityculling.jar", id: "entityculling", name: "EntityCulling", version: "1.12.1", location: "cobalmoon", removable: true, enabled: true, fabric: true },
  ],
};


// ---- profile contents (dev only) ----
const now = () => Math.floor(Date.now() / 1000);
const packs: Record<string, any[]> = {
  "pvp-26-3": [
    { fileName: "Cobalt PvP 16x.zip", path: "/i/pvp/resourcepacks/Cobalt PvP 16x.zip", enabled: true, folder: false, size: 812000, editable: true },
    { fileName: "Low Fire.zip", path: "/i/pvp/resourcepacks/Low Fire.zip", enabled: false, folder: false, size: 41000, editable: true },
  ],
  immersed: [{ fileName: "Shaders Fix.zip", path: "/cf/immersed/resourcepacks/Shaders Fix.zip", enabled: true, folder: false, size: 22000, editable: false }],
};
const NL = String.fromCharCode(10);
const configs: Record<string, Record<string, string>> = {
  "pvp-26-3": {
    "sodium-options.json": JSON.stringify({ quality: { weather_quality: "FAST", leaves_quality: "FAST", enable_vignette: false }, advanced: { use_block_face_culling: true, cpu_render_ahead_limit: 3 }, notifications: { has_seen_donation_prompt: true } }, null, 2),
    "lithium.properties": ["# Lithium configuration", "mixin.ai.pathing=true", "mixin.gen=true", ""].join(NL),
    "xaero/minimap.toml": ["# Xaero Minimap", "[display]", "enabled = true", "size = 128   # pixels", 'position = "top-right"', "", "[radar]", "show_players = true", "range = 64", ""].join(NL),
    "notes.txt": ["Free text: no visual view, edit as text.", ""].join(NL),
  },
  immersed: { "iris.properties": ["shaderPack=ComplementaryReimagined.zip", "enableShaders=true", ""].join(NL) },
};
const backups: Record<string, any[]> = {};
const trash: Record<string, any[]> = { "pvp-26-3": [] };

const hits: SearchHit[] = [
  { projectId: "AANobbMI", slug: "sodium", title: "Sodium", description: "The fastest and most compatible rendering optimization mod for Minecraft.", iconUrl: null, downloads: 98_000_000, author: "jellysquid3" },
  { projectId: "mOgUt4GM", slug: "modmenu", title: "Mod Menu", description: "Adds a mod menu to view the list of mods you have installed.", iconUrl: null, downloads: 52_300_000, author: "Prospector" },
  { projectId: "NNAgCjsB", slug: "entityculling", title: "Entity Culling", description: "Using async path-tracing to skip rendering Tiles/Entities that are not visible.", iconUrl: null, downloads: 41_000_000, author: "tr7zw" },
];


// Sample skins drawn on the fly (dev only): a simple figure in the given colours, 64x64 like a real skin.
function sampleSkin(skin: string, hair: string, shirt: string, pants: string): string {
  const c = document.createElement("canvas");
  c.width = 64;
  c.height = 64;
  const g = c.getContext("2d")!;
  const box = (col: string, x: number, y: number, w: number, h: number) => { g.fillStyle = col; g.fillRect(x, y, w, h); };
  box(skin, 0, 8, 32, 8); box(hair, 8, 0, 16, 8); box(hair, 0, 8, 32, 3); box("#1b2340", 10, 12, 2, 1); box("#1b2340", 12, 12, 0, 0); box("#1b2340", 13, 12, 2, 1);
  box(shirt, 16, 20, 24, 12); box(skin, 40, 20, 16, 12); box(shirt, 40, 20, 16, 4); box(skin, 32, 52, 16, 12); box(shirt, 32, 52, 16, 4);
  box(pants, 0, 20, 16, 12); box(pants, 16, 52, 16, 12);
  return c.toDataURL("image/png");
}
let skinId = 1;
const mkSkin = (name: string, source: string, colors: [string, string, string, string], variant = "classic") =>
  ({ id: String(skinId++).padStart(40, "0"), name, variant, source, textureUrl: null, added: 0, png: sampleSkin(...colors) });
let skinLibrary: any[] = [];
const skinDefaults = () => [
  mkSkin("Steve", "default", ["#c69b7b", "#3b2a1a", "#2bb5b0", "#3a3a8c"]),
  mkSkin("Alex", "default", ["#e8c1a0", "#d26e2a", "#5aa040", "#6b4a2b"], "slim"),
  mkSkin("Ari", "default", ["#d9a77f", "#2d2d2d", "#c94f6d", "#2f3b55"]),
  mkSkin("Efe", "default", ["#8a5a3b", "#1a1a1a", "#e6b53a", "#3d5a80"], "slim"),
  mkSkin("Kai", "default", ["#b5835a", "#4a2f1d", "#e07a5f", "#2b2d42"]),
  mkSkin("Makena", "default", ["#6b4226", "#141414", "#81b29a", "#3d405b"], "slim"),
  mkSkin("Noor", "default", ["#a0704f", "#2a1a10", "#9b5de5", "#22223b"], "slim"),
  mkSkin("Sunny", "default", ["#f1c9a5", "#f2c14e", "#f78154", "#4d9de0"]),
  mkSkin("Zuri", "default", ["#5c3a21", "#111111", "#52E0D0", "#10182C"]),
];
const currentSkin = () => mkSkin("DemoPlayer", "current", ["#c69b7b", "#7486B8", "#52E0D0", "#10182C"]);

const handlers: Record<string, (a: any) => unknown> = {
  get_settings: () => ({ clientId: "", coreModsDir: "", reduceMotion: false, defaultMemoryMb: 4096, theme: {} }),
  save_settings: (a) => a.settings,
  list_accounts: () => [{ uuid: "0", name: "DemoPlayer", xuid: "" }],
  list_versions: () => ["26.3", "26.2", "26.1.2", "1.21.11", "1.21.10", "1.21.1", "1.20.1"].map((id) => ({ id, cobalmoon: id === "26.3" || id === "1.21.11" })),
  list_instances: () => instances,
  detect_installations: () => new Promise((r) => setTimeout(() => r(detected), 400)),
  list_mods: (a) => mods[a.instanceId] ?? [],
  modrinth_search: () => hits,
  modrinth_install: () => new Promise((r) => setTimeout(() => r({ installed: ["sodium-fabric-0.9.2+mc26.3.jar", "fabric-api-0.166.2+26.3.jar"], warnings: [] }), 600)),
  import_installation: (a) => ({ ...instances[1], id: "imported", name: a.detected.name }),
  skins_library: () => skinLibrary,
  skins_defaults: () => new Promise((r) => setTimeout(() => r(skinDefaults()), 500)),
  skin_lookup: (a) =>
    new Promise((res, rej) => setTimeout(() => (a.name.toLowerCase() === "nadie" ? rej(`No existe ningún jugador llamado «${a.name}».`) : res(mkSkin(a.name, "player", ["#d8a77c", "#5b3a29", "#e94f37", "#393e41"]))), 400)),
  skin_import_file: () => { const s = mkSkin("mi-skin", "upload", ["#f0d0b0", "#222222", "#ffd166", "#06d6a0"]); skinLibrary = [s, ...skinLibrary]; return s; },
  skin_save: (a) => { const s = { ...a.skin, png: sampleSkin("#c69b7b", "#555555", "#888888", "#444444") }; skinLibrary = [s, ...skinLibrary.filter((x) => x.id !== s.id)]; return s; },
  skin_forget: (a) => { skinLibrary = skinLibrary.filter((x) => x.id !== a.id); return null; },
  skin_current: () => currentSkin(),
  // Like the backend: the applied skin becomes the current one and is remembered in the library.
  skin_apply: (a) =>
    new Promise((r) =>
      setTimeout(() => {
        const s = { ...a.skin, variant: a.variant, png: sampleSkin("#d8a77c", "#5b3a29", "#e94f37", "#393e41") };
        skinLibrary = [s, ...skinLibrary.filter((x) => x.id !== s.id)];
        r(s);
      }, 500),
    ),
  skin_reset: () => null,
  profile_summary: (a) => {
    const m = mods[a.instanceId] ?? [], p = packs[a.instanceId] ?? [];
    return { mods: m.length, modsEnabled: m.filter((x) => x.enabled).length, packs: p.length, packsEnabled: p.filter((x) => x.enabled).length, configs: Object.keys(configs[a.instanceId] ?? {}).length, trash: (trash[a.instanceId] ?? []).length };
  },
  mod_set_enabled: (a) => {
    const m = (mods[a.instanceId] ?? []).find((x) => x.path === a.path)!;
    m.enabled = a.enabled;
    m.fileName = a.enabled ? m.fileName.replace(/.disabled$/, "") : m.fileName + ".disabled";
    return m.fileName;
  },
  mods_check: (a) =>
    new Promise((r) =>
      setTimeout(() => r((mods[a.instanceId] ?? []).map((m) => ({
        path: m.path, projectId: m.id, currentVersion: m.version,
        update: m.id === "lithium" ? "0.26.4+mc26.3" : null,
        compatible: m.fabric ? (m.id === "iris" ? false : true) : null,
        note: m.id === "iris" ? "Esta versión no declara compatibilidad con Minecraft 1.21.11." : null,
      }))), 700),
    ),
  mod_update: (a) => new Promise((r) => setTimeout(() => { const m = (mods[a.instanceId] ?? []).find((x) => x.path === a.path)!; m.version = "0.26.4+mc26.3"; m.fileName = "lithium-fabric-0.26.4+mc26.3.jar"; m.id = "lithium-updated"; r(m.fileName); }, 600)),
  remove_mod: (a) => { const list = mods[a.instanceId] ?? []; const m = list.find((x) => x.path === a.path)!; mods[a.instanceId] = list.filter((x) => x !== m); (trash[a.instanceId] ??= []).unshift({ id: String(Date.now()), name: m.fileName, kind: "mod", originalDir: "/i/pvp/mods", deletedAt: now() }); return null; },
  packs_list: (a) => packs[a.instanceId] ?? [],
  pack_set_enabled: (a) => { (packs[a.instanceId] ?? []).forEach((p) => p.fileName === a.name && (p.enabled = a.enabled)); return null; },
  pack_add_file: () => { throw "devMock: elige archivos en la app real"; },
  pack_remove: (a) => { packs[a.instanceId] = (packs[a.instanceId] ?? []).filter((p) => p.fileName !== a.name); const e = { id: String(Date.now()), name: a.name, kind: "resourcepack", originalDir: "/i/pvp/resourcepacks", deletedAt: now() }; (trash[a.instanceId] ??= []).unshift(e); return e; },
  packs_search: () => new Promise((r) => setTimeout(() => r([
    { projectId: "pk1", slug: "faithful-32x", title: "Faithful 32x", description: "Las texturas de siempre, el doble de nítidas.", iconUrl: null, downloads: 9_200_000, author: "Faithful" },
    { projectId: "pk2", slug: "fresh-animations", title: "Fresh Animations", description: "Animaciones nuevas para los mobs.", iconUrl: null, downloads: 4_100_000, author: "FreshLX" },
  ]), 400)),
  pack_install: (a) => new Promise((r) => setTimeout(() => { const name = a.project === "pk1" ? "Faithful 32x.zip" : "Fresh Animations.zip"; (packs[a.instanceId] ??= []).push({ fileName: name, path: "/i/pvp/resourcepacks/" + name, enabled: false, folder: false, size: 3_400_000, editable: true }); r(name); }, 600)),
  configs_list: (a) => Object.entries(configs[a.instanceId] ?? {}).map(([path, text]) => ({ path, format: path.split(".").pop(), size: text.length, modified: now() - 7200 })),
  config_read: (a) => configs[a.instanceId][a.path],
  config_save: (a) => {
    const key = a.instanceId + "/" + a.path;
    const b = { id: String(Date.now()), created: now(), size: configs[a.instanceId][a.path].length, text: configs[a.instanceId][a.path] };
    (backups[key] ??= []).unshift(b);
    configs[a.instanceId][a.path] = a.text;
    return b;
  },
  config_backups: (a) => backups[a.instanceId + "/" + a.path] ?? [],
  config_restore: (a) => { const key = a.instanceId + "/" + a.path; const b = (backups[key] ?? []).find((x) => x.id === a.id)!; const cur = { id: String(Date.now()), created: now(), size: configs[a.instanceId][a.path].length, text: configs[a.instanceId][a.path] }; configs[a.instanceId][a.path] = b.text; backups[key].unshift(cur); return null; },
  trash_list: (a) => trash[a.instanceId] ?? [],
  trash_restore: (a) => { const list = trash[a.instanceId] ?? []; const e = list.find((x) => x.id === a.id)!; trash[a.instanceId] = list.filter((x) => x !== e); return e.name; },
  update_instance: (a) => { const i = instances.findIndex((x) => x.id === a.instance.id); instances[i] = a.instance; return a.instance; },
  remove_instance: (a) => { const i = instances.findIndex((x) => x.id === a.id); if (i >= 0) instances.splice(i, 1); return null; },
  "plugin:event|listen": () => 1,
  "plugin:event|unlisten": () => null,
  "plugin:dialog|open": () => null,
};

let nextId = 1;
(window as any).__TAURI_INTERNALS__ = {
  invoke: async (cmd: string, args: unknown) => {
    const h = handlers[cmd];
    if (!h) throw `devMock: ${cmd} is not mocked`;
    return h(args);
  },
  transformCallback: () => nextId++,
  unregisterCallback: () => {},
  metadata: { currentWindow: { label: "main" }, currentWebview: { label: "main", windowLabel: "main" } },
};
(window as any).__TAURI_EVENT_PLUGIN_INTERNALS__ = { unregisterListener: () => {} };
console.info("Cobalmoon devMock active: sample data, no backend.");
