<script lang="ts">
  import { overallProgress, SOURCE_LABEL, STAGE_LABEL, type Account, type Instance, type LaunchProgress } from "./api";
  import Icon from "./Icon.svelte";
  import ProfileBadge from "./ProfileBadge.svelte";
  import ConfigTab from "./profile/ConfigTab.svelte";
  import ModsTab from "./profile/ModsTab.svelte";
  import OverviewTab from "./profile/OverviewTab.svelte";
  import PacksTab from "./profile/PacksTab.svelte";

  type Section = "overview" | "mods" | "packs" | "config" | "log";

  let {
    instance,
    account,
    running,
    progress,
    launching,
    supported,
    logs,
    onplay,
    onremove,
    onupdated,
  }: {
    instance: Instance;
    account: Account | null;
    running: boolean;
    progress: LaunchProgress | undefined;
    launching: boolean;
    supported: boolean;
    logs: string[];
    onplay: () => void;
    onremove: () => void;
    onupdated: (inst: Instance) => void;
  } = $props();

  let section = $state<Section>("overview");
  let revision = $state(0);
  let pendingRestart = $state(false);
  let menuOpen = $state(false);
  let logEl = $state<HTMLPreElement>();

  const sections: { id: Section; label: string; icon: "info" | "puzzle" | "layers" | "sliders" | "terminal" }[] = [
    { id: "overview", label: "Resumen", icon: "info" },
    { id: "mods", label: "Mods", icon: "puzzle" },
    { id: "packs", label: "Paquetes de recursos", icon: "layers" },
    { id: "config", label: "Configuración", icon: "sliders" },
    { id: "log", label: "Registro", icon: "terminal" },
  ];

  $effect(() => {
    void instance.id;
    section = "overview";
    pendingRestart = false;
    menuOpen = false;
  });

  // Changes made while the game runs only apply after a restart; the notice clears when it closes.
  $effect(() => {
    if (!running) pendingRestart = false;
  });

  $effect(() => {
    void logs.length;
    if (section === "log" && logEl) logEl.scrollTop = logEl.scrollHeight;
  });

  function changed(_what: string) {
    revision++;
    if (running) pendingRestart = true;
  }

  const pct = $derived(progress ? Math.round(overallProgress(progress) * 100) : 0);
</script>

<div class="profile">
  <header class="hero">
    <ProfileBadge name={instance.name} size={64} {running} />
    <div class="who">
      <h1>{instance.name}</h1>
      <div class="meta">
        <span class="chip">Minecraft {instance.mcVersion}</span>
        <span class="chip">{instance.unsupportedLoader ?? "Fabric"}</span>
        {#if instance.cobalmoon && supported}<span class="chip accent">Cobalmoon</span>{/if}
        {#if instance.server}<span class="chip">{instance.server}</span>{/if}
        {#if instance.source}<span class="chip">{SOURCE_LABEL[instance.source.kind]} · {instance.managed ? "copia" : "en su sitio"}</span>{/if}
      </div>
    </div>
    <div class="launch">
      {#if progress}
        <div class="prog" role="progressbar" aria-valuenow={pct} aria-valuemin="0" aria-valuemax="100" aria-label="Preparando el juego">
          <div class="bar" style:width="{pct}%"></div>
          <span>{STAGE_LABEL[progress.stage]} {#if progress.total > 1}({progress.done}/{progress.total}){/if}</span>
        </div>
      {/if}
      <button class="btn primary play" disabled={!account || running || launching || !!instance.unsupportedLoader} onclick={onplay}>
        <Icon name="play" size={18} />
        {running ? "En juego" : launching ? "Iniciando…" : "Jugar"}
      </button>
      <div class="menu-wrap">
        <button class="btn icon" aria-label="Más opciones" aria-expanded={menuOpen} onclick={() => (menuOpen = !menuOpen)}><Icon name="more" /></button>
        {#if menuOpen}
          <div class="menu" role="menu">
            <button role="menuitem" class="danger" onclick={() => ((menuOpen = false), onremove())}>
              <Icon name="trash" size={16} /> Quitar de la biblioteca
            </button>
            <p class="hint">Solo lo quita de la lista; sus archivos (mundos, mods…) se quedan en el disco.</p>
          </div>
        {/if}
      </div>
    </div>
  </header>

  {#if !account}<p class="hint login-hint">Inicia sesión con Microsoft (arriba a la derecha) para jugar. Puedes gestionar el perfil igualmente.</p>{/if}
  {#if instance.unsupportedLoader}
    <div class="banner warn"><Icon name="alert" /><span>Esta instalación usa {instance.unsupportedLoader}; Cobalmoon funciona con Fabric y no puede iniciarla.</span></div>
  {/if}
  {#if pendingRestart}
    <div class="banner info" role="status">
      <Icon name="info" />
      <span class="grow">El juego está abierto: los cambios en mods, paquetes o configuración se aplicarán cuando lo reinicies.</span>
      <button class="btn ghost icon" onclick={() => (pendingRestart = false)} aria-label="Cerrar"><Icon name="x" size={14} /></button>
    </div>
  {/if}

  <nav class="sections" aria-label="Secciones del perfil">
    {#each sections as s (s.id)}
      <button class:on={section === s.id} aria-current={section === s.id ? "page" : undefined} onclick={() => (section = s.id)}>
        <Icon name={s.icon} size={16} /> {s.label}
      </button>
    {/each}
  </nav>

  <div class="body">
    {#if section === "overview"}
      <OverviewTab {instance} {revision} ongo={(s) => (section = s)} onsaved={onupdated} onchanged={changed} />
    {:else if section === "mods"}
      <ModsTab {instance} onchanged={changed} />
    {:else if section === "packs"}
      <PacksTab {instance} onchanged={changed} />
    {:else if section === "config"}
      <ConfigTab {instance} onchanged={changed} />
    {:else}
      <section class="console">
        {#if logs.length}
          <pre bind:this={logEl}>{logs.join("\n")}</pre>
        {:else}
          <div class="empty-state"><Icon name="terminal" size={26} /><strong>Sin registro todavía</strong><span>Cuando inicies el juego, sus mensajes aparecerán aquí.</span></div>
        {/if}
      </section>
    {/if}
  </div>
</div>

<style>
  .profile {
    flex: 1;
    min-height: 0;
    display: flex;
    flex-direction: column;
    gap: 14px;
  }
  .hero {
    display: flex;
    align-items: center;
    gap: 18px;
    padding: 18px 20px;
    border-radius: 16px;
    border: 1px solid var(--cb-line);
    background:
      radial-gradient(120% 140% at 0% 0%, color-mix(in srgb, var(--cm-color-accent) 22%, transparent), transparent 60%),
      var(--cm-color-night-raised);
    flex-wrap: wrap;
  }
  .who {
    flex: 1;
    min-width: 220px;
    display: grid;
    gap: 8px;
  }
  .who h1 {
    font-size: 24px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .meta {
    display: flex;
    gap: 6px;
    flex-wrap: wrap;
  }
  .launch {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .play {
    min-width: 140px;
    padding: 11px 22px;
    font-size: 15px;
    border-radius: 11px;
  }
  .prog {
    position: relative;
    width: 200px;
    height: 34px;
    border-radius: 9px;
    overflow: hidden;
    background: var(--cm-color-night-sunken);
    border: 1px solid var(--cb-line);
  }
  .bar {
    position: absolute;
    inset: 0 auto 0 0;
    background: linear-gradient(90deg, var(--cm-color-accent), var(--cb-sky));
    opacity: 0.45;
    transition: width var(--cm-motion-normal) var(--cm-motion-easing);
  }
  .prog span {
    position: relative;
    display: block;
    padding: 7px 10px;
    font-size: 12.5px;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .menu-wrap {
    position: relative;
  }
  .menu {
    position: absolute;
    right: 0;
    top: calc(100% + 6px);
    z-index: 5;
    width: 260px;
    display: grid;
    gap: 6px;
    padding: 8px;
    border-radius: 12px;
    border: 1px solid var(--cb-line-strong);
    background: var(--cm-color-night-overlay);
    box-shadow: 0 18px 40px -16px rgb(0 0 0 / 0.6);
  }
  .menu button {
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 8px 10px;
    border: 0;
    border-radius: 8px;
    background: transparent;
    text-align: left;
    cursor: pointer;
  }
  .menu button:hover {
    background: var(--cm-color-night-raised);
  }
  .menu .danger {
    color: var(--cm-color-danger);
  }
  .menu .hint {
    margin: 0 10px 4px;
  }
  .login-hint {
    margin: -4px 4px 0;
  }
  .sections {
    display: flex;
    gap: 2px;
    border-bottom: 1px solid var(--cb-line);
    overflow-x: auto;
  }
  .sections button {
    display: inline-flex;
    align-items: center;
    gap: 7px;
    padding: 10px 14px;
    border: 0;
    border-bottom: 2px solid transparent;
    background: transparent;
    color: var(--cm-color-lunar);
    white-space: nowrap;
    cursor: pointer;
    transition: color var(--cm-motion-fast) var(--cm-motion-easing), border-color var(--cm-motion-fast) var(--cm-motion-easing);
  }
  .sections button:hover {
    color: var(--cm-color-stone);
  }
  .sections button.on {
    color: var(--cm-color-stone);
    border-bottom-color: var(--cm-color-accent);
  }
  .sections button.on :global(svg) {
    color: var(--cb-sky);
  }
  .body {
    flex: 1;
    min-height: 0;
    display: flex;
    flex-direction: column;
    overflow-y: auto;
    padding: 2px 2px 8px;
  }
  .console {
    flex: 1;
    min-height: 0;
    display: flex;
  }
  .console pre {
    flex: 1;
    margin: 0;
    padding: 14px;
    overflow: auto;
    border-radius: 12px;
    border: 1px solid var(--cb-line);
    background: var(--cm-color-night-sunken);
    font-family: var(--cm-font-mono);
    font-size: 12px;
    line-height: 1.5;
    white-space: pre-wrap;
    user-select: text;
  }
  .console .empty-state {
    flex: 1;
    align-content: center;
  }
</style>
