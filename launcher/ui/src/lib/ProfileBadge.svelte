<script lang="ts">
  // A profile's "icon": its initials on a cobalt gradient whose hue is derived from the name (stable per profile).
  let { name, size = 44, running = false }: { name: string; size?: number; running?: boolean } = $props();

  const initials = $derived(
    name
      .split(/[\s_-]+/)
      .filter(Boolean)
      .slice(0, 2)
      .map((w) => w[0]!.toUpperCase())
      .join("") || "?",
  );
  const hue = $derived.by(() => {
    let h = 0;
    for (const c of name) h = (h * 31 + c.charCodeAt(0)) >>> 0;
    return 205 + (h % 45); // blues: 205-250
  });
</script>

<span class="badge" style:--size="{size}px" style:--h={hue} aria-hidden="true">
  {initials}
  {#if running}<span class="live"></span>{/if}
</span>

<style>
  .badge {
    position: relative;
    flex: none;
    display: grid;
    place-items: center;
    width: var(--size);
    height: var(--size);
    border-radius: calc(var(--size) * 0.28);
    background: linear-gradient(140deg, hsl(var(--h) 92% 62%), hsl(calc(var(--h) + 15) 85% 38%));
    box-shadow: inset 0 1px 0 hsl(var(--h) 100% 80% / 0.35);
    color: #fff;
    font-weight: 700;
    font-size: calc(var(--size) * 0.36);
    letter-spacing: 0.02em;
  }
  .live {
    position: absolute;
    right: -2px;
    bottom: -2px;
    width: 12px;
    height: 12px;
    border-radius: 50%;
    background: var(--cb-sky);
    border: 2px solid var(--cm-color-night-sunken);
  }
</style>
