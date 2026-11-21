<script lang="ts">
  import { onMount } from "svelte";
  import {
    api,
    events,
    errorText,
    type Account,
    type Instance,
    type LaunchProgress,
    type Settings,
    type VersionOption,
  } from "./lib/api";
  import HomeView from "./lib/HomeView.svelte";
  import Icon from "./lib/Icon.svelte";
  import ImportDialog from "./lib/ImportDialog.svelte";
  import ProfileBadge from "./lib/ProfileBadge.svelte";
  import ProfileView from "./lib/ProfileView.svelte";
  import SkinsPanel from "./lib/SkinsPanel.svelte";
  import { THEME_TOKENS, applyTheme, color, contrastWarnings } from "./lib/theme";

  type Page = "home" | "profile" | "skins";

  let page = $state<Page>("home");
  let showImport = $state(false);
  let showNew = $state(false);
  let showSettings = $state(false);

  let settings = $state<Settings | null>(null);
  let accounts = $state<Account[]>([]);
  let instances = $state<Instance[]>([]);
  let loaded = $state(false);
  let versions = $state<VersionOption[]>([]);
  let selectedId = $state<string | null>(null);
  let accountUuid = $state<string | null>(null);

  let progress = $state<Record<string, LaunchProgress>>({});
  let running = $state<Record<string, boolean>>({});
  let launchingId = $state<string | null>(null);
  let logs = $state<string[]>([]);
  let error = $state<string | null>(null);
  let loggingIn = $state(false);

  let newName = $state("PvP");
  let newVersion = $state("26.3");
  let newServer = $state("");
  let newGameDir = $state("");

  const selected = $derived(instances.find((i) => i.id === selectedId) ?? null);
  const account = $derived(accounts.find((a) => a.uuid === accountUuid) ?? accounts[0] ?? null);
  const quick = $derived(
    [...instances].sort((a, b) => (b.lastPlayed ?? 0) - (a.lastPlayed ?? 0) || a.name.localeCompare(b.name)).slice(0, 5),
  );
  const title = $derived(page === "skins" ? "Skins" : page === "profile" && selected ? selected.name : "Inicio");

  $effect(() => {
    if (settings?.reduceMotion) document.documentElement.setAttribute("data-reduce-motion", "");
    else document.documentElement.removeAttribute("data-reduce-motion");
    applyTheme(settings?.theme ?? {});
  });

  const themeWarnings = $derived(settings ? contrastWarnings(settings.theme ?? {}) : []);

  function setThemeColor(key: string, value: string) {
    if (!settings) return;
    settings.theme = { ...(settings.theme ?? {}), [key]: value.toUpperCase() };
  }

  async function refresh() {
    [settings, accounts, instances] = await Promise.all([api.getSettings(), api.listAccounts(), api.listInstances()]);
    accountUuid ??= accounts[0]?.uuid ?? null;
    loaded = true;
  }

  onMount(() => {
    refresh().catch((e) => ((error = errorText(e)), (loaded = true)));
    api
      .listVersions()
      .then((v) => (versions = v))
      .catch(() => (versions = [{ id: "26.3", cobalmoon: true }, { id: "1.21.11", cobalmoon: true }]));
    const offs = [
      events.onProgress((p) => (progress[p.instanceId] = p)),
      events.onLog((l) => {
        logs.push(l.line);
        if (logs.length > 800) logs.splice(0, logs.length - 800);
      }),
      events.onExit((x) => {
        running[x.instanceId] = false;
        delete progress[x.instanceId];
        logs.push(`[Cobalmoon] El juego se cerró (código ${x.code ?? "?"})${x.error ? `: ${x.error}` : ""}`);
      }),
    ];
    return () => offs.forEach((p) => p.then((off) => off()));
  });

  function openProfile(id: string) {
    selectedId = id;
    page = "profile";
  }

  async function login() {
    error = null;
    loggingIn = true;
    try {
      const acc = await api.login();
      accounts = await api.listAccounts();
      accountUuid = acc.uuid;
    } catch (e) {
      error = errorText(e);
    } finally {
      loggingIn = false;
    }
  }

  async function logout(uuid: string) {
    await api.logout(uuid);
    accounts = await api.listAccounts();
    accountUuid = accounts[0]?.uuid ?? null;
  }

  async function play(id: string) {
    if (!account) return;
    error = null;
    launchingId = id;
    logs = [];
    running[id] = true;
    try {
      await api.launch(id, account.uuid);
      instances = await api.listInstances(); // last played
    } catch (e) {
      running[id] = false;
      delete progress[id];
      error = errorText(e);
    } finally {
      launchingId = null;
    }
  }

  async function createProfile(e: SubmitEvent) {
    e.preventDefault();
    try {
      const inst = await api.createInstance({ name: newName, mcVersion: newVersion, server: newServer, gameDir: newGameDir });
      instances = await api.listInstances();
      showNew = false;
      newServer = "";
      newGameDir = "";
      openProfile(inst.id);
    } catch (err) {
      error = errorText(err);
    }
  }

  async function removeProfile(id: string) {
    const inst = instances.find((i) => i.id === id);
    if (!confirm(`¿Quitar «${inst?.name ?? id}» de la biblioteca?\n\nSus archivos (mundos, mods, configuración) se quedan en el disco.`)) return;
    try {
      await api.removeInstance(id);
      instances = await api.listInstances();
      page = "home";
      selectedId = null;
    } catch (err) {
      error = errorText(err);
    }
  }

  function updated(inst: Instance) {
    instances = instances.map((i) => (i.id === inst.id ? inst : i));
  }

  async function saveSettings(e: SubmitEvent) {
    e.preventDefault();
    if (!settings) return;
    try {
      settings = await api.saveSettings($state.snapshot(settings));
      showSettings = false;
    } catch (err) {
      error = errorText(err);
    }
  }

  function supported(v: string) {
    return versions.find((x) => x.id === v)?.cobalmoon ?? false;
  }
</script>

<div class="shell">
  <nav class="rail" aria-label="Navegación principal">
    <button class="logo" onclick={() => (page = "home")} title="Cobalmoon Client" aria-label="Inicio">
      <img src="/logo.svg" alt="" width="34" height="34" />
    </button>
    <button class="nav" class:on={page === "home"} onclick={() => (page = "home")} aria-label="Inicio" title="Inicio"><Icon name="home" size={20} /></button>
    <button class="nav" class:on={page === "skins"} onclick={() => (page = "skins")} aria-label="Skins" title="Skins"><Icon name="shirt" size={20} /></button>
    <span class="sep"></span>
    <div class="quick">
      {#each quick as inst (inst.id)}
        <button class="nav profile" class:on={page === "profile" && selectedId === inst.id} onclick={() => openProfile(inst.id)} title={inst.name} aria-label={`Perfil ${inst.name}`}>
          <ProfileBadge name={inst.name} size={36} running={running[inst.id]} />
        </button>
      {/each}
      <button class="nav add" onclick={() => (showNew = true)} title="Nuevo perfil" aria-label="Nuevo perfil"><Icon name="plus" size={20} /></button>
    </div>
    <span class="grow"></span>
    <button class="nav" onclick={() => (showSettings = true)} aria-label="Ajustes" title="Ajustes"><Icon name="settings" size={20} /></button>
  </nav>

  <div class="content">
    <header class="topbar">
      <div class="crumbs">
        {#if page === "profile" && selected}
          <button class="crumb" onclick={() => (page = "home")}>Biblioteca</button>
          <Icon name="chevron" size={14} />
        {/if}
        <span class="title">{title}</span>
      </div>
      <span class="grow"></span>
      {#if account}
        <div class="account">
          <span class="avatar" aria-hidden="true">{account.name.slice(0, 1).toUpperCase()}</span>
          <span class="acc-text">
            <strong>{account.name}</strong>
            <span class="hint">Cuenta Microsoft</span>
          </span>
          {#if accounts.length > 1}
            <select class="input" bind:value={accountUuid} aria-label="Cambiar de cuenta">
              {#each accounts as a (a.uuid)}<option value={a.uuid}>{a.name}</option>{/each}
            </select>
          {/if}
          <button class="btn ghost icon" onclick={() => logout(account.uuid)} title="Cerrar sesión" aria-label="Cerrar sesión"><Icon name="logout" size={18} /></button>
        </div>
      {:else}
        <button class="btn primary" disabled={loggingIn} onclick={login}>
          <Icon name="user" size={16} /> {loggingIn ? "Esperando al navegador…" : "Iniciar sesión con Microsoft"}
        </button>
      {/if}
    </header>

    <main class="page">
      {#if error}
        <div class="banner error" role="alert">
          <Icon name="alert" />
          <span class="grow">{error}</span>
          <button class="btn ghost icon" onclick={() => (error = null)} aria-label="Cerrar aviso"><Icon name="x" size={14} /></button>
        </div>
      {/if}

      {#if page === "skins"}
        <SkinsPanel {account} />
      {:else if page === "profile" && selected}
        <ProfileView
          instance={selected}
          {account}
          running={!!running[selected.id]}
          progress={progress[selected.id]}
          launching={launchingId === selected.id}
          supported={supported(selected.mcVersion)}
          {logs}
          onplay={() => play(selected.id)}
          onremove={() => removeProfile(selected.id)}
          onupdated={updated}
        />
      {:else}
        <HomeView
          {instances}
          loading={!loaded}
          {account}
          {running}
          {launchingId}
          onopen={openProfile}
          onplay={play}
          onnew={() => (showNew = true)}
          onimport={() => (showImport = true)}
        />
      {/if}
    </main>
  </div>
</div>

<svelte:window
  onkeydown={(e) => {
    if (e.key !== "Escape") return;
    showNew = false;
    showSettings = false;
  }}
/>

{#if showNew}
  <div class="backdrop" role="presentation" onclick={(e) => e.target === e.currentTarget && (showNew = false)}>
    <form class="dialog" onsubmit={createProfile}>
      <h2>Nuevo perfil</h2>
      <label class="field"><span>Nombre</span><input bind:value={newName} required maxlength="40" /></label>
      <label class="field">
        <span>Versión de Minecraft</span>
        <select bind:value={newVersion}>
          {#each versions as v (v.id)}
            <option value={v.id}>{v.id}{v.cobalmoon ? " — Cobalmoon" : ""}</option>
          {/each}
        </select>
      </label>
      <label class="field">
        <span>Servidor (opcional, se conecta al iniciar)</span>
        <input bind:value={newServer} placeholder="mc.ejemplo.net" />
      </label>
      <label class="field">
        <span>Carpeta del juego (opcional, para usar una instalación existente)</span>
        <input bind:value={newGameDir} placeholder="Por defecto: carpeta propia del perfil" />
      </label>
      <div class="actions">
        <button type="button" class="btn ghost" onclick={() => (showNew = false)}>Cancelar</button>
        <button type="submit" class="btn primary">Crear</button>
      </div>
    </form>
  </div>
{/if}

{#if showImport}
  <ImportDialog
    {instances}
    versions={versions}
    onclose={() => (showImport = false)}
    onimported={async (inst) => {
      instances = await api.listInstances();
      showImport = false;
      openProfile(inst.id);
    }}
  />
{/if}

{#if showSettings && settings}
  <div class="backdrop" role="presentation" onclick={(e) => e.target === e.currentTarget && (showSettings = false)}>
    <form class="dialog" onsubmit={saveSettings}>
      <h2>Ajustes</h2>
      <label class="field">
        <span>Client ID de Azure (inicio de sesión Microsoft)</span>
        <input bind:value={settings.clientId} placeholder="00000000-0000-0000-0000-000000000000" spellcheck="false" />
        <small class="hint">Vacío: el de Cobalmoon. Es público, no un secreto. Cómo crear uno propio: docs/azure-app.md</small>
      </label>
      <label class="field">
        <span>Carpeta del mod núcleo (desarrollo)</span>
        <input bind:value={settings.coreModsDir} placeholder="Vacío: usar el incluido con el launcher" spellcheck="false" />
      </label>
      <label class="field">
        <span>Memoria por defecto (MB)</span>
        <input type="number" min="1024" step="512" bind:value={settings.defaultMemoryMb} />
      </label>
      <label class="check"><input type="checkbox" class="switch" bind:checked={settings.reduceMotion} /> Reducir animaciones</label>
      <fieldset class="theme">
        <legend>Tema del launcher</legend>
        <div class="swatches">
          {#each Object.entries(THEME_TOKENS) as [key, token] (key)}
            <label class="swatch">
              <input type="color" value={color(settings.theme ?? {}, key).toLowerCase()} oninput={(e) => setThemeColor(key, e.currentTarget.value)} />
              <span>{token.label}</span>
            </label>
          {/each}
        </div>
        {#if themeWarnings.length}
          <ul class="warnings" role="status">{#each themeWarnings as w (w)}<li>⚠ Contraste bajo — {w}</li>{/each}</ul>
        {:else}
          <p class="hint">Contraste correcto (WCAG AA).</p>
        {/if}
        <button type="button" class="btn ghost" onclick={() => settings && (settings.theme = {})}>Restablecer tema Cobalmoon</button>
      </fieldset>
      <p class="hint">Cobalmoon no recoge telemetría. Tus tokens se guardan en el almacén de credenciales del sistema.</p>
      <p class="hint legal">NO ES UN PRODUCTO OFICIAL DE MINECRAFT. NO APROBADO POR NI ASOCIADO CON MOJANG O MICROSOFT.<br />Cobalmoon Client es un proyecto independiente; su autor es el único responsable de él.<br />Contacto: cobalmoon.client@gmail.com</p>
      <div class="actions">
        <button type="button" class="btn ghost" onclick={() => (showSettings = false)}>Cancelar</button>
        <button type="submit" class="btn primary">Guardar</button>
      </div>
    </form>
  </div>
{/if}

<style>
  .shell {
    display: grid;
    grid-template-columns: 68px 1fr;
    height: 100%;
  }

  /* ---- rail ----------------------------------------------------------------------------------- */
  .rail {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 6px;
    padding: 12px 0;
    background: var(--cm-color-night-sunken);
    border-right: 1px solid var(--cb-line);
    min-height: 0;
  }
  .logo {
    padding: 0;
    margin-bottom: 8px;
    border: 0;
    background: none;
    cursor: pointer;
  }
  .logo img {
    display: block;
    border-radius: 10px;
  }
  .nav {
    position: relative;
    display: grid;
    place-items: center;
    width: 44px;
    height: 44px;
    border: 0;
    border-radius: 12px;
    background: transparent;
    color: var(--cm-color-lunar);
    cursor: pointer;
    transition: background var(--cm-motion-fast) var(--cm-motion-easing), color var(--cm-motion-fast) var(--cm-motion-easing);
  }
  .nav:hover {
    background: var(--cm-color-night-raised);
    color: var(--cm-color-stone);
  }
  .nav.on {
    background: color-mix(in srgb, var(--cm-color-accent) 22%, transparent);
    color: var(--cb-sky);
  }
  .nav.on::before {
    content: "";
    position: absolute;
    left: -12px;
    top: 10px;
    bottom: 10px;
    width: 3px;
    border-radius: 0 3px 3px 0;
    background: var(--cm-color-accent);
  }
  .nav.profile.on {
    background: transparent;
  }
  .nav.add {
    border: 1px dashed var(--cb-line-strong);
  }
  .sep {
    width: 28px;
    height: 1px;
    margin: 6px 0;
    background: var(--cb-line-strong);
  }
  .quick {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 6px;
    overflow-y: auto;
    min-height: 0;
  }
  .grow {
    flex: 1;
  }

  /* ---- content -------------------------------------------------------------------------------- */
  .content {
    display: flex;
    flex-direction: column;
    min-width: 0;
    min-height: 0;
  }
  .topbar {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 12px 26px;
    min-height: 62px;
    border-bottom: 1px solid var(--cb-line);
  }
  .crumbs {
    display: flex;
    align-items: center;
    gap: 6px;
    min-width: 0;
    color: var(--cm-color-lunar);
  }
  .crumb {
    padding: 0;
    border: 0;
    background: none;
    color: var(--cm-color-lunar);
    cursor: pointer;
  }
  .crumb:hover {
    color: var(--cm-color-stone);
  }
  .title {
    font-size: 16px;
    font-weight: 600;
    color: var(--cm-color-stone);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .account {
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 5px 6px 5px 6px;
    border-radius: 12px;
    border: 1px solid var(--cb-line);
    background: var(--cm-color-night-raised);
  }
  .avatar {
    display: grid;
    place-items: center;
    width: 32px;
    height: 32px;
    border-radius: 9px;
    background: linear-gradient(140deg, var(--cb-sky), var(--cm-color-accent));
    color: #fff;
    font-weight: 700;
  }
  .acc-text {
    display: grid;
    line-height: 1.2;
  }
  .account select {
    padding: 4px 8px;
  }
  .page {
    flex: 1;
    min-height: 0;
    display: flex;
    flex-direction: column;
    gap: 14px;
    padding: 22px 26px;
    overflow-y: auto;
  }

  /* ---- dialogs -------------------------------------------------------------------------------- */
  .actions {
    display: flex;
    justify-content: flex-end;
    gap: var(--cm-space-sm);
  }
  .check {
    display: flex;
    gap: 10px;
    align-items: center;
  }
  .theme {
    border: 1px solid var(--cb-line-strong);
    border-radius: var(--cm-radius-md);
    padding: 10px 12px;
    display: grid;
    gap: 10px;
  }
  .theme legend {
    color: var(--cm-color-lunar);
    font-size: 12px;
    padding: 0 4px;
  }
  .swatches {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(130px, 1fr));
    gap: 6px 10px;
  }
  .swatch {
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 13px;
    cursor: pointer;
  }
  .swatch input {
    width: 26px;
    height: 22px;
    padding: 0;
    border: 1px solid var(--cb-line-strong);
    border-radius: var(--cm-radius-sm);
    background: none;
    cursor: pointer;
  }
  .warnings {
    margin: 0;
    padding-left: 16px;
    color: var(--cm-color-warning);
    font-size: 12px;
  }

  @media (max-width: 960px) {
    .topbar,
    .page {
      padding-left: 18px;
      padding-right: 18px;
    }
    .acc-text {
      display: none;
    }
  }
</style>
