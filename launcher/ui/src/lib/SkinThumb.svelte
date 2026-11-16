<script lang="ts">
  import { drawFront } from "./skinFront";
  import type { Skin } from "./api";

  let { skin, selected = false, onpick }: { skin: Skin; selected?: boolean; onpick: (s: Skin) => void } = $props();

  let canvas: HTMLCanvasElement;

  $effect(() => {
    const slim = skin.variant === "slim";
    const img = new Image();
    img.onload = () => canvas && drawFront(canvas, img, slim);
    img.src = skin.png;
  });
</script>

<button class="thumb" class:selected onclick={() => onpick(skin)} title={skin.name}>
  <canvas bind:this={canvas} width="48" height="96" aria-hidden="true"></canvas>
  <span class="name">{skin.name}</span>
  {#if skin.variant === "slim"}<span class="tag">Fino</span>{/if}
</button>

<style>
  .thumb {
    position: relative;
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 6px;
    padding: 10px 6px 8px;
    border-radius: var(--cm-radius-md);
    border: 1px solid color-mix(in srgb, var(--cm-color-lunar) 30%, transparent);
    background: var(--cm-color-night-raised);
    color: var(--cm-color-stone);
    cursor: pointer;
    transition: border-color var(--cm-motion-fast) var(--cm-motion-easing), background var(--cm-motion-fast) var(--cm-motion-easing);
  }
  .thumb:hover {
    background: var(--cm-color-night-overlay);
  }
  .thumb.selected {
    border-color: var(--cm-color-accent);
    box-shadow: 0 0 0 1px var(--cm-color-accent);
  }
  canvas {
    image-rendering: pixelated;
  }
  .name {
    max-width: 100%;
    font-size: 12px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .tag {
    position: absolute;
    top: 6px;
    right: 6px;
    font-size: 10px;
    padding: 1px 5px;
    border-radius: 999px;
    background: color-mix(in srgb, var(--cm-color-accent) 22%, transparent);
    color: var(--cm-color-accent-strong);
  }
</style>
