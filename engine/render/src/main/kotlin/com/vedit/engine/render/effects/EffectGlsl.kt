package com.vedit.engine.render.effects

/**
 * The GLSL every effect pass shares (FX-01). A pass is a full-frame fragment shader whose body defines
 * `vec4 effect(vec2 c)`: `c` is the output pixel in canvas coordinates (0..1, origin top-left, y down, the
 * same as the model's points). Lengths the model hands over are in canvas heights; [H] and [toH] convert.
 *
 * Inputs: `uSrc` is the previous pass's result (the effect's input for the first pass), `uOrig` the effect's
 * input; both are premultiplied RGBA. `uMask` is the clip's person matte for body effects (FX-15; [M]). `uP[0..15]` are the effect's drive slots ([com.vedit.core.model.effect.EffectDrive]),
 * `uStep` its noise step and `uSeed` the clip's seed, so every random pattern depends only on seed and time.
 * `uEdge` is what shows where a moved picture leaves the frame: opaque (the whole canvas: its mirror image is
 * shown, and split gaps are black) or transparent (one layer, so the layers below show). Output is premultiplied.
 */
internal object EffectGlsl {
    const val VERTEX = """#version 300 es
in vec2 aPos;
out vec2 vUv;
void main() {
    vUv = aPos;
    gl_Position = vec4(aPos * 2.0 - 1.0, 0.0, 1.0);
}
"""

    private const val HEADER = """#version 300 es
precision highp float;
precision highp int;
uniform sampler2D uSrc;
uniform sampler2D uOrig;
uniform sampler2D uMask;
uniform vec2 uRes;
uniform float uAspect;
uniform float uP[16];
uniform int uStep;
uniform int uSeed;
uniform vec4 uEdge;
uniform vec2 uDir;
in vec2 vUv;
out vec4 outColor;

const float PI = 3.14159265;
const float TAU = 6.2831853;

// Canvas (y down) <-> texture (row 0 at the bottom).
vec2 T(vec2 c) { return vec2(c.x, 1.0 - c.y); }
bool outside(vec2 c) { return c.x < 0.0 || c.y < 0.0 || c.x > 1.0 || c.y > 1.0; }
// The previous result, clamped at the edges (filters).
vec4 S(vec2 c) { return texture(uSrc, T(clamp(c, 0.0, 1.0))); }
// The previous result for moved pictures: outside the frame the whole canvas shows its mirror image (no
// black corners), one layer shows uEdge (transparent, so the layers below show).
vec4 SE(vec2 c) {
    if (!outside(c)) return texture(uSrc, T(c));
    if (uEdge.a < 0.5) return uEdge;
    return texture(uSrc, T(vec2(1.0 - abs(1.0 - mod(c.x, 2.0)), 1.0 - abs(1.0 - mod(c.y, 2.0)))));
}
// The effect's input.
vec4 O(vec2 c) { return texture(uOrig, T(clamp(c, 0.0, 1.0))); }
// Where the person is (FX-15 body effects only): the clip's person matte, 0..1; 0 outside the canvas.
float M(vec2 c) { return outside(c) ? 0.0 : texture(uMask, T(c)).a; }
// Lengths in canvas heights <-> canvas coordinates.
vec2 H(vec2 h) { return vec2(h.x / uAspect, h.y); }
vec2 toH(vec2 c) { return vec2(c.x * uAspect, c.y); }
vec3 unpre(vec4 p) { return p.a > 0.0 ? p.rgb / p.a : vec3(0.0); }
vec4 pre(vec3 rgb, float a) { return vec4(clamp(rgb, 0.0, 1.0) * a, a); }
float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
vec3 hue(float h) { return clamp(abs(fract(h + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0, 0.0, 1.0); }
mat2 rot(float a) { float s = sin(a), k = cos(a); return mat2(k, s, -s, k); }
float fold(float x) { return 1.0 - abs(1.0 - mod(x, 2.0)); }

// Random numbers from integers only (the seed, the step, a cell): the same on every frame drawn.
uint hashU(uint x) { x ^= x >> 16; x *= 0x7feb352du; x ^= x >> 15; x *= 0x846ca68bu; x ^= x >> 16; return x; }
float rnd(int a, int b, int k) {
    uint h = hashU(uint(uSeed) ^ hashU(uint(a) * 1973u + hashU(uint(b) * 9277u + hashU(uint(k) + 26699u))));
    return float(h >> 8) / 16777216.0;
}
float rnd2(ivec2 p, int k) { return rnd(p.x, p.y, k); }
"""

    private const val MAIN = """
void main() { outColor = effect(vec2(vUv.x, 1.0 - vUv.y)); }
"""

    /** A complete fragment shader for an effect pass [body]. */
    fun fragment(body: String): String = HEADER + body + MAIN

    /**
     * The separable Gaussian blur pass (blur, glows, sharpen, tilt shift): 25 taps along `uDir` (one tap step in
     * texture coordinates), sigma six taps, so a radius r uses a step of r / 12.
     */
    val BLUR: String = fragment(
        """
vec4 effect(vec2 c) {
    vec2 uv = vUv;
    vec4 sum = vec4(0.0);
    float total = 0.0;
    for (int i = -12; i <= 12; i++) {
        float w = exp(-float(i * i) / 72.0);
        sum += texture(uSrc, clamp(uv + uDir * float(i), 0.0, 1.0)) * w;
        total += w;
    }
    return sum / total;
}
""",
    )
}
