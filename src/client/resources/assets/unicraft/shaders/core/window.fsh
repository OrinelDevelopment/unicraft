#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:globals.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;
layout(location = 0) in vec2 uv;
layout(location = 1) in vec4 flags;
#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

const vec3 ACCENT = vec3(0.34, 0.86, 0.97);

// Anisotropic footprint filter. The texture holds premultiplied alpha, so plain averaging
// is correct. Up to eight taps along the major axis of the pixel footprint (oblique views)
// and two across it; a single bilinear tap when magnified. The capture resolution itself
// already follows on-screen size (adaptive streams), so no mip chain is needed per frame.
vec4 footprint(vec2 dx, vec2 dy, vec2 size) {
    vec2 ax = dx * size;
    vec2 ay = dy * size;
    float lx = length(ax);
    float ly = length(ay);
    if (max(lx, ly) <= 1.0) return textureLod(Sampler0, uv, 0.0);
    vec2 major = lx >= ly ? dx : dy;
    vec2 minor = lx >= ly ? dy : dx;
    int n = int(clamp(ceil(max(lx, ly)), 2.0, 8.0));
    vec4 sum = vec4(0.0);
    for (int i = 0; i < 8; i++) {
        if (i >= n) break;
        float t = (float(i) + 0.5) / float(n) - 0.5;
        float s = (i % 2 == 0 ? 0.25 : -0.25);
        sum += textureLod(Sampler0, uv + major * t + minor * s, 0.0);
    }
    return sum / float(n);
}

void main() {
    // Derivatives are taken before any branch or discard.
    vec2 dx = dFdx(uv);
    vec2 dy = dFdy(uv);
    vec2 width = max(fwidth(uv), vec2(0.000001));
    int mode = int(flags.g * 255.0 + 0.5);
    float focused = flags.r;
    vec4 pixel;
    if (mode == 0) {
        pixel = footprint(dx, dy, vec2(textureSize(Sampler0, 0)));
        if (pixel.a <= 0.0) discard;
    } else if (mode == 3) {
        // Title button: anti-aliased disc. State: index in bits 0-2, hover in bit 3.
        int state = int(flags.b * 255.0 + 0.5);
        int index = state % 8;
        float d = length(uv - 0.5) * 2.0;
        float edge = 1.0 - smoothstep(1.0 - 2.0 * width.x, 1.0, d);
        if (edge <= 0.0) discard;
        vec3 color = index == 0 ? vec3(1.0, 0.37, 0.34) : index == 1 ? vec3(1.0, 0.74, 0.18) : vec3(0.16, 0.79, 0.25);
        if (state >= 8) color = mix(color, vec3(1.0), 0.35);
        pixel = vec4(color * edge, edge);
    } else {
        // Frame: smoked glass face with a hairline rim, darker back and sides.
        vec2 rim = min(uv, 1.0 - uv) / width;
        float line = 1.0 - smoothstep(0.0, 1.5, min(rim.x, rim.y));
        vec3 base = mode == 1 ? vec3(0.105, 0.120, 0.150) : vec3(0.060, 0.068, 0.085);
        vec3 tint = mix(vec3(0.30, 0.34, 0.40), ACCENT, focused);
        float a = mode == 1 ? 0.90 : 0.96;
        pixel = vec4(mix(base, tint, 0.55 * line) * a, a);
    }
#ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, pixel.a);
#else
    pixel.rgb = min(pixel.rgb / max(pixel.a, 0.0001), vec3(1.0));
    if (mode == 0) {
        vec2 edge = min(uv, 1.0 - uv) / width;
        float glow = (1.0 - smoothstep(0.0, 2.0, min(edge.x, edge.y))) * focused;
        pixel.rgb = mix(pixel.rgb, ACCENT, 0.65 * glow);
    }
#ifdef OIT_ACCUMULATE
    pixel = sampleColorForAccumulation(pixel);
#endif
    fragColor = pixel;
#endif
}
