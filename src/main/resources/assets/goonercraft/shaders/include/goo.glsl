// GoonerCraft goo (screen space fluid): shared helpers. Depth is reverse-Z; the device depth range is 0..1 or -1..1.

float gooDeviceDepth(vec3 viewPos) {
    vec4 clip = ProjMat * vec4(viewPos, 1.0);
    float ndc = clip.z / clip.w;
#ifdef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE
    return ndc;
#else
    return ndc * 0.5 + 0.5;
#endif
}

float gooLinearDepth(float d) {
#ifndef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE
    d = (d - 0.5) * 2.0;
#endif
    return ProjMat[3][2] / (d + ProjMat[2][2]);
}

// the view space point on the pixel at `ndc` that lies `depth` (positive, linear) in front of the eye
vec3 gooViewPos(vec2 ndc, float depth, mat4 invProj) {
    vec4 r = invProj * vec4(ndc, 0.5, 1.0);
    vec3 ray = r.xyz / r.w;
    return ray * (depth / -ray.z);
}
