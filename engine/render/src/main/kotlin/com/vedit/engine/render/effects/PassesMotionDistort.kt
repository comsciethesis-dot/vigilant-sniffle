package com.vedit.engine.render.effects

/** Motion and Distort effects (slot maps: EffectCatalogB). */
internal object PassesMotionDistort {
    /**
     * The shared motion pass: the picture shifted by (0, 1) (canvas widths and heights), turned by 2 (radians,
     * clockwise) and zoomed by 3 round the pivot (4, 5); an edge glow of strength 6 and colour 7..9.
     */
    private val TRANSFORM = frag(
        """
vec4 effect(vec2 c) {
    vec2 pivot = vec2(uP[4], uP[5]);
    vec2 q = toH(c - vec2(uP[0], uP[1])) - toH(pivot);
    q = rot(-uP[2]) * q / max(uP[3], 0.05);
    vec4 p = SE(pivot + H(q));
    if (uP[6] > 0.0) {
        vec2 e = (c - 0.5) * vec2(uAspect, 1.0);
        float d = length(e) / length(vec2(uAspect, 1.0) * 0.5);
        float g = smoothstep(0.45, 1.05, d) * uP[6];
        p.rgb = mix(p.rgb, vec3(uP[7], uP[8], uP[9]) * p.a, clamp(g, 0.0, 1.0));
    }
    return p;
}
""",
    )

    val ALL: Map<String, List<FxPass>> = mapOf(
        "camera_shake" to listOf(TRANSFORM),
        "zoom_pulse" to listOf(TRANSFORM),
        "swing" to listOf(TRANSFORM),
        "wobble" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    float a = uP[0];
    float t = uP[1];
    vec2 q = toH(c) - toH(vec2(0.5));
    q /= vec2(1.0 + a * sin(t), 1.0 - a * sin(t)) * (1.0 + a * 1.4);
    q.x += a * 0.6 * sin(q.y * 9.0 + t * 1.3);
    q.y += a * 0.6 * sin(q.x * 7.0 - t * 1.1);
    return SE(vec2(0.5) + H(q));
}
""",
            ),
        ),
        "heartbeat" to listOf(TRANSFORM),
        "slow_zoom" to listOf(TRANSFORM),
        "wave" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    float x = uP[0] * sin(TAU * c.y / uP[1] - uP[2] * 2.0);
    return SE(c + H(vec2(x, 0.0)));
}
""",
            ),
        ),
        "ripple" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 centre = vec2(uP[3], uP[4]);
    vec2 q = toH(c) - toH(centre);
    float d = length(q);
    float w = TAU * d / uP[1] - uP[2] * 2.0;
    float fade = exp(-d * 1.6);
    vec2 dir = d > 1e-5 ? q / d : vec2(0.0);
    vec4 p = SE(c + H(dir * uP[0] * sin(w) * fade));
    p.rgb = min(p.rgb * (1.0 + 2.5 * uP[0] * cos(w) * fade), vec3(p.a));
    return p;
}
""",
            ),
        ),
        "swirl" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 centre = vec2(uP[2], uP[3]);
    vec2 q = toH(c) - toH(centre);
    float d = length(q);
    float k = clamp(1.0 - d / uP[1], 0.0, 1.0);
    q = rot(-uP[0] * k * k) * q;
    return SE(centre + H(q));
}
""",
            ),
        ),
        "bulge" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 centre = vec2(uP[2], uP[3]);
    vec2 q = toH(c) - toH(centre);
    float d = length(q) / uP[1];
    if (d < 1.0 && d > 1e-4) q *= pow(d, 0.9 * uP[0]);
    return SE(centre + H(q));
}
""",
            ),
        ),
        "pinch" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 centre = vec2(uP[2], uP[3]);
    vec2 q = toH(c) - toH(centre);
    float d = length(q) / uP[1];
    if (d < 1.0 && d > 1e-4) q *= pow(d, -0.6 * uP[0]);
    return SE(centre + H(q));
}
""",
            ),
        ),
        "kaleidoscope" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 q = toH(c) - toH(vec2(0.5));
    float seg = TAU / uP[0];
    float a = atan(q.y, q.x) - uP[1];
    a = mod(a, seg);
    if (a > seg * 0.5) a = seg - a;
    vec2 p = vec2(0.5) + H(vec2(cos(a), sin(a)) * length(q));
    return S(vec2(fold(p.x), fold(p.y)));
}
""",
            ),
        ),
        "mirror" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    int mode = int(uP[0] + 0.5);
    float line = uP[1];
    vec2 p = c;
    if (mode == 0 && c.x > line) p.x = 2.0 * line - c.x;
    if (mode == 1 && c.x < line) p.x = 2.0 * line - c.x;
    if (mode == 2 && c.y > line) p.y = 2.0 * line - c.y;
    if (mode == 3 && c.y < line) p.y = 2.0 * line - c.y;
    return S(vec2(fold(p.x), fold(p.y)));
}
""",
            ),
        ),
    )
}
