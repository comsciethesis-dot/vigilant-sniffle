package com.vedit.engine.render.effects

/** Split, Light and Party effects (slot maps: EffectCatalogC). */
internal object PassesSplitLightParty {
    /** Columns 0, rows 1, gap 2 (canvas heights): each cell shows the whole picture filling it, centred. */
    private val SPLIT = frag(
        """
vec4 effect(vec2 c) {
    vec2 n = vec2(uP[0], uP[1]);
    vec2 cell = vec2(uAspect, 1.0) / n;
    vec2 local = fract(c * n);
    vec2 g = vec2(uP[2]) / cell;
    if (local.x < g.x * 0.5 || local.x > 1.0 - g.x * 0.5 || local.y < g.y * 0.5 || local.y > 1.0 - g.y * 0.5) return uEdge;
    vec2 inner = cell * (1.0 - g);
    float s = max(inner.x / uAspect, inner.y);
    vec2 lh = ((local - g * 0.5) / (1.0 - g) - 0.5) * inner;
    return S(H(lh / s) + 0.5);
}
""",
    )

    private val PARTICLES_ONLY = frag(
        """
vec4 effect(vec2 c) { return S(c); }
""",
    )

    val ALL: Map<String, List<FxPass>> = mapOf(
        "split_2" to listOf(SPLIT),
        "split_4" to listOf(SPLIT),
        "split_9" to listOf(SPLIT),
        "neon_edges" to listOf(
            frag(
                """
float edgeAt(vec2 c, float w) {
    vec2 dx = H(vec2(w, 0.0));
    vec2 dy = vec2(0.0, w);
    float tl = luma(unpre(S(c - dx - dy))), t = luma(unpre(S(c - dy))), tr = luma(unpre(S(c + dx - dy)));
    float l = luma(unpre(S(c - dx))), r = luma(unpre(S(c + dx)));
    float bl = luma(unpre(S(c - dx + dy))), b = luma(unpre(S(c + dy))), br = luma(unpre(S(c + dx + dy)));
    float gx = (tr + 2.0 * r + br) - (tl + 2.0 * l + bl);
    float gy = (bl + 2.0 * b + br) - (tl + 2.0 * t + tr);
    return length(vec2(gx, gy));
}
vec4 effect(vec2 c) {
    vec4 o = S(c);
    float w = max(uP[5], 0.6 / uRes.y);
    float e = smoothstep(0.08, 0.45, edgeAt(c, w));
    float halo = smoothstep(0.05, 0.6, edgeAt(c, w * 3.5)) * 0.45;
    vec3 col = vec3(uP[1], uP[2], uP[3]);
    vec3 base = unpre(o) * (1.0 - 0.9 * uP[4]);
    vec3 neon = base + col * (e * 1.6 + halo) + vec3(1.0) * e * e * 0.35;
    return pre(mix(unpre(o), neon, uP[0]), o.a);
}
""",
            ),
        ),
        "light_sweep" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = S(c);
    vec2 dir = vec2(uP[1], uP[2]);
    vec2 q = toH(c) - toH(vec2(0.5));
    float ext = 0.5 * (uAspect * abs(dir.x) + abs(dir.y));
    float t = dot(q, dir) / ext * 0.5 + 0.5;
    float x = (t - uP[3]) / uP[4];
    float band = exp(-x * x) * 0.75 + exp(-x * x * 25.0) * 0.6;
    vec3 rgb = unpre(o);
    vec3 light = vec3(1.0, 0.98, 0.92) * band * uP[0];
    rgb = 1.0 - (1.0 - rgb) * (1.0 - clamp(light, 0.0, 1.0));
    return pre(rgb, o.a);
}
""",
            ),
        ),
        "flash" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = S(c);
    return vec4(mix(o.rgb, vec3(uP[1], uP[2], uP[3]) * o.a, clamp(uP[0], 0.0, 1.0)), o.a);
}
""",
            ),
        ),
        "strobe" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = S(c);
    float v = uP[0];
    vec3 rgb = v >= 0.0 ? mix(o.rgb, vec3(o.a), v) : o.rgb * (1.0 + v);
    return vec4(rgb, o.a);
}
""",
            ),
        ),
        "sparkle" to listOf(PARTICLES_ONLY),
        "rainbow_light" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = S(c);
    vec2 q = toH(c) - toH(vec2(0.5));
    float t = dot(q, vec2(uP[1], uP[2])) * 0.9 + uP[3];
    float soft = 0.65 + 0.35 * sin(dot(q, vec2(-uP[2], uP[1])) * 5.0 + uP[3] * 7.0);
    vec3 light = hue(fract(t)) * soft * uP[0] * 0.65;
    vec3 rgb = unpre(o);
    rgb = 1.0 - (1.0 - rgb) * (1.0 - light);
    return pre(rgb, o.a);
}
""",
            ),
        ),
        "confetti" to listOf(PARTICLES_ONLY),
        "disco_lights" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = S(c);
    float s = uP[0];
    float t = uP[1];
    vec2 p = toH(c);
    vec3 lit = vec3(0.0);
    for (int i = 0; i < 4; i++) {
        float fi = float(i);
        vec2 at = vec2(uAspect * (0.5 + 0.42 * sin(t * (0.9 + 0.23 * fi) + fi * 1.7)), 0.5 + 0.42 * sin(t * (1.1 + 0.17 * fi) + fi * 2.9));
        float d = length(p - at);
        lit += hue(fract(uP[3] + fi * 0.25)) * smoothstep(0.26, 0.1, d);
    }
    vec3 rgb = unpre(o);
    vec3 dim = rgb * (1.0 - 0.6 * s);
    rgb = dim + rgb * lit * 1.4 * s + lit * 0.12 * s;
    rgb = mix(rgb, vec3(1.0), uP[2]);
    return pre(rgb, o.a);
}
""",
            ),
        ),
        "snow" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = S(c);
    vec3 rgb = unpre(o);
    rgb = mix(rgb, rgb * vec3(0.9, 0.97, 1.08) + 0.05, uP[0] * 4.0);
    return pre(rgb, o.a);
}
""",
            ),
        ),
        "rain" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = S(c);
    vec3 rgb = unpre(o);
    rgb = mix(rgb, vec3(luma(rgb)) * vec3(0.85, 0.92, 1.05), 0.4) * (1.0 - uP[0]);
    return pre(rgb, o.a);
}
""",
            ),
        ),
    )
}
