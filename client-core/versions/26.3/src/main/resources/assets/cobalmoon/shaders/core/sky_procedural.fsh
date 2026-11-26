#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec3 localPos;

layout(location = 0) out vec4 fragColor;

// Cobalmoon Client - Custom Skies (SPDX-License-Identifier: GPL-3.0-or-later).
// Every pixel of a sky layer is computed from the direction it looks at (3D noise on the sphere), so there is no
// texture to stretch, no repeated tile, no seam and no pinch at the zenith, and edges are smoothed per pixel.
// Per draw: ColorModulator = primary colour + strength; TextureMat = parameters:
//   [0] = secondary.rgb, mode   [1] = time, brightness, density, detail   [2] = p0..p3   [3] = p4..p7
// Light is added onto the sky (like the sun), so every layer only brightens.

const float PI = 3.14159265;

float hash13(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.zyx + 31.32);
    return fract((p.x + p.y) * p.z);
}

vec3 hash33(vec3 p) {
    p = fract(p * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yxz + 33.33);
    return fract((p.xxy + p.yxx) * p.zyx);
}

// smooth value noise in 3D, 0..1
float vnoise(vec3 p) {
    vec3 i = floor(p), f = fract(p);
    vec3 u = f * f * (3.0 - 2.0 * f);
    float a = hash13(i), b = hash13(i + vec3(1, 0, 0)), c = hash13(i + vec3(0, 1, 0)), d = hash13(i + vec3(1, 1, 0));
    float e = hash13(i + vec3(0, 0, 1)), f1 = hash13(i + vec3(1, 0, 1)), g = hash13(i + vec3(0, 1, 1)), h = hash13(i + vec3(1, 1, 1));
    return mix(mix(mix(a, b, u.x), mix(c, d, u.x), u.y), mix(mix(e, f1, u.x), mix(g, h, u.x), u.y), u.z);
}

float fbm(vec3 p, int octaves) {
    float s = 0.0, amp = 0.5, norm = 0.0;
    for (int i = 0; i < 7; i++) {
        if (i >= octaves) break;
        s += vnoise(p) * amp;
        norm += amp;
        amp *= 0.5;
        p = p * 2.03 + vec3(1.7, 9.2, 4.1);
    }
    return s / norm;
}

// exact distance to the nearest border between the cells of a jittered 3D grid (thin, even lines)
float cellBorder(vec3 p, int reach) {
    vec3 i = floor(p), f = fract(p);
    vec3 mr = vec3(0.0), mg = vec3(0.0);
    float md = 8.0;
    for (int z = -1; z <= 1; z++) for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        vec3 g = vec3(x, y, z);
        vec3 r = g + hash33(i + g) * 0.8 + 0.1 - f;
        float d = dot(r, r);
        if (d < md) { md = d; mr = r; mg = g; }
    }
    md = 8.0;
    for (int z = -2; z <= 2; z++) for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
        if (abs(x) > reach || abs(y) > reach || abs(z) > reach) continue; // 27 cells below High quality, 125 at High
        vec3 g = mg + vec3(x, y, z);
        vec3 r = g + hash33(i + g) * 0.8 + 0.1 - f;
        vec3 diff = r - mr;
        if (dot(diff, diff) > 0.00001) md = min(md, dot(0.5 * (mr + r), normalize(diff)));
    }
    return md;
}

// a line of width w around distance d, smoothed over about one pixel
float line(float d, float w) {
    float aa = fwidth(d) * 1.2;
    return 1.0 - smoothstep(w, w + aa, d);
}

vec3 rotY(vec3 p, float a) {
    float c = cos(a), s = sin(a);
    return vec3(c * p.x + s * p.z, p.y, -s * p.x + c * p.z);
}

// ---- dome layers --------------------------------------------------------------------------------------------

vec4 stars(vec3 dir, float t, float count, float size, float bright, float twinkle, float detail) {
    vec3 col = vec3(0.0);
    float a = 0.0;
    for (int layer = 0; layer < 3; layer++) {
        if (float(layer) > detail) break;
        float scale = 34.0 + float(layer) * 41.0;
        vec3 p = dir * scale + float(layer) * 13.7;
        vec3 cell = floor(p);
        vec3 r = hash33(cell);
        if (r.x > 0.62 * count / (1.0 + float(layer) * 0.6)) continue;
        vec3 star = cell + 0.25 + 0.5 * hash33(cell + 7.1);
        float d = length(p - star);
        float trueRadius = 0.035 * size * (0.6 + r.y * 1.3);
        float radius = max(trueRadius, fwidth(p.x) * 0.9);
        float glow = exp(-d * d / (radius * radius));
        // a star smaller than a pixel is drawn one pixel wide but dimmer: the same light, never a fat dot
        float k = (0.45 + 0.8 * r.y * r.y) * bright * min(1.0, (trueRadius * trueRadius) / (radius * radius) * 1.6);
        if (twinkle > 0.5) k *= 0.72 + 0.28 * sin(t * (1.0 + r.z * 2.5) + r.x * 40.0);
        vec3 tint = mix(vec3(0.78, 0.86, 1.0), vec3(1.0, 0.92, 0.8), r.z);
        col += tint * glow * k;
        a = max(a, glow * k);
    }
    return vec4(col, a);
}

vec4 energyWeb(vec3 dir, float t, vec3 c1, vec3 c2, float brightness, float density, float fil, float detail) {
    float scale = 2.4 * density;
    vec3 p = dir * scale;
    // slow drift, and borders that keep wandering (the web reshapes itself, never jumps)
    vec3 drift = vec3(t * 0.011, t * 0.007, -t * 0.009);
    vec3 warp = vec3(vnoise(p * 1.2 + drift + 3.1), vnoise(p * 1.2 + drift + 7.7), vnoise(p * 1.2 + drift + 1.9)) - 0.5;
    vec3 jag = vec3(vnoise(p * 8.0 + drift * 3.0), vnoise(p * 8.0 + 5.0 + drift * 3.0), vnoise(p * 8.0 + 9.0 - drift)) - 0.5;
    vec3 q = p + warp * 0.6 + jag * 0.045;
    int reach = detail > 1.5 ? 2 : 1;
    float e = cellBorder(q, reach);
    float e2 = detail > 0.5 ? cellBorder(q * 2.4 + 4.0, 1) : 1.0;
    // energy is uneven along the filaments, and pulses run through them
    float flow = vnoise(p * 1.7 + vec3(t * 0.05, -t * 0.035, t * 0.04));
    float energy = 0.35 + 0.95 * smoothstep(0.3, 0.75, flow);
    float core = line(e, 0.0035) * energy;
    float branch = line(e2, 0.0025) * 0.45 * smoothstep(0.45, 0.8, flow);
    float inner = exp(-e * 55.0) * 0.75 * energy + exp(-e2 * 70.0) * 0.25 * energy;
    float outer = exp(-e * 11.0) * 0.22 * energy;
    vec3 white = mix(c1, vec3(1.0), clamp(0.55 + 0.25 * brightness, 0.0, 0.95));
    vec3 col = (white * (core + branch) * 1.6 + c1 * inner + c2 * outer) * fil;
    return vec4(col, max(core, inner));
}

vec4 plasma(vec3 dir, float t, vec3 c1, vec3 c2, float brightness, float density, float fil, int octaves) {
    vec3 p = dir * 1.6 * density;
    vec3 flow = vec3(t * 0.012, -t * 0.008, t * 0.006);
    vec3 warp = vec3(fbm(p + flow, 3), fbm(p + flow + 5.2, 3), fbm(p + flow + 9.4, 3)) - 0.5;
    float n = fbm(p * 1.4 + warp * 1.6, octaves);
    float ridge = 1.0 - abs(2.0 * n - 1.0);
    float vein = pow(ridge, 48.0);
    float aa = fwidth(ridge);
    vein = max(vein, smoothstep(0.993 - aa, 0.998, ridge) * 0.6);
    float glow = pow(ridge, 16.0) * 0.32 + pow(ridge, 8.0) * 0.025;
    vec3 hot = mix(c1, vec3(1.0, 0.97, 0.9), clamp(vein * 0.6 + (brightness - 1.0) * 0.3, 0.0, 0.85));
    vec3 col = (hot * vein * 1.5 + c2 * glow) * fil;
    return vec4(col, max(vein, glow));
}

vec4 nebula(vec3 dir, float t, vec3 c1, vec3 c2, float strength, float scale, int octaves) {
    vec3 p = dir * 1.8 * scale + vec3(t * 0.004, 0.0, -t * 0.003);
    vec3 warp = vec3(fbm(p * 0.7, 3), fbm(p * 0.7 + 4.0, 3), fbm(p * 0.7 + 8.0, 3)) - 0.5;
    float n = fbm(p + warp * 1.3, octaves);
    float hue = fbm(p * 0.6 + 11.0, 3);
    float dens = smoothstep(0.42, 0.82, n);
    float core = smoothstep(0.68, 0.95, n);
    float lanes = smoothstep(0.55, 0.75, fbm(p * 2.2 + 3.0, 3)); // darker dust lanes cut through
    vec3 col = mix(c1, c2, smoothstep(0.35, 0.65, hue));
    col = col * dens * (1.0 - 0.6 * lanes) + vec3(1.0) * core * 0.25;
    return vec4(col * strength, dens * strength);
}

vec4 aurora(vec3 dir, float t, vec3 c1, vec3 c2, float strength, int octaves) {
    float el = asin(clamp(dir.y, -1.0, 1.0));
    float az = atan(dir.x, -dir.z);
    float base = 0.2 + 0.1 * (vnoise(vec3(az * 1.6, t * 0.03, 0.0)) - 0.5);
    float h = el - base;
    float profile = smoothstep(-0.03, 0.0, h) * exp(-max(h, 0.0) / 0.22);
    float fold = vnoise(vec3(az * 3.0, t * 0.05, 2.0));
    float rays = pow(vnoise(vec3(az * 42.0 + fold * 6.0, el * 2.0, t * 0.12)), 2.0);
    float patches = smoothstep(0.3, 0.7, vnoise(vec3(az * 1.2, 5.0, t * 0.02)));
    float a = profile * (0.35 + 0.9 * rays) * patches;
    vec3 col = mix(c1, c2, clamp(h / 0.35, 0.0, 1.0));
    return vec4(col * a * strength, a * strength);
}

vec4 haze(vec3 dir, vec3 c1, float strength) {
    float a = exp(-max(dir.y + 0.02, 0.0) * 9.0) * smoothstep(-0.12, 0.0, dir.y);
    return vec4(c1 * a * strength, a * strength);
}

// ---- sprites on a quad (uv -1..1) ---------------------------------------------------------------------------

vec4 moon(vec2 c, vec3 tint, float style, float t) {
    float r = length(c);
    float edge = fwidth(r) * 1.5;
    float disc = 1.0 - smoothstep(0.82 - edge, 0.82, r);
    if (style > 4.5) return vec4(tint * 0.05, disc); // the dark disc of an eclipse, drawn over the sky
    if (disc <= 0.0 && style < 2.5) return vec4(0.0);
    float shade = 1.0 - 0.3 * (r / 0.82) * (r / 0.82);
    vec3 p = vec3(c * 2.6, 1.0);
    float mare = smoothstep(0.45, 0.72, fbm(p * 1.1, 4));
    float craters = 0.0;
    for (int i = 0; i < 7; i++) {
        vec2 cc = (hash33(vec3(float(i), 1.0, 3.0)).xy - 0.5) * 1.1;
        float cr = 0.07 + 0.11 * hash13(vec3(float(i), 4.0, 2.0));
        float d = length(c - cc);
        craters += (1.0 - smoothstep(cr * 0.7, cr, d)) * 0.12 - smoothstep(cr, cr * 1.18, d) * (1.0 - smoothstep(cr * 1.18, cr * 1.3, d)) * 0.05;
    }
    float tone = (0.92 - 0.2 * mare - craters + 0.04 * fbm(p * 6.0, 3)) * shade;
    if (style > 1.5 && style < 2.5) { // crescent: the lit sliver
        float shadow = 1.0 - smoothstep(0.8 - edge, 0.82, length(c + vec2(0.34, -0.12)));
        return vec4(tint * tone * disc * (1.0 - shadow) + tint * disc * shadow * 0.04, disc * (1.0 - shadow * 0.93));
    }
    if (style > 2.5 && style < 3.5) { // in eclipse: a dark disc with a bright rim and a faint ashen face
        float rim = exp(-pow((r - 0.82) / 0.025, 2.0)) + exp(-max(r - 0.82, 0.0) / 0.07) * 0.5 * step(0.82, r);
        return vec4(tint * (rim * 1.3) + tint * tone * disc * 0.06, max(rim, disc * 0.06));
    }
    float glowRim = style > 3.5 ? 1.25 : 1.0;
    return vec4(tint * tone * disc * glowRim, disc);
}

vec4 ring(vec2 c, vec3 tint, float rim) {
    float r = length(c);
    float l = line(abs(r - rim), 0.012);
    float soft = exp(-abs(r - rim) / 0.06) * 0.35;
    float a = (l + soft) * (1.0 - smoothstep(0.92, 1.0, r));
    return vec4(tint * a, a);
}

vec4 glowSprite(vec2 c, vec3 tint) {
    float r = length(c);
    float a = pow(max(0.0, 1.0 - r), 2.6);
    return vec4(tint * a, a);
}

vec4 spark(vec2 c, vec3 tint) {
    float r2 = dot(c, c);
    float core = exp(-r2 / 0.02);
    float rays = (exp(-abs(c.y) / 0.025) * exp(-abs(c.x) / 0.3) + exp(-abs(c.x) / 0.025) * exp(-abs(c.y) / 0.3)) * 0.55;
    float a = (core + rays) * (1.0 - smoothstep(0.8, 1.0, sqrt(r2)));
    return vec4(mix(tint, vec3(1.0), core * 0.7) * a, a);
}

vec4 streak(vec2 c, vec3 tint) {
    float u = c.x * 0.5 + 0.5;
    float width = 0.12 + 0.5 * u * u;
    float across = exp(-pow(c.y / width, 2.0));
    float along = pow(u, 2.4) * (1.0 - smoothstep(0.93, 1.0, u));
    float head = exp(-(pow((u - 0.9) / 0.05, 2.0) + pow(c.y / 0.25, 2.0)));
    float a = across * along + head;
    return vec4(mix(tint, vec3(1.0), head) * a, a);
}

vec4 corona(vec2 c, vec3 tint, float t) {
    float r = length(c);
    float ang = atan(c.y, c.x);
    float ringR = 0.3;
    if (r < ringR) {
        float rimIn = smoothstep(ringR - 0.02, ringR, r);
        return vec4(tint * rimIn, rimIn);
    }
    float fall = exp(-(r - ringR) * 7.0);
    float streaks = 0.5 + 0.9 * vnoise(vec3(ang * 7.0, r * 3.0 - t * 0.05, 1.0)) * exp(-(r - ringR) * 2.2);
    float a = fall * streaks * (1.0 - smoothstep(0.9, 1.0, r));
    return vec4(tint * a, a);
}

void main() {
    vec3 c2 = TextureMat[0].xyz;
    int mode = int(TextureMat[0].w + 0.5);
    float t = TextureMat[1].x, brightness = TextureMat[1].y, density = TextureMat[1].z, detail = TextureMat[1].w;
    vec4 p0 = TextureMat[2], p1 = TextureMat[3];
    vec3 c1 = ColorModulator.rgb;
    float strength = ColorModulator.a;
    int octaves = 3 + int(detail + 0.5);
    vec3 dir = normalize(localPos);
    vec2 c = texCoord0 * 2.0 - 1.0;
    // the dome layers fade out just above the horizon: a clean horizon line, whatever the layer
    float horizon = smoothstep(-0.04, 0.16, dir.y);
    if (mode < 10 && mode != 5 && dir.y < -0.04) discard; // nothing to compute below the horizon
    vec4 o;
    if (mode == 0) o = stars(dir, t, p0.x, p0.y, p0.z, p0.w, detail) * horizon;
    else if (mode == 1) o = energyWeb(dir, t, c1, c2, brightness, density, p0.x, detail) * horizon;
    else if (mode == 2) o = plasma(dir, t, c1, c2, brightness, density, p0.x, octaves) * horizon;
    else if (mode == 3) o = nebula(dir, t, c1, c2, 1.0, p0.y, octaves) * horizon;
    else if (mode == 4) o = aurora(dir, t, c1, c2, 1.0, octaves) * smoothstep(-0.02, 0.06, dir.y);
    else if (mode == 5) o = haze(dir, c1, 1.0);
    else if (mode == 10) o = moon(c, c1, p0.x, t);
    else if (mode == 11) o = ring(c, c1, p0.x);
    else if (mode == 12) o = glowSprite(c, c1);
    else if (mode == 13) o = spark(c, c1);
    else if (mode == 14) o = streak(c, c1);
    else o = corona(c, c1, t);
    float a = clamp(o.a * strength, 0.0, 1.0);
    if (a < 0.002) discard;
    if (p1.x > 0.5) {
        fragColor = vec4(o.rgb, a); // blended over the sky (it can darken: the eclipse disc)
    } else {
        fragColor = vec4(o.rgb * strength, 1.0); // added onto the sky, like the sun
    }
}
