package com.vedit.engine.render.effects

/** Basic and Lens effects (slot maps: EffectCatalogA). */
internal object PassesBasicLens {
    val ALL: Map<String, List<FxPass>> = mapOf(
        "blur" to blur { it[0] } + frag(
            """
vec4 effect(vec2 c) { return mix(O(c), S(c), uP[1]); }
""",
        ),
        "sharpen" to blur { it[1] * 2f } + frag(
            """
vec4 effect(vec2 c) {
    vec4 o = O(c);
    vec4 b = S(c);
    vec3 r = o.rgb + (o.rgb - b.rgb) * uP[0] * 1.6;
    return vec4(clamp(r, 0.0, o.a), o.a);
}
""",
        ),
        "vignette" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = S(c);
    vec2 q = (c - 0.5) * vec2(uAspect, 1.0);
    float d = length(q) / length(vec2(uAspect, 1.0) * 0.5);
    float k = smoothstep(uP[1], uP[1] + 0.55, d) * uP[0];
    return vec4(mix(o.rgb, vec3(uP[2], uP[3], uP[4]) * o.a, k), o.a);
}
""",
            ),
        ),
        "grain" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = S(c);
    ivec2 cell = ivec2(floor(toH(c) / uP[1]));
    float m = rnd2(cell, uStep) - 0.5;
    vec3 n = uP[2] > 0.5 ? vec3(rnd2(cell, uStep + 7919), rnd2(cell, uStep + 15887), rnd2(cell, uStep + 23873)) - 0.5 : vec3(m);
    vec3 rgb = unpre(o);
    float mid = 0.6 + 1.6 * luma(rgb) * (1.0 - luma(rgb));
    return pre(rgb + n * uP[0] * 2.0 * mid, o.a);
}
""",
            ),
        ),
        "soft_glow" to blur { it[1] } + frag(
            """
vec4 effect(vec2 c) {
    vec4 o = O(c);
    vec3 b = S(c).rgb * 1.1;
    vec3 screen = o.rgb + b - o.rgb * b;
    vec3 r = mix(o.rgb, screen, uP[0]) * (1.0 + 0.08 * uP[0]);
    return vec4(min(r, vec3(o.a)), o.a);
}
""",
        ),
        "bloom" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = S(c);
    vec3 rgb = unpre(o);
    float l = luma(rgb);
    float k = max(l - uP[1], 0.0) / max(1.0 - uP[1], 0.05);
    return vec4(rgb * k * k * vec3(uP[2], uP[3], uP[4]) * o.a, o.a);
}
""",
            ),
        ) + blur { it[5] } + blur { it[5] * 2.4f } + frag(
            """
vec4 effect(vec2 c) {
    vec4 o = O(c);
    vec3 r = o.rgb + S(c).rgb * uP[0] * 0.9;
    return vec4(min(r, vec3(o.a)), o.a);
}
""",
        ),
        // A disc of 48 samples on a golden-angle spiral; bright samples weigh more (bokeh).
        "lens_blur" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 f = vec2(uP[1], uP[2]);
    float d = length(toH(c) - toH(f));
    float amount = smoothstep(uP[3] * 0.5, uP[3] * 0.5 + 0.25, d);
    float r = uP[0] * 1.6 * amount;
    if (r < 0.0008) return S(c);
    vec4 sum = vec4(0.0);
    float total = 0.0;
    for (int i = 0; i < 48; i++) {
        float t = (float(i) + 0.5) / 48.0;
        float a = float(i) * 2.39996;
        vec2 o = vec2(cos(a), sin(a)) * sqrt(t) * r;
        vec4 s = S(c + H(o));
        float w = 1.0 + 6.0 * pow(luma(unpre(s)), 4.0);
        sum += s * w;
        total += w;
    }
    return sum / total;
}
""",
            ),
        ),
        "zoom_blur" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 centre = vec2(uP[1], uP[2]);
    vec2 d = c - centre;
    vec4 sum = vec4(0.0);
    for (int i = 0; i < 32; i++) sum += S(centre + d * (1.0 - uP[0] * float(i) / 31.0));
    return sum / 32.0;
}
""",
            ),
        ),
        "motion_blur" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 dir = vec2(uP[1], uP[2]) * uP[0];
    vec4 sum = vec4(0.0);
    for (int i = 0; i < 33; i++) sum += S(c + H(dir * (float(i) / 32.0 - 0.5)));
    return sum / 33.0;
}
""",
            ),
        ),
        "tilt_shift" to blur { 0.003f + 0.022f * it[0] } + frag(
            """
vec4 effect(vec2 c) {
    vec4 o = O(c);
    float k = smoothstep(uP[2], uP[2] + 0.2, abs(c.y - uP[1]));
    vec4 r = mix(o, S(c), k);
    vec3 rgb = unpre(r);
    rgb = mix(vec3(luma(rgb)), rgb, 1.0 + 0.45 * uP[0]);
    rgb = (rgb - 0.5) * (1.0 + 0.12 * uP[0]) + 0.5;
    return pre(rgb, r.a);
}
""",
        ),
        "fisheye" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 q = (c - 0.5) * vec2(uAspect, 1.0);
    float R = length(vec2(uAspect, 1.0) * 0.5);
    float r = length(q) / R;
    float s = mix(1.0, 0.3 + 0.7 * r * r, uP[0]);
    vec2 src = 0.5 + (q * s) / vec2(uAspect, 1.0);
    vec4 p = SE(src);
    float rim = 1.0 - uP[0] * 0.6 * smoothstep(0.75, 1.0, r);
    return vec4(p.rgb * rim, p.a);
}
""",
            ),
        ),
        "lens_flare" to listOf(
            frag(
                """
float disc(vec2 p, vec2 at, float r, float soft) { return 1.0 - smoothstep(r * (1.0 - soft), r, length(p - at)); }
vec4 effect(vec2 c) {
    vec4 o = S(c);
    vec2 p = toH(c);
    vec2 L = toH(vec2(uP[1], uP[2]));
    vec2 M = toH(vec2(0.5));
    vec3 col = vec3(uP[3], uP[4], uP[5]);
    float d = length(p - L);
    vec3 light = vec3(1.0, 0.97, 0.9) * exp(-d * d / 0.0015) * 1.4;
    light += col * exp(-d * d / 0.02) * 0.7;
    light += col * exp(-abs(p.y - L.y) * 90.0) * exp(-abs(p.x - L.x) * 1.6) * 0.8;
    light += col * 0.25 * (smoothstep(0.012, 0.0, abs(d - 0.26)));
    vec2 axis = M - L;
    light += vec3(0.6, 0.9, 1.0) * 0.18 * disc(p, L + axis * 0.55, 0.05, 0.6);
    light += col * 0.22 * disc(p, L + axis * 1.25, 0.09, 0.4);
    light += vec3(0.7, 1.0, 0.6) * 0.14 * disc(p, L + axis * 1.65, 0.035, 0.7);
    light += vec3(1.0, 0.6, 0.9) * 0.16 * disc(p, L + axis * 2.1, 0.13, 0.25);
    vec3 r = o.rgb + light * uP[0] * uP[6] * o.a;
    return vec4(min(r, vec3(o.a)), o.a);
}
""",
            ),
        ),
        "chromatic_aberration" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 dir = uP[1] > 0.5 ? vec2(1.0, 0.0) : (c - 0.5) * vec2(uAspect, 1.0) / 0.7;
    vec2 o = H(dir * uP[0] * 2.5);
    vec4 r = S(c + o);
    vec4 g = S(c);
    vec4 b = S(c - o);
    return vec4(r.r, g.g, b.b, max(g.a, max(r.a, b.a)));
}
""",
            ),
        ),
    )
}
