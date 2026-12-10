// GoonerCraft goo: where the eye's ray through `quadView` meets a particle's ellipsoid (view space): round with
// `radius` across its axis, `axis.w` half high along `axis.xyz`. Returns the near and far distances along the unit ray
// `dir`, or false when it misses.

bool gooEllipsoid(vec3 quadView, vec3 centerView, vec4 axis, float radius, out vec3 dir, out float near, out float far) {
    dir = normalize(quadView);
    float stretch = radius / max(axis.w, radius * 0.05);
    vec3 n = axis.xyz;
    vec3 o = -centerView;
    // squash the ellipsoid into a sphere of `radius`: lengths along its axis times `stretch`
    vec3 o2 = o + (stretch - 1.0) * n * dot(n, o);
    vec3 d2 = dir + (stretch - 1.0) * n * dot(n, dir);
    float a = dot(d2, d2);
    float b = dot(o2, d2);
    float c = dot(o2, o2) - radius * radius;
    float disc = b * b - a * c;
    if (disc <= 0.0) {
        return false;
    }

    float s = sqrt(disc);
    near = (-b - s) / a;
    far = (-b + s) / a;
    return far > 0.0;
}
