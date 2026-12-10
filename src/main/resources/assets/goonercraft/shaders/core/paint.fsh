#version 330
#extension GL_ARB_separate_shader_objects : require

// GoonerCraft marker paint on the girls (com.goonercraft.client.paint.PaintMap): drawn over her skin with her own
// geometry (depth equal, no depth write), sampled by her texture coordinates from her paint texture. The texture holds
// premultiplied colour (linear filtering stays clean at the edges of a line), lit like her skin: the two world lights,
// the ambient light and the light map; a faint ink sheen.

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:light.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 4) in vec4 lightMapColor;
layout(location = 6) in vec2 texCoord0;
layout(location = 7) in vec3 viewPos;
layout(location = 8) in vec3 viewNormal;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 p = texture(Sampler0, texCoord0);
    if (p.a < 0.004) {
        discard;
    }

    vec3 ink = p.rgb / p.a;
    vec3 n = normalize(viewNormal);
    vec3 v = normalize(-viewPos);
    if (dot(n, v) < 0.0) {
        n = -n;
    }

    vec3 l0 = normalize(Light0_Direction);
    vec3 l1 = normalize(Light1_Direction);
    float diffuse = min(1.0, (max(0.0, dot(l0, n)) + max(0.0, dot(l1, n))) * MINECRAFT_LIGHT_POWER + MINECRAFT_AMBIENT_LIGHT);
    float sheen = 0.06 * (pow(max(dot(n, normalize(l0 + v)), 0.0), 40.0) + pow(max(dot(n, normalize(l1 + v)), 0.0), 40.0));
    vec3 color = ink * mix(1.0, diffuse, 0.35) * lightMapColor.rgb + sheen * lightMapColor.rgb;   // lit softly, like her skin (core/body)
    fragColor = apply_fog(vec4(min(color, vec3(1.0)), p.a * vertexColor.a * ColorModulator.a), sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
