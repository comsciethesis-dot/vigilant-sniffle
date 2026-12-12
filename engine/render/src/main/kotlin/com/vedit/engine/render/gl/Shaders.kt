package com.vedit.engine.render.gl

/**
 * Shader sources for the compositor. One vertex shader places a layer's quad on the canvas; the
 * fragment shaders differ only in how the source is sampled and converted to 8-bit SDR BT.709.
 *
 * HDR tone mapping (DECISIONS.md "HDR tone mapping"): the PQ or HLG signal is converted to linear
 * light in nits (PQ: SMPTE ST 2084 EOTF; HLG: BT.2100 inverse OETF and OOTF for a 1000-nit display),
 * the brightest channel is compressed with the BT.2390 EETF from a 1000-nit source peak to 203 nits
 * (BT.2408 HDR reference white, mapped to SDR white), the colours are converted from BT.2020 to
 * BT.709 primaries in linear light and clipped, and the BT.709 OETF encodes the result.
 */
internal object Shaders {
    /**
     * Places a layer's quad: [uPosMatrix] takes the quad's (u, v) unit coordinates (x right, y down over
     * the picture) to normalized device coordinates, so position, scale and rotation are one matrix
     * ([com.vedit.core.model.visual.LayerGeometry.ndcMatrix]); [uTexMatrix] takes them to texture
     * coordinates, with flip, crop and the file's rotation folded in.
     */
    const val VERTEX = """#version 300 es
in vec2 aPos;
uniform mat4 uPosMatrix;
uniform mat4 uTexMatrix;
uniform mat4 uMatteMatrix;
out vec2 vTex;
out vec2 vQuad;
out vec2 vMatte;
void main() {
    gl_Position = uPosMatrix * vec4(aPos, 0.0, 1.0);
    vTex = (uTexMatrix * vec4(aPos, 0.0, 1.0)).xy;
    vQuad = aPos;
    vMatte = (uMatteMatrix * vec4(aPos, 0.0, 1.0)).xy;
}
"""

    /**
     * Shape masks (VID-12), the formulas of [com.vedit.core.model.visual.MaskMath]: the quad point is taken to the
     * mask's own frame in pixels ([uMaskRow0], [uMaskRow1]), the shape's signed distance there is turned into
     * coverage over a soft edge of [uMaskFeather] pixels. Shape 0 is no mask, so unmasked layers cost one branch.
     */
    private const val MASK = """
uniform int uMaskShape; // 0 none, 1 linear, 2 mirror, 3 circle, 4 rectangle
uniform vec3 uMaskRow0;
uniform vec3 uMaskRow1;
uniform vec2 uMaskHalf;
uniform float uMaskRound;
uniform float uMaskFeather;
uniform int uMaskInvert;
in vec2 vQuad;
float maskCoverage() {
    if (uMaskShape == 0) return 1.0;
    vec3 q = vec3(vQuad, 1.0);
    vec2 p = vec2(dot(uMaskRow0, q), dot(uMaskRow1, q));
    float d;
    if (uMaskShape == 1) d = p.y;
    else if (uMaskShape == 2) d = abs(p.y) - uMaskHalf.y;
    else if (uMaskShape == 3) d = (length(p / uMaskHalf) - 1.0) * min(uMaskHalf.x, uMaskHalf.y);
    else {
        vec2 r = abs(p) - uMaskHalf + uMaskRound;
        d = length(max(r, 0.0)) + min(max(r.x, r.y), 0.0) - uMaskRound;
    }
    float c = smoothstep(0.0, 1.0, 0.5 - d / uMaskFeather);
    return uMaskInvert == 1 ? 1.0 - c : c;
}
"""

    /**
     * Opacity (VID-05) and blend modes (VID-08), shared by every layer shader. Normal: premultiplied
     * output, composited by GL blending (ONE, ONE_MINUS_SRC_ALPHA). Other modes: the canvas so far is
     * bound as [uDst] (a copy, since a texture can't be read while drawn into); the shader reads the
     * backdrop under this pixel and writes `mix(backdrop, B(backdrop, source), alpha)` with blending off.
     * The formulas are the separable W3C modes, the same as BlendMath in :core:model.
     */
    private const val FINISH = """
$MASK
uniform float uOpacity;
uniform int uBlend; // 0 normal, 1 multiply, 2 screen, 3 overlay, 4 lighten, 5 darken
uniform sampler2D uDst;
vec3 blendFn(vec3 cb, vec3 cs) {
    if (uBlend == 1) return cb * cs;
    if (uBlend == 2) return cb + cs - cb * cs;
    if (uBlend == 3) return mix(2.0 * cb * cs, 1.0 - 2.0 * (1.0 - cb) * (1.0 - cs), step(0.5000001, cb));
    if (uBlend == 4) return max(cb, cs);
    if (uBlend == 5) return min(cb, cs);
    return cs;
}
vec4 finish(vec4 src) {
    src *= maskCoverage();
    float a = src.a * uOpacity;
    if (uBlend == 0) return src * uOpacity;
    vec3 cs = src.a > 0.0 ? src.rgb / src.a : vec3(0.0);
    vec3 cb = texelFetch(uDst, ivec2(gl_FragCoord.xy), 0).rgb;
    return vec4(mix(cb, blendFn(cb, cs), a), 1.0);
}
"""

    /** SDR video from a SurfaceTexture: the driver converts YUV to RGB with the stream's own matrix. */
    val VIDEO_SDR = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
uniform samplerExternalOES uTex;
in vec2 vTex;
out vec4 outColor;
$FINISH
void main() {
    outColor = finish(vec4(texture(uTex, vTex).rgb, 1.0));
}
"""

    /**
     * Packed-alpha videos (AI-06): the picture is sampled at [vTex] and its alpha, stored as grey in the other half of the
     * same frame, at [vMatte] ([com.vedit.engine.render.plan.TexCoords.packed]). One decoder, so picture and matte can't
     * drift apart. The result is premultiplied like a photo's.
     */
    val VIDEO_SDR_PACKED = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
uniform samplerExternalOES uTex;
in vec2 vTex;
in vec2 vMatte;
out vec4 outColor;
$FINISH
void main() {
    float a = clamp(texture(uTex, vMatte).g, 0.0, 1.0);
    outColor = finish(vec4(texture(uTex, vTex).rgb * a, a));
}
"""

    /** Photos: premultiplied RGBA bitmaps uploaded as 2D textures. */
    val PHOTO = """#version 300 es
precision highp float;
uniform sampler2D uTex;
in vec2 vTex;
out vec4 outColor;
$FINISH
void main() {
    outColor = finish(texture(uTex, vTex));
}
"""

    private const val TONE_MAP = """
uniform int uTransfer; // 1 = PQ, 2 = HLG
const float PQ_M1 = 0.1593017578125;
const float PQ_M2 = 78.84375;
const float PQ_C1 = 0.8359375;
const float PQ_C2 = 18.8515625;
const float PQ_C3 = 18.6875;
vec3 pqToNits(vec3 e) {
    vec3 p = pow(clamp(e, 0.0, 1.0), vec3(1.0 / PQ_M2));
    return 10000.0 * pow(max(p - PQ_C1, 0.0) / (PQ_C2 - PQ_C3 * p), vec3(1.0 / PQ_M1));
}
float nitsToPq(float nits) {
    float y = pow(clamp(nits / 10000.0, 0.0, 1.0), PQ_M1);
    return pow((PQ_C1 + PQ_C2 * y) / (1.0 + PQ_C3 * y), PQ_M2);
}
vec3 hlgToNits(vec3 e) {
    const float a = 0.17883277;
    const float b = 0.28466892;
    const float c = 0.55991073;
    e = clamp(e, 0.0, 1.0);
    vec3 scene = mix(e * e / 3.0, (exp((e - c) / a) + b) / 12.0, step(0.5, e));
    float ys = dot(scene, vec3(0.2627, 0.6780, 0.0593));
    return 1000.0 * pow(max(ys, 1e-6), 0.2) * scene;
}
float eetf(float nits) {
    float srcPeak = nitsToPq(1000.0);
    float target = nitsToPq(203.0) / srcPeak;
    float e = min(nitsToPq(nits) / srcPeak, 1.0);
    float ks = 1.5 * target - 0.5;
    if (e > ks) {
        float t = (e - ks) / (1.0 - ks);
        float t2 = t * t;
        float t3 = t2 * t;
        e = (2.0 * t3 - 3.0 * t2 + 1.0) * ks + (t3 - 2.0 * t2 + t) * (1.0 - ks) + (-2.0 * t3 + 3.0 * t2) * target;
    }
    return pqToNits(vec3(e * srcPeak)).x;
}
const mat3 BT2020_TO_BT709 = mat3(
    1.6605, -0.1246, -0.0182,
    -0.5876, 1.1329, -0.1006,
    -0.0728, -0.0083, 1.1187);
vec3 bt709Oetf(vec3 l) {
    return mix(4.5 * l, 1.099 * pow(l, vec3(0.45)) - 0.099, step(0.018, l));
}
vec3 toneMap(vec3 signal) {
    vec3 nits = uTransfer == 1 ? pqToNits(signal) : hlgToNits(signal);
    float m = max(max(nits.r, nits.g), nits.b);
    vec3 mapped = m > 0.0 ? nits * (eetf(m) / m) : vec3(0.0);
    vec3 linear709 = clamp(BT2020_TO_BT709 * (mapped / 203.0), 0.0, 1.0);
    return bt709Oetf(linear709);
}
"""

    /**
     * HDR through GL_EXT_YUV_target: the raw 10-bit YUV is sampled and converted with the BT.2020 matrix
     * here, so the result doesn't depend on how the driver would convert an HDR buffer.
     */
    val VIDEO_HDR_YUV = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
#extension GL_EXT_YUV_target : require
precision highp float;
uniform __samplerExternal2DY2YEXT uTex;
uniform int uFullRange;
in vec2 vTex;
out vec4 outColor;
$TONE_MAP
$FINISH
void main() {
    vec3 yuv = texture(uTex, vTex).xyz;
    float y = uFullRange == 1 ? yuv.x : (yuv.x - 0.0627) * 1.1678;
    vec2 c = uFullRange == 1 ? yuv.yz - 0.5 : (yuv.yz - 0.5) * 1.1417;
    vec3 rgb = vec3(y + 1.4746 * c.y, y - 0.16455 * c.x - 0.57135 * c.y, y + 1.8814 * c.x);
    outColor = finish(vec4(toneMap(clamp(rgb, 0.0, 1.0)), 1.0));
}
"""

    /** HDR fallback when GL_EXT_YUV_target is missing: the driver's RGB is taken as the PQ/HLG signal. */
    val VIDEO_HDR_RGB = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
uniform samplerExternalOES uTex;
in vec2 vTex;
out vec4 outColor;
$TONE_MAP
$FINISH
void main() {
    outColor = finish(vec4(toneMap(texture(uTex, vTex).rgb), 1.0));
}
"""

    /** 9-tap Gaussian along [uStep] with linear sampling (background blur, VID-06). */
    const val BLUR = """#version 300 es
precision mediump float;
uniform sampler2D uTex;
uniform vec2 uStep;
in vec2 vTex;
out vec4 outColor;
void main() {
    vec4 s = texture(uTex, vTex) * 0.2270270270;
    s += (texture(uTex, vTex + uStep * 1.3846153846) + texture(uTex, vTex - uStep * 1.3846153846)) * 0.3162162162;
    s += (texture(uTex, vTex + uStep * 3.2307692308) + texture(uTex, vTex - uStep * 3.2307692308)) * 0.0702702703;
    outColor = s;
}
"""
}
