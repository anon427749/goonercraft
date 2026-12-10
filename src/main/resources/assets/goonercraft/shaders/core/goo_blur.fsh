#version 330
#extension GL_ARB_separate_shader_objects : require

// GoonerCraft goo: the depth smoothing that melts the particles into one surface: a round bilateral blur (neighbours at
// about the same depth only, so it doesn't run onto what lies behind), 9 x 9 taps spread over its width in blocks
// (BlurDir.x scales the spread: the second pass finer than the first). Round, not one direction at a time: that left
// streaks.

#include <minecraft:globals.glsl>
#include <minecraft:projection.glsl>

uniform sampler2D DepthSampler;

layout(std140) uniform GooBlur {
    vec2 BlurDir;
    float WorldRadius;
    float DepthFalloff;
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 px = ivec2(gl_FragCoord.xy);
    vec4 here = texelFetch(DepthSampler, px, 0);
    float d = here.r;
    if (d <= 0.0) {
        fragColor = vec4(0.0);
        return;
    }

    float pixelsPerBlock = ProjMat[1][1] * ScreenSize.y * 0.5 / d;
    float radius = clamp(WorldRadius * pixelsPerBlock * BlurDir.x, 1.0, 40.0);
    float step = radius / 4.0;
    ivec2 size = textureSize(DepthSampler, 0);
    float sum = 0.0;
    float weights = 0.0;
    for (int j = -4; j <= 4; j++) {
        for (int i = -4; i <= 4; i++) {
            float r2 = float(i * i + j * j);
            if (r2 > 18.0) {
                continue;
            }

            ivec2 at = clamp(px + ivec2(round(vec2(i, j) * step)), ivec2(0), size - 1);
            float s = texelFetch(DepthSampler, at, 0).r;
            if (s <= 0.0) {
                continue;
            }

            float dz = (s - d) / DepthFalloff;
            float w = exp(-r2 / 8.0) * exp(-dz * dz);
            sum += s * w;
            weights += w;
        }
    }

    fragColor = vec4(sum / max(weights, 1.0e-6), here.g, here.b, here.a);
}
