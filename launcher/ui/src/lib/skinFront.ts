// Front view of a Minecraft skin, for thumbnails: which rectangle of the 64×64 (or legacy 64×32) texture
// goes where in a 16×32 figure. Second-layer parts (hat, jacket, sleeves, trousers) are drawn on top.

export interface Part {
  /** Source rectangle in the skin texture. */
  sx: number;
  sy: number;
  w: number;
  h: number;
  /** Destination in the 16×32 figure. */
  dx: number;
  dy: number;
  /** Legacy skins have no left limbs: the right ones are mirrored. */
  mirror: boolean;
}

export function frontParts(slim: boolean, legacy: boolean): Part[] {
  const arm = slim ? 3 : 4;
  const p = (sx: number, sy: number, w: number, h: number, dx: number, dy: number, mirror = false): Part => ({ sx, sy, w, h, dx, dy, mirror });
  const parts: Part[] = [
    p(4, 20, 4, 12, 4, 20), // right leg (viewer's left)
    legacy ? p(4, 20, 4, 12, 8, 20, true) : p(20, 52, 4, 12, 8, 20), // left leg
    p(20, 20, 8, 12, 4, 8), // body
    p(44, 20, arm, 12, 4 - arm, 8), // right arm
    legacy ? p(44, 20, arm, 12, 12, 8, true) : p(36, 52, arm, 12, 12, 8), // left arm
    p(8, 8, 8, 8, 4, 0), // head
  ];
  if (!legacy) {
    parts.push(
      p(4, 36, 4, 12, 4, 20), // right trouser
      p(4, 52, 4, 12, 8, 20), // left trouser
      p(20, 36, 8, 12, 4, 8), // jacket
      p(44, 36, arm, 12, 4 - arm, 8), // right sleeve
      p(52, 52, arm, 12, 12, 8), // left sleeve
    );
  }
  parts.push(p(40, 8, 8, 8, 4, 0)); // hat (legacy skins have it too)
  return parts;
}

/** Draws the front view of a skin image into a canvas, scaled up with crisp pixels. */
export function drawFront(canvas: HTMLCanvasElement, img: HTMLImageElement, slim: boolean) {
  const ctx = canvas.getContext("2d");
  if (!ctx) return;
  const scale = Math.max(1, Math.floor(Math.min(canvas.width / 16, canvas.height / 32)));
  const ox = Math.floor((canvas.width - 16 * scale) / 2);
  const oy = Math.floor((canvas.height - 32 * scale) / 2);
  ctx.clearRect(0, 0, canvas.width, canvas.height);
  ctx.imageSmoothingEnabled = false;
  for (const part of frontParts(slim, img.naturalHeight === 32)) {
    const x = ox + part.dx * scale;
    const y = oy + part.dy * scale;
    if (part.mirror) {
      ctx.save();
      ctx.translate(x + part.w * scale, y);
      ctx.scale(-1, 1);
      ctx.drawImage(img, part.sx, part.sy, part.w, part.h, 0, 0, part.w * scale, part.h * scale);
      ctx.restore();
    } else {
      ctx.drawImage(img, part.sx, part.sy, part.w, part.h, x, y, part.w * scale, part.h * scale);
    }
  }
}
