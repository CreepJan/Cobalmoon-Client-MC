// Generates the Cobalmoon title screen background: a cobalt nebula with faint stars.
// Deterministic (fixed seed), no dependencies: node design-tokens/scripts/space-background.mjs <out.png>
import { writeFileSync } from "node:fs";
import { deflateSync } from "node:zlib";

const W = 1024, H = 576;
const out = process.argv[2] ?? "space.png";

// --- deterministic noise -------------------------------------------------------------------------
let seed = 0x0c0ba17;
const rand = () => ((seed = (seed * 1664525 + 1013904223) >>> 0) / 4294967296);
const P = new Uint8Array(512);
{ const p = [...Array(256).keys()]; for (let i = 255; i > 0; i--) { const j = Math.floor(rand() * (i + 1)); [p[i], p[j]] = [p[j], p[i]]; } for (let i = 0; i < 512; i++) P[i] = p[i & 255]; }
const fade = (t) => t * t * t * (t * (t * 6 - 15) + 10);
const lerp = (a, b, t) => a + (b - a) * t;
function grad(h, x, y) { const u = h & 1 ? x : -x, v = h & 2 ? y : -y; return (h & 4 ? u + v : u - v) * 0.7071; }
function perlin(x, y) {
  const X = Math.floor(x) & 255, Y = Math.floor(y) & 255; x -= Math.floor(x); y -= Math.floor(y);
  const u = fade(x), v = fade(y), a = P[X] + Y, b = P[X + 1] + Y;
  return lerp(lerp(grad(P[a], x, y), grad(P[b], x - 1, y), u), lerp(grad(P[a + 1], x, y - 1), grad(P[b + 1], x - 1, y - 1), u), v);
}
function fbm(x, y, oct = 6) { let s = 0, a = 0.5, f = 1; for (let i = 0; i < oct; i++) { s += a * perlin(x * f, y * f); f *= 2.03; a *= 0.5; } return s; }
const clamp = (v, lo = 0, hi = 1) => Math.max(lo, Math.min(hi, v));
const smooth = (a, b, x) => { const t = clamp((x - a) / (b - a)); return t * t * (3 - 2 * t); };

// --- paint ---------------------------------------------------------------------------------------
const img = new Float32Array(W * H * 3);
const add = (i, r, g, b, k) => { img[i] += r * k; img[i + 1] += g * k; img[i + 2] += b * k; };
for (let y = 0; y < H; y++) {
  for (let x = 0; x < W; x++) {
    const i = (y * W + x) * 3, nx = x / W * 3.2, ny = y / H * 1.8;
    // deep space: navy at the top, near-black cobalt at the bottom
    const t = y / H;
    img[i] = lerp(9, 3, t); img[i + 1] = lerp(14, 6, t); img[i + 2] = lerp(38, 18, t);
    // warped fbm for wispy nebula
    const wx = fbm(nx + 3.1, ny + 7.7, 4), wy = fbm(nx - 5.2, ny + 1.3, 4);
    const n = fbm(nx + wx * 1.6, ny + wy * 1.6);
    // a diagonal band where the nebula is densest
    const band = Math.exp(-(((x / W - 0.55) - (y / H - 0.5) * 0.9) ** 2) / 0.16);
    const cloud = smooth(-0.05, 0.55, n) * (0.35 + 0.65 * band);
    add(i, 30, 70, 210, cloud * 1.35);            // cobalt
    const cyan = smooth(0.25, 0.75, fbm(nx * 1.7 + 9, ny * 1.7 - 4, 5)) * band;
    add(i, 40, 190, 230, cyan * 0.6);           // turquoise highlights (accent)
    const violet = smooth(0.2, 0.7, fbm(nx * 1.3 - 11, ny * 1.3 + 6, 5)) * (1 - band * 0.5);
    add(i, 90, 50, 170, violet * 0.45);          // a touch of violet
    // dark dust lanes
    const dust = smooth(0.15, 0.6, fbm(nx * 2.4 + 20, ny * 2.4 + 20, 5));
    const k = 1 - dust * 0.45;
    img[i] *= k; img[i + 1] *= k; img[i + 2] *= k;
  }
}
// faint background stars (the bright, twinkling ones are drawn live by the menu)
for (let s = 0; s < 1400; s++) {
  const x = Math.floor(rand() * W), y = Math.floor(rand() * H), b = rand() ** 3;
  const i = (y * W + x) * 3, tint = rand();
  add(i, 170 + 60 * tint, 190 + 40 * tint, 255, 0.25 + b * 0.75);
  if (b > 0.6) for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) {
    const xx = x + dx, yy = y + dy; if (xx < 0 || yy < 0 || xx >= W || yy >= H) continue;
    add((yy * W + xx) * 3, 120, 150, 255, b * 0.25);
  }
}
// vignette
for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) {
  const dx = x / W - 0.5, dy = y / H - 0.5, v = 1 - clamp((dx * dx + dy * dy) * 1.6) * 0.55;
  const i = (y * W + x) * 3; img[i] *= v; img[i + 1] *= v; img[i + 2] *= v;
}

// --- PNG (RGB, filter 0) -----------------------------------------------------------------------
const raw = Buffer.alloc(H * (W * 3 + 1));
for (let y = 0; y < H; y++) {
  raw[y * (W * 3 + 1)] = 0;
  for (let x = 0; x < W * 3; x++) raw[y * (W * 3 + 1) + 1 + x] = clamp(Math.round(img[y * W * 3 + x]), 0, 255);
}
const crcTable = new Int32Array(256).map((_, n) => { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; return c; });
const crc = (buf) => { let c = -1; for (const b of buf) c = crcTable[(c ^ b) & 255] ^ (c >>> 8); return (c ^ -1) >>> 0; };
const chunk = (type, data) => { const len = Buffer.alloc(4); len.writeUInt32BE(data.length); const td = Buffer.concat([Buffer.from(type), data]); const c = Buffer.alloc(4); c.writeUInt32BE(crc(td)); return Buffer.concat([len, td, c]); };
const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(W, 0); ihdr.writeUInt32BE(H, 4); ihdr[8] = 8; ihdr[9] = 2;
writeFileSync(out, Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk("IHDR", ihdr), chunk("IDAT", deflateSync(raw, { level: 9 })), chunk("IEND", Buffer.alloc(0))]));
console.log(`${out} ${W}x${H}`);
