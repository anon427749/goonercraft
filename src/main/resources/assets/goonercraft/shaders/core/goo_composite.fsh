#version 330
#extension GL_ARB_separate_shader_objects : require

// GoonerCraft goo: the smoothed goo surface shaded onto the level: normals from its depth, a milky white body that
// light passes into a little, sharp wet highlights and a sky reflection that move with the view, a fresnel rim. Thin
// goo lets her skin show through, thick goo is nearly opaque; dried goo is a clearer, faintly yellow film.

#include <minecraft:globals.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <goonercraft:goo.glsl>

uniform sampler2D DepthSampler;
uniform sampler2D ThickSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

vec3 viewAt(ivec2 px, mat4 invProj, ivec2 size) {
    px = clamp(px, ivec2(0), size - 1);
    float d = texelFetch(DepthSampler, px, 0).r;
    vec2 ndc = (vec2(px) + 0.5) / vec2(size) * 2.0 - 1.0;
    return d <= 0.0 ? vec3(0.0) : gooViewPos(ndc, d, invProj);
}

void main() {
    ivec2 size = textureSize(DepthSampler, 0);
    ivec2 px = ivec2(gl_FragCoord.xy);
    vec4 here = texelFetch(DepthSampler, px, 0);
    if (here.r <= 0.0) {
        discard;
    }

    mat4 invProj = inverse(ProjMat);
    vec3 p = viewAt(px, invProj, size);
    // normal: of the two neighbours each way, the nearer in depth (no seam at the goo's outline)
    vec3 l = viewAt(px - ivec2(2, 0), invProj, size);
    vec3 r = viewAt(px + ivec2(2, 0), invProj, size);
    vec3 b = viewAt(px - ivec2(0, 2), invProj, size);
    vec3 t = viewAt(px + ivec2(0, 2), invProj, size);
    vec3 dx = (l.z == 0.0 || (r.z != 0.0 && abs(r.z - p.z) < abs(p.z - l.z))) ? r - p : p - l;
    vec3 dy = (b.z == 0.0 || (t.z != 0.0 && abs(t.z - p.z) < abs(p.z - b.z))) ? t - p : p - b;
    vec3 n = normalize(cross(dx, dy));
    vec3 v = normalize(-p);
    if (dot(n, v) < 0.0) {
        n = -n;
    }

    float fresh = clamp(here.g, 0.0, 1.0);
    float brightness = clamp(here.b, 0.05, 1.0);
    mat3 toView = mat3(ModelViewMat);
    vec3 key = normalize(toView * vec3(0.35, 1.0, 0.45));
    vec3 fill = normalize(toView * vec3(-0.5, 0.35, -0.6));
    float ndv = max(dot(n, v), 0.0);
    float fresnel = pow(1.0 - ndv, 4.0);
    // soft diffuse, light scattering inside the goo
    float diffuse = 0.62 + 0.3 * clamp((dot(n, key) + 0.5) / 1.5, 0.0, 1.0) + 0.1 * clamp(dot(n, fill), 0.0, 1.0);
    // sharp wet highlights and a soft sheen
    float spec = pow(max(dot(n, normalize(key + v)), 0.0), 120.0) * 1.4 + pow(max(dot(n, normalize(fill + v)), 0.0), 70.0) * 0.4;
    float sheen = pow(max(dot(n, normalize(key + v)), 0.0), 18.0) * 0.18;
    // the sky and the ground in the goo
    vec3 rw = transpose(toView) * reflect(-v, n);
    float env = mix(0.08, 0.42, smoothstep(-0.25, 0.5, rw.y)) + 0.45 * smoothstep(0.05, 0.14, rw.y) * (1.0 - smoothstep(0.18, 0.36, rw.y));

    float thick = texelFetch(ThickSampler, px, 0).r;
    float body = 1.0 - exp(-thick * mix(80.0, 190.0, fresh));
    vec3 tint = mix(vec3(0.93, 0.9, 0.78), vec3(0.97, 0.97, 0.95), fresh);
    vec3 color = tint * diffuse * brightness + vec3(1.0) * (spec + sheen + env * (0.2 + 0.8 * fresnel) * 0.4) * brightness;
    // clear liquid (her squirt): like water, see-through with bright highlights and the sky in it
    float clear = clamp(here.a, 0.0, 1.0);
    tint = mix(tint, vec3(0.9, 0.95, 1.0), clear);
    color = mix(color, tint * (0.55 + 0.25 * diffuse) * brightness + vec3(1.0) * (spec * 1.4 + env * (0.3 + 0.7 * fresnel)) * brightness, clear);
    float alpha = clamp(mix(0.0, 0.97, smoothstep(0.0, 0.85, body)) * mix(0.55, 1.0, fresh) + (fresnel * 0.12 + spec * 0.3) * smoothstep(0.0, 0.25, body), 0.0, 0.98);

    alpha = mix(alpha, clamp(0.34 + 0.5 * fresnel + spec * 0.6, 0.0, 0.88), clear);
    gl_FragDepth = gooDeviceDepth(p);
    fragColor = vec4(min(color, vec3(1.0)), alpha);
}
