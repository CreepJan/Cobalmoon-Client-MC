<script lang="ts">
  import { open } from "@tauri-apps/plugin-dialog";
  import { api, errorText, formatDownloads, type Instance, type ModEntry, type ModStatus, type SearchHit } from "../api";
  import Icon from "../Icon.svelte";

  let { instance, onchanged }: { instance: Instance; onchanged: (what: string) => void } = $props();

  let view = $state<"installed" | "discover">("installed");
  let mods = $state<ModEntry[] | null>(null);
  let status = $state<Record<string, ModStatus>>({});
  let checking = $state(false);
  let checked = $state(false);
  let query = $state("");
  let hits = $state<SearchHit[] | null>(null);
  let searching = $state(false);
  let busy = $state<string | null>(null);
  let notes = $state<string[]>([]);
  let error = $state<string | null>(null);
  let timer: ReturnType<typeof setTimeout> | undefined;

  const blocked = $derived(!!instance.unsupportedLoader);
  const shown = $derived(
    (mods ?? []).filter((m) => !query.trim() || `${m.name ?? ""} ${m.fileName} ${m.id ?? ""}`.toLowerCase().includes(query.trim().toLowerCase())),
  );
  const updates = $derived(Object.values(status).filter((s) => s.update).length);
  const issues = $derived(Object.values(status).filter((s) => s.compatible === false).length);
  const installedProjects = $derived(new Set(Object.values(status).map((s) => s.projectId).filter(Boolean)));

  async function reload() {
    try {
      mods = await api.listMods(instance.id);
    } catch (e) {
      error = errorText(e);
      mods = [];
    }
  }

  async function check() {
    checking = true;
    try {
      const list = await api.modsCheck(instance.id);
      status = Object.fromEntries(list.map((s) => [s.path, s]));
      checked = true;
    } catch (e) {
      error = `No se pudo consultar Modrinth: ${errorText(e)}`;
    } finally {
      checking = false;
    }
  }

  $effect(() => {
    void instance.id;
    mods = null;
    status = {};
    checked = false;
    hits = null;
    notes = [];
    error = null;
    reload().then(() => {
      if (!blocked) check();
    });
  });

  function onQuery() {
    if (view !== "discover") return;
    clearTimeout(timer);
    timer = setTimeout(search, 300);
  }

  async function search() {
    searching = true;
    error = null;
    try {
      hits = await api.modrinthSearch(query.trim(), instance.mcVersion);
    } catch (e) {
      error = errorText(e);
    } finally {
      searching = false;
    }
  }

  function showDiscover() {
    view = "discover";
    if (!hits) search();
  }

  async function act(label: string, task: () => Promise<void>) {
    error = null;
    busy = label;
    try {
      await task();
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = null;
    }
  }

  const install = (projects: string[], label: string) =>
    act(label, async () => {
      const r = await api.modrinthInstall(instance.id, projects);
      notes = [r.installed.length ? `Instalado: ${r.installed.join(", ")}` : "Ya estaba todo instalado.", ...r.warnings];
      await reload();
      await check();
      onchanged("mods");
    });

  async function addJar() {
    const file = await open({ multiple: true, title: "Añadir mods (.jar)", filters: [{ name: "Mod", extensions: ["jar"] }] });
    const files = typeof file === "string" ? [file] : (file ?? []);
    if (!files.length) return;
    const out: string[] = [];
    for (const f of files) {
      try {
        const r = await api.addJar(instance.id, f);
        out.push(r.note ? `${r.fileName}: ${r.note}` : `Añadido: ${r.fileName}`);
      } catch (e) {
        out.push(errorText(e));
      }
    }
    notes = out;
    await reload();
    await check();
    onchanged("mods");
  }

  const toggle = (m: ModEntry) =>
    act(m.path, async () => {
      await api.modSetEnabled(instance.id, m.path, !m.enabled);
      await reload();
      onchanged("mods");
    });

  const update = (m: ModEntry) =>
    act(m.path, async () => {
      const name = await api.modUpdate(instance.id, m.path);
      notes = [`Actualizado: ${name}. La versión anterior está en la papelera del perfil.`];
      await reload();
      await check();
      onchanged("mods");
    });

  async function updateAll() {
    for (const m of (mods ?? []).filter((x) => status[x.path]?.update && x.removable)) await update(m);
  }

  function remove(m: ModEntry) {
    if (!confirm(`¿Quitar «${m.name ?? m.fileName}»?\n\nSe moverá a la papelera del perfil y podrás restaurarlo desde «Resumen».`)) return;
    act(m.path, async () => {
      await api.removeMod(instance.id, m.path);
      await reload();
      onchanged("mods");
    });
  }
</script>

<section class="ptab">
  {#if blocked}
    <div class="banner warn"><Icon name="alert" /><span>Esta instalación usa {instance.unsupportedLoader}: los mods de Fabric no se cargarían.</span></div>
  {:else if !instance.managed}
    <div class="banner info">
      <Icon name="info" />
      <span>Instalación usada en su sitio: sus mods originales no se tocan. Lo que añadas aquí se guarda en una carpeta de Cobalmoon y se carga junto a ellos.</span>
    </div>
  {/if}

  <div class="toolbar">
    <div class="seg" role="tablist" aria-label="Vista de mods">
      <button role="tab" aria-selected={view === "installed"} class:on={view === "installed"} onclick={() => (view = "installed")}>
        Instalados {#if mods}<span class="count">{mods.length}</span>{/if}
      </button>
      <button role="tab" aria-selected={view === "discover"} class:on={view === "discover"} onclick={showDiscover} disabled={blocked}>Descubrir</button>
    </div>
    <div class="search-box grow">
      <Icon name="search" size={16} />
      <input class="input" type="search" bind:value={query} oninput={onQuery} onkeydown={(e) => e.key === "Enter" && view === "discover" && search()}
        placeholder={view === "discover" ? `Buscar mods de Fabric para ${instance.mcVersion} en Modrinth` : "Filtrar mods instalados"} />
    </div>
    <button class="btn" onclick={addJar} disabled={blocked}><Icon name="upload" size={16} /> Añadir .jar</button>
  </div>

  {#if error}<div class="banner error" role="alert"><Icon name="alert" /><span class="grow">{error}</span><button class="btn ghost icon" onclick={() => (error = null)} aria-label="Cerrar"><Icon name="x" size={14} /></button></div>{/if}
  {#if notes.length}
    <div class="banner ok" role="status"><Icon name="check" /><div class="grow">{#each notes as n, i (i)}<div>{n}</div>{/each}</div><button class="btn ghost icon" onclick={() => (notes = [])} aria-label="Cerrar"><Icon name="x" size={14} /></button></div>
  {/if}

  {#if view === "installed"}
    <div class="statusbar">
      {#if checking}
        <span class="chip"><span class="spinner"></span> Comprobando con Modrinth…</span>
      {:else if checked}
        {#if updates}<span class="chip accent"><Icon name="arrow-up" size={13} /> {updates} {updates === 1 ? "actualización" : "actualizaciones"}</span>{/if}
        {#if issues}<span class="chip warn"><Icon name="alert" size={13} /> {issues} posible{issues === 1 ? "" : "s"} incompatibilidad{issues === 1 ? "" : "es"}</span>{/if}
        {#if !updates && !issues}<span class="chip ok"><Icon name="check" size={13} /> Todo al día</span>{/if}
      {/if}
      <span class="spacer"></span>
      {#if updates}<button class="btn small" onclick={updateAll} disabled={!!busy}>Actualizar todo</button>{/if}
      <button class="btn ghost small" onclick={check} disabled={checking || blocked}><Icon name="refresh" size={14} /> Comprobar</button>
    </div>

    {#if mods === null}
      <div class="list">{#each [1, 2, 3, 4] as i (i)}<div class="skeleton row-skel"></div>{/each}</div>
    {:else if !mods.length}
      <div class="empty-state">
        <Icon name="puzzle" size={28} />
        <strong>Este perfil aún no tiene mods</strong>
        <span>Busca en «Descubrir» o empieza con el preset PvP de rendimiento.</span>
        <button class="btn primary" disabled={!!busy || blocked} onclick={() => install(["@pvp-preset"], "preset")}>
          {busy === "preset" ? "Instalando…" : "Instalar preset PvP"}
        </button>
        <span class="hint">Sodium, Lithium, ImmediatelyFast, FerriteCore y EntityCulling, con sus dependencias.</span>
        <button class="btn ghost small" disabled={!!busy || blocked} onclick={() => install(["@pvp-extras"], "extras")}>
          {busy === "extras" ? "Instalando…" : "Añadir extras opcionales"}
        </button>
        <span class="hint">Bobby (muestra chunks que ya recibiste, sin pedir más al servidor) y Not Enough Animations (animaciones en tercera persona).</span>
      </div>
    {:else}
      <div class="list" role="list">
        {#each shown as m (m.path)}
          {@const s = status[m.path]}
          <div class="row" class:off={!m.enabled} role="listitem">
            <input type="checkbox" class="switch" checked={m.enabled} disabled={!m.removable || busy === m.path} onchange={() => toggle(m)}
              aria-label={`${m.enabled ? "Desactivar" : "Activar"} ${m.name ?? m.fileName}`}
              title={m.removable ? "" : "Mod de tu instalación original: Cobalmoon no lo modifica"} />
            <div class="text">
              <div class="title">{m.name ?? m.fileName} {#if m.version}<span class="muted ver">{m.version}</span>{/if}</div>
              <div class="sub">
                <span class="file">{m.fileName}</span>
                {#if m.location === "cobalmoon"}<span class="chip">añadido con Cobalmoon</span>{/if}
                {#if !m.fabric}<span class="chip warn">no es de Fabric</span>{/if}
                {#if s?.compatible === false}<span class="chip warn" title={s.note ?? ""}><Icon name="alert" size={12} /> {s.note ?? "Posible incompatibilidad"}</span>{/if}
              </div>
            </div>
            {#if s?.update}
              <button class="btn small" disabled={!m.removable || !!busy} onclick={() => update(m)} title={m.removable ? "" : "Mod de tu instalación original"}>
                <Icon name="arrow-up" size={14} /> {busy === m.path ? "Actualizando…" : s.update}
              </button>
            {/if}
            {#if m.removable}
              <button class="btn ghost icon danger" onclick={() => remove(m)} disabled={!!busy} aria-label={`Quitar ${m.fileName}`} title="Mover a la papelera"><Icon name="trash" size={16} /></button>
            {/if}
          </div>
        {:else}
          <p class="hint">Ningún mod coincide con «{query}».</p>
        {/each}
      </div>
      <div class="foot">
        <button class="btn ghost small" disabled={!!busy || blocked} onclick={() => install(["@pvp-preset"], "preset")}>
          {busy === "preset" ? "Instalando…" : "Añadir preset PvP de rendimiento"}
        </button>
        <button class="btn ghost small" disabled={!!busy || blocked} onclick={() => install(["@pvp-extras"], "extras")}
          title="Bobby y Not Enough Animations">
          {busy === "extras" ? "Instalando…" : "Añadir extras opcionales"}
        </button>
      </div>
    {/if}
  {:else}
    {#if searching && !hits}
      <div class="list">{#each [1, 2, 3, 4] as i (i)}<div class="skeleton row-skel"></div>{/each}</div>
    {:else if hits}
      <div class="list" role="list">
        {#each hits as h (h.projectId)}
          <div class="row" role="listitem">
            {#if h.iconUrl}<img src={h.iconUrl} alt="" width="40" height="40" loading="lazy" />{:else}<div class="ph"><Icon name="puzzle" /></div>{/if}
            <div class="text">
              <div class="title">{h.title} <span class="muted ver">de {h.author} · {formatDownloads(h.downloads)} descargas</span></div>
              <div class="desc">{h.description}</div>
            </div>
            {#if installedProjects.has(h.projectId)}
              <span class="chip ok"><Icon name="check" size={13} /> Instalado</span>
            {:else}
              <button class="btn small primary" disabled={!!busy} onclick={() => install([h.projectId], h.projectId)}>
                {busy === h.projectId ? "Instalando…" : "Instalar"}
              </button>
            {/if}
          </div>
        {:else}
          <div class="empty-state"><Icon name="search" size={26} /><strong>Sin resultados</strong><span>Prueba con otras palabras.</span></div>
        {/each}
      </div>
      <p class="hint">Solo se muestran mods de Fabric que declaran compatibilidad con Minecraft {instance.mcVersion}. Las dependencias se instalan solas.</p>
    {/if}
  {/if}
</section>
