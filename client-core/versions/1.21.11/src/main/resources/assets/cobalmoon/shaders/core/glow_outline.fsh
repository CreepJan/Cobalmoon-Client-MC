#version 330

// Cobalmoon Client - Glow Outline (SPDX-License-Identifier: GPL-3.0-or-later).
// Keeps only the copy's silhouette (the texture's alpha), in the outline colour (Sampler1: rgb = colour,
// a = opacity with the pulse), at its ring's fixed depth behind everything, so it never covers the model.

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

in vec2 texCoord0;
flat in float ringDepth;
flat in float ringStrength;

out vec4 fragColor;

void main() {
    if (texture(Sampler0, texCoord0).a < 0.1) {
        discard;
    }
    vec4 p = texture(Sampler1, vec2(0.5));
    float a = p.a * ringStrength;
    if (a < 0.004) {
        discard;
    }
    fragColor = vec4(p.rgb, a);
    gl_FragDepth = ringDepth;
}
