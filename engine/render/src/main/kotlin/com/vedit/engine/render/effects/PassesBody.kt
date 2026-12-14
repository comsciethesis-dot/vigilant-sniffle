package com.vedit.engine.render.effects

/**
 * The body effects (FX-15; slot maps: EffectCatalogF in `:core:model`). Each reads the clip's person matte with `M(c)`;
 * outlines come from the matte sampled on rings round the pixel, in canvas heights, so preview and export match.
 */
internal object PassesBody {
    private const val RINGS = """
// The most, least and mean matte on a ring of radius r (canvas heights) round c: 12 samples.
float ringMax(vec2 c, float r) {
    float m = 0.0;
    for (int i = 0; i < 12; i++) { float a = float(i) * 0.5235988; m = max(m, M(c + H(vec2(cos(a), sin(a)) * r))); }
    return m;
}
float ringMin(vec2 c, float r) {
    float m = 1.0;
    for (int i = 0; i < 12; i++) { float a = float(i) * 0.5235988; m = min(m, M(c + H(vec2(cos(a), sin(a)) * r))); }
    return m;
}
float ringMean(vec2 c, float r) {
    float m = 0.0;
    for (int i = 0; i < 12; i++) { float a = float(i) * 0.5235988 + r * 37.0; m += M(c + H(vec2(cos(a), sin(a)) * r)); }
    return m / 12.0;
}
// The outline: 1 where the matte changes within r, 0 well inside or outside the person.
float edgeOf(vec2 c, float r) { return clamp(ringMax(c, r) - ringMin(c, r), 0.0, 1.0); }
float vnoise(vec2 x, int k) {
    vec2 i = floor(x);
    vec2 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    ivec2 a = ivec2(i);
    return mix(mix(rnd2(a, k), rnd2(a + ivec2(1, 0), k), f.x), mix(rnd2(a + ivec2(0, 1), k), rnd2(a + ivec2(1, 1), k), f.x), f.y);
}
vec4 screen(vec4 p, vec3 light) { vec3 rgb = unpre(p); return pre(1.0 - (1.0 - rgb) * (1.0 - clamp(light, 0.0, 1.0)), p.a); }
"""

    private fun body(src: String): FxPass = frag(RINGS + src)

    val ALL: Map<String, List<FxPass>> = mapOf(
        "neon_outline" to listOf(
            body(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec3 col = vec3(uP[0], uP[1], uP[2]);
    float line = smoothstep(0.15, 0.6, edgeOf(c, uP[3]));
    float glow = ringMean(c, uP[3] * 3.0) * (1.0 - M(c)) * uP[4];
    return screen(p, col * (line * 1.2 + glow * 0.8) + vec3(line * 0.35));
}
""",
            ),
        ),
        "glow_aura" to listOf(
            body(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    float r = uP[3] * (0.85 + 0.15 * uP[5]);
    float aura = (ringMean(c, r * 0.33) * 0.5 + ringMean(c, r * 0.66) * 0.3 + ringMean(c, r) * 0.2) * (1.0 - M(c));
    return screen(p, vec3(uP[0], uP[1], uP[2]) * aura * uP[4] * 3.0);
}
""",
            ),
        ),
        "shadow_clone" to listOf(
            body(
                """
vec4 effect(vec2 c) {
    vec4 out_ = S(c);
    for (int k = 3; k >= 1; k--) {
        float f = float(k);
        vec2 o = H(vec2(uP[0] * f, 0.0));
        float w = uP[1] * (1.0 - (f - 1.0) * 0.28);
        out_ = mix(out_, S(c - o), M(c - o) * w);
        out_ = mix(out_, S(c + o), M(c + o) * w);
    }
    // The person in front of their copies.
    return mix(out_, S(c), M(c));
}
""",
            ),
        ),
        "color_pop" to listOf(
            body(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec3 rgb = unpre(p);
    vec3 grey = vec3(luma(rgb));
    return pre(mix(rgb, mix(grey, rgb, M(c)), uP[0]), p.a);
}
""",
            ),
        ),
        // A disc of 32 samples; the person's own pixels are left out of the blur, so no halo of them bleeds into it.
        "background_blur" to listOf(
            body(
                """
vec4 effect(vec2 c) {
    vec4 sum = vec4(0.0);
    float total = 0.0;
    for (int i = 0; i < 32; i++) {
        float f = float(i) + 0.5;
        float r = sqrt(f / 32.0) * uP[0];
        float a = f * 2.3999632;
        vec2 q = c + H(vec2(cos(a), sin(a)) * r);
        float w = 1.0 - M(q) * 0.95;
        sum += S(q) * w;
        total += w;
    }
    vec4 b = sum / max(total, 0.0001);
    return mix(b, S(c), M(c));
}
""",
            ),
        ),
        "spotlight" to listOf(
            body(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec3 rgb = unpre(p);
    float m = M(c);
    float halo = ringMean(c, 0.05) * (1.0 - m);
    vec3 dark = rgb * (1.0 - 0.85 * uP[0]) + rgb * halo * 0.4 * uP[0];
    vec3 lit = rgb * (1.0 + 0.12 * uP[0]);
    return pre(mix(dark, lit, m), p.a);
}
""",
            ),
        ),
        // Flames: the matte a little below each pixel, broken up by rising noise; only outside the person.
        "fire_edge" to listOf(
            body(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec2 h = toH(c);
    float t = uP[1];
    float heat = 0.0;
    for (int k = 1; k <= 8; k++) {
        float f = float(k) / 8.0;
        float n = vnoise(vec2(h.x * 22.0, h.y * 9.0 + t * 3.0) + 500.0, 3) * 0.7 + vnoise(vec2(h.x * 45.0, h.y * 20.0 + t * 5.0) + 500.0, 4) * 0.3;
        float below = M(c + vec2(0.0, uP[2] * f));
        heat = max(heat, below * (1.0 - f) * (0.4 + 1.2 * n));
    }
    heat *= 1.0 - M(c);
    heat = clamp(heat * 2.4, 0.0, 1.0);
    vec3 fire = mix(vec3(0.9, 0.15, 0.0), vec3(1.0, 0.85, 0.3), heat);
    return screen(p, fire * heat * uP[0] * 2.0);
}
""",
            ),
        ),
        // Stars on a grid of cells (canvas heights); a cell lights only when the outline passes its middle.
        "sparkle_edge" to listOf(
            body(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    float size = uP[1];
    vec2 g = toH(c) / (size * 2.0);
    vec2 base = floor(g);
    vec3 light = vec3(0.0);
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            vec2 cell = base + vec2(float(i), float(j));
            ivec2 ic = ivec2(cell) + 1000;
            if (rnd2(ic, 11) > uP[0]) continue;
            vec2 centre = cell + 0.5 + (vec2(rnd2(ic, 12), rnd2(ic, 13)) - 0.5) * 0.6;
            vec2 cc = H(centre * size * 2.0);
            float e = edgeOf(cc, size * 0.8);
            if (e < 0.2) continue;
            float tw = 0.5 + 0.5 * sin(uP[2] * (3.0 + 4.0 * rnd2(ic, 14)) + rnd2(ic, 15) * TAU);
            vec2 d = (g - centre) * 2.0;
            float star = max(0.0, 1.0 - length(d) * 2.5) + max(0.0, 1.0 - abs(d.x) * 12.0) * max(0.0, 1.0 - abs(d.y)) + max(0.0, 1.0 - abs(d.y) * 12.0) * max(0.0, 1.0 - abs(d.x));
            light += mix(vec3(1.0, 0.95, 0.7), hue(rnd2(ic, 16)), 0.3) * star * tw * e;
        }
    }
    return screen(p, light);
}
""",
            ),
        ),
        // The outline read through a jittered position: a thin white core in a coloured glow, new shape 12 times a second.
        "electric_edge" to listOf(
            body(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec2 h = toH(c);
    vec2 j = vec2(vnoise(h * 60.0 + vec2(float(uStep) * 7.3, 0.0) + 500.0, 21), vnoise(h * 60.0 + vec2(0.0, float(uStep) * 5.1) + 500.0, 22)) - 0.5;
    vec2 q = c + H(j * uP[4] * 2.0);
    float core = smoothstep(0.3, 0.8, edgeOf(q, 0.0025));
    float glow = edgeOf(q, 0.009) * 0.6;
    vec3 col = vec3(uP[0], uP[1], uP[2]);
    return screen(p, (col * (glow + core) + vec3(core * 0.8)) * uP[3]);
}
""",
            ),
        ),
        "hologram" to listOf(
            body(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec3 rgb = unpre(p);
    float m = M(c);
    float t = uP[4];
    float lines = 0.7 + 0.3 * sin((toH(c).y + t * 0.08) * 900.0);
    float flicker = 0.85 + 0.15 * sin(t * 23.0) * sin(t * 7.0);
    vec3 col = vec3(uP[0], uP[1], uP[2]);
    vec3 holo = col * (0.25 + luma(rgb) * 1.1) * lines * flicker;
    vec3 seen = mix(rgb, rgb * 0.45 + holo, m);
    float rim = edgeOf(c, 0.004);
    seen += col * rim * 0.6;
    return pre(mix(rgb, seen, uP[3]), p.a);
}
""",
            ),
        ),
        "rainbow_body" to listOf(
            body(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec3 rgb = unpre(p);
    vec3 bow = hue(fract(uP[1] + toH(c).y * 0.8 + toH(c).x * 0.3));
    vec3 tinted = mix(rgb, bow * (0.35 + luma(rgb)), 0.75);
    return pre(mix(rgb, tinted, M(c) * uP[0]), p.a);
}
""",
            ),
        ),
        "background_colour" to listOf(
            body(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec4 bg = vec4(uP[0], uP[1], uP[2], 1.0) * p.a;
    return mix(p, mix(bg, p, M(c)), uP[3]);
}
""",
            ),
        ),
    )
}
