#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:globals.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;
layout(location = 0) in vec2 uv;
layout(location = 1) in float focused;
#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

void main() {
    // Interpolate premultiplied samples so transparent neighbors cannot darken edges.
    vec4 pixel = texture(Sampler0, uv);
    vec2 edge = min(uv, 1.0 - uv) / max(fwidth(uv), vec2(0.000001));
    if (pixel.a <= 0.0) discard;
#ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, pixel.a);
#else
    pixel.rgb = min(pixel.rgb / pixel.a, vec3(1.0));
    float glow = (1.0 - smoothstep(0.0, 2.0, min(edge.x, edge.y))) * focused;
    pixel.rgb = mix(pixel.rgb, vec3(0.34, 0.86, 0.97), 0.65 * glow);
#ifdef OIT_ACCUMULATE
    pixel = sampleColorForAccumulation(pixel);
#endif
    fragColor = pixel;
#endif
}
