package com.vedit.engine.render.color

import com.vedit.engine.render.effects.EffectGlsl

/**
 * The colour shaders (COL-01..COL-06, VID-11). Each follows `com.vedit.core.model.color.ColorMath` step by step, so the
 * CPU reference the tests use and the GPU agree (COL-08). Input and output are premultiplied RGBA; the maths runs on
 * the unpremultiplied colour. Skipped steps (`uUse`) are the ones whose settings are at rest, exactly as in ColorMath.
 */
internal object ColorGlsl {
    val VERTEX: String = EffectGlsl.VERTEX

    const val GRADE = """#version 300 es
precision highp float;
precision highp sampler3D;
uniform sampler2D uSrc;
uniform sampler2D uCurves;
uniform sampler3D uLut;
// exposure, brightness, contrast, saturation, temperature, tint, highlights, shadows, whites, blacks
uniform float uB[10];
uniform float uHue[8];
uniform float uSat[8];
uniform float uLight[8];
uniform vec3 uLift;
uniform vec3 uGain;
uniform vec3 uGamma;
// linear step, HSL, wheels, curves
uniform vec4 uUse;
// x: LUT on, y: intensity, z: size
uniform vec3 uLutOn;
uniform vec3 uLutMin;
uniform vec3 uLutMax;
in vec2 vUv;
out vec4 outColor;

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
vec3 toLinear(vec3 c) {
    c = max(c, 0.0);
    return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(vec3(0.04045), c));
}
vec3 toGamma(vec3 l) {
    l = max(l, 0.0);
    return mix(l * 12.92, 1.055 * pow(l, vec3(1.0 / 2.4)) - 0.055, step(vec3(0.0031308), l));
}
vec3 hue(float h) { return clamp(abs(fract(h + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0, 0.0, 1.0); }
float curve(float x, float row) { return texture(uCurves, vec2((clamp(x, 0.0, 1.0) * 255.0 + 0.5) / 256.0, (row + 0.5) / 4.0)).r; }

float band(float v[8], float i) {
    if (i < 0.5) return v[0];
    if (i < 1.5) return v[1];
    if (i < 2.5) return v[2];
    if (i < 3.5) return v[3];
    if (i < 4.5) return v[4];
    if (i < 5.5) return v[5];
    if (i < 6.5) return v[6];
    return v[7];
}

vec3 hsl(vec3 rgb) {
    vec3 c = clamp(rgb, 0.0, 1.0);
    float mx = max(c.r, max(c.g, c.b));
    float mn = min(c.r, min(c.g, c.b));
    float l = (mx + mn) * 0.5;
    float d = mx - mn;
    if (d < 1e-6) return c;
    float s = d / (1.0 - abs(2.0 * l - 1.0));
    float h;
    if (mx == c.r) { h = (c.g - c.b) / d; if (h < 0.0) h += 6.0; }
    else if (mx == c.g) h = (c.b - c.r) / d + 2.0;
    else h = (c.r - c.g) / d + 4.0;
    h *= 60.0;
    // The two neighbouring bands share the hue linearly (ColorMath.bandWeights). Written out with constant indices:
    // a loop over a const array gave wrong bands on the CI emulator's GPU (DECISIONS.md 2026-12-11).
    float hh = mod(h, 360.0);
    vec2 k;
    float t;
    if (hh < 30.0) { k = vec2(0.0, 1.0); t = hh / 30.0; }
    else if (hh < 60.0) { k = vec2(1.0, 2.0); t = (hh - 30.0) / 30.0; }
    else if (hh < 120.0) { k = vec2(2.0, 3.0); t = (hh - 60.0) / 60.0; }
    else if (hh < 180.0) { k = vec2(3.0, 4.0); t = (hh - 120.0) / 60.0; }
    else if (hh < 240.0) { k = vec2(4.0, 5.0); t = (hh - 180.0) / 60.0; }
    else if (hh < 270.0) { k = vec2(5.0, 6.0); t = (hh - 240.0) / 30.0; }
    else if (hh < 300.0) { k = vec2(6.0, 7.0); t = (hh - 270.0) / 30.0; }
    else { k = vec2(7.0, 0.0); t = (hh - 300.0) / 60.0; }
    t = clamp(t, 0.0, 1.0);
    float dh = mix(band(uHue, k.x), band(uHue, k.y), t);
    float ds = mix(band(uSat, k.x), band(uSat, k.y), t);
    float dl = mix(band(uLight, k.x), band(uLight, k.y), t);
    h += 30.0 * dh;
    float s2 = clamp(s * (1.0 + ds), 0.0, 1.0);
    float l2 = clamp(l + 0.25 * dl * s, 0.0, 1.0);
    float chroma = (1.0 - abs(2.0 * l2 - 1.0)) * s2;
    return l2 + chroma * (hue(h / 360.0) - 0.5);
}

void main() {
    vec4 p = texture(uSrc, vUv);
    if (p.a <= 0.0) { outColor = vec4(0.0); return; }
    vec3 c = p.rgb / p.a;
    if (uUse.x > 0.5) {
        vec3 l = toLinear(c) * exp2(2.0 * uB[0]);
        l *= vec3(1.0 + 0.3 * uB[4], 1.0 - 0.25 * uB[5], 1.0 - 0.3 * uB[4]);
        c = toGamma(l);
    }
    if (uB[1] != 0.0) c = pow(max(c, 0.0), vec3(exp(-0.6 * uB[1])));
    if (uB[2] != 0.0) c = (c - 0.5) * exp2(uB[2]) + 0.5;
    if (uB[6] != 0.0 || uB[7] != 0.0) {
        float y = clamp(luma(c), 0.0, 1.0);
        c += 0.3 * uB[7] * (1.0 - smoothstep(0.0, 0.6, y)) + 0.3 * uB[6] * smoothstep(0.4, 1.0, y);
    }
    if (uB[8] != 0.0 || uB[9] != 0.0) {
        float w = 1.0 - 0.3 * uB[8];
        float b = -0.2 * uB[9];
        c = (c - b) / (w - b);
    }
    if (uB[3] != 0.0) { float y = luma(c); c = y + (c - y) * (1.0 + uB[3]); }
    if (uUse.y > 0.5) c = hsl(c);
    if (uUse.z > 0.5) c = pow(max(uGain * (c + uLift * (1.0 - c)), 0.0), 1.0 / uGamma);
    if (uUse.w > 0.5) {
        c = clamp(c, 0.0, 1.0);
        c = vec3(curve(curve(c.r, 0.0), 1.0), curve(curve(c.g, 0.0), 2.0), curve(curve(c.b, 0.0), 3.0));
    }
    if (uLutOn.x > 0.5) {
        vec3 cc = clamp(c, 0.0, 1.0);
        float n = uLutOn.z;
        vec3 u = clamp((cc - uLutMin) / (uLutMax - uLutMin), 0.0, 1.0);
        vec3 l = texture(uLut, u * ((n - 1.0) / n) + 0.5 / n).rgb;
        c = cc + (l - cc) * uLutOn.y;
    }
    outColor = vec4(clamp(c, 0.0, 1.0) * p.a, p.a);
}
"""

    const val CHROMA = """#version 300 es
precision highp float;
uniform sampler2D uSrc;
uniform vec3 uKey;
// intensity, edge, spill (0..1)
uniform vec3 uK;
in vec2 vUv;
out vec4 outColor;

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

void main() {
    vec4 p = texture(uSrc, vUv);
    if (p.a <= 0.0) { outColor = vec4(0.0); return; }
    vec3 c = p.rgb / p.a;
    float y = luma(c);
    vec2 cc = vec2((c.b - y) / 1.8556, (c.r - y) / 1.5748);
    float ky = luma(uKey);
    vec2 k = vec2((uKey.b - ky) / 1.8556, (uKey.r - ky) / 1.5748);
    float t = 0.03 + 0.35 * uK.x;
    float alpha = smoothstep(t, t + 0.005 + 0.2 * uK.y, distance(cc, k));
    float klen = length(k);
    if (uK.z > 0.0 && klen > 1e-4) {
        vec2 u = k / klen;
        float d = dot(cc, u);
        if (d > 0.0) cc -= u * d * uK.z;
    }
    float r = y + 1.5748 * cc.y;
    float b = y + 1.8556 * cc.x;
    float g = (y - 0.2126 * r - 0.0722 * b) / 0.7152;
    float a = p.a * alpha;
    outColor = vec4(clamp(vec3(r, g, b), 0.0, 1.0) * a, a);
}
"""
}
