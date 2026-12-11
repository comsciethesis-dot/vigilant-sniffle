package com.vedit.engine.render.transitions

/**
 * The transition shader (FX-08..FX-10): one full-frame pass that draws the moment [uP] (0..1, eased) of transition
 * kind [uKind] (`TransitionDef.shader`) from the outgoing clip's picture `uA` to the incoming clip's `uB`. Both are
 * premultiplied RGBA of the canvas size, transparent where the clip doesn't cover the canvas; so is the output,
 * which is composited onto the canvas like a layer. `c` is the canvas position (0..1, origin top-left, y down) as in
 * the effect shaders. Every random pattern depends only on [uSeed] and the progress, so preview and export match.
 */
internal object TransitionGlsl {
    const val VERTEX = """#version 300 es
in vec2 aPos;
out vec2 vUv;
void main() {
    vUv = aPos;
    gl_Position = vec4(aPos * 2.0 - 1.0, 0.0, 1.0);
}
"""

    const val FRAGMENT = """#version 300 es
precision highp float;
precision highp int;
uniform sampler2D uA;
uniform sampler2D uB;
uniform vec2 uRes;
uniform float uAspect;
uniform float uP;
uniform int uKind;
uniform vec2 uDir;
uniform float uSoft;
uniform float uStrength;
uniform int uSeed;
in vec2 vUv;
out vec4 outColor;

const float PI = 3.14159265;
const float TAU = 6.2831853;

vec2 T(vec2 c) { return vec2(c.x, 1.0 - c.y); }
bool outside(vec2 c) { return c.x < 0.0 || c.y < 0.0 || c.x > 1.0 || c.y > 1.0; }
vec4 A(vec2 c) { return outside(c) ? vec4(0.0) : texture(uA, T(c)); }
vec4 B(vec2 c) { return outside(c) ? vec4(0.0) : texture(uB, T(c)); }
vec4 over(vec4 top, vec4 under) { return top + under * (1.0 - top.a); }
float hash(vec2 p) {
    p = fract(p * vec2(123.34, 456.21) + float(uSeed % 9973) * 0.0137);
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}
// Turns c about the canvas centre by a (radians) and scales it by s, in square (canvas-height) units.
vec2 turn(vec2 c, float a, float s) {
    vec2 q = vec2((c.x - 0.5) * uAspect, c.y - 0.5) / s;
    vec2 r = vec2(q.x * cos(a) - q.y * sin(a), q.x * sin(a) + q.y * cos(a));
    return vec2(r.x / uAspect + 0.5, r.y + 0.5);
}
// Where the wipe front has reached, 0..1, for a pixel at fraction s along the wipe; softness widens the edge.
float front(float s, float p, float w) {
    float pp = p * (1.0 + 2.0 * w) - w;
    return 1.0 - smoothstep(pp - w, pp + w + 1e-5, s);
}
vec4 push(vec2 c, float p) {
    vec4 b = B(c + uDir * (1.0 - p));
    vec4 a = A(c - uDir * p);
    return over(b, a);
}

void main() {
    vec2 c = vec2(vUv.x, 1.0 - vUv.y);
    float p = clamp(uP, 0.0, 1.0);
    vec4 o;
    if (uKind == 0) {                       // Crossfade
        o = mix(A(c), B(c), p);
    } else if (uKind == 1) {                // Fade: out, then in; what is below shows between
        o = p < 0.5 ? A(c) * (1.0 - 2.0 * p) : B(c) * (2.0 * p - 1.0);
    } else if (uKind == 2) {                // Dissolve: specks of 1/360 of the canvas height, at any scale
        float n = hash(floor(vec2(c.x * uAspect, c.y) * 360.0));
        float w = 0.02 + uSoft * 0.25;
        float t = smoothstep(n - w, n + w, p * (1.0 + 2.0 * w) - w);
        o = mix(A(c), B(c), t);
    } else if (uKind == 3 || uKind == 4) {  // Dip to black / white
        vec4 dip = uKind == 3 ? vec4(0.0, 0.0, 0.0, 1.0) : vec4(1.0);
        o = p < 0.5 ? mix(A(c), dip, 2.0 * p) : mix(dip, B(c), 2.0 * p - 1.0);
    } else if (uKind == 5) {                // Slide: B moves in over A
        o = over(B(c + uDir * (1.0 - p)), A(c));
    } else if (uKind == 6) {                // Push
        o = push(c, p);
    } else if (uKind == 7) {                // Whip pan: push blurred along the motion
        float blur = sin(PI * p) * (0.05 + 0.25 * uStrength);
        vec4 sum = vec4(0.0);
        for (int i = 0; i < 16; i++) {
            float k = (float(i) / 15.0 - 0.5) * blur;
            sum += push(c + uDir * k, p);
        }
        o = sum / 16.0;
    } else if (uKind == 8) {                // Wipe: a straight edge travelling along uDir
        float s = uDir.x != 0.0 ? (uDir.x > 0.0 ? c.x : 1.0 - c.x) : (uDir.y > 0.0 ? c.y : 1.0 - c.y);
        o = mix(A(c), B(c), front(s, p, uSoft * 0.2));
    } else if (uKind == 9) {                // Clock wipe from twelve o'clock, clockwise
        vec2 d = vec2((c.x - 0.5) * uAspect, c.y - 0.5);
        float s = fract(atan(d.x, -d.y) / TAU + 1.0);
        o = mix(A(c), B(c), front(s, p, uSoft * 0.1));
    } else if (uKind == 10) {               // Circle opening from the centre
        float r = length(vec2((c.x - 0.5) * uAspect, c.y - 0.5)) / length(vec2(uAspect, 1.0) * 0.5);
        o = mix(A(c), B(c), front(r, p, uSoft * 0.2));
    } else if (uKind == 11) {               // Zoom in: into A, landing on B
        float z = 1.0 + 2.0 * uStrength;
        vec4 a = A(turn(c, 0.0, 1.0 + (z - 1.0) * p));
        vec4 b = B(turn(c, 0.0, 1.0 + (z - 1.0) * (1.0 - p) * 0.5));
        o = mix(a, b, smoothstep(0.35, 0.65, p));
    } else if (uKind == 12) {               // Zoom out: A shrinks away in front of B
        vec4 a = A(turn(c, 0.0, 1.0 - (0.3 + 0.6 * uStrength) * p));
        vec4 b = B(turn(c, 0.0, 1.0 + 0.3 * uStrength * (1.0 - p)));
        o = over(a * (1.0 - smoothstep(0.6, 1.0, p)), b);
    } else if (uKind == 13) {               // Spin: half a turn, A out and B in
        float ang = PI * (0.25 + 0.75 * uStrength);
        float s = 1.0 - 0.4 * uStrength * sin(PI * p);
        vec4 a = A(turn(c, ang * p, s));
        vec4 b = B(turn(c, -ang * (1.0 - p), s));
        o = mix(a, b, smoothstep(0.4, 0.6, p));
    } else if (uKind == 14) {               // Blur dissolve
        float r = sin(PI * p) * (0.005 + 0.04 * uStrength);
        vec4 sum = vec4(0.0);
        float wsum = 0.0;
        for (int i = -3; i <= 3; i++) {
            for (int j = -3; j <= 3; j++) {
                vec2 k = vec2(float(i), float(j)) / 3.0;
                float w = exp(-dot(k, k) * 2.0);
                vec2 q = clamp(c + vec2(k.x * r / uAspect, k.y * r), 0.0, 1.0);
                sum += mix(texture(uA, T(q)), texture(uB, T(q)), p) * w;
                wsum += w;
            }
        }
        o = sum / wsum;
    } else {                                // Glitch: torn bands, colour split, flicker
        float amt = sin(PI * p) * (0.2 + 0.8 * uStrength);
        float tick = floor(p * 24.0);
        float band = floor(c.y * (8.0 + 24.0 * hash(vec2(tick, 1.0))));
        float r = hash(vec2(band, tick));
        float shift = (r - 0.5) * 0.3 * amt * step(0.45, hash(vec2(band, tick + 7.0)));
        vec2 q = vec2(c.x + shift, c.y);
        bool showB = hash(vec2(band * 3.1, tick + 3.0)) < p;
        float split = 0.02 * amt;
        vec4 m = showB ? B(q) : A(q);
        vec4 mr = showB ? B(q + vec2(split, 0.0)) : A(q + vec2(split, 0.0));
        vec4 mb = showB ? B(q - vec2(split, 0.0)) : A(q - vec2(split, 0.0));
        o = vec4(mr.r, m.g, mb.b, max(m.a, max(mr.a, mb.a)));
        o.rgb = min(o.rgb, vec3(o.a));
    }
    outColor = o;
}
"""

    /** The movement vector of direction choice [index] (Left, Right, Up, Down), in canvas units (y down). */
    fun direction(index: Int): Pair<Float, Float> = when (index) {
        0 -> -1f to 0f
        1 -> 1f to 0f
        2 -> 0f to -1f
        else -> 0f to 1f
    }
}
