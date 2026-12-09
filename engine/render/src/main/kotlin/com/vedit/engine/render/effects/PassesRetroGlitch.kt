package com.vedit.engine.render.effects

/** Retro and Glitch effects (slot maps: EffectCatalogA and EffectCatalogB). */
internal object PassesRetroGlitch {
    val ALL: Map<String, List<FxPass>> = mapOf(
        "vhs" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    float s = uP[0];
    int line = int(floor(c.y * 288.0));
    float jitter = (rnd(line, uStep, 1) - 0.5) * 6.0 * uP[3];
    float band = smoothstep(0.05, 0.0, abs(c.y - uP[2]));
    float tear = band * (rnd(line, uStep, 2) - 0.3) * 0.03 * s;
    float foot = smoothstep(0.965, 1.0, c.y) * 0.02 * s;
    vec2 p = c + H(vec2(jitter + tear + foot, 0.0));
    vec4 o = S(c);
    vec3 base = unpre(S(p));
    // Colour bleeds to the right: chroma is smeared, brightness stays sharp.
    vec3 smear = vec3(0.0);
    for (int i = 0; i < 6; i++) smear += unpre(S(p - H(vec2(0.007 * s * float(i), 0.0))));
    smear /= 6.0;
    vec3 rgb = luma(base) + (smear - luma(smear));
    rgb.r = mix(rgb.r, unpre(S(p + H(vec2(0.003 * s, 0.0)))).r, 0.6);
    rgb = mix(vec3(luma(rgb)), rgb, 1.0 - 0.25 * s) * vec3(1.03, 0.98, 1.06);
    float speck = step(0.995 - 0.02 * uP[1], rnd(int(floor(c.x * 160.0)), line + uStep * 311, 3));
    float n = (rnd(int(floor(c.x * 480.0)), line, uStep) - 0.5) * 0.25 * uP[1];
    rgb += n + speck * 0.6 * uP[1] + band * 0.12 * uP[1];
    return pre(mix(unpre(o), rgb, s), o.a);
}
""",
            ),
        ),
        "old_film" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    float s = uP[0];
    vec2 p = c + H(vec2(uP[2], uP[3]));
    vec4 o = SE(p);
    vec3 rgb = unpre(o);
    float l = luma(rgb);
    vec3 sepia = vec3(l * 1.07 + 0.05, l * 0.9 + 0.03, l * 0.68);
    rgb = mix(rgb, sepia, 0.85 * s);
    ivec2 cell = ivec2(floor(toH(c) / 0.0016));
    rgb += (rnd2(cell, uStep) - 0.5) * 0.14 * s;
    vec2 q = (c - 0.5) * vec2(uAspect, 1.0);
    float v = smoothstep(0.35, 0.95, length(q) / length(vec2(uAspect, 1.0) * 0.5));
    rgb *= (1.0 - 0.55 * s * v) * uP[1];
    rgb = (rgb - 0.5) * (1.0 - 0.15 * s) + 0.5 - 0.03 * s;
    return pre(rgb, o.a);
}
""",
            ),
        ),
        "film_scratches" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = S(c);
    vec3 rgb = unpre(o);
    float x = c.x * uAspect;
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uP[0]) break;
        float at = rnd(i, uStep, 11) * uAspect;
        float w = 0.0006 + 0.0018 * rnd(i, uStep, 12);
        float top = rnd(i, uStep, 13) * 0.6 - 0.3;
        float len = 0.5 + rnd(i, uStep, 14);
        float along = step(top, c.y) * step(c.y, top + len);
        float wiggle = 0.002 * sin(c.y * (8.0 + 20.0 * rnd(i, uStep, 15)) + float(i));
        float line = exp(-pow((x - at - wiggle) / w, 2.0)) * along;
        float light = rnd(i, uStep, 16) < 0.7 ? 1.0 : -1.0;
        rgb = mix(rgb, light > 0.0 ? vec3(0.95, 0.93, 0.88) : vec3(0.05), line * uP[1] * (0.6 + 0.4 * rnd(i, uStep, 17)));
    }
    return pre(rgb, o.a);
}
""",
            ),
        ),
        "light_leaks" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = S(c);
    vec2 p = toH(c);
    float t = uP[4];
    vec3 col = vec3(uP[1], uP[2], uP[3]);
    vec3 warm = mix(col, vec3(1.0, 0.85, 0.35), 0.5);
    vec2 a = vec2(-0.05 + 0.25 * sin(t * 0.7), 0.3 + 0.35 * sin(t * 0.43));
    vec2 b = vec2(uAspect + 0.05 - 0.3 * sin(t * 0.53 + 1.3), 0.75 + 0.3 * sin(t * 0.37 + 2.0));
    vec2 e = vec2(uAspect * (0.5 + 0.45 * sin(t * 0.29 + 4.0)), -0.1);
    vec3 leak = col * exp(-pow(length(p - a) / 0.42, 2.0))
              + warm * exp(-pow(length(p - b) / 0.36, 2.0))
              + mix(col, warm, 0.5) * 0.7 * exp(-pow(length(p - e) / 0.3, 2.0));
    leak *= uP[0] * 2.2;
    vec3 rgb = unpre(o);
    rgb = 1.0 - (1.0 - rgb) * (1.0 - clamp(leak, 0.0, 1.0));
    rgb += leak * leak * 0.25;
    return pre(rgb, o.a);
}
""",
            ),
        ),
        // Particles only (drawn by the particle system); a faint film tone underneath.
        "dust" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = S(c);
    vec3 rgb = unpre(o);
    rgb = mix(rgb, vec3(luma(rgb)) * vec3(1.04, 1.0, 0.92), 0.2);
    return pre(rgb, o.a);
}
""",
            ),
        ),
        "scan_lines" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec4 o = S(c);
    vec3 rgb = unpre(o);
    float y = c.y / uP[1] + uP[2] / uP[1];
    float line = 0.5 + 0.5 * cos(y * TAU);
    rgb *= 1.0 - uP[0] * 0.75 * (1.0 - line);
    float x = c.x * uAspect / (uP[1] * 0.5);
    int k = int(mod(floor(x), 3.0));
    vec3 mask = k == 0 ? vec3(1.0, 0.7, 0.7) : (k == 1 ? vec3(0.7, 1.0, 0.7) : vec3(0.7, 0.7, 1.0));
    rgb *= mix(vec3(1.0), mask, uP[0] * 0.6);
    rgb *= 1.0 + 0.35 * uP[0];
    return pre(rgb, o.a);
}
""",
            ),
        ),
        "eight_bit" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 cell = floor(toH(c) / uP[0]);
    vec4 o = S(H((cell + 0.5) * uP[0]));
    vec3 rgb = unpre(o);
    ivec2 b = ivec2(mod(cell, 4.0));
    int bi = b.x + b.y * 4;
    float bayer[16] = float[16](0.0, 8.0, 2.0, 10.0, 12.0, 4.0, 14.0, 6.0, 3.0, 11.0, 1.0, 9.0, 15.0, 7.0, 13.0, 5.0);
    float d = (bayer[bi] + 0.5) / 16.0 - 0.5;
    float L = uP[1] - 1.0;
    rgb = floor(rgb * L + 0.5 + d) / L;
    return pre(rgb, o.a > 0.5 ? 1.0 : 0.0);
}
""",
            ),
        ),
        "glitch" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    float b = uP[0];
    int slot = int(uP[1]);
    int sub = int(uP[2]);
    vec2 p = c;
    float split = 0.002 + uP[3] * 0.02;
    bool invert = false;
    if (b > 0.001) {
        float rows = 6.0 + floor(rnd(slot, sub, 1) * 18.0);
        int band = int(floor(c.y * rows));
        float r = rnd(band, sub + slot * 131, 2);
        if (r > 0.45) p.x += (rnd(band, sub + slot * 131, 3) - 0.5) * 0.18 * b;
        if (r > 0.92) invert = true;
        p.y += (rnd(slot, sub, 4) - 0.5) * 0.04 * b;
        split += 0.025 * b * rnd(band, sub, 5);
    }
    vec2 o = H(vec2(split, 0.0));
    vec4 g = SE(p);
    vec4 rr = SE(p + o);
    vec4 bb = SE(p - o);
    vec4 res = vec4(rr.r, g.g, bb.b, max(g.a, max(rr.a, bb.a)));
    vec3 rgb = unpre(res);
    if (invert) rgb = vec3(1.0) - rgb.gbr;
    rgb *= 1.0 + 0.2 * b;
    return pre(rgb, res.a);
}
""",
            ),
        ),
        "rgb_split" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 o = H(vec2(uP[1], uP[2]) * uP[0] * uP[3]);
    vec4 r = S(c + o);
    vec4 g = S(c);
    vec4 b = S(c - o);
    return vec4(r.r, g.g, b.b, max(g.a, max(r.a, b.a)));
}
""",
            ),
        ),
        "pixelate" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 cell = floor(toH(c) / uP[0]);
    vec4 sum = vec4(0.0);
    for (int y = 0; y < 3; y++) for (int x = 0; x < 3; x++) sum += S(H((cell + (vec2(x, y) + 0.5) / 3.0) * uP[0]));
    return sum / 9.0;
}
""",
            ),
        ),
        "block_glitch" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    vec2 h = toH(c);
    ivec2 cell = ivec2(floor(h / uP[1]));
    ivec2 big = ivec2(floor(h / (uP[1] * 2.3)));
    float r = min(rnd2(cell, uStep), rnd2(big + 1000, uStep));
    if (r > uP[0] * 0.25) return S(c);
    vec2 jump = (vec2(rnd2(cell, uStep + 1), rnd2(cell, uStep + 2)) - 0.5) * vec2(0.25, 0.12);
    vec4 o = S(c + H(jump));
    vec3 rgb = unpre(o);
    float k = rnd2(cell, uStep + 3);
    if (k < 0.33) rgb = rgb.brg; else if (k < 0.66) rgb = vec3(rgb.r * 1.4, rgb.g * 0.5, rgb.b * 1.2);
    else rgb = 1.0 - rgb;
    return pre(rgb, max(o.a, S(c).a));
}
""",
            ),
        ),
        "digital_noise" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    float a = uP[0];
    vec2 h = toH(c);
    vec4 o = S(c);
    ivec2 blk = ivec2(floor(h / 0.045));
    if (rnd2(blk, uStep + 77) < a * 0.18) {
        vec2 centre = H((vec2(blk) + 0.5) * 0.045 + (vec2(rnd2(blk, uStep + 5), rnd2(blk, uStep + 6)) - 0.5) * 0.1);
        o = vec4(S(centre).rgb, o.a);
    }
    ivec2 cell = ivec2(floor(h / uP[1]));
    vec3 n = vec3(rnd2(cell, uStep), rnd2(cell, uStep + 1), rnd2(cell, uStep + 2));
    float mixAmt = a * 0.45 * step(0.35, rnd2(cell, uStep + 3));
    int line = int(floor(c.y * 220.0));
    float row = step(0.985 - 0.03 * a, rnd(line, uStep, 4));
    vec3 rgb = mix(unpre(o), n, clamp(mixAmt + row * 0.8, 0.0, 1.0));
    return pre(rgb, o.a);
}
""",
            ),
        ),
        "signal_lost" to listOf(
            frag(
                """
vec4 effect(vec2 c) {
    float burst = uP[0];
    float s = uP[1];
    vec2 p = c;
    p.y = fract(p.y + burst * 0.12 * (rnd(uStep, 0, 1) - 0.3));
    int line = int(floor(c.y * 300.0));
    p.x += (rnd(line, uStep, 2) - 0.5) * 0.01 * s + sin(c.y * 40.0 + float(uStep)) * 0.004 * s;
    vec4 o = SE(p);
    vec3 rgb = unpre(o);
    rgb = mix(rgb, vec3(luma(rgb)), 0.5 * s);
    float bar = smoothstep(0.1, 0.0, abs(fract(c.y - uP[2]) - 0.5) - 0.02);
    rgb *= 1.0 - 0.45 * s * bar;
    float stat = rnd2(ivec2(floor(toH(c) / 0.0025)), uStep);
    rgb = mix(rgb, vec3(stat * 0.85 + 0.05), clamp(burst * 0.9 + 0.08 * s, 0.0, 1.0));
    return pre(rgb, o.a);
}
""",
            ),
        ),
    )
}
