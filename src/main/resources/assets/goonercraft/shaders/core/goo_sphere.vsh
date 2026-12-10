#version 330
#extension GL_ARB_separate_shader_objects : require

// GoonerCraft goo: one camera facing quad per particle (instanced, 6 vertices each). A particle is an ellipsoid: round
// along her skin (radius Sphere.w), flat across it (half height Axis.w along the normal Axis.xyz); a string's beads are
// round (half height = radius).

#include <minecraft:projection.glsl>
#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec4 Sphere;   // camera relative centre, radius along the skin
layout(location = 1) in vec4 Axis;     // normal (world), half height along it
layout(location = 2) in vec4 Info;     // freshness, brightness, clear (1: clear liquid)

layout(location = 0) out vec3 quadView;
layout(location = 1) out vec3 centerView;
layout(location = 2) out vec4 axisView;
layout(location = 3) out float radius;
layout(location = 4) out vec3 info;

const vec2 C[6] = vec2[](vec2(-1.0, -1.0), vec2(1.0, -1.0), vec2(1.0, 1.0), vec2(-1.0, -1.0), vec2(1.0, 1.0), vec2(-1.0, 1.0));

void main() {
    vec2 corner = C[gl_VertexIndex];
    radius = Sphere.w;
    info = Info.xyz;
    centerView = (ModelViewMat * vec4(Sphere.xyz, 1.0)).xyz;
    axisView = vec4(normalize(mat3(ModelViewMat) * Axis.xyz), Axis.w);
    // the quad in front of the particle, large enough for its outline from any side
    quadView = centerView + vec3(corner * radius * 1.08, radius);
    gl_Position = ProjMat * vec4(quadView, 1.0);
}
