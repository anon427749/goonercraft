#version 330
#extension GL_ARB_separate_shader_objects : require

// GoonerCraft fluid: thick, glossy, a little see-through white (cum drops, strands, puddles). Smooth shading from the
// mesh normals, a soft diffuse with a touch of light coming through, a fresnel rim (more opaque and whiter at grazing
// angles, like a thick liquid) and sharp specular highlights from the world lights and the sky, so the highlights move
// with the view. Vertex colour alpha scales the whole drop (thin strands, drying puddle edges).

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
    vec4 tint = texture(Sampler0, texCoord0) * vertexColor;
    if (tint.a < 0.01) {
        discard;
    }

    vec3 n = normalize(viewNormal);
    vec3 v = normalize(-viewPos);
    if (dot(n, v) < 0.0) {
        n = -n;   // the inside of a thin strand
    }

    vec3 l0 = normalize(Light0_Direction);
    vec3 l1 = normalize(Light1_Direction);
    vec3 sky = normalize(vec3(0.25, 1.0, 0.35));
    float ndv = max(dot(n, v), 0.0);
    float fresnel = pow(1.0 - ndv, 3.0);

    // soft diffuse: wrap lighting, light passes through the white goo a little
    float wrap0 = clamp((dot(n, l0) + 0.6) / 1.6, 0.0, 1.0);
    float wrap1 = clamp((dot(n, l1) + 0.6) / 1.6, 0.0, 1.0);
    float diffuse = min(1.0, 0.68 + 0.4 * (wrap0 + wrap1) * MINECRAFT_LIGHT_POWER * 1.6);   // light scatters inside the white goo: never dull grey

    // highlights of the two world lights and the sky that move with the view: a sharp wet core and a soft lobe
    float d0 = max(dot(n, normalize(l0 + v)), 0.0);
    float d1 = max(dot(n, normalize(l1 + v)), 0.0);
    float ds = max(dot(n, normalize(sky + v)), 0.0);
    float spec = pow(d0, 70.0) + pow(d1, 70.0) + 1.1 * pow(ds, 120.0);
    float lobe = pow(d0, 18.0) + pow(d1, 18.0) + 0.9 * pow(ds, 14.0);
    // a fake reflection of the surroundings: dull ground, bright sky, a bright band near the horizon
    vec3 r = reflect(-v, n);
    float env = (mix(0.05, 0.32, smoothstep(-0.2, 0.55, r.y)) + 0.7 * smoothstep(0.1, 0.18, r.y) * (1.0 - smoothstep(0.22, 0.4, r.y)))
        * (0.3 + 0.7 * fresnel);

    vec4 light = lightMapColor;
    float brightness = max(light.r, max(light.g, light.b));
    // the goo itself: white with a faint cream tint, thicker (more opaque) at the rim
    vec3 body = tint.rgb * vec3(0.97, 0.97, 0.94) * diffuse * light.rgb;
    vec3 color = body + vec3(1.0) * (spec * 1.8 + lobe * 0.22 + env * 0.7 + fresnel * 0.14) * brightness;
    float alpha = clamp(tint.a * (0.84 + 0.25 * fresnel) + spec * 0.5 + env * 0.15, 0.0, 1.0);

    fragColor = apply_fog(vec4(min(color, vec3(1.0)), alpha * ColorModulator.a), sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
