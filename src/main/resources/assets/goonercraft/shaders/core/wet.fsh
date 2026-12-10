#version 330
#extension GL_ARB_separate_shader_objects : require

// GoonerCraft wet sheen and cum on the girls, drawn over a girl's skin with her own geometry (depth equal, no depth
// write). The overlay texture (her UV layout, linear filtered): R = how wet, G = sweat level, B = cum on her, A = how
// fresh that cum is. Wet skin turns clearly darker and glossy: sharp highlights of the world lights and the sky plus a
// fake reflection of a bright sky band, both broken up by a streaky film relief (running down the texture's v) so a
// flat cube face shows streaks of light instead of lighting up as one block. Sweat beads are drawn here: a round dome
// in some model pixels where her sweat is high, each with its own sparkle. Cum is a coating from her cum grid (her goo
// painted in, Goo): smooth (crisp organic edges, raised by its thickness, milky and glossy) or pixel matched (her model
// pixels, three cream to white tones lit like her skin, a one pixel highlight on top edges), by the flag texel at
// (511, 0); dried it turns into a faint yellowish film. The stand-in's dick (vertex red below 0.75) has no
// texture layout: one wetness value, a stronger mirror.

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

// her cum lives in a grid around her rest pose (WetMap): 64 x 96 x 64 cells stored as 64 slices of 64 x 96 texels,
// eight slices to a row, below her 256 x 256 UV map in a 512 x 1024 texture. The vertex colour carries each point's
// rest position (0..1 in the grid), so every face at the same spot of her body (stacked parts, the small cubes of a
// round part) reads the same cum: one stain for her whole body.
const vec3 GRID = vec3(64.0, 96.0, 64.0);
const vec2 TEX = vec2(512.0, 1024.0);

vec2 gridTexel(vec2 xy, float slice) {
    vec2 tile = vec2(mod(slice, 8.0), floor(slice / 8.0));
    vec2 inTile = clamp(xy, vec2(0.5), GRID.xy - 0.5);   // never across a slice's border into the next slice
    return (tile * GRID.xy + inTile + vec2(0.0, 256.0)) / TEX;
}

// cum (r) and freshness (g) at a grid position, smooth in all three directions
vec2 cumAt(vec3 g) {
    vec3 c = g * GRID;
    float z = clamp(c.z - 0.5, 0.0, GRID.z - 1.0);
    float z0 = floor(z);
    float z1 = min(z0 + 1.0, GRID.z - 1.0);
    vec2 a = texture(Sampler0, gridTexel(c.xy, z0)).rg;
    vec2 b = texture(Sampler0, gridTexel(c.xy, z1)).rg;
    return mix(a, b, z - z0);
}

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float valueNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}

// a normal bent by the screen space gradient of a height field (blocks)
vec3 bump(vec3 n, vec3 dpdx, vec3 dpdy, float hx, float hy) {
    vec3 r1 = cross(dpdy, n);
    vec3 r2 = cross(n, dpdx);
    float det = dot(dpdx, r1);
    vec3 surfaceGradient = sign(det) * (hx * r1 + hy * r2);
    return abs(det) > 1.0e-12 ? normalize(abs(det) * n - surfaceGradient) : n;
}

// specular of the two world lights and the sky: a sharp core and a softer lobe
float specular(vec3 n, vec3 v, float sharp, float soft) {
    vec3 h0 = normalize(normalize(Light0_Direction) + v);
    vec3 h1 = normalize(normalize(Light1_Direction) + v);
    vec3 hs = normalize(normalize(vec3(0.25, 1.0, 0.35)) + v);
    float d0 = max(dot(n, h0), 0.0);
    float d1 = max(dot(n, h1), 0.0);
    float ds = max(dot(n, hs), 0.0);
    float core = pow(d0, sharp) + pow(d1, sharp) + 0.8 * pow(ds, sharp * 1.4);
    float lobe = pow(d0, soft) + pow(d1, soft) + 0.6 * pow(ds, soft);
    return core * 1.8 + lobe * 0.28;
}

// a fake environment reflection: dull ground, bright sky, a brighter band near the horizon (streaks of light that
// slide over a wet surface as the view or the relief changes)
float environment(vec3 r) {
    float sky = mix(0.04, 0.30, smoothstep(-0.2, 0.55, r.y));
    float band = smoothstep(0.12, 0.2, r.y) * (1.0 - smoothstep(0.24, 0.42, r.y));
    return sky + band * 0.75;
}

float diffuse(vec3 n) {
    float wrap0 = clamp((dot(n, normalize(Light0_Direction)) + 0.5) / 1.5, 0.0, 1.0);
    float wrap1 = clamp((dot(n, normalize(Light1_Direction)) + 0.5) / 1.5, 0.0, 1.0);
    return min(1.0, 0.45 + 0.45 * (wrap0 + wrap1) * MINECRAFT_LIGHT_POWER * 1.6);
}

void main() {
    bool dick = texCoord0.x < 0.0;
    vec4 t = texture(Sampler0, dick ? vec2(0.25, 0.125) : texCoord0 * vec2(256.0 / 512.0, 256.0 / 1024.0));
    vec2 cf = dick ? vec2(0.0, 1.0) : cumAt(vertexColor.rgb);
    float wet = t.r;
    float sweat = dick ? 0.0 : t.g;
    float cum = cf.r * 1.5;
    float fresh = cf.g;

    // sweat beads: a chance per model pixel (her textures are 64 model pixels across), a round dome inside it
    vec2 p = (dick ? vec2(0.5) : texCoord0) * 64.0;
    vec2 cell = floor(p);
    vec2 inCell = fract(p) - 0.5;
    float roll = hash(cell + vec2(17.0, 3.0));
    vec2 center = (vec2(hash(cell + 1.3), hash(cell + 7.1)) - 0.5) * 0.25;
    float radius = 0.26 + 0.18 * hash(cell + 4.7);
    float d = length(inCell - center) / radius;
    float bead = sweat > 0.03 && roll < sweat * 0.42 && d < 1.0 ? 1.0 : 0.0;
    float beadHeight = bead * sqrt(max(0.0, 1.0 - d * d)) * radius * 0.03;

    // a film of liquid: streaks running down (the texture's v), finer ripples on top; cum lumps
    float streaks = valueNoise(vec2(p.x * 1.3, p.y * 0.28)) * 0.65 + valueNoise(vec2(p.x * 3.1, p.y * 0.7)) * 0.35;
    float ripple = valueNoise(p * 1.1);
    // cum lumps from her rest position too (not the UV layout): they run on over the seams between parts
    vec2 q = vec2(vertexColor.r * 64.0 + vertexColor.b * 29.0, vertexColor.g * 96.0 + vertexColor.b * 17.0);
    float lumps = valueNoise(q * 0.9) * 0.6 + valueNoise(q * 2.1) * 0.25;
    float filmHeight = dick ? 0.0 : (streaks * 0.8 + ripple * 0.2) * 0.0045 * wet;
    // the coating: where it covers her (a crisp, uneven edge: the amount against a little noise, like Portal 2's gel),
    // how high it stands (thicker where there is more, lumpy), for its normals
    bool pixelStyle = texelFetch(Sampler0, ivec2(511, 0), 0).r > 0.5;
    float cover = dick ? 0.0 : smoothstep(0.13, 0.19, cum + (lumps - 0.42) * 0.12);
    float cumHeight = cover * (0.004 + 0.010 * smoothstep(0.15, 1.3, cum) + lumps * 0.0025) * (0.4 + 0.6 * fresh);

    // derivatives in uniform control flow, before any discard
    vec3 dpdx = dFdx(viewPos);
    vec3 dpdy = dFdy(viewPos);
    float wetH = filmHeight + beadHeight;
    float cumH = cumHeight + filmHeight * 0.5;
    float wetHx = dFdx(wetH);
    float wetHy = dFdy(wetH);
    float cumHx = dFdx(cumH);
    float cumHy = dFdy(cumH);

    if (wet + bead + cum < 0.02) {
        discard;
    }

    vec3 n = normalize(viewNormal);
    vec3 v = normalize(-viewPos);
    if (dot(n, v) < 0.0) {
        n = -n;
    }

    vec4 light = lightMapColor;
    float brightness = max(light.r, max(light.g, light.b));

    // --- wet film and beads ---
    vec3 wn = bump(n, dpdx, dpdy, wetHx, wetHy);
    float amount = min(1.0, wet * 1.25 + bead);
    float fresnel = pow(1.0 - max(dot(wn, v), 0.0), 4.0);
    // the dick: real wet skin, mostly a little darker with small sharp highlights, not a broad white mirror (it read as
    // plastic): a tight core, almost no soft lobe, a faint reflection
    float spec = dick ? specular(wn, v, 220.0, 60.0) * 0.55 : specular(wn, v, 140.0, 22.0);
    // the reflection broken into runs of film (a flat face never mirrors as one sheet)
    float env = environment(reflect(-v, wn)) * (0.35 + 0.65 * fresnel) * (dick ? 0.22 : 0.25 + 1.1 * smoothstep(0.3, 0.75, streaks));
    float gloss = (spec * (1.0 + bead * 1.5) + env) * amount * brightness;
    float darken = dick ? 0.30 * wet : 0.40 * wet + 0.10 * bead;
    float wetAlpha = clamp(darken + gloss, 0.0, 1.0);
    // highlights a little warm (light on skin), not pure white
    vec3 wetColor = wetAlpha > 0.0 ? vec3(1.0, 0.95, 0.88) * (gloss / wetAlpha) : vec3(0.0);

    // --- cum: a coating on her skin ---
    vec3 cumColor;
    float cumAlpha;
    if (pixelStyle && !dick) {
        // pixels of her rest grid (half a model pixel, about her skin's own texels): one tone per pixel
        vec3 g = (floor(vertexColor.rgb * GRID + 0.001) + 0.5) / GRID;
        vec2 here = cumAt(g);
        float c = here.r * 1.5;
        float up = cumAt(g + vec3(0.0, 1.0 / GRID.y, 0.0)).r * 1.5;
        float down = cumAt(g - vec3(0.0, 1.0 / GRID.y, 0.0)).r * 1.5;
        float f = here.g;
        int level = c < 0.14 ? 0 : c < 0.42 ? 1 : c < 0.95 ? 2 : 3;
        vec3 tone = level == 1 ? vec3(0.93, 0.91, 0.85) : level == 2 ? vec3(0.98, 0.97, 0.93) : vec3(1.0, 1.0, 0.98);
        float a = level == 0 ? 0.0 : level == 1 ? 0.78 : level == 2 ? 0.95 : 1.0;
        bool top = level >= 2 && up < c - 0.25;
        if (top) {
            tone = vec3(1.0);   // its top edge catches the light: a pixel of highlight
            a = 1.0;
        } else if (level >= 1 && down < c - 0.25) {
            tone *= 0.8;   // its lower edge in shade
        }

        vec3 dried = vec3(0.86, 0.82, 0.66);
        cumColor = mix(dried, tone, f) * (0.25 + 0.75 * diffuse(n)) * light.rgb * (top ? 1.15 : 1.0);
        cumAlpha = a * mix(0.55, 1.0, f);
    } else {
        // smooth: a layer of goo raised by its thickness: milky, light scattering inside, sharp wet highlights and the
        // sky in it where its relief turns to the light, more opaque where thick, the skin through it where thin
        vec3 cn = bump(n, dpdx, dpdy, cumHx, cumHy);
        float cndv = max(dot(cn, v), 0.0);
        float cfresnel = pow(1.0 - cndv, 4.0);
        float cspec = specular(cn, v, 110.0, 20.0) * fresh;
        float cenv = environment(reflect(-v, cn)) * (0.25 + 0.75 * cfresnel) * fresh;
        float lit = clamp((dot(cn, normalize(Light0_Direction)) + 0.6) / 1.6, 0.0, 1.0) + clamp((dot(cn, normalize(Light1_Direction)) + 0.6) / 1.6, 0.0, 1.0);
        lit = min(1.0, 0.62 + 0.38 * lit * MINECRAFT_LIGHT_POWER * 1.6);
        vec3 milk = mix(vec3(0.88, 0.85, 0.70), vec3(0.97, 0.96, 0.92), fresh) * lit * light.rgb;
        float body = smoothstep(0.12, 1.1, cum);
        float gloss = (cspec * 0.8 + cenv * 0.55) * brightness;
        cumAlpha = cover * clamp(mix(0.5, 0.94, body) * mix(0.5, 1.0, fresh) + gloss * 0.5, 0.0, 1.0);
        cumColor = milk + vec3(1.0) * gloss;
    }

    // cum over the wet film
    float alpha = cumAlpha + wetAlpha * (1.0 - cumAlpha);
    vec3 color = alpha > 0.0 ? (cumColor * cumAlpha + wetColor * wetAlpha * (1.0 - cumAlpha)) / alpha : vec3(0.0);

    fragColor = apply_fog(vec4(min(color, vec3(1.0)), alpha * vertexColor.a * ColorModulator.a), sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
