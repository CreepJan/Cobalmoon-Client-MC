#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// Cobalmoon Client - Glow Outline (SPDX-License-Identifier: GPL-3.0-or-later).
// One copy of a first-person model, moved a whole number of screen pixels. The overlay coordinates (UV1) carry the
// move and the ring: U = x + 128 + ring * 256, V = y + 128 + strength * 256 (strength 0..127).

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

layout(location = 0) out vec2 texCoord0;
layout(location = 1) flat out float ringDepth;
layout(location = 2) flat out float ringStrength;

void main() {
    vec4 pos = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vec2 offset = vec2(float((UV1.x & 255) - 128), float((UV1.y & 255) - 128));
    pos.xy += offset * 2.0 / ScreenSize * pos.w;
    gl_Position = pos;
    texCoord0 = UV0;
    // reverse-Z: 0 is the far plane; every ring sits just in front of it, the inner ones nearer
    ringDepth = 0.0009 - float(UV1.x >> 8) * 0.00001;
    ringStrength = float(UV1.y >> 8) / 127.0;
}
