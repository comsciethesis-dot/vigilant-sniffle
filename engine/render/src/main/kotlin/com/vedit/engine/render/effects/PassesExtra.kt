package com.vedit.engine.render.effects

/** The second set of effects (FX-12; slot maps: EffectCatalogD in `:core:model`). */
internal object PassesExtra {
    val ALL: Map<String, List<FxPass>> = mapOf(
        "duotone" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec3 rgb = unpre(p);
    vec3 two = mix(vec3(uP[0], uP[1], uP[2]), vec3(uP[3], uP[4], uP[5]), smoothstep(0.0, 1.0, luma(rgb)));
    return pre(mix(rgb, two, uP[6]), p.a);
}
""",
            ),
        ),
        "sketch" to listOf(
            frag(
                """
float L(vec2 c) { vec4 p = S(c); return luma(unpre(p)) * p.a + (1.0 - p.a); }
vec4 effect(vec2 c) {
    vec2 dx = H(vec2(uP[1], 0.0));
    vec2 dy = H(vec2(0.0, uP[1]));
    float gx = L(c + dx - dy) + 2.0 * L(c + dx) + L(c + dx + dy) - L(c - dx - dy) - 2.0 * L(c - dx) - L(c - dx + dy);
    float gy = L(c + dy - dx) + 2.0 * L(c + dy) + L(c + dy + dx) - L(c - dy - dx) - 2.0 * L(c - dy) - L(c - dy + dx);
    float pencil = 1.0 - clamp(length(vec2(gx, gy)) * 1.5, 0.0, 1.0);
    pencil *= 0.92 + 0.08 * L(c);
    vec4 p = S(c);
    return pre(mix(unpre(p), vec3(pencil), uP[0]), p.a);
}
""",
            ),
        ),
        "emboss" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 d = H(vec2(uP[1], uP[2]) * uP[3]);
    vec4 p = S(c);
    float e = luma(unpre(S(c - d))) - luma(unpre(S(c + d)));
    vec3 metal = vec3(clamp(0.5 + e * 3.0, 0.0, 1.0)) * vec3(0.96, 0.97, 1.0);
    return pre(mix(unpre(p), metal, uP[0]), p.a);
}
""",
            ),
        ),
        "letterbox" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    if (c.y < uP[0] || c.y > 1.0 - uP[0]) return vec4(uP[1], uP[2], uP[3], 1.0);
    return S(c);
}
""",
            ),
        ),
        "double_vision" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 o = H(vec2(cos(uP[1]), 0.35 * sin(uP[1] * 1.7)) * uP[0]);
    return 0.5 * (SE(c - o) + SE(c + o));
}
""",
            ),
        ),
        "posterize" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    float n = max(uP[0] - 1.0, 1.0);
    return pre(floor(unpre(p) * n + 0.5) / n, p.a);
}
""",
            ),
        ),
        "halftone" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    float size = uP[0];
    // A grid turned 45 degrees, in canvas heights.
    vec2 q = rot(0.785398) * toH(c) / size;
    vec2 cell = floor(q) + 0.5;
    vec2 centre = H(rot(-0.785398) * (cell * size));
    vec4 p = S(centre);
    vec3 rgb = unpre(p) * p.a + vec3(1.0) * (1.0 - p.a);
    float dark = 1.0 - luma(rgb);
    float r = sqrt(dark) * 0.72;
    float edge = 0.7 / (size * uRes.y);
    float spot = 1.0 - smoothstep(r - edge, r + edge, length(q - cell));
    vec3 ink = uP[1] > 0.5 ? clamp(rgb / max(1.0 - dark * 0.6, 0.2), 0.0, 1.0) * 0.85 : vec3(0.05);
    vec4 o = S(c);
    return vec4(mix(vec3(0.97, 0.96, 0.92), ink, spot) * o.a, o.a);
}
""",
            ),
        ),
        "night_vision" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    float l = luma(unpre(p));
    ivec2 px = ivec2(floor(toH(c) * 540.0));
    float n = rnd(px.x, px.y, uStep) - 0.5;
    float v = clamp(l * 1.6 + 0.05 + n * 0.5 * uP[1], 0.0, 1.0);
    vec2 e = (c - 0.5) * vec2(uAspect, 1.0);
    float vig = 1.0 - smoothstep(0.35, 0.75, length(e) / length(vec2(uAspect, 1.0) * 0.5) * 0.9);
    vec3 green = vec3(0.12, 1.0, 0.25) * v * vig + vec3(0.0, 0.03, 0.0);
    return pre(mix(unpre(p), green, uP[0]), p.a);
}
""",
            ),
        ),
        "glass_tiles" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 q = toH(c) / uP[0];
    vec2 local = fract(q) - 0.5;
    vec2 o = H(local * uP[0] * uP[1]);
    vec4 p = SE(c - o);
    float rim = smoothstep(0.40, 0.5, max(abs(local.x), abs(local.y)));
    return vec4(p.rgb * (1.0 - 0.25 * rim), p.a);
}
""",
            ),
        ),
        "thermal" to listOf(
            frag(
                """
vec3 heat(float t) {
    vec3 a = mix(vec3(0.02, 0.0, 0.15), vec3(0.35, 0.0, 0.65), smoothstep(0.0, 0.25, t));
    a = mix(a, vec3(0.9, 0.05, 0.2), smoothstep(0.25, 0.5, t));
    a = mix(a, vec3(1.0, 0.6, 0.0), smoothstep(0.5, 0.75, t));
    return mix(a, vec3(1.0, 1.0, 0.85), smoothstep(0.75, 1.0, t));
}
vec4 effect(vec2 c) {
    vec4 p = S(c);
    return pre(mix(unpre(p), heat(luma(unpre(p))), uP[0]), p.a);
}
""",
            ),
        ),
        "fog" to listOf(
            frag(
                """
float vnoise(vec2 x, int k) {
    vec2 i = floor(x);
    vec2 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    ivec2 a = ivec2(i);
    float n00 = rnd2(a, k), n10 = rnd2(a + ivec2(1, 0), k), n01 = rnd2(a + ivec2(0, 1), k), n11 = rnd2(a + ivec2(1, 1), k);
    return mix(mix(n00, n10, f.x), mix(n01, n11, f.x), f.y);
}
vec4 effect(vec2 c) {
    vec2 q = toH(c) * 3.0 + vec2(uP[1] * 3.0, 0.0);
    float f = 0.55 * vnoise(q, 1) + 0.3 * vnoise(q * 2.1 + vec2(uP[1] * 2.0, 3.7), 2) + 0.15 * vnoise(q * 4.3, 3);
    float a = clamp(uP[0] * smoothstep(0.25, 0.85, f) * 1.3, 0.0, 1.0);
    vec4 p = S(c);
    return pre(mix(unpre(p), vec3(uP[2], uP[3], uP[4]), a), p.a);
}
""",
            ),
        ),
    )
}
