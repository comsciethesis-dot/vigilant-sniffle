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
    const val VERTEX = """#version 300 es
in vec2 aPos;
uniform vec4 uRect;
uniform mat4 uTexMatrix;
out vec2 vTex;
void main() {
    gl_Position = vec4(mix(uRect.x, uRect.z, aPos.x), mix(uRect.y, uRect.w, aPos.y), 0.0, 1.0);
    vTex = (uTexMatrix * vec4(aPos, 0.0, 1.0)).xy;
}
"""

    /** SDR video from a SurfaceTexture: the driver converts YUV to RGB with the stream's own matrix. */
    const val VIDEO_SDR = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision mediump float;
uniform samplerExternalOES uTex;
in vec2 vTex;
out vec4 outColor;
void main() {
    outColor = vec4(texture(uTex, vTex).rgb, 1.0);
}
"""

    /** Photos: premultiplied RGBA bitmaps uploaded as 2D textures. */
    const val PHOTO = """#version 300 es
precision mediump float;
uniform sampler2D uTex;
in vec2 vTex;
out vec4 outColor;
void main() {
    outColor = texture(uTex, vTex);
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
void main() {
    vec3 yuv = texture(uTex, vTex).xyz;
    float y = uFullRange == 1 ? yuv.x : (yuv.x - 0.0627) * 1.1678;
    vec2 c = uFullRange == 1 ? yuv.yz - 0.5 : (yuv.yz - 0.5) * 1.1417;
    vec3 rgb = vec3(y + 1.4746 * c.y, y - 0.16455 * c.x - 0.57135 * c.y, y + 1.8814 * c.x);
    outColor = vec4(toneMap(clamp(rgb, 0.0, 1.0)), 1.0);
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
void main() {
    outColor = vec4(toneMap(texture(uTex, vTex).rgb), 1.0);
}
"""
}
