#version 330
#extension GL_ARB_separate_shader_objects : require

// GoonerCraft goo: how much goo the eye looks through per pixel (added up over the particles), up to the level behind.

#include <minecraft:projection.glsl>
#include <goonercraft:goo.glsl>
#include <goonercraft:goo_ellipsoid.glsl>

uniform sampler2D SceneDepthSampler;

layout(location = 0) in vec3 quadView;
layout(location = 1) in vec3 centerView;
layout(location = 2) in vec4 axisView;
layout(location = 3) in float radius;
layout(location = 4) in vec3 info;

layout(location = 0) out vec4 outThick;

void main() {
    vec3 dir;
    float near;
    float far;
    if (!gooEllipsoid(quadView, centerView, axisView, radius, dir, near, far)) {
        discard;
    }

    vec3 front = dir * max(near, 0.0);
    gl_FragDepth = gooDeviceDepth(front);
    // along the ray, up to the level behind it (her skin): the part in her doesn't count
    float scene = gooLinearDepth(texelFetch(SceneDepthSampler, ivec2(gl_FragCoord.xy), 0).r);
    float sceneAlong = scene / max(-dir.z, 1.0e-4);
    float thick = max(0.0, min(far, sceneAlong) - max(near, 0.0));
    outThick = vec4(thick, 0.0, 0.0, 1.0);
}
