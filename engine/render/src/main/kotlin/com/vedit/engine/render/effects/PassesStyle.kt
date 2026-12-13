package com.vedit.engine.render.effects

/**
 * The Style effects (FX-14; slot maps: EffectCatalogE in `:core:model`). Random patterns come from the seed and
 * canvas-height positions only, never from pixel sizes, so the smaller preview and the export draw the same picture.
 */
internal object PassesStyle {
    /** Smooth value noise from the shared integer hash; [x] is kept positive by the callers (+ 500). */
    private const val NOISE = """
float vnoise(vec2 x, int k) {
    vec2 i = floor(x);
    vec2 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    ivec2 a = ivec2(i);
    float v00 = rnd2(a, k);
    float v10 = rnd2(a + ivec2(1, 0), k);
    float v01 = rnd2(a + ivec2(0, 1), k);
    float v11 = rnd2(a + ivec2(1, 1), k);
    return mix(mix(v00, v10, f.x), mix(v01, v11, f.x), f.y);
}
"""

    val ALL: Map<String, List<FxPass>> = mapOf(
        "teal_orange" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec3 rgb = unpre(p);
    float l = luma(rgb);
    vec3 tint = mix(vec3(0.0, 0.45, 0.55), vec3(1.0, 0.6, 0.25), smoothstep(0.15, 0.75, l));
    vec3 g = rgb + (tint - 0.5) * 0.35;
    g = mix(vec3(luma(g)), g, 1.15);
    g += l - luma(g);
    return pre(mix(rgb, g, uP[0]), p.a);
}
""",
            ),
        ),
        "noir" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec3 rgb = unpre(p);
    float k = 2.0 + 6.0 * uP[1];
    float lo = 1.0 / (1.0 + exp(k * 0.5));
    float hi = 1.0 / (1.0 + exp(-k * 0.5));
    float m = (1.0 / (1.0 + exp(-k * (luma(rgb) - 0.5))) - lo) / (hi - lo);
    float v = 1.0 - 0.6 * smoothstep(0.3, 0.75, length(c - 0.5));
    return pre(mix(rgb, vec3(m * v), uP[0]), p.a);
}
""",
            ),
        ),
        "infrared" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec3 rgb = unpre(p);
    vec3 ir = vec3(rgb.g + 0.25 * rgb.r, 0.55 * rgb.g + 0.3 * rgb.r, 0.6 * rgb.b + 0.6 * rgb.g);
    ir = (ir - 0.5) * 1.15 + 0.53;
    return pre(mix(rgb, ir, uP[0]), p.a);
}
""",
            ),
        ),
        "cross_process" to listOf(
            frag(
                """
vec3 sc(vec3 x) { return x * x * (3.0 - 2.0 * x); }
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec3 rgb = unpre(p);
    vec3 s = sc(clamp(rgb, 0.0, 1.0));
    float l = luma(rgb);
    vec3 x = vec3(mix(rgb.r, s.r, 0.8), mix(rgb.g, s.g, 0.6) * 1.05, rgb.b * 0.7 + 0.15);
    x += vec3(0.08, 0.08, 0.0) * l;
    return pre(mix(rgb, x, uP[0]), p.a);
}
""",
            ),
        ),
        "hue_cycle" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec3 rgb = unpre(p);
    float y = dot(rgb, vec3(0.299, 0.587, 0.114));
    float i = dot(rgb, vec3(0.596, -0.274, -0.322));
    float q = dot(rgb, vec3(0.211, -0.523, 0.312));
    float k = cos(uP[1]);
    float s = sin(uP[1]);
    float i2 = i * k - q * s;
    float q2 = i * s + q * k;
    vec3 o = vec3(y + 0.956 * i2 + 0.621 * q2, y - 0.272 * i2 - 0.647 * q2, y - 1.106 * i2 + 1.703 * q2);
    return pre(mix(rgb, o, uP[0]), p.a);
}
""",
            ),
        ),
        "comic" to listOf(
            frag(
                """
float L(vec2 c) { vec4 p = S(c); return luma(unpre(p)) * p.a + (1.0 - p.a); }
vec4 effect(vec2 c) {
    vec2 dx = H(vec2(uP[1], 0.0));
    vec2 dy = H(vec2(0.0, uP[1]));
    float gx = L(c + dx - dy) + 2.0 * L(c + dx) + L(c + dx + dy) - L(c - dx - dy) - 2.0 * L(c - dx) - L(c - dx + dy);
    float gy = L(c + dy - dx) + 2.0 * L(c + dy) + L(c + dy + dx) - L(c - dy - dx) - 2.0 * L(c - dy) - L(c - dy + dx);
    float edge = smoothstep(0.25, 0.5, length(vec2(gx, gy)));
    vec4 p = S(c);
    vec3 rgb = unpre(p);
    vec3 sat = clamp(mix(vec3(luma(rgb)), rgb, 1.5), 0.0, 1.0);
    vec3 flat_ = floor(sat * uP[2] + 0.5) / uP[2];
    return pre(mix(rgb, flat_ * (1.0 - edge), uP[0]), p.a);
}
""",
            ),
        ),
        // Kuwahara: of the four 3×3 corners round the pixel, the one with the least variation gives its mean colour.
        "oil_paint" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 st = H(vec2(uP[1]));
    vec3 m0 = vec3(0.0), m1 = vec3(0.0), m2 = vec3(0.0), m3 = vec3(0.0);
    vec3 s0 = vec3(0.0), s1 = vec3(0.0), s2 = vec3(0.0), s3 = vec3(0.0);
    for (int j = 0; j <= 2; j++) {
        for (int i = 0; i <= 2; i++) {
            vec2 o = vec2(float(i), float(j)) * st;
            vec3 a = unpre(S(c + vec2(-o.x, -o.y))); m0 += a; s0 += a * a;
            vec3 b = unpre(S(c + vec2(o.x, -o.y))); m1 += b; s1 += b * b;
            vec3 e = unpre(S(c + vec2(-o.x, o.y))); m2 += e; s2 += e * e;
            vec3 f = unpre(S(c + o)); m3 += f; s3 += f * f;
        }
    }
    m0 /= 9.0; m1 /= 9.0; m2 /= 9.0; m3 /= 9.0;
    vec3 v0 = abs(s0 / 9.0 - m0 * m0), v1 = abs(s1 / 9.0 - m1 * m1), v2 = abs(s2 / 9.0 - m2 * m2), v3 = abs(s3 / 9.0 - m3 * m3);
    float b0 = v0.r + v0.g + v0.b, b1 = v1.r + v1.g + v1.b, b2 = v2.r + v2.g + v2.b, b3 = v3.r + v3.g + v3.b;
    vec3 col = m0;
    float best = b0;
    if (b1 < best) { best = b1; col = m1; }
    if (b2 < best) { best = b2; col = m2; }
    if (b3 < best) { best = b3; col = m3; }
    vec4 p = S(c);
    return pre(mix(unpre(p), col, uP[0]), p.a);
}
""",
            ),
        ),
        "watercolor" to blur { it[1] } + frag(
            NOISE + """
vec4 effect(vec2 c) {
    vec4 o = O(c);
    vec3 rgb = unpre(o);
    vec3 b = unpre(S(c));
    float edge = clamp(length(rgb - b) * 3.0, 0.0, 1.0);
    vec3 wash = mix(floor(b * 6.0 + 0.5) / 6.0, b, 0.5);
    wash *= 1.0 - 0.35 * edge;
    vec2 h = toH(c);
    float paper = vnoise(h * 400.0 + 500.0, 7) * 0.08 + vnoise(h * 60.0 + 500.0, 8) * 0.06;
    wash = mix(wash, vec3(1.0), 0.12) - paper * 0.5 + 0.05;
    return pre(mix(rgb, wash, uP[0]), o.a);
}
""",
        ),
        // Bright pixels above smear down this one; each column of drips has its own length.
        "pixel_drip" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec4 best = p;
    float bl = luma(unpre(p)) * p.a;
    int col = int(floor(toH(c).x * 140.0)) + 1000;
    float len = uP[2] * (0.25 + 0.75 * rnd(col, 0, 3));
    for (int i = 1; i <= 24; i++) {
        float f = float(i) / 24.0;
        vec2 q = c - vec2(0.0, len * f);
        if (q.y < 0.0) break;
        vec4 s = S(q);
        float l = luma(unpre(s)) * s.a;
        float w = step(uP[1], l) * (1.0 - f);
        if (l * w > bl) { best = mix(p, s, w); bl = l * w; }
    }
    return mix(p, best, uP[0]);
}
""",
            ),
        ),
        "hex_mosaic" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 h = toH(c) / uP[0];
    vec2 r = vec2(1.0, 1.7320508);
    vec2 a = mod(h, r) - r * 0.5;
    vec2 b = mod(h - r * 0.5, r) - r * 0.5;
    vec2 g = dot(a, a) < dot(b, b) ? a : b;
    vec4 p = S(H((h - g) * uP[0]));
    vec2 ag = abs(g);
    float e = max(dot(ag, vec2(0.8660254, 0.5)), ag.y);
    float dark = smoothstep(0.38, 0.5, e) * uP[1] * 0.6;
    return vec4(p.rgb * (1.0 - dark), p.a);
}
""",
            ),
        ),
        "prism" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 dir = c - vec2(0.5);
    vec3 sum = vec3(0.0);
    vec3 wsum = vec3(0.0);
    float a = 0.0;
    for (int i = 0; i < 6; i++) {
        float t = float(i) / 5.0;
        vec3 w = hue(t * 0.8);
        vec4 s = SE(c - dir * (t - 0.5) * uP[0] * 8.0);
        sum += s.rgb * w;
        wsum += w;
        a += s.a / 6.0;
    }
    vec4 split = vec4(min(sum / wsum, vec3(a)), a);
    return mix(S(c), split, uP[1]);
}
""",
            ),
        ),
        "crt" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 q = c * 2.0 - 1.0;
    q *= 1.0 + uP[1] * uP[0] * dot(q, q);
    vec2 uv = q * 0.5 + 0.5;
    vec4 p = outside(uv) ? vec4(0.0, 0.0, 0.0, uEdge.a < 0.5 ? 0.0 : 1.0) : S(uv);
    vec3 rgb = unpre(p);
    float line = 0.75 + 0.25 * sin(uv.y * uP[2] * TAU);
    float k = mod(floor(toH(uv).x * uP[2] * 1.5), 3.0);
    vec3 mask = vec3(k == 0.0 ? 1.0 : 0.7, k == 1.0 ? 1.0 : 0.7, k == 2.0 ? 1.0 : 0.7);
    float vig = smoothstep(1.45, 0.6, length(q));
    return mix(p, pre(rgb * line * mask * 1.25 * vig, p.a), uP[0]);
}
""",
            ),
        ),
        "led_screen" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 h = toH(c) / uP[0];
    vec2 cell = floor(h) + 0.5;
    vec4 p = S(H(cell * uP[0]));
    float d = length(h - cell);
    float led = smoothstep(0.42, 0.3, d);
    float glow = exp(-d * d * 6.0) * uP[1] * 0.6;
    return pre(unpre(p) * (led * 1.2 + glow), p.a);
}
""",
            ),
        ),
        "shockwave" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 d = toH(c) - toH(vec2(0.5));
    float r = length(d);
    float x = (r - uP[1]) / uP[2];
    float ring = exp(-x * x);
    vec2 off = r > 0.0 ? d / r * ring * x * uP[0] * uP[3] : vec2(0.0);
    vec4 s = SE(c - H(off));
    float light = ring * uP[3] * uP[0] * 2.0;
    return vec4(min(s.rgb * (1.0 + light), vec3(s.a)), s.a);
}
""",
            ),
        ),
        "spin_blur" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 mid = toH(vec2(0.5));
    vec2 d = toH(c) - mid;
    vec4 sum = vec4(0.0);
    for (int i = 0; i < 24; i++) {
        float a = (float(i) / 23.0 - 0.5) * uP[0];
        sum += S(H(rot(a) * d + mid));
    }
    return sum / 24.0;
}
""",
            ),
        ),
        "heat_haze" to listOf(
            frag(
                NOISE + """
vec4 effect(vec2 c) {
    vec2 h = toH(c);
    float t = uP[1];
    float nx = vnoise(vec2(h.x * 18.0, h.y * 10.0 + t * 1.5) + 500.0, 1) - 0.5;
    float ny = vnoise(vec2(h.x * 14.0 + t * 0.7, h.y * 22.0 + t * 2.0) + 500.0, 2) - 0.5;
    float w = 0.4 + 0.6 * c.y;
    return SE(c + H(vec2(nx, ny) * uP[0] * 2.0 * w));
}
""",
            ),
        ),
        "underwater" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 h = toH(c);
    float t = uP[1];
    vec2 off = vec2(sin(h.y * 12.0 + t * 2.0), cos(h.x * 10.0 + t * 1.6)) * uP[2];
    vec4 s = SE(c + H(off));
    vec3 rgb = unpre(s);
    float k = sin(h.x * 23.0 + sin(h.y * 17.0 + t) * 2.0 + t * 1.3) + sin(h.y * 19.0 + sin(h.x * 13.0 - t * 0.8) * 2.0 - t);
    float caustic = pow(max(0.0, 1.0 - abs(k) * 0.9), 6.0) * (1.0 - c.y * 0.7);
    vec3 water = rgb * vec3(0.45, 0.85, 1.0) + vec3(0.0, 0.05, 0.1);
    water = mix(water, water * vec3(0.6, 0.8, 0.9), c.y * 0.6);
    water += caustic * 0.35;
    return pre(mix(rgb, water, uP[0]), s.a);
}
""",
            ),
        ),
        "film_burn" to listOf(
            frag(
                NOISE + """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec3 rgb = unpre(p);
    vec2 h = toH(c);
    float edge = dot(c - 0.5, vec2(uP[2], uP[3])) + 0.5;
    float n = vnoise(h * 3.0 + vec2(uP[1] * 1.3, -uP[1]) + 500.0, 4) * 0.6 + vnoise(h * 7.0 - uP[1] * 2.0 + 500.0, 5) * 0.4;
    float burn = smoothstep(0.35, 1.0, edge * 0.9 + n * 0.55 + 0.1 * sin(uP[1] * 2.0));
    vec3 fire = mix(vec3(1.0, 0.35, 0.05), vec3(1.0, 0.95, 0.8), smoothstep(0.5, 1.0, burn));
    vec3 lit = 1.0 - (1.0 - rgb) * (1.0 - fire * burn);
    return pre(mix(rgb, lit, uP[0]), p.a);
}
""",
            ),
        ),
        // Lights on a grid of cells (two layers); each cell may hold one, which drifts a little inside its cell.
        "bokeh" to listOf(
            frag(
                """
vec3 lights(vec2 h, float size, float t, int k) {
    vec3 acc = vec3(0.0);
    vec2 g = h / (size * 2.5);
    vec2 base = floor(g);
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            vec2 cell = base + vec2(float(i), float(j));
            ivec2 ic = ivec2(cell) + 1000;
            if (rnd2(ic, k) > uP[0]) continue;
            vec2 centre = cell + 0.5 + (vec2(rnd2(ic, k + 1), rnd2(ic, k + 2)) - 0.5) * 0.3
                + vec2(sin(t * 0.3 + rnd2(ic, k + 3) * TAU), cos(t * 0.25 + rnd2(ic, k + 4) * TAU)) * 0.15;
            float r = 0.25 + 0.2 * rnd2(ic, k + 5);
            float d = length(g - centre);
            float disc = smoothstep(r, r * 0.85, d) * (0.6 + 0.4 * smoothstep(r * 0.5, r, d));
            vec3 col = mix(vec3(1.0, 0.85, 0.6), hue(rnd2(ic, k + 6)), 0.5);
            acc += col * disc * (0.6 + 0.4 * sin(t * 1.5 + rnd2(ic, k + 7) * TAU));
        }
    }
    return acc;
}
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec2 h = toH(c) + 2.0;
    float t = uP[2];
    vec3 l = lights(h + vec2(0.01, -0.02) * t, uP[1], t, 10) * 0.5 + lights(h + vec2(-0.015, -0.01) * t + 7.0, uP[1] * 0.6, t, 20) * 0.35;
    vec3 rgb = unpre(p);
    return pre(1.0 - (1.0 - rgb) * (1.0 - clamp(l, 0.0, 1.0)), p.a);
}
""",
            ),
        ),
        // Bright parts, smeared along the line to the light (outside the picture), added back.
        "light_rays" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec3 rgb = unpre(p);
    float k = smoothstep(uP[3], 1.0, luma(rgb));
    return vec4(rgb * k * p.a, p.a);
}
""",
            ),
            frag(
                """
vec4 effect(vec2 c) {
    vec2 st = (vec2(uP[1], uP[2]) - c) * 0.6 / 32.0;
    vec4 sum = vec4(0.0);
    float decay = 1.0;
    float total = 0.0;
    vec2 q = c;
    for (int i = 0; i < 32; i++) {
        sum += S(q) * decay;
        total += decay;
        decay *= 0.95;
        q += st;
    }
    return sum / total;
}
""",
            ),
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = O(c);
    vec3 r = o.rgb + S(c).rgb * uP[0] * 2.5 * vec3(1.0, 0.95, 0.85);
    return vec4(min(r, vec3(o.a)), o.a);
}
""",
            ),
        ),
    )
}
