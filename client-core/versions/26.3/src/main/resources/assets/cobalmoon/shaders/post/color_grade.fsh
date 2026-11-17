#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
uniform sampler2D ParamsSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

// Cobalmoon Client - world colour grade (SPDX-License-Identifier: GPL-3.0-or-later).
// Parameters come from a 1x1 texture: R brightness, G contrast, B saturation, A warm/cool.
void main() {
    vec4 p = texture(ParamsSampler, vec2(0.5));
    float brightness = p.r - 0.5;          // -0.5..0.5 -> +-1 stop
    float contrast = 0.6 + p.g * 0.8;      // 0.6..1.4
    float saturation = p.b * 2.0;          // 0..2
    float temperature = p.a * 2.0 - 1.0;   // -1 cool .. 1 warm

    vec3 c = texture(InSampler, texCoord).rgb;
    c *= exp2(brightness * 2.0);
    c = (c - 0.5) * contrast + 0.5;
    float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
    c = mix(vec3(luma), c, saturation);
    c *= vec3(1.0 + temperature * 0.10, 1.0 + temperature * 0.015, 1.0 - temperature * 0.12);
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
