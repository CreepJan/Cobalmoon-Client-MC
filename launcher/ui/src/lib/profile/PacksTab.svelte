<script lang="ts">
  import { open } from "@tauri-apps/plugin-dialog";
  import { api, errorText, formatBytes, formatDownloads, type Instance, type PackEntry, type SearchHit } from "../api";
  import Icon from "../Icon.svelte";

  let { instance, onchanged }: { instance: Instance; onchanged: (what: string) => void } = $props();

  let view = $state<"installed" | "discover">("installed");
  let packs = $state<PackEntry[] | null>(null);
  let query = $state("");
  let hits = $state<SearchHit[] | null>(null);
  let searching = $state(false);
  let busy = $state<string | null>(null);
  let notes = $state<string[]>([]);
  let error = $state<string | null>(null);
  let timer: ReturnType<typeof setTimeout> | undefined;

  const readOnly = $derived(!instance.managed);
  const shown = $derived((packs ?? []).filter((p) => !query.trim() || p.fileName.toLowerCase().includes(query.trim().toLowerCase())));
  const enabledCount = $derived((packs ?? []).filter((p) => p.enabled).length);

  async function reload() {
    try {
      packs = await api.packsList(instance.id);
    } catch (e) {
      error = errorText(e);
      packs = [];
    }
  }

  $effect(() => {
    void instance.id;
    packs = null;
    hits = null;
    notes = [];
    error = null;
    reload();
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
      hits = await api.packsSearch(query.trim(), instance.mcVersion);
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

  const toggle = (p: PackEntry) =>
    act(p.fileName, async () => {
      await api.packSetEnabled(instance.id, p.fileName, !p.enabled);
      await reload();
      onchanged("packs");
    });

  const install = (h: SearchHit) =>
    act(h.projectId, async () => {
      const name = await api.packInstall(instance.id, h.projectId);
      await api.packSetEnabled(instance.id, name, true);
      notes = [`«${h.title}» instalado y activado.`];
      await reload();
      onchanged("packs");
    });

  async function addZip() {
    const file = await open({ multiple: true, title: "Añadir paquetes de recursos (.zip)", filters: [{ name: "Paquete de recursos", extensions: ["zip"] }] });
    const files = typeof file === "string" ? [file] : (file ?? []);
    if (!files.length) return;
    const out: string[] = [];
    for (const f of files) {
      try {
        out.push(`Añadido: ${await api.packAddFile(instance.id, f)}`);
      } catch (e) {
        out.push(errorText(e));
      }
    }
    notes = out;
    await reload();
    onchanged("packs");
  }

  function remove(p: PackEntry) {
    if (!confirm(`¿Quitar «${p.fileName}»?\n\nSe desactivará y se moverá a la papelera del perfil; puedes restaurarlo desde «Resumen».`)) return;
    act(p.fileName, async () => {
      await api.packRemove(instance.id, p.fileName);
      await reload();
      onchanged("packs");
    });
  }

  const installedNames = $derived((packs ?? []).map((p) => p.fileName.toLowerCase()));
  const looksInstalled = (h: SearchHit) => installedNames.some((n) => n.includes(h.slug.toLowerCase()));
</script>

<section class="ptab">
  {#if readOnly}
    <div class="banner info">
      <Icon name="info" />
      <span>Instalación usada en su sitio: puedes ver sus paquetes, pero Cobalmoon no modifica su carpeta. Impórtala como copia para gestionarlos aquí.</span>
    </div>
  {/if}

  <div class="toolbar">
    <div class="seg" role="tablist" aria-label="Vista de paquetes">
      <button role="tab" aria-selected={view === "installed"} class:on={view === "installed"} onclick={() => (view = "installed")}>
        Instalados {#if packs}<span class="count">{packs.length}</span>{/if}
      </button>
      <button role="tab" aria-selected={view === "discover"} class:on={view === "discover"} onclick={showDiscover} disabled={readOnly}>Descubrir</button>
    </div>
    <div class="search-box grow">
      <Icon name="search" size={16} />
      <input class="input" type="search" bind:value={query} oninput={onQuery} onkeydown={(e) => e.key === "Enter" && view === "discover" && search()}
        placeholder={view === "discover" ? `Buscar paquetes para ${instance.mcVersion} en Modrinth` : "Filtrar paquetes instalados"} />
    </div>
    <button class="btn" onclick={addZip} disabled={readOnly}><Icon name="upload" size={16} /> Añadir .zip</button>
  </div>

  {#if error}<div class="banner error" role="alert"><Icon name="alert" /><span class="grow">{error}</span><button class="btn ghost icon" onclick={() => (error = null)} aria-label="Cerrar"><Icon name="x" size={14} /></button></div>{/if}
  {#if notes.length}
    <div class="banner ok" role="status"><Icon name="check" /><div class="grow">{#each notes as n, i (i)}<div>{n}</div>{/each}</div><button class="btn ghost icon" onclick={() => (notes = [])} aria-label="Cerrar"><Icon name="x" size={14} /></button></div>
  {/if}

  {#if view === "installed"}
    {#if packs === null}
      <div class="list">{#each [1, 2, 3] as i (i)}<div class="skeleton row-skel"></div>{/each}</div>
    {:else if !packs.length}
      <div class="empty-state">
        <Icon name="layers" size={28} />
        <strong>Sin paquetes de recursos</strong>
        <span>Cambia texturas, sonidos y la interfaz del juego. Búscalos en «Descubrir» o añade un .zip.</span>
        {#if !readOnly}<button class="btn primary" onclick={showDiscover}>Descubrir paquetes</button>{/if}
      </div>
    {:else}
      <p class="hint">{enabledCount} de {packs.length} activados. Los activados se aplican en orden: el último de la lista del juego tiene prioridad.</p>
      <div class="list" role="list">
        {#each shown as p (p.path)}
          <div class="row" class:off={!p.enabled} role="listitem">
            <input type="checkbox" class="switch" checked={p.enabled} disabled={!p.editable || busy === p.fileName} onchange={() => toggle(p)}
              aria-label={`${p.enabled ? "Desactivar" : "Activar"} ${p.fileName}`} />
            <div class="ph"><Icon name="layers" /></div>
            <div class="text">
              <div class="title">{p.fileName.replace(/\.zip$/i, "")}</div>
              <div class="sub">
                <span class="file">{p.folder ? "Carpeta" : formatBytes(p.size)}</span>
                {#if p.enabled}<span class="chip accent">Activado</span>{/if}
              </div>
            </div>
            {#if p.editable}
              <button class="btn ghost icon danger" onclick={() => remove(p)} disabled={!!busy} aria-label={`Quitar ${p.fileName}`} title="Mover a la papelera"><Icon name="trash" size={16} /></button>
            {/if}
          </div>
        {:else}
          <p class="hint">Ningún paquete coincide con «{query}».</p>
        {/each}
      </div>
    {/if}
  {:else}
    {#if searching && !hits}
      <div class="list">{#each [1, 2, 3, 4] as i (i)}<div class="skeleton row-skel"></div>{/each}</div>
    {:else if hits}
      <div class="list" role="list">
        {#each hits as h (h.projectId)}
          <div class="row" role="listitem">
            {#if h.iconUrl}<img src={h.iconUrl} alt="" width="40" height="40" loading="lazy" />{:else}<div class="ph"><Icon name="layers" /></div>{/if}
            <div class="text">
              <div class="title">{h.title} <span class="muted ver">de {h.author} · {formatDownloads(h.downloads)} descargas</span></div>
              <div class="desc">{h.description}</div>
            </div>
            {#if looksInstalled(h)}
              <span class="chip ok"><Icon name="check" size={13} /> Instalado</span>
            {:else}
              <button class="btn small primary" disabled={!!busy} onclick={() => install(h)}>{busy === h.projectId ? "Instalando…" : "Instalar"}</button>
            {/if}
          </div>
        {:else}
          <div class="empty-state"><Icon name="search" size={26} /><strong>Sin resultados</strong><span>Prueba con otras palabras.</span></div>
        {/each}
      </div>
      <p class="hint">Solo se muestran paquetes que declaran compatibilidad con Minecraft {instance.mcVersion}. Se descargan de Modrinth y se verifican antes de instalarlos.</p>
    {/if}
  {/if}
</section>
