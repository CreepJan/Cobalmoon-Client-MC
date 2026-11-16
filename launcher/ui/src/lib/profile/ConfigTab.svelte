<script lang="ts">
  import { api, errorText, formatBytes, relativeTime, type BackupEntry, type ConfigFile, type Instance } from "../api";
  import { applyField, fields as readFields, validate, visualSupported, type Field } from "../configModel";
  import Icon from "../Icon.svelte";

  let { instance, onchanged }: { instance: Instance; onchanged: (what: string) => void } = $props();

  let files = $state<ConfigFile[] | null>(null);
  let filter = $state("");
  let current = $state<ConfigFile | null>(null);
  let original = $state("");
  let text = $state("");
  let mode = $state<"visual" | "text">("visual");
  let backups = $state<BackupEntry[]>([]);
  let showBackups = $state(false);
  let loading = $state(false);
  let saving = $state(false);
  let error = $state<string | null>(null);
  let notice = $state<string | null>(null);

  const readOnly = $derived(!instance.managed);
  const dirty = $derived(!!current && text !== original);
  const problem = $derived(current ? validate(current.format, text) : null);
  const visual = $derived(current && visualSupported(current.format) ? readFields(current.format, text) : null);
  const canVisual = $derived(!!visual && visual.length > 0);
  const shown = $derived((files ?? []).filter((f) => !filter.trim() || f.path.toLowerCase().includes(filter.trim().toLowerCase())));
  const sections = $derived.by(() => {
    const out = new Map<string, Field[]>();
    for (const f of visual ?? []) {
      const list = out.get(f.section) ?? [];
      list.push(f);
      out.set(f.section, list);
    }
    return [...out.entries()];
  });

  $effect(() => {
    void instance.id;
    files = null;
    current = null;
    text = original = "";
    error = notice = null;
    api.configsList(instance.id).then((f) => (files = f)).catch((e) => ((error = errorText(e)), (files = [])));
  });

  async function openFile(f: ConfigFile) {
    if (dirty && !confirm("Tienes cambios sin guardar en este archivo. ¿Descartarlos?")) return;
    loading = true;
    error = notice = null;
    showBackups = false;
    try {
      const content = await api.configRead(instance.id, f.path);
      current = f;
      text = original = content;
      backups = await api.configBackups(instance.id, f.path);
      mode = visualSupported(f.format) && (readFields(f.format, content)?.length ?? 0) > 0 ? "visual" : "text";
    } catch (e) {
      error = errorText(e);
    } finally {
      loading = false;
    }
  }

  function setField(f: Field, value: boolean | number | string) {
    if (!current) return;
    try {
      text = applyField(current.format, text, f, value);
    } catch (e) {
      error = errorText(e);
    }
  }

  async function save() {
    if (!current || problem) return;
    saving = true;
    error = notice = null;
    try {
      const backup = await api.configSave(instance.id, current.path, text);
      original = text;
      backups = await api.configBackups(instance.id, current.path);
      notice = backup ? "Guardado. Se hizo una copia de seguridad de la versión anterior." : "Guardado.";
      onchanged("config");
    } catch (e) {
      error = errorText(e);
    } finally {
      saving = false;
    }
  }

  async function restore(b: BackupEntry) {
    if (!current) return;
    if (!confirm(`¿Restaurar la copia del ${new Date(b.created * 1000).toLocaleString("es")}?\n\nEl archivo actual se guardará también como copia, así que podrás deshacerlo.`)) return;
    error = notice = null;
    try {
      await api.configRestore(instance.id, current.path, b.id);
      const content = await api.configRead(instance.id, current.path);
      text = original = content;
      backups = await api.configBackups(instance.id, current.path);
      notice = "Copia restaurada.";
      onchanged("config");
    } catch (e) {
      error = errorText(e);
    }
  }

  function label(key: string) {
    return key.replace(/[_-]+/g, " ").replace(/([a-z])([A-Z])/g, "$1 $2").replace(/^./, (c) => c.toUpperCase());
  }
</script>

<section class="ptab cfg">
  {#if readOnly}
    <div class="banner info">
      <Icon name="info" />
      <span>Instalación usada en su sitio: puedes leer su configuración, pero Cobalmoon no modifica sus archivos. Impórtala como copia para editarlos aquí.</span>
    </div>
  {/if}
  {#if error}<div class="banner error" role="alert"><Icon name="alert" /><span class="grow">{error}</span><button class="btn ghost icon" onclick={() => (error = null)} aria-label="Cerrar"><Icon name="x" size={14} /></button></div>{/if}

  <div class="split">
    <aside class="files">
      <div class="search-box">
        <Icon name="search" size={16} />
        <input class="input" type="search" bind:value={filter} placeholder="Buscar archivo" />
      </div>
      {#if files === null}
        {#each [1, 2, 3, 4, 5] as i (i)}<div class="skeleton file-skel"></div>{/each}
      {:else if !files.length}
        <div class="empty-state small">
          <Icon name="sliders" size={24} />
          <strong>Sin archivos de configuración</strong>
          <span>Los mods crean su configuración la primera vez que inicias el juego.</span>
        </div>
      {:else}
        <ul role="listbox" aria-label="Archivos de configuración">
          {#each shown as f (f.path)}
            <li>
              <button class="file" class:on={current?.path === f.path} role="option" aria-selected={current?.path === f.path} onclick={() => openFile(f)}>
                <span class="fname">{f.path.split("/").pop()}</span>
                {#if f.path.includes("/")}<span class="fdir">{f.path.split("/").slice(0, -1).join("/")}</span>{/if}
                <span class="ftype">{f.format}</span>
              </button>
            </li>
          {:else}
            <li class="hint">Ningún archivo coincide.</li>
          {/each}
        </ul>
      {/if}
    </aside>

    <div class="editor">
      {#if loading}
        <div class="skeleton" style="height: 100%"></div>
      {:else if !current}
        <div class="empty-state">
          <Icon name="sliders" size={28} />
          <strong>Elige un archivo</strong>
          <span>Cambia las opciones de tus mods sin abrir carpetas. Antes de guardar se comprueba el archivo y se hace una copia de seguridad.</span>
        </div>
      {:else}
        <header class="ed-head">
          <div class="ed-title">
            <strong>{current.path}</strong>
            <span class="hint">{formatBytes(current.size)} · modificado {relativeTime(current.modified)}</span>
          </div>
          <div class="seg">
            <button class:on={mode === "visual"} onclick={() => (mode = "visual")} disabled={!canVisual} title={canVisual ? "" : "Este archivo no tiene opciones sencillas: usa el editor de texto"}>Opciones</button>
            <button class:on={mode === "text"} onclick={() => (mode = "text")}>Texto</button>
          </div>
        </header>

        {#if mode === "visual" && canVisual}
          <div class="fields">
            {#each sections as [section, list] (section)}
              {#if section}<h4>{section}</h4>{/if}
              {#each list as f (f.id)}
                <label class="opt">
                  <span class="okey" title={f.key}>{label(f.key)}</span>
                  {#if f.type === "bool"}
                    <input type="checkbox" class="switch" aria-label={label(f.key)} checked={f.value as boolean} disabled={readOnly} onchange={(e) => setField(f, e.currentTarget.checked)} />
                  {:else if f.type === "number"}
                    <input class="input num" type="number" step="any" aria-label={label(f.key)} value={f.value} disabled={readOnly}
                      onchange={(e) => { const v = Number(e.currentTarget.value); if (!Number.isNaN(v)) setField(f, v); }} />
                  {:else}
                    <input class="input str" aria-label={label(f.key)} value={f.value} disabled={readOnly} onchange={(e) => setField(f, e.currentTarget.value)} spellcheck="false" />
                  {/if}
                </label>
              {/each}
            {/each}
            <p class="hint">Solo se muestran las opciones sencillas (sí/no, números y textos). Las listas y opciones avanzadas están en «Texto».</p>
          </div>
        {:else}
          <textarea class="code" bind:value={text} spellcheck="false" readonly={readOnly} aria-label="Contenido del archivo" aria-invalid={!!problem}></textarea>
        {/if}

        {#if problem}<div class="banner error" role="alert"><Icon name="alert" /><span>{problem}</span></div>{/if}
        {#if notice}<div class="banner ok" role="status"><Icon name="check" /><span>{notice}</span></div>{/if}

        <footer class="ed-foot">
          <button class="btn ghost small" onclick={() => (showBackups = !showBackups)} aria-expanded={showBackups}>
            <Icon name="restore" size={14} /> Copias de seguridad ({backups.length})
          </button>
          <span class="spacer"></span>
          {#if dirty}<span class="hint">Cambios sin guardar</span>{/if}
          <button class="btn ghost" disabled={!dirty} onclick={() => (text = original)}>Descartar</button>
          <button class="btn primary" disabled={!dirty || !!problem || saving || readOnly} onclick={save}>{saving ? "Guardando…" : "Guardar"}</button>
        </footer>

        {#if showBackups}
          <div class="backups">
            {#each backups as b (b.id)}
              <div class="brow">
                <span>{new Date(b.created * 1000).toLocaleString("es")}</span>
                <span class="hint">{formatBytes(b.size)}</span>
                <span class="spacer"></span>
                <button class="btn small" disabled={readOnly} onclick={() => restore(b)}>Restaurar</button>
              </div>
            {:else}
              <p class="hint">Aún no hay copias: se crea una cada vez que guardas.</p>
            {/each}
          </div>
        {/if}
      {/if}
    </div>
  </div>
</section>

<style>
  .cfg {
    flex: 1;
  }
  .split {
    flex: 1;
    min-height: 0;
    display: grid;
    grid-template-columns: minmax(200px, 270px) 1fr;
    gap: 14px;
  }
  .files {
    display: flex;
    flex-direction: column;
    gap: 8px;
    min-height: 0;
  }
  .files ul {
    list-style: none;
    margin: 0;
    padding: 0;
    overflow-y: auto;
    display: grid;
    gap: 2px;
    align-content: start;
  }
  .file {
    width: 100%;
    display: grid;
    grid-template-columns: 1fr auto;
    gap: 0 8px;
    padding: 7px 10px;
    border: 0;
    border-radius: 8px;
    background: transparent;
    text-align: left;
    cursor: pointer;
  }
  .file:hover {
    background: var(--cm-color-night-raised);
  }
  .file.on {
    background: color-mix(in srgb, var(--cm-color-accent) 18%, var(--cm-color-night-raised));
    box-shadow: inset 2px 0 0 var(--cm-color-accent);
  }
  .fname {
    grid-column: 1;
    grid-row: 1;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .fdir {
    grid-column: 1;
    grid-row: 2;
    font-size: 11.5px;
    color: var(--cm-color-lunar);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .ftype {
    grid-column: 2;
    grid-row: 1 / span 2;
    align-self: center;
    font-size: 10.5px;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--cm-color-lunar);
  }
  .file-skel {
    height: 34px;
  }
  .editor {
    min-height: 0;
    display: flex;
    flex-direction: column;
    gap: 10px;
    padding: 14px;
    border-radius: 12px;
    border: 1px solid var(--cb-line);
    background: var(--cm-color-night-raised);
  }
  .ed-head {
    display: flex;
    align-items: center;
    gap: 12px;
    flex-wrap: wrap;
  }
  .ed-title {
    flex: 1;
    min-width: 0;
    display: grid;
  }
  .ed-title strong {
    font-family: var(--cm-font-mono);
    font-size: 13px;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .fields {
    flex: 1;
    overflow-y: auto;
    display: grid;
    gap: 4px;
    align-content: start;
    padding-right: 4px;
  }
  .fields h4 {
    margin: 10px 0 2px;
    font-size: 12px;
    text-transform: uppercase;
    letter-spacing: 0.06em;
    color: var(--cb-sky);
  }
  .opt {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 7px 10px;
    border-radius: 8px;
    background: var(--cm-color-night-sunken);
  }
  .okey {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .num {
    width: 120px;
  }
  .str {
    width: min(320px, 50%);
  }
  .code {
    flex: 1;
    min-height: 260px;
    resize: none;
    padding: 12px;
    border-radius: 8px;
    border: 1px solid var(--cb-line-strong);
    background: var(--cm-color-night-sunken);
    font-family: var(--cm-font-mono);
    font-size: 12.5px;
    line-height: 1.55;
    tab-size: 2;
    user-select: text;
  }
  .code:focus {
    outline: none;
    border-color: var(--cm-color-accent);
  }
  .code[aria-invalid="true"] {
    border-color: color-mix(in srgb, var(--cm-color-danger) 60%, transparent);
  }
  .ed-foot {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-wrap: wrap;
  }
  .spacer {
    flex: 1;
  }
  .backups {
    display: grid;
    gap: 4px;
    max-height: 180px;
    overflow-y: auto;
  }
  .brow {
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 6px 10px;
    border-radius: 8px;
    background: var(--cm-color-night-sunken);
  }
  .empty-state.small {
    padding: 20px 10px;
  }
  @media (max-width: 900px) {
    .split {
      grid-template-columns: 1fr;
    }
    .files ul {
      max-height: 200px;
    }
  }
</style>
