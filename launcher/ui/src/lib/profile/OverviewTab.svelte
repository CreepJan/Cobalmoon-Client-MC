<script lang="ts">
  import { api, errorText, relativeTime, SOURCE_LABEL, type Instance, type ProfileSummary, type TrashEntry } from "../api";
  import Icon from "../Icon.svelte";

  let {
    instance,
    revision,
    ongo,
    onsaved,
    onchanged,
  }: {
    instance: Instance;
    /** Bumped by the parent whenever something changed in another section. */
    revision: number;
    ongo: (section: "mods" | "packs" | "config") => void;
    onsaved: (inst: Instance) => void;
    onchanged: (what: string) => void;
  } = $props();

  let summary = $state<ProfileSummary | null>(null);
  let trash = $state<TrashEntry[]>([]);
  let name = $state("");
  let memory = $state<number | null>(null);
  let server = $state("");
  let jvmArgs = $state("");
  let saving = $state(false);
  let error = $state<string | null>(null);
  let notice = $state<string | null>(null);

  const dirty = $derived(
    name.trim() !== instance.name ||
      (memory ?? null) !== (instance.memoryMb ?? null) ||
      server.trim() !== (instance.server ?? "") ||
      jvmArgs.trim() !== instance.jvmArgs.join(" "),
  );

  function resetForm() {
    name = instance.name;
    memory = instance.memoryMb;
    server = instance.server ?? "";
    jvmArgs = instance.jvmArgs.join(" ");
  }

  async function load() {
    try {
      [summary, trash] = await Promise.all([api.profileSummary(instance.id), api.trashList(instance.id)]);
    } catch (e) {
      error = errorText(e);
    }
  }

  $effect(() => {
    void instance.id;
    void revision;
    resetForm();
    load();
  });

  async function save(e: SubmitEvent) {
    e.preventDefault();
    if (!name.trim()) return;
    saving = true;
    error = notice = null;
    try {
      const updated = await api.updateInstance({
        ...$state.snapshot(instance),
        name: name.trim(),
        memoryMb: memory && memory >= 512 ? Math.round(memory) : null,
        server: server.trim() || null,
        jvmArgs: jvmArgs.trim() ? jvmArgs.trim().split(/\s+/) : [],
      });
      onsaved(updated);
      notice = "Ajustes del perfil guardados.";
    } catch (err) {
      error = errorText(err);
    } finally {
      saving = false;
    }
  }

  async function restore(t: TrashEntry) {
    error = notice = null;
    try {
      const restored = await api.trashRestore(instance.id, t.id);
      notice = `«${restored}» ha vuelto a su carpeta.${t.kind === "resourcepack" ? " Actívalo de nuevo en «Paquetes de recursos» si lo quieres usar." : ""}`;
      await load();
      onchanged(t.kind === "mod" ? "mods" : "packs");
    } catch (err) {
      error = errorText(err);
    }
  }
</script>

<section class="ptab overview">
  {#if error}<div class="banner error" role="alert"><Icon name="alert" /><span class="grow">{error}</span></div>{/if}
  {#if notice}<div class="banner ok" role="status"><Icon name="check" /><span class="grow">{notice}</span><button class="btn ghost icon" onclick={() => (notice = null)} aria-label="Cerrar"><Icon name="x" size={14} /></button></div>{/if}

  <div class="stats">
    <button class="stat" onclick={() => ongo("mods")}>
      <Icon name="puzzle" size={20} />
      <span class="num">{summary ? summary.modsEnabled : "—"}<small>/{summary?.mods ?? "—"}</small></span>
      <span class="lbl">Mods activos</span>
    </button>
    <button class="stat" onclick={() => ongo("packs")}>
      <Icon name="layers" size={20} />
      <span class="num">{summary ? summary.packsEnabled : "—"}<small>/{summary?.packs ?? "—"}</small></span>
      <span class="lbl">Paquetes activos</span>
    </button>
    <button class="stat" onclick={() => ongo("config")}>
      <Icon name="sliders" size={20} />
      <span class="num">{summary?.configs ?? "—"}</span>
      <span class="lbl">Archivos de configuración</span>
    </button>
    <div class="stat static">
      <Icon name="play" size={20} />
      <span class="num small">{relativeTime(instance.lastPlayed)}</span>
      <span class="lbl">Última partida</span>
    </div>
  </div>

  <div class="cols">
    <form class="card" onsubmit={save}>
      <h3>Ajustes del perfil</h3>
      <label class="field"><span>Nombre</span><input bind:value={name} required maxlength="40" /></label>
      <div class="two">
        <label class="field">
          <span>Memoria (MB)</span>
          <input type="number" min="512" step="512" bind:value={memory} placeholder="Por defecto" />
        </label>
        <label class="field">
          <span>Servidor al iniciar</span>
          <input bind:value={server} placeholder="Ninguno" spellcheck="false" />
        </label>
      </div>
      <label class="field">
        <span>Argumentos de Java (avanzado)</span>
        <input bind:value={jvmArgs} placeholder="-XX:+UseZGC" spellcheck="false" />
      </label>
      <div class="actions">
        <button type="button" class="btn ghost" disabled={!dirty} onclick={resetForm}>Deshacer</button>
        <button type="submit" class="btn primary" disabled={!dirty || saving}>{saving ? "Guardando…" : "Guardar cambios"}</button>
      </div>
    </form>

    <div class="card">
      <h3>Detalles</h3>
      <dl>
        <dt>Minecraft</dt><dd>{instance.mcVersion}</dd>
        <dt>Cargador</dt><dd>{instance.unsupportedLoader ?? `Fabric ${instance.loaderVersion ?? "(última estable)"}`}</dd>
        <dt>Cobalmoon</dt><dd>{instance.cobalmoon ? "Activado" : "No"}</dd>
        <dt>Origen</dt><dd>{instance.source ? `${SOURCE_LABEL[instance.source.kind]} · ${instance.managed ? "copia gestionada" : "usada en su sitio"}` : "Creado en Cobalmoon"}</dd>
        <dt>Carpeta</dt><dd class="path" title={instance.gameDir ?? ""}>{instance.gameDir ?? "Carpeta propia del perfil"}</dd>
      </dl>

      <h3 class="trash-h">Papelera <span class="chip">{trash.length}</span></h3>
      {#each trash.slice(0, 8) as t (t.id)}
        <div class="trow">
          <Icon name={t.kind === "mod" ? "puzzle" : "layers"} size={16} />
          <span class="tname" title={t.name}>{t.name}</span>
          <span class="hint">{relativeTime(t.deletedAt)}</span>
          <button class="btn small" onclick={() => restore(t)}>Restaurar</button>
        </div>
      {:else}
        <p class="hint">Vacía. Lo que quites de mods o paquetes vendrá aquí y lo podrás recuperar.</p>
      {/each}
    </div>
  </div>
</section>

<style>
  .overview {
    gap: 16px;
  }
  .stats {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
    gap: 10px;
  }
  .stat {
    display: grid;
    grid-template-columns: auto 1fr;
    grid-template-rows: auto auto;
    align-items: center;
    gap: 2px 12px;
    padding: 14px 16px;
    border-radius: 12px;
    border: 1px solid var(--cb-line);
    background: var(--cm-color-night-raised);
    text-align: left;
    color: inherit;
    cursor: pointer;
    transition: border-color var(--cm-motion-fast) var(--cm-motion-easing), background var(--cm-motion-fast) var(--cm-motion-easing);
  }
  .stat :global(svg) {
    grid-row: 1 / span 2;
    color: var(--cb-sky);
  }
  .stat:hover:not(.static) {
    border-color: color-mix(in srgb, var(--cm-color-accent) 55%, transparent);
    background: color-mix(in srgb, var(--cm-color-accent) 8%, var(--cm-color-night-raised));
  }
  .stat.static {
    cursor: default;
  }
  .num {
    font-size: 22px;
    font-weight: 700;
    line-height: 1.1;
  }
  .num small {
    font-size: 13px;
    font-weight: 500;
    color: var(--cm-color-lunar);
  }
  .num.small {
    font-size: 16px;
  }
  .lbl {
    font-size: 12.5px;
    color: var(--cm-color-lunar);
  }
  .cols {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
    gap: 14px;
    align-items: start;
  }
  .card {
    display: grid;
    gap: 12px;
    padding: 18px;
    border-radius: 14px;
    border: 1px solid var(--cb-line);
    background: var(--cm-color-night-raised);
  }
  .card h3 {
    font-size: 15px;
  }
  .two {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 10px;
  }
  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
  }
  dl {
    display: grid;
    grid-template-columns: auto 1fr;
    gap: 6px 16px;
    margin: 0;
  }
  dt {
    color: var(--cm-color-lunar);
  }
  dd {
    margin: 0;
    min-width: 0;
  }
  .path {
    font-family: var(--cm-font-mono);
    font-size: 12px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    user-select: text;
  }
  .trash-h {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-top: 6px;
  }
  .trow {
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 6px 8px;
    border-radius: 8px;
    background: var(--cm-color-night-sunken);
  }
  .trow :global(svg) {
    color: var(--cm-color-lunar);
  }
  .tname {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
</style>
