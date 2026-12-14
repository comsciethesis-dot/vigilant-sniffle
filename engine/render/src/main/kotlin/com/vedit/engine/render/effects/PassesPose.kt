package com.vedit.engine.render.effects

/**
 * The pose effects (FX-16; slot maps: EffectCatalogG in `:core:model`). Each reads the clip's tracked body points:
 * `uPose[k]` now, `uPoseB[k]` 0.1 s and `uPoseC[k]` 0.2 s earlier, as canvas coordinates with the model's visibility
 * in z (0 where nobody was tracked). Lengths are in canvas heights, so preview and export match.
 */
internal object PassesPose {
    private const val POSE = """
uniform vec3 uPose[33];
uniform vec3 uPoseB[33];
uniform vec3 uPoseC[33];
vec2 P(int k) { return uPose[k].xy; }
vec2 PB(int k) { return uPoseB[k].xy; }
vec2 PC(int k) { return uPoseC[k].xy; }
// How surely point k is seen, 0..1.
float V(int k) { return smoothstep(0.3, 0.7, uPose[k].z); }
float VB(int k) { return smoothstep(0.3, 0.7, uPoseB[k].z); }
float VC(int k) { return smoothstep(0.3, 0.7, uPoseC[k].z); }
// Distance from c to the segment a-b (canvas heights) and where along it (0..1).
vec2 segInfo(vec2 c, vec2 a, vec2 b) {
    vec2 p = toH(c - a);
    vec2 d = toH(b - a);
    float t = clamp(dot(p, d) / max(dot(d, d), 1e-8), 0.0, 1.0);
    return vec2(length(p - d * t), t);
}
float seg(vec2 c, vec2 a, vec2 b) { return segInfo(c, a, b).x; }
float dist(vec2 c, vec2 a) { return length(toH(c - a)); }
// The hand: a little past the index knuckle from the wrist (the model's hand points sit on the knuckles).
vec2 hand(int wrist, int index) { return P(wrist) + (P(index) - P(wrist)) * 1.35; }
float handV(int wrist, int index) { return V(wrist) * V(index); }
// A bright line of width w at distance d: a sharp core and a soft halo.
float core(float d, float w) { return exp(-d * d / (w * w)); }
float halo(float d, float w) { return w * w / (d * d + w * w); }
float n1(float x, int k) {
    float i = floor(x);
    float f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(rnd(int(i), uStep, k), rnd(int(i) + 1, uStep, k), f);
}
float vnoise(vec2 x, int k) {
    vec2 i = floor(x);
    vec2 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    ivec2 a = ivec2(i);
    return mix(mix(rnd2(a, k), rnd2(a + ivec2(1, 0), k), f.x), mix(rnd2(a + ivec2(0, 1), k), rnd2(a + ivec2(1, 1), k), f.x), f.y);
}
// Light added over the picture: screened where the picture is, on its own (with its own alpha) where it isn't.
vec4 shine(vec4 p, vec3 light) {
    light = clamp(light, 0.0, 1.0);
    float la = max(light.r, max(light.g, light.b));
    float a = p.a + la * (1.0 - p.a);
    vec3 lit = 1.0 - (1.0 - unpre(p)) * (1.0 - light);
    vec3 rgb = (lit * p.a + light * (1.0 - p.a)) / max(a, 1e-4);
    return pre(rgb, a);
}
"""

    private fun pose(src: String): FxPass = frag(POSE + src)

    val ALL: Map<String, List<FxPass>> = mapOf(
        "lightning_hands" to listOf(
            pose(
                """
// A jagged bolt from a to b: the line is pushed sideways by noise along it, pinned at both ends.
float bolt(vec2 c, vec2 a, vec2 b, float w, int k) {
    vec2 p = toH(c - a);
    vec2 d = toH(b - a);
    float len = length(d);
    // Both ends on one point (hands together): just the spark there. Without this, n is zero and every pixel lights.
    if (len < 1e-4) {
        float d0 = length(p);
        return core(d0, w) * 1.5 + halo(d0, w * 3.0) * 0.8;
    }
    vec2 n = d / len;
    float t = dot(p, n) / len;
    float tc = clamp(t, 0.0, 1.0);
    float side = n.x * p.y - n.y * p.x;
    float j = ((n1(tc * 7.0, k) - 0.5) * 0.7 + (n1(tc * 19.0, k + 7) - 0.5) * 0.3) * len * 0.35 * sin(tc * PI);
    float along = (t - tc) * len;
    float dd = length(vec2(side - j, along));
    return core(dd, w) * 1.5 + halo(dd, w * 3.0) * 0.8;
}
float arm(vec2 c, int e, int wr, int ix, float w, int k) {
    float v = V(e) * handV(wr, ix);
    if (v <= 0.0) return 0.0;
    vec2 h = hand(wr, ix);
    float b = bolt(c, P(e), P(wr), w, k) + bolt(c, P(wr), h, w, k + 1) + 0.6 * bolt(c, P(e), h, w * 0.6, k + 2);
    // Sparks crackle round the hand.
    b += halo(dist(c, h), w * 3.0) * 0.6;
    return b * v;
}
vec4 effect(vec2 c) {
    vec4 p = S(c);
    float w = uP[3];
    float e = arm(c, 13, 15, 19, w, 10) + arm(c, 14, 16, 20, w, 20);
    // An arc leaps between the hands when they are close.
    vec2 hl = hand(15, 19);
    vec2 hr = hand(16, 20);
    float near = 1.0 - smoothstep(0.15, 0.45, dist(hl, hr));
    float v = handV(15, 19) * handV(16, 20) * near;
    if (v > 0.0) e += bolt(c, hl, hr, w, 30) * v;
    vec3 col = vec3(uP[0], uP[1], uP[2]);
    float flick = 0.8 + 0.2 * rnd(uStep, 0, 40);
    return shine(p, (col * e + vec3(0.9) * clamp(e - 1.0, 0.0, 1.0)) * uP[4] * flick);
}
""",
            ),
        ),
        "fire_hands" to listOf(
            pose(
                """
// Flames rising from h: [size] tall (canvas heights), turbulent, hottest at the base.
float flame(vec2 c, vec2 h, float size, float t, int k) {
    vec2 u = toH(c - h) / size;
    float up = -u.y;
    if (up < -0.5 || up > 1.6 || abs(u.x) > 1.0) return 0.0;
    float rise = clamp(up, 0.0, 1.0);
    u.x += (vnoise(vec2(u.x * 3.0, u.y * 3.0 + t * 5.0), k) - 0.5) * 0.7 * rise;
    float width = mix(0.42, 0.05, clamp(up / 1.3, 0.0, 1.0));
    float body = smoothstep(width, width * 0.25, abs(u.x));
    float height = smoothstep(1.4, 0.1, up) * smoothstep(-0.45, 0.0, up);
    float flick = 0.75 + 0.5 * vnoise(vec2(u.x * 6.0, u.y * 6.0 + t * 9.0), k + 3);
    return clamp(body * height * flick, 0.0, 1.5);
}
vec3 fireColour(float heat) {
    return vec3(1.0, 0.3, 0.04) * heat * 1.6 + vec3(1.0, 0.8, 0.35) * pow(heat, 3.0) * 1.5;
}
vec4 effect(vec2 c) {
    vec4 p = S(c);
    float s = uP[0];
    float t = uP[2];
    float heat = flame(c, hand(15, 19), s, t, 50) * handV(15, 19) + flame(c, hand(16, 20), s, t, 60) * handV(16, 20);
    return shine(p, fireColour(heat * 1.25) * uP[1]);
}
""",
            ),
        ),
        "neon_skeleton" to listOf(
            pose(
                """
const ivec2 LIMBS[16] = ivec2[16](
    ivec2(11, 13), ivec2(13, 15), ivec2(12, 14), ivec2(14, 16), ivec2(11, 12), ivec2(23, 24), ivec2(11, 23), ivec2(12, 24),
    ivec2(23, 25), ivec2(25, 27), ivec2(24, 26), ivec2(26, 28), ivec2(27, 31), ivec2(28, 32), ivec2(15, 19), ivec2(16, 20));
vec4 effect(vec2 c) {
    vec4 p = S(c);
    float w = uP[3];
    float line = 0.0;
    float glow = 0.0;
    for (int i = 0; i < 16; i++) {
        ivec2 l = LIMBS[i];
        float v = V(l.x) * V(l.y);
        if (v <= 0.0) continue;
        float d = seg(c, P(l.x), P(l.y));
        line = max(line, core(d, w) * v);
        glow += halo(d, w * 3.0) * v;
    }
    // The neck and a ring for the head.
    vec2 neck = (P(11) + P(12)) * 0.5;
    float hv = V(0) * V(11) * V(12);
    if (hv > 0.0) {
        float r = max(dist(P(7), P(8)) * 0.6, w * 4.0);
        float dn = seg(c, neck, P(0) + (neck - P(0)) * 0.35);
        float dh = abs(dist(c, P(0)) - r);
        line = max(line, max(core(dn, w), core(dh, w)) * hv);
        glow += (halo(dn, w * 3.0) + halo(dh, w * 3.0)) * hv;
    }
    vec3 col = vec3(uP[0], uP[1], uP[2]);
    return shine(p, col * (line * 1.3 + glow * 0.25 * uP[4]) + vec3(line * 0.45));
}
""",
            ),
        ),
        "light_trails" to listOf(
            pose(
                """
const int TRAIL[4] = int[4](15, 16, 27, 28);
vec4 effect(vec2 c) {
    vec4 p = S(c);
    float w = uP[3];
    float e = 0.0;
    for (int i = 0; i < 4; i++) {
        int k = TRAIL[i];
        float v = V(k);
        if (v <= 0.0) continue;
        // Newest stretch: full width at the point, thinning back to 0.1 s ago; then on to 0.2 s ago, fading.
        vec2 a = toH(c - P(k));
        float vb = VB(k);
        float vc = VC(k);
        vec2 s1 = segInfo(c, P(k), mix(P(k), PB(k), vb));
        float w1 = w * mix(1.0, 0.55, s1.y);
        e += (core(s1.x, w1) + halo(s1.x, w1 * 2.0) * 0.4) * v * (1.0 - 0.35 * s1.y);
        if (vb * vc > 0.0) {
            vec2 s2 = segInfo(c, PB(k), PC(k));
            float w2 = w * mix(0.55, 0.15, s2.y);
            e += (core(s2.x, w2) + halo(s2.x, w2 * 2.0) * 0.3) * v * vb * vc * (0.65 - 0.55 * s2.y);
        }
        e += core(length(a), w * 1.2) * v * 0.5;
    }
    vec3 col = vec3(uP[0], uP[1], uP[2]);
    return shine(p, (col * e + vec3(0.8) * clamp(e - 0.8, 0.0, 1.0)) * uP[4]);
}
""",
            ),
        ),
        "energy_orb" to listOf(
            pose(
                """
vec4 effect(vec2 c) {
    vec4 p = S(c);
    vec2 hl = hand(15, 19);
    vec2 hr = hand(16, 20);
    float apart = dist(hl, hr);
    float v = handV(15, 19) * handV(16, 20) * (1.0 - smoothstep(0.5, 0.75, apart));
    if (v <= 0.0) return p;
    float t = uP[5];
    vec2 mid = (hl + hr) * 0.5;
    float r = clamp(apart * 0.32 * uP[3], 0.02, 0.22);
    vec2 q = toH(c - mid) / r;
    float rho = length(q);
    vec2 sw = rot(t * 1.7 + rho * 2.5) * q;
    float swirl = vnoise(sw * 2.6 + vec2(t * 0.8, 0.0), 70);
    float body = smoothstep(1.05, 0.0, rho);
    float rim = exp(-pow((rho - 1.0) * 6.0, 2.0));
    float e = body * (0.35 + 0.9 * swirl) + rim * 0.9 + halo(max(rho - 1.0, 0.0), 0.35) * 0.35;
    // Thin streams of energy from the hands into the orb.
    float tl = seg(c, hl, mid);
    float tr = seg(c, hr, mid);
    float wob = 0.003 + 0.002 * sin(t * 13.0);
    e += (core(tl, wob) + core(tr, wob)) * 0.8;
    vec3 col = vec3(uP[0], uP[1], uP[2]);
    return shine(p, (col * e + vec3(1.0) * pow(body, 3.0) * 0.8) * uP[4] * v);
}
""",
            ),
        ),
        "power_fists" to listOf(
            pose(
                """
float fist(vec2 c, int wr, int ix, float r, float t, out float ring) {
    float v = handV(wr, ix);
    ring = 0.0;
    if (v <= 0.0) return 0.0;
    vec2 h = hand(wr, ix);
    float d = dist(c, h);
    // How fast the hand moves (canvas heights in 0.1 s) sets off rings.
    float speed = VB(wr) > 0.0 ? dist(P(wr), PB(wr)) : 0.0;
    float burst = smoothstep(0.02, 0.08, speed);
    float ph = fract(t * 2.2);
    ring = exp(-pow((d - r * (1.2 + 3.0 * ph)) / (r * 0.18), 2.0)) * (1.0 - ph) * burst * v;
    return (core(d, r * 0.6) * 1.2 + halo(d, r * 0.9) * 0.45) * v * (1.0 + burst * 0.6);
}
vec4 effect(vec2 c) {
    vec4 p = S(c);
    float r = uP[3];
    float t = uP[5];
    float ra;
    float rb;
    float g = fist(c, 15, 19, r, t, ra) + fist(c, 16, 20, r, t, rb);
    vec3 col = vec3(uP[0], uP[1], uP[2]);
    float pulse = 0.85 + 0.15 * sin(t * 9.0);
    return shine(p, (col * (g * pulse + (ra + rb) * 1.2) + vec3(1.0) * pow(clamp(g, 0.0, 1.0), 4.0) * 0.6) * uP[4]);
}
""",
            ),
        ),
        "sparkle_steps" to listOf(
            pose(
                """
const int FEET[4] = int[4](29, 30, 31, 32);
vec4 effect(vec2 c) {
    vec4 p = S(c);
    float size = uP[1];
    float t = uP[2];
    // How near the feet this pixel is, and how fast they move.
    float near = 0.0;
    for (int i = 0; i < 4; i++) {
        int k = FEET[i];
        float v = V(k);
        if (v <= 0.0) continue;
        float speed = VB(k) > 0.0 ? dist(P(k), PB(k)) : 0.0;
        float reach = 0.05 + 0.6 * min(speed, 0.15);
        near = max(near, v * (1.0 - smoothstep(reach * 0.3, reach, dist(c, P(k)))) * (0.5 + 0.5 * smoothstep(0.005, 0.05, speed)));
    }
    if (near <= 0.0) return p;
    // One star per cell, at a random place, twinkling on its own beat.
    float cell = size * 3.0;
    vec2 h = toH(c) / cell;
    ivec2 id = ivec2(floor(h));
    float e = 0.0;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        ivec2 q = id + ivec2(x, y);
        if (rnd2(q, 80) > uP[0]) continue;
        vec2 at = (vec2(q) + vec2(rnd2(q, 81), rnd2(q, 82))) * cell;
        float ph = fract(t * (0.8 + rnd2(q, 83)) + rnd2(q, 84));
        float life = sin(ph * PI);
        vec2 d = toH(c) - at;
        float s = size * (0.6 + 0.8 * life);
        float star = core(length(d), s * 0.35) + (core(d.y, s * 0.08) * core(d.x, s) + core(d.x, s * 0.08) * core(d.y, s)) * 0.8;
        e += star * life;
    }
    vec3 col = mix(vec3(1.0, 0.85, 0.5), vec3(0.7, 0.9, 1.0), rnd2(id, 85));
    return shine(p, col * e * near * 2.5);
}
""",
            ),
        ),
        "laser_eyes" to listOf(
            pose(
                """
float beam(vec2 c, vec2 eye, vec2 dir, float w, float on) {
    vec2 q = toH(c - eye);
    float along = dot(q, dir);
    float side = abs(dir.x * q.y - dir.y * q.x);
    float flare = core(length(q), w * 3.0) * 1.2 + halo(length(q), w * 2.0) * 0.4;
    if (along <= 0.0 || on <= 0.0) return flare;
    float ww = w * (1.0 + along * 0.6);
    return flare + (core(side, ww) * 1.3 + halo(side, ww * 2.5) * 0.35) * on;
}
vec4 effect(vec2 c) {
    vec4 p = S(c);
    float v = V(2) * V(5) * V(0);
    if (v <= 0.0) return p;
    // The face points from between the ears to the nose; facing the camera there is only a flare.
    vec2 ears = (P(7) + P(8)) * 0.5;
    vec2 f = toH(P(0) - ears);
    float len = length(f);
    vec2 dir = len > 1e-5 ? f / len : vec2(1.0, 0.0);
    float on = smoothstep(0.012, 0.035, len) * V(7) * V(8);
    float w = uP[3];
    float t = uP[5];
    float flick = 0.88 + 0.12 * sin(t * 31.0) * sin(t * 17.0);
    float e = beam(c, P(2), dir, w, on) + beam(c, P(5), dir, w, on);
    vec3 col = vec3(uP[0], uP[1], uP[2]);
    return shine(p, (col * e + vec3(1.0) * clamp(e - 1.0, 0.0, 1.0) * 0.7) * uP[4] * flick * v);
}
""",
            ),
        ),
    )
}
