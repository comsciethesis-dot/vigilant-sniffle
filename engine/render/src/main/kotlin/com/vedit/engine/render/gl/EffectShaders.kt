package com.vedit.engine.render.gl

/**
 * Shaders for drawing one piece of a picture with per-piece effects (M3 Part D, reusable by Part E and the
 * Milestone 5 effects): a quad placed by a full 4×4 matrix (so perspective flips are drawn correctly; the
 * quad's unit coordinates are interpolated perspective-correct), sampling a rectangle of an atlas, with
 * blur, a soft-edged rectangular mask (wipes), blinds, brightness, whitening, recolouring and opacity; and the
 * TXT-13 picture effects: wavy rows, glitch slices, pixel blocks, an RGB split and a hue tint. The distortions
 * work in atlas texels from the cell's corner, so a piece looks the same wherever it sits in the atlas, and
 * never sample outside its cell.
 * The same shader also draws solid rounded rectangles (caption highlight boxes).
 *
 * Mask and blinds work in the quad's unit coordinates and follow the same formulas as the model's tests:
 * a mask edge fades over `soft` (coverage = clamp(distance / soft)), and a blinds stripe shows where the
 * fractional stripe coordinate is below `amount`. Output is premultiplied, for (ONE, ONE_MINUS_SRC_ALPHA).
 */
internal object EffectShaders {
    const val VERTEX = """#version 300 es
in vec2 aPos;
uniform mat4 uPosMatrix;
out vec2 vUnit;
void main() {
    gl_Position = uPosMatrix * vec4(aPos, 0.0, 1.0);
    vUnit = aPos;
}
"""

    const val FRAGMENT = """#version 300 es
precision highp float;
uniform sampler2D uTex;
uniform vec4 uCell;      // the atlas rectangle drawn on the quad: u0, v0, u1, v1
uniform vec2 uTexel;     // one atlas texel
uniform float uBlur;     // blur radius in atlas texels; 0 = sharp
uniform vec4 uMask;      // visible x0, y0, x1, y1 in unit coordinates
uniform vec2 uSoft;      // fading edge widths in x and y (0 = hard)
uniform vec4 uBlinds;    // count, amount, vertical (0/1), on (0/1)
uniform vec2 uBlindsMap; // stripe coordinate = unit coordinate * x + y
uniform float uOpacity;
uniform float uMul;      // brightness factor
uniform float uWhiten;   // 0..1 towards white
uniform vec4 uRecolor;   // rgb replaces the colour when a > 0
uniform vec4 uSolid;     // solid colour (straight alpha) when a > 0: a rounded rectangle instead of the atlas
uniform vec2 uRadius;    // corner radius of the solid rectangle, in unit coordinates
uniform vec4 uWave;      // amplitude (texels), phase (turns), wavelength (texels), on (0/1)
uniform vec4 uGlitch;    // largest shift (texels), step, slice height (texels), on (0/1)
uniform vec2 uSplitPixel; // RGB split (texels, signed), pixel block size (texels; <= 1 = off)
uniform vec2 uTint;      // amount 0..1, hue in degrees
in vec2 vUnit;
out vec4 outColor;

float edge(float d, float soft) { return soft > 0.0 ? clamp(d / soft, 0.0, 1.0) : step(0.0, d); }

vec4 sampleAt(vec2 uv) {
    vec2 lo = uCell.xy + 0.5 * uTexel;
    vec2 hi = uCell.zw - 0.5 * uTexel;
    return texture(uTex, clamp(uv, min(lo, hi), max(lo, hi)));
}

float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }

// Where to read for this fragment after the wave, glitch and pixel distortions (atlas uv).
vec2 distorted(vec2 uv) {
    vec2 t = (uv - uCell.xy) / uTexel;
    if (uWave.w > 0.5) t.x += uWave.x * sin(6.2831853 * (t.y / uWave.z + uWave.y));
    if (uGlitch.w > 0.5) {
        float band = floor(t.y / uGlitch.z);
        float s = floor(uGlitch.y);
        if (hash(vec2(band, s)) > 0.55) t.x += (hash(vec2(band + 7.0, s + 17.0)) * 2.0 - 1.0) * uGlitch.x;
    }
    if (uSplitPixel.y > 1.0) t = (floor(t / uSplitPixel.y) + 0.5) * uSplitPixel.y;
    return uCell.xy + t * uTexel;
}

vec4 blurred(vec2 uv) {
    if (uBlur <= 0.25) return sampleAt(uv);
    // A 7 x 7 Gaussian-weighted grid spanning the radius: smooth enough for moving text.
    vec4 sum = vec4(0.0);
    float total = 0.0;
    vec2 step = uTexel * (uBlur / 3.0);
    for (int y = -3; y <= 3; y++) {
        for (int x = -3; x <= 3; x++) {
            float w = exp(-float(x * x + y * y) / 4.5);
            sum += sampleAt(uv + vec2(float(x), float(y)) * step) * w;
            total += w;
        }
    }
    return sum / total;
}

vec4 picture() {
    vec2 uv = distorted(mix(uCell.xy, uCell.zw, vUnit));
    vec4 p = blurred(uv);
    if (abs(uSplitPixel.x) > 0.25) {
        // Premultiplied: red from one side, blue from the other, alpha where any of them shows.
        vec2 d = vec2(uSplitPixel.x * uTexel.x, 0.0);
        vec4 r = blurred(uv - d);
        vec4 b = blurred(uv + d);
        p = vec4(r.r, p.g, b.b, max(p.a, max(r.a, b.a)));
    }
    return p;
}

vec3 hueColor(float deg) {
    return clamp(abs(mod(deg / 60.0 + vec3(0.0, 4.0, 2.0), 6.0) - 3.0) - 1.0, 0.0, 1.0);
}

void main() {
    float cover = edge(vUnit.x - uMask.x, uSoft.x) * edge(uMask.z - vUnit.x, uSoft.x)
                * edge(vUnit.y - uMask.y, uSoft.y) * edge(uMask.w - vUnit.y, uSoft.y);
    if (uBlinds.w > 0.5) {
        float c = (uBlinds.z > 0.5 ? vUnit.x : vUnit.y) * uBlindsMap.x + uBlindsMap.y;
        cover *= step(fract(c * uBlinds.x), uBlinds.y - 1e-6);
    }
    vec4 p;
    if (uSolid.a > 0.0) {
        vec2 r = max(uRadius, vec2(1e-6));
        vec2 q = abs(vUnit - 0.5) - (0.5 - r);
        float d = length(max(q / r, 0.0));
        float a = uSolid.a * clamp((1.0 - d) * 8.0, 0.0, 1.0);
        p = vec4(uSolid.rgb * a, a);
    } else {
        p = picture();
    }
    if (uRecolor.a > 0.0) p.rgb = uRecolor.rgb * p.a;
    if (uTint.x > 0.0) p.rgb = mix(p.rgb, hueColor(uTint.y) * p.a, clamp(uTint.x, 0.0, 1.0));
    p.rgb = min(p.rgb * uMul, vec3(p.a));
    p.rgb = mix(p.rgb, vec3(p.a), clamp(uWhiten, 0.0, 1.0));
    outColor = p * (uOpacity * cover);
}
"""
}
