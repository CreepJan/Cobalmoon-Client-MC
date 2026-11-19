#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
uniform sampler2D PreviousSampler;
uniform sampler2D ParamsSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

// Cobalmoon Client - motion blur (SPDX-License-Identifier: GPL-3.0-or-later).
// Blends this frame with the previous blurred one. Params (1x1 texture): R = weight of the previous frame
// (0..1, frame-time aware, set by the client), G = reset (1 on the first frames: no stale image).
void main() {
    vec4 p = texture(ParamsSampler, vec2(0.5));
    float keep = p.g > 0.5 ? 0.0 : p.r;
    vec3 now = texture(InSampler, texCoord).rgb;
    vec3 before = texture(PreviousSampler, texCoord).rgb;
    fragColor = vec4(mix(now, before, keep), 1.0);
}
