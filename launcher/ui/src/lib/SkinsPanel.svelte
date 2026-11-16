<script lang="ts">
  // Skin selector: pick from the library, Mojang's default skins, any player's skin or a PNG file, preview it
  // in 3D and apply it to the signed-in account through Mojang's official API.
  import { open } from "@tauri-apps/plugin-dialog";
  import { api, errorText, type Account, type Skin, type SkinVariant } from "./api";
  import SkinPreview from "./SkinPreview.svelte";
  import SkinThumb from "./SkinThumb.svelte";

  let { account }: { account: Account | null } = $props();

  type Source = "library" | "defaults" | "player";
  let source = $state<Source>("library");
  let library = $state<Skin[]>([]);
  let defaults = $state<Skin[] | null>(null);
  let current = $state<Skin | null>(null);
  let found = $state<Skin | null>(null);
  let playerName = $state("");
  let selected = $state<Skin | null>(null);
  let variant = $state<SkinVariant>("classic");
  let busy = $state<string | null>(null);
  let error = $state<string | null>(null);
  let notice = $state<string | null>(null);

  const inLibrary = $derived(!!selected && library.some((s) => s.id === selected!.id));
  const isCurrent = $derived(!!selected && !!current && current.id === selected.id && current.variant === variant);

  function pick(skin: Skin) {
    selected = skin;
    variant = skin.variant;
    notice = null;
  }

  async function run<T>(what: string, task: () => Promise<T>): Promise<T | undefined> {
    busy = what;
    error = null;
    try {
      return await task();
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = null;
    }
  }

  async function loadLibrary() {
    library = (await run("library", api.skinsLibrary)) ?? library;
  }

  async function loadCurrent() {
    current = null;
    if (!account) return;
    const skin = await run("current", () => api.skinCurrent(account!.uuid));
    current = skin ?? null;
    if (current && !selected) pick(current);
  }

  async function showSource(s: Source) {
    source = s;
    if (s === "defaults" && defaults === null) {
      defaults = (await run("defaults", api.skinsDefaults)) ?? null;
    }
  }

  async function lookup(e: SubmitEvent) {
    e.preventDefault();
    const name = playerName.trim();
    if (!name) return;
    const skin = await run("lookup", () => api.skinLookup(name));
    if (skin) {
      found = skin;
      pick(skin);
    }
  }

  async function upload() {
    const path = await open({ multiple: false, filters: [{ name: "Skin de Minecraft", extensions: ["png"] }] });
    if (typeof path !== "string") return;
    const skin = await run("upload", () => api.skinImportFile(path));
    if (skin) {
      await loadLibrary();
      source = "library";
      pick(skin);
      notice = "Skin añadida a tu biblioteca. Elige si tiene brazos normales o finos antes de aplicarla.";
    }
  }

  async function save() {
    if (!selected) return;
    const skin = await run("save", () => api.skinSave({ ...selected!, variant }));
    if (skin) {
      await loadLibrary();
      notice = `«${skin.name}» guardada en tu biblioteca.`;
    }
  }

  async function forget() {
    if (!selected) return;
    const id = selected.id;
    await run("forget", () => api.skinForget(id));
    await loadLibrary();
  }

  async function applySkin() {
    if (!selected || !account) return;
    const applied = await run("apply", () => api.skinApply(account!.uuid, selected!, variant));
    if (applied) {
      current = applied;
      await loadLibrary();
      notice = `¡Listo! Tu skin ahora es «${applied.name}». En los servidores se verá al volver a entrar.`;
    }
  }

  async function resetSkin() {
    if (!account) return;
    await run("reset", () => api.skinReset(account!.uuid));
    if (error === null) {
      await loadCurrent();
      notice = "Has vuelto a la skin por defecto de tu cuenta.";
    }
  }

  $effect(() => {
    void account?.uuid;
    loadLibrary();
    loadCurrent();
  });
</script>

<section class="skins">
  <div class="stage">
    <SkinPreview png={selected?.png ?? null} {variant} />
    <div class="meta">
      {#if selected}
        <strong>{selected.name}</strong>
        <span class="hint">
          {#if selected.source === "current"}Tu skin actual{:else if selected.source === "default"}Skin por defecto{:else if selected.source === "player"}Skin de un jugador{:else}De tu biblioteca{/if}
        </span>
      {:else}
        <span class="hint">Elige una skin para verla aquí.</span>
      {/if}
    </div>

    <div class="arms" role="radiogroup" aria-label="Tipo de brazos">
      <button role="radio" aria-checked={variant === "classic"} class:on={variant === "classic"} onclick={() => (variant = "classic")} disabled={!selected}>Brazos normales</button>
      <button role="radio" aria-checked={variant === "slim"} class:on={variant === "slim"} onclick={() => (variant = "slim")} disabled={!selected}>Brazos finos</button>
    </div>

    <button class="btn primary" disabled={!selected || !account || isCurrent || !!busy} onclick={applySkin}>
      {busy === "apply" ? "Aplicando…" : isCurrent ? "Es tu skin actual" : "Usar esta skin"}
    </button>
    {#if !account}<p class="hint">Inicia sesión con Microsoft para cambiar tu skin. Puedes explorar y guardar skins igualmente.</p>{/if}

    <div class="row">
      {#if inLibrary}
        <button class="btn ghost" onclick={forget} disabled={!!busy}>Quitar de la biblioteca</button>
      {:else}
        <button class="btn ghost" onclick={save} disabled={!selected || !!busy}>Guardar en biblioteca</button>
      {/if}
      {#if account}
        <button class="btn ghost" onclick={resetSkin} disabled={!!busy} title="La skin por defecto que Mojang asigna a tu cuenta">Volver a la de defecto</button>
      {/if}
    </div>
  </div>

  <div class="browser">
    <nav class="sources" aria-label="Origen de la skin">
      <button class:active={source === "library"} onclick={() => showSource("library")}>Biblioteca</button>
      <button class:active={source === "defaults"} onclick={() => showSource("defaults")}>Por defecto</button>
      <button class:active={source === "player"} onclick={() => showSource("player")}>Buscar jugador</button>
      <span class="spacer"></span>
      <button class="btn ghost" onclick={upload} disabled={!!busy}>Subir PNG…</button>
    </nav>

    {#if error}<div class="alert" role="alert">{error}</div>{/if}
    {#if notice}<div class="notice" role="status">{notice}</div>{/if}

    {#if source === "library"}
      <div class="grid">
        {#if current}<SkinThumb skin={current} selected={selected?.id === current.id} onpick={pick} />{/if}
        {#each library.filter((s) => s.id !== current?.id) as skin (skin.id)}
          <SkinThumb {skin} selected={selected?.id === skin.id} onpick={pick} />
        {/each}
      </div>
      {#if !library.length && !current}
        <p class="hint empty">Tu biblioteca está vacía. Las skins que uses, guardes o subas aparecerán aquí.</p>
      {/if}
    {:else if source === "defaults"}
      {#if busy === "defaults"}
        <p class="hint empty">Preparando las skins de Minecraft… (la primera vez se descarga el juego desde Mojang)</p>
      {:else if defaults}
        <div class="grid">
          {#each defaults as skin (skin.id)}<SkinThumb {skin} selected={selected?.id === skin.id} onpick={pick} />{/each}
        </div>
      {/if}
    {:else}
      <form class="lookup" onsubmit={lookup}>
        <input bind:value={playerName} maxlength="16" placeholder="Nombre del jugador (p. ej. jeb_)" aria-label="Nombre del jugador" autocomplete="off" spellcheck="false" />
        <button class="btn primary" disabled={!playerName.trim() || busy === "lookup"}>{busy === "lookup" ? "Buscando…" : "Buscar"}</button>
      </form>
      <p class="hint">Copia la skin que lleva ahora cualquier jugador de Minecraft, directamente desde los servidores de Mojang.</p>
      {#if found}
        <div class="grid"><SkinThumb skin={found} selected={selected?.id === found.id} onpick={pick} /></div>
      {/if}
    {/if}
  </div>
</section>

<style>
  .skins {
    flex: 1;
    min-height: 0;
    display: grid;
    grid-template-columns: 260px 1fr;
    gap: var(--cm-space-lg);
  }
  .stage {
    display: flex;
    flex-direction: column;
    align-items: stretch;
    gap: var(--cm-space-sm);
  }
  .meta {
    display: flex;
    flex-direction: column;
    gap: 2px;
    min-height: 38px;
  }
  .arms {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 4px;
    padding: 3px;
    border-radius: var(--cm-radius-md);
    background: var(--cm-color-night-sunken);
  }
  .arms button {
    padding: 6px 4px;
    border: 0;
    border-radius: var(--cm-radius-sm);
    background: transparent;
    color: var(--cm-color-lunar);
    font-size: 12px;
    cursor: pointer;
  }
  .arms button.on {
    background: var(--cm-color-night-overlay);
    color: var(--cm-color-stone);
  }
  .row {
    display: flex;
    flex-wrap: wrap;
    gap: var(--cm-space-xs);
  }
  .browser {
    min-height: 0;
    display: flex;
    flex-direction: column;
    gap: var(--cm-space-sm);
  }
  .sources {
    display: flex;
    align-items: center;
    gap: 4px;
  }
  .sources > button:not(.btn) {
    padding: 7px 12px;
    border: 0;
    border-radius: var(--cm-radius-md);
    background: transparent;
    color: var(--cm-color-lunar);
    cursor: pointer;
  }
  .sources > button.active {
    background: var(--cm-color-night-raised);
    color: var(--cm-color-stone);
  }
  .spacer {
    flex: 1;
  }
  .grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(92px, 1fr));
    gap: var(--cm-space-sm);
    overflow-y: auto;
    padding: 2px;
  }
  .lookup {
    display: flex;
    gap: var(--cm-space-sm);
  }
  .lookup input {
    flex: 1;
    background: var(--cm-color-night-sunken);
    border: 1px solid color-mix(in srgb, var(--cm-color-lunar) 45%, transparent);
    border-radius: var(--cm-radius-md);
    padding: 8px 12px;
    color: var(--cm-color-stone);
    user-select: text;
  }
  .lookup input:focus {
    outline: none;
    border-color: var(--cm-color-accent);
  }
  .alert {
    border: 1px solid var(--cm-color-danger);
    border-radius: var(--cm-radius-md);
    padding: 8px 12px;
    user-select: text;
  }
  .notice {
    border: 1px solid color-mix(in srgb, var(--cm-color-accent) 55%, transparent);
    border-radius: var(--cm-radius-md);
    padding: 8px 12px;
  }
  .empty {
    padding: var(--cm-space-md) 0;
  }
  @media (max-width: 860px) {
    .skins {
      grid-template-columns: 1fr;
    }
  }
</style>
