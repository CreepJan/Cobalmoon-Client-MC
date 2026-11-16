<script lang="ts">
  // Rotating 3D preview of a skin (skinview3d, MIT). Drag to turn it; it idles and slowly rotates.
  import { onDestroy, onMount } from "svelte";
  import { IdleAnimation, SkinViewer } from "skinview3d";
  import type { SkinVariant } from "./api";

  let { png, variant, width = 220, height = 300 }: { png: string | null; variant: SkinVariant; width?: number; height?: number } = $props();

  let canvas: HTMLCanvasElement;
  let viewer: SkinViewer | null = null;
  let failed = $state(false);

  onMount(() => {
    try {
      viewer = new SkinViewer({ canvas, width, height });
      viewer.fov = 40;
      viewer.zoom = 0.85;
      viewer.controls.enableZoom = false;
      const reduce = document.documentElement.hasAttribute("data-reduce-motion");
      viewer.autoRotate = !reduce;
      viewer.autoRotateSpeed = 0.6;
      if (!reduce) viewer.animation = new IdleAnimation();
    } catch {
      failed = true; // no WebGL: the grid thumbnails still work
    }
  });

  $effect(() => {
    const v = viewer;
    if (!v) return;
    if (png) v.loadSkin(png, { model: variant === "slim" ? "slim" : "default" });
    else v.resetSkin();
  });

  onDestroy(() => viewer?.dispose());
</script>

<div class="preview" style:width="{width}px" style:height="{height}px">
  <canvas bind:this={canvas} aria-label="Vista previa 3D de la skin"></canvas>
  {#if failed}<p class="hint">Tu equipo no admite la vista 3D.</p>{/if}
</div>

<style>
  .preview {
    position: relative;
    border-radius: var(--cm-radius-lg);
    background: radial-gradient(circle at 50% 40%, color-mix(in srgb, var(--cm-color-accent) 18%, transparent), transparent 70%),
      var(--cm-color-night-sunken);
    cursor: grab;
  }
  .preview:active {
    cursor: grabbing;
  }
  canvas {
    display: block;
  }
  p {
    position: absolute;
    inset: auto 0 12px;
    text-align: center;
  }
</style>
