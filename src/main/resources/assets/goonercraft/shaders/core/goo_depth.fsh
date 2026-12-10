#version 330
#extension GL_ARB_separate_shader_objects : require

// GoonerCraft goo: the front of each particle: its linear depth (R), freshness (G), brightness (B), clear liquid (A). The depth attachment
// keeps the nearest, and the level in front of it (her body hides the half of a particle that lies in her skin).

#include <minecraft:projection.glsl>
#include <goonercraft:goo.glsl>
#include <goonercraft:goo_ellipsoid.glsl>

layout(location = 0) in vec3 quadView;
layout(location = 1) in vec3 centerView;
layout(location = 2) in vec4 axisView;
layout(location = 3) in float radius;
layout(location = 4) in vec3 info;

layout(location = 0) out vec4 outDepth;

void main() {
    vec3 dir;
    float near;
    float far;
    if (!gooEllipsoid(quadView, centerView, axisView, radius, dir, near, far)) {
        discard;
    }

    vec3 p = dir * max(near, 0.0);
    gl_FragDepth = gooDeviceDepth(p);
    outDepth = vec4(-p.z, info.x, info.y, info.z);
}
