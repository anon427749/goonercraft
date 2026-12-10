#version 330
#extension GL_ARB_separate_shader_objects : require

// GoonerCraft cum stains on blocks: one quad per stained block face, its 16 x 16 canvas in an atlas (linear filtered).
// R = how much lies there (thickness), G = how fresh it is (1 just landed, 0 dry). Fresh: a white glossy layer whose
// thickness bends the normal (blobs and runs catch the light), its outline soft and round from the filtered amount.
// Dry: a faint, matte, slightly yellow crust that fades.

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
    vec4 t = texture(Sampler0, texCoord0);
    float amount = t.r;
    float fresh = t.g;

    // height of the layer (blocks): thick where much lies, flat once dry
    float height = amount * 0.02 * (0.3 + 0.7 * fresh);
    vec3 dpdx = dFdx(viewPos);
    vec3 dpdy = dFdy(viewPos);
    float hx = dFdx(height);
    float hy = dFdy(height);

    float cover = smoothstep(0.05, 0.22, amount);
    if (cover < 0.01) {
        discard;
    }

    vec3 n = normalize(viewNormal);
    vec3 v = normalize(-viewPos);
    if (dot(n, v) < 0.0) {
        n = -n;
    }

    vec3 r1 = cross(dpdy, n);
    vec3 r2 = cross(n, dpdx);
    float det = dot(dpdx, r1);
    vec3 bumped = abs(det) > 1.0e-12 ? normalize(abs(det) * n - sign(det) * (hx * r1 + hy * r2)) : n;

    vec3 l0 = normalize(Light0_Direction);
    vec3 l1 = normalize(Light1_Direction);
    vec3 sky = normalize(vec3(0.25, 1.0, 0.35));
    float wrap0 = clamp((dot(bumped, l0) + 0.6) / 1.6, 0.0, 1.0);
    float wrap1 = clamp((dot(bumped, l1) + 0.6) / 1.6, 0.0, 1.0);
    float diffuse = min(1.0, 0.55 + 0.45 * (wrap0 + wrap1) * MINECRAFT_LIGHT_POWER * 1.6);
    float d0 = max(dot(bumped, normalize(l0 + v)), 0.0);
    float d1 = max(dot(bumped, normalize(l1 + v)), 0.0);
    float ds = max(dot(bumped, normalize(sky + v)), 0.0);
    float spec = (pow(d0, 90.0) + pow(d1, 90.0) + 0.9 * pow(ds, 140.0)) * 1.6 + (pow(d0, 14.0) + pow(d1, 14.0)) * 0.1;
    float fresnel = pow(1.0 - max(dot(bumped, v), 0.0), 3.0);
    vec3 r = reflect(-v, bumped);
    float env = (mix(0.05, 0.3, smoothstep(-0.2, 0.55, r.y)) + 0.6 * smoothstep(0.1, 0.18, r.y) * (1.0 - smoothstep(0.22, 0.4, r.y)))
        * (0.3 + 0.7 * fresnel);

    vec4 light = lightMapColor;
    float brightness = max(light.r, max(light.g, light.b));
    vec3 freshColor = vec3(0.96, 0.96, 0.93) * diffuse * light.rgb + vec3(1.0) * (spec + env * 0.6) * brightness;
    vec3 dryColor = vec3(0.88, 0.85, 0.72) * diffuse * light.rgb;
    vec3 color = mix(dryColor, freshColor, fresh);
    float freshAlpha = clamp(0.55 + 0.35 * min(amount, 1.0) + 0.25 * fresnel + spec * 0.4, 0.0, 1.0);
    float dryAlpha = 0.12 + 0.3 * min(amount, 1.0);
    float alpha = cover * mix(dryAlpha, freshAlpha, fresh) * vertexColor.a;

    fragColor = apply_fog(vec4(min(color, vec3(1.0)), alpha * ColorModulator.a), sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
