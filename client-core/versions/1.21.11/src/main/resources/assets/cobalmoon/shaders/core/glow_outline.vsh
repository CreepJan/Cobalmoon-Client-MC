#version 330

#moj_import <minecraft:globals.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

// Cobalmoon Client - Glow Outline (SPDX-License-Identifier: GPL-3.0-or-later).
// One copy of a first-person model, moved a whole number of screen pixels. The overlay coordinates (UV1) carry the
// move and the ring: U = x + 128 + ring * 256, V = y + 128 + strength * 256 (strength 0..127).

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

out vec2 texCoord0;
flat out float ringDepth;
flat out float ringStrength;

void main() {
    vec4 pos = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vec2 offset = vec2(float((UV1.x & 255) - 128), float((UV1.y & 255) - 128));
    pos.xy += offset * 2.0 / ScreenSize * pos.w;
    gl_Position = pos;
    texCoord0 = UV0;
    // 1 is the far plane; every ring sits just in front of it, the inner ones nearer
    ringDepth = 0.9991 + float(UV1.x >> 8) * 0.00001;
    ringStrength = float(UV1.y >> 8) / 127.0;
}
