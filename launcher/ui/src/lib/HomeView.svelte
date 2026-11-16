<script lang="ts">
  import { relativeTime, SOURCE_LABEL, type Account, type Instance } from "./api";
  import Icon from "./Icon.svelte";
  import ProfileBadge from "./ProfileBadge.svelte";

  let {
    instances,
    loading,
    account,
    running,
    launchingId,
    onopen,
    onplay,
    onnew,
    onimport,
  }: {
    instances: Instance[];
    loading: boolean;
    account: Account | null;
    running: Record<string, boolean>;
    launchingId: string | null;
    onopen: (id: string) => void;
    onplay: (id: string) => void;
    onnew: () => void;
    onimport: () => void;
  } = $props();

  let query = $state("");
  let sort = $state<"recent" | "name" | "version">("recent");

  const recent = $derived(
    instances
      .filter((i) => i.lastPlayed)
      .sort((a, b) => (b.lastPlayed ?? 0) - (a.lastPlayed ?? 0))
      .slice(0, 4),
  );
  const library = $derived.by(() => {
    const q = query.trim().toLowerCase();
    const list = instances.filter((i) => !q || `${i.name} ${i.mcVersion} ${i.server ?? ""}`.toLowerCase().includes(q));
    const cmp = {
      recent: (a: Instance, b: Instance) => (b.lastPlayed ?? 0) - (a.lastPlayed ?? 0) || a.name.localeCompare(b.name),
      name: (a: Instance, b: Instance) => a.name.localeCompare(b.name),
      version: (a: Instance, b: Instance) => b.mcVersion.localeCompare(a.mcVersion, undefined, { numeric: true }) || a.name.localeCompare(b.name),
    }[sort];
    return [...list].sort(cmp);
  });
</script>

<div class="home">
  {#if loading}
    <div class="grid">{#each [1, 2, 3, 4, 5, 6] as i (i)}<div class="skeleton card-skel"></div>{/each}</div>
  {:else if !instances.length}
    <section class="welcome">
      <img src="/logo.svg" alt="" width="88" height="88" />
      <h1>Bienvenido a Cobalmoon Client</h1>
      <p class="muted">Cliente PvP libre y de código abierto para Minecraft. Sin anuncios, sin telemetría, sin tienda.</p>
      <div class="cta">
        <button class="btn primary" onclick={onnew}><Icon name="plus" size={16} /> Crear perfil</button>
        <button class="btn" onclick={onimport}><Icon name="import" size={16} /> Importar una instalación</button>
      </div>
      <p class="hint">Puedes traer tus instalaciones del launcher oficial, Prism, CurseForge o Modrinth sin tocar sus archivos.</p>
    </section>
  {:else}
    {#if recent.length}
      <section class="block">
        <h2>Seguir jugando</h2>
        <div class="recent">
          {#each recent as inst (inst.id)}
            <div class="rcard" class:live={running[inst.id]}>
              <button class="rmain" onclick={() => onopen(inst.id)}>
                <ProfileBadge name={inst.name} size={42} running={running[inst.id]} />
                <span class="rtext">
                  <strong>{inst.name}</strong>
                  <span class="hint">{inst.server ?? `Minecraft ${inst.mcVersion}`} · {relativeTime(inst.lastPlayed)}</span>
                </span>
              </button>
              <button class="btn primary small" disabled={!account || running[inst.id] || launchingId === inst.id || !!inst.unsupportedLoader}
                onclick={() => onplay(inst.id)} title={account ? "" : "Inicia sesión para jugar"}>
                <Icon name="play" size={14} /> {running[inst.id] ? "En juego" : "Jugar"}
              </button>
            </div>
          {/each}
        </div>
      </section>
    {/if}

    <section class="block grow">
      <div class="lib-head">
        <h2>Biblioteca <span class="chip">{instances.length}</span></h2>
        <span class="spacer"></span>
        <button class="btn" onclick={onimport}><Icon name="import" size={16} /> Importar</button>
        <button class="btn primary" onclick={onnew}><Icon name="plus" size={16} /> Nuevo perfil</button>
      </div>
      <div class="filters">
        <div class="search-box">
          <Icon name="search" size={16} />
          <input class="input" type="search" bind:value={query} placeholder="Buscar perfiles" />
        </div>
        <label class="sort">
          <span class="hint">Ordenar</span>
          <select class="input" bind:value={sort}>
            <option value="recent">Jugado recientemente</option>
            <option value="name">Nombre</option>
            <option value="version">Versión</option>
          </select>
        </label>
      </div>

      <div class="grid">
        {#each library as inst (inst.id)}
          <button class="pcard" class:blocked={!!inst.unsupportedLoader} onclick={() => onopen(inst.id)}>
            <div class="pcard-top">
              <ProfileBadge name={inst.name} size={48} running={running[inst.id]} />
              {#if running[inst.id]}<span class="chip accent">En juego</span>{/if}
            </div>
            <strong class="pname">{inst.name}</strong>
            <span class="hint">{inst.unsupportedLoader ?? "Fabric"} {inst.mcVersion}</span>
            <span class="pfoot">
              {#if inst.source}<span class="chip">{SOURCE_LABEL[inst.source.kind]}</span>{/if}
              {#if inst.server}<span class="chip">{inst.server}</span>{/if}
            </span>
          </button>
        {:else}
          <p class="hint">Ningún perfil coincide con «{query}».</p>
        {/each}
      </div>
    </section>
  {/if}
</div>

<style>
  .home {
    display: flex;
    flex-direction: column;
    gap: 26px;
    min-height: 0;
  }
  .block {
    display: grid;
    gap: 12px;
  }
  h2 {
    font-size: 18px;
    display: flex;
    align-items: center;
    gap: 8px;
  }
  .recent {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
    gap: 10px;
  }
  .rcard {
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 10px 12px 10px 10px;
    border-radius: 14px;
    border: 1px solid var(--cb-line);
    background: var(--cm-color-night-raised);
    transition: border-color var(--cm-motion-fast) var(--cm-motion-easing);
  }
  .rcard:hover,
  .rcard.live {
    border-color: color-mix(in srgb, var(--cm-color-accent) 55%, transparent);
  }
  .rmain {
    flex: 1;
    min-width: 0;
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 0;
    border: 0;
    background: transparent;
    text-align: left;
    cursor: pointer;
  }
  .rtext {
    min-width: 0;
    display: grid;
  }
  .rtext strong,
  .rtext .hint {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .lib-head {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-wrap: wrap;
  }
  .spacer {
    flex: 1;
  }
  .filters {
    display: flex;
    gap: 10px;
    flex-wrap: wrap;
  }
  .filters .search-box {
    flex: 1;
    min-width: 220px;
  }
  .sort {
    display: flex;
    align-items: center;
    gap: 8px;
  }
  .grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(190px, 1fr));
    gap: 12px;
  }
  .pcard {
    display: grid;
    gap: 6px;
    align-content: start;
    padding: 16px;
    min-height: 168px;
    border-radius: 16px;
    border: 1px solid var(--cb-line);
    background: linear-gradient(180deg, color-mix(in srgb, var(--cm-color-accent) 6%, var(--cm-color-night-raised)), var(--cm-color-night-raised));
    text-align: left;
    cursor: pointer;
    transition: border-color var(--cm-motion-fast) var(--cm-motion-easing), transform var(--cm-motion-fast) var(--cm-motion-easing),
      box-shadow var(--cm-motion-fast) var(--cm-motion-easing);
  }
  .pcard:hover {
    border-color: color-mix(in srgb, var(--cm-color-accent) 60%, transparent);
    box-shadow: 0 14px 30px -18px var(--cm-color-accent);
    transform: translateY(-2px);
  }
  :global(:root[data-reduce-motion]) .pcard:hover {
    transform: none;
  }
  .pcard.blocked {
    opacity: 0.7;
  }
  .pcard-top {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    margin-bottom: 6px;
  }
  .pname {
    font-size: 15px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .pfoot {
    display: flex;
    gap: 6px;
    flex-wrap: wrap;
    margin-top: 4px;
  }
  .card-skel {
    height: 168px;
    border-radius: 16px;
  }
  .welcome {
    display: grid;
    justify-items: center;
    gap: 12px;
    padding: 60px 20px;
    text-align: center;
  }
  .welcome h1 {
    font-size: 26px;
  }
  .welcome .muted {
    max-width: 440px;
    margin: 0;
  }
  .cta {
    display: flex;
    gap: 10px;
    flex-wrap: wrap;
    justify-content: center;
    margin-top: 6px;
  }
</style>
