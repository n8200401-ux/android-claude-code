package dev.prizma.mr.gl

/** Все шейдеры приложения. */
object Shaders {
    private const val HEAD = "#version 300 es\n"
    private const val EXT = "#version 300 es\n#extension GL_OES_EGL_image_external_essl3 : require\n"
    private const val P = "precision highp float;\nprecision highp int;\nprecision mediump sampler2D;\n"

    /**
     * Рука поверх виртуального. Каждая рука видна глазу на своей глубине. Через точку предмета и глаз проводим
     * луч до этой глубины, смотрим, какой пиксель камеры там показан, и если это кисть и она ближе предмета,
     * предмет становится прозрачным: видна настоящая рука.
     */
    private const val HAND = """
uniform mat4 uCamFromWorld;
uniform vec3 uEyeCam;
uniform vec4 uK;
uniform vec2 uHandZ;
uniform float uHandBias;
uniform sampler2D uMask;
float oneHand(vec3 c, float z, bool first) {
    vec3 d = c - uEyeCam;
    if (z <= 0.0 || d.z > -0.01) return 0.0;
    vec3 h = uEyeCam + d * ((-z - uEyeCam.z) / d.z);
    vec2 uv = vec2(uK.x * h.x / z + uK.z, -uK.y * h.y / z + uK.w);
    if (uv.x < 0.0 || uv.y < 0.0 || uv.x > 1.0 || uv.y > 1.0) return 0.0;
    vec2 m = texture(uMask, uv).rg;
    return (first ? m.r : m.g) * smoothstep(-0.05, 0.03, -c.z - z + uHandBias);
}
float hand(vec3 world) {
    if (uHandZ.x <= 0.0 && uHandZ.y <= 0.0) return 0.0;
    vec3 c = (uCamFromWorld * vec4(world, 1.0)).xyz;
    return max(oneHand(c, uHandZ.x, true), oneHand(c, uHandZ.y, false));
}
"""

    const val WORLD_VS = HEAD + """
layout(location=0) in vec3 aPos;
layout(location=1) in vec2 aUv;
uniform mat4 uModel;
uniform mat4 uViewProj;
out vec3 vWorld;
out vec2 vUv;
void main() {
    vec4 w = uModel * vec4(aPos, 1.0);
    vWorld = w.xyz;
    vUv = aUv;
    gl_Position = uViewProj * w;
}
"""

    /** Видео с камеры на рельефе комнаты: тангенсы углов и 1/расстояние. За краем кадра картинка плавно темнеет. */
    const val PASS_VS = HEAD + """
layout(location=0) in vec3 aPos;
uniform mat4 uViewProj;
uniform mat4 uCam;
out vec2 vTan;
void main() {
    vTan = aPos.xy;
    float d = 1.0 / aPos.z;
    gl_Position = uViewProj * (uCam * vec4(aPos.xy * d, -d, 1.0));
    // Настоящая комната всегда позади виртуального: глубина не пишется, но и обрезаться ей нельзя.
    gl_Position.z = 0.0;
}
"""
    const val PASS_FS = EXT + P + """
uniform samplerExternalOES uTex;
uniform sampler2D uMask;
uniform float uMaskOn;
uniform vec4 uK;
uniform vec3 uTexU;
uniform vec3 uTexV;
uniform float uDim;
uniform float uEdge;
uniform int uLook;
uniform vec2 uTexel;
in vec2 vTan;
out vec4 o;
float grey(vec3 c) { return dot(c, vec3(0.30, 0.59, 0.11)); }
vec3 look(vec3 c, vec2 uv) {
    if (uLook == 1) {
        // Ночь: тёмные места вытягиваются сильнее светлых.
        float l = grey(c);
        return mix(vec3(l), c, 0.6) * (1.0 + 3.2 * exp(-l * 4.0)) * vec3(0.92, 1.05, 0.92);
    }
    if (uLook == 4) return vec3(grey(c));
    vec2 e = uTexel * 1.6;
    float a = grey(texture(uTex, uv + vec2(e.x, 0.0)).rgb) - grey(texture(uTex, uv - vec2(e.x, 0.0)).rgb);
    float b = grey(texture(uTex, uv + vec2(0.0, e.y)).rgb) - grey(texture(uTex, uv - vec2(0.0, e.y)).rgb);
    float edge = length(vec2(a, b));
    if (uLook == 2) return c * 0.12 + smoothstep(0.03, 0.28, edge) * (0.55 + 0.45 * cos(vec3(0.0, 2.1, 4.2) + atan(b, a) + uv.xyx * 3.0)) * 1.3;
    // Комикс: краски ступенями и чёрный контур.
    float l = grey(c);
    vec3 flat_ = clamp(mix(vec3(l), c, 1.7), 0.0, 1.0) * (floor(l * 5.0 + 0.5) / 5.0 + 0.12) / max(l, 0.08);
    return clamp(flat_, 0.0, 1.0) * (1.0 - smoothstep(0.10, 0.22, edge));
}
void main() {
    vec2 img = vec2(uK.x * vTan.x + uK.z, -uK.y * vTan.y + uK.w);
    vec2 uv = vec2(dot(uTexU, vec3(img, 1.0)), dot(uTexV, vec3(img, 1.0)));
    vec2 c = clamp(uv, 0.002, 0.998);
    vec3 rgb = texture(uTex, c).rgb;
    if (uLook > 0) rgb = look(rgb, c);
    vec2 off = abs(uv - c);
    float out_ = length(off * vec2(1.6, 1.0));
    float dim = uDim;
    if (uMaskOn > 0.5 && dim < 0.99) { vec2 m = texture(uMask, clamp(img, 0.0, 1.0)).rg; dim = mix(dim, 1.0, max(m.r, m.g)); }
    rgb *= dim * mix(1.0, exp(-out_ * 16.0), uEdge);
    o = vec4(rgb, 1.0);
}
"""
    /** Лупа: увеличенная середина кадра. Режимы помогают прочитать мелкий текст при плохом свете и слабом зрении. */
    const val LOUPE_VS = HEAD + """
layout(location=0) in vec2 aPos;
out vec2 vPos;
void main() { vPos = aPos; gl_Position = vec4(aPos.x, -aPos.y, 0.0, 1.0); }
"""
    const val LOUPE_FS = EXT + P + """
uniform samplerExternalOES uTex;
uniform vec4 uK;
uniform vec3 uTexU;
uniform vec3 uTexV;
uniform vec2 uRoll;
uniform vec2 uHalf;
uniform int uMode;
uniform float uGain;
in vec2 vPos;
out vec4 o;
vec3 at(vec2 p) {
    vec2 t = p * uHalf;
    t = vec2(uRoll.x * t.x - uRoll.y * t.y, uRoll.y * t.x + uRoll.x * t.y);
    vec2 img = vec2(uK.x * t.x + uK.z, -uK.y * t.y + uK.w);
    return texture(uTex, clamp(vec2(dot(uTexU, vec3(img, 1.0)), dot(uTexV, vec3(img, 1.0))), 0.002, 0.998)).rgb;
}
float grey(vec3 c) { return dot(c, vec3(0.30, 0.59, 0.11)); }
void main() {
    vec3 c = at(vPos);
    vec3 near = (at(vPos + vec2(0.006, 0.0)) + at(vPos - vec2(0.006, 0.0)) + at(vPos + vec2(0.0, 0.009)) + at(vPos - vec2(0.0, 0.009))) * 0.25;
    c += (c - near) * 0.9;
    if (uMode == 0) { o = vec4(clamp(c * uGain, 0.0, 1.0), 1.0); return; }
    // Яркость вокруг точки: буквы отделяются от бумаги даже там, где легла тень.
    float mean = 0.0;
    for (int i = 0; i < 12; i++) { float a = float(i) * 0.5236; mean += grey(at(vPos + vec2(cos(a), sin(a) * 1.6) * (i % 2 == 0 ? 0.10 : 0.22))); }
    mean /= 12.0;
    float k = clamp((grey(c) - mean) * 4.0 * uGain + 0.62, 0.0, 1.0);
    if (uMode == 1) o = vec4(clamp(mix(vec3(k), c * uGain * k / max(grey(c), 0.1), 0.35), 0.0, 1.0), 1.0);
    else if (uMode == 2) o = vec4(vec3(1.0 - k), 1.0);
    else o = vec4(vec3(1.0, 0.86, 0.1) * (1.0 - k), 1.0);
}
"""

    /** Дыра в комнате: рисует только трафарет, руку перед дверью не трогает. */
    const val HOLE_FS = HEAD + P + HAND + """
in vec3 vWorld;
out vec4 o;
void main() { if (hand(vWorld) > 0.5) discard; o = vec4(0.0); }
"""

    /** Другие миры: море на закате, чужая планета, сияние над снегом, коралловый риф. Всё считается по лучу взгляда. */
    const val WORLD_FS = HEAD + P + """
uniform int uKind;
uniform float uTime;
uniform vec3 uFrom;
in vec3 vDir;
out vec4 o;
float h2(vec2 p) { p = fract(p * vec2(0.1031, 0.1030)); p += dot(p, p.yx + 33.33); return fract((p.x + p.y) * p.x); }
float n2(vec2 x) { vec2 i = floor(x), f = fract(x); f = f*f*(3.0-2.0*f); return mix(mix(h2(i), h2(i+vec2(1,0)), f.x), mix(h2(i+vec2(0,1)), h2(i+vec2(1,1)), f.x), f.y); }
float f2(vec2 p) { return n2(p) * 0.55 + n2(p * 2.1 + 5.3) * 0.28 + n2(p * 4.3 + 9.1) * 0.17; }
float h3(vec3 p) { p = fract(p * vec3(0.1031, 0.1030, 0.0973)); p += dot(p, p.yxz + 33.33); return fract((p.x + p.y) * p.z); }
vec3 stars(vec3 d, float amount) {
    vec3 p = d * 120.0, i = floor(p);
    float r = h3(i);
    return r > 1.0 - 0.012 * amount ? vec3(1.0 - smoothstep(0.0, 0.10 + 0.2 * fract(r * 971.0), length(fract(p) - 0.5))) * (0.7 + 0.3 * sin(uTime * 2.0 + r * 900.0)) : vec3(0.0);
}
// ----- море -----
const vec3 SUN = normalize(vec3(0.12, 0.10, -1.0));
vec3 dusk(vec3 d) {
    float y = max(d.y, 0.0);
    vec3 c = mix(vec3(1.0, 0.52, 0.22), vec3(0.62, 0.30, 0.42), smoothstep(0.0, 0.22, y));
    c = mix(c, vec3(0.13, 0.17, 0.38), smoothstep(0.12, 0.75, y));
    float s = max(dot(d, SUN), 0.0);
    c += vec3(1.0, 0.55, 0.22) * pow(s, 22.0) * 0.55 + vec3(1.0, 0.86, 0.6) * smoothstep(0.9988, 0.9993, s) * 1.4;
    float cl = f2(d.xz / (y + 0.16) * vec2(0.8, 2.2) + uTime * 0.012);
    c = mix(c, vec3(1.0, 0.62, 0.45) * (0.65 + 0.5 * pow(s, 4.0)), smoothstep(0.48, 0.78, cl) * smoothstep(0.02, 0.16, y) * 0.7);
    return c + stars(d, smoothstep(0.4, 0.9, y));
}
vec3 sea(vec3 d) {
    if (d.y > -0.0008) return dusk(d);
    float t = uFrom.y / -d.y;
    vec2 p = uFrom.xz + d.xz * t;
    float far = exp(-t * 0.035);
    vec2 q = p * 0.9;
    float e = 0.35;
    vec2 m = vec2(uTime * 0.35, uTime * 0.22);
    float a = f2(q + m) + 0.5 * n2(q * 3.1 - m * 1.7);
    float bx = f2(q + vec2(e, 0.0) + m) + 0.5 * n2((q + vec2(e, 0.0)) * 3.1 - m * 1.7);
    float bz = f2(q + vec2(0.0, e) + m) + 0.5 * n2((q + vec2(0.0, e)) * 3.1 - m * 1.7);
    vec3 n = normalize(vec3((a - bx) * 0.55 * (0.15 + far), 1.0, (a - bz) * 0.55 * (0.15 + far)));
    vec3 r = reflect(d, n); r.y = abs(r.y);
    float fres = 0.04 + 0.96 * pow(1.0 - max(dot(n, -d), 0.0), 5.0);
    vec3 c = mix(vec3(0.02, 0.09, 0.13), dusk(r) , clamp(fres, 0.0, 1.0));
    c += vec3(1.0, 0.6, 0.3) * pow(max(dot(r, SUN), 0.0), 160.0) * 1.6;
    // Берег у ног.
    float shore = p.y - uFrom.z * 0.0;
    float edge = -3.2 + 0.35 * sin(uTime * 0.55) + 0.5 * n2(vec2(p.x * 0.6, uTime * 0.05));
    float sand = smoothstep(edge - 0.1, edge + 0.6, shore);
    float foam = smoothstep(0.35, 0.0, abs(shore - edge)) * (0.5 + 0.5 * n2(p * 9.0 + uTime * 0.4)) + smoothstep(0.75, 0.9, n2(vec2(p.x * 0.5, shore * 1.5 - uTime * 0.5))) * smoothstep(-9.0, -3.5, shore) * step(shore, edge) * 0.35;
    vec3 beach = mix(vec3(0.42, 0.30, 0.24), vec3(0.72, 0.52, 0.38), n2(p * 3.0) * 0.4 + n2(p * 60.0) * 0.3) * (0.75 + 0.25 * smoothstep(0.0, 1.2, shore - edge));
    c = mix(c, beach, sand);
    return mix(c, vec3(1.0, 0.86, 0.76), clamp(foam, 0.0, 1.0) * 0.8);
}
// ----- чужая планета -----
vec3 alienSky(vec3 d) {
    float y = max(d.y, 0.0);
    vec3 c = mix(vec3(0.95, 0.62, 0.50), vec3(0.16, 0.12, 0.34), smoothstep(0.0, 0.6, y)) + stars(d, 1.0) * smoothstep(0.1, 0.5, y);
    vec3 pc = normalize(vec3(-0.45, 0.42, -1.0));
    float r = 0.30;
    float k = dot(d, pc);
    vec3 off = d - pc * k;
    float q = length(off) / k;
    vec3 sun = normalize(vec3(0.8, 0.35, -0.4));
    // Кольцо планеты: пересечение взгляда с наклонённой плоскостью.
    vec3 rn = normalize(vec3(0.25, 0.95, 0.35));
    float tr = dot(pc, rn) / dot(d, rn);
    vec3 rp = d * tr - pc;
    float rr = length(rp) / r;
    float ring = tr > 0.0 ? smoothstep(1.25, 1.32, rr) * (1.0 - smoothstep(2.15, 2.25, rr)) * (0.35 + 0.65 * n2(vec2(rr * 22.0, 3.0))) : 0.0;
    bool inside = k > 0.0 && q < r;
    if (inside) {
        vec3 n = normalize(off / k + pc * -sqrt(max(r * r - q * q, 0.0)));
        float band = sin(dot(n, rn) * 14.0 + f2(n.xy * 5.0) * 2.0) * 0.5 + 0.5;
        vec3 g = mix(vec3(0.85, 0.66, 0.46), vec3(0.62, 0.38, 0.34), band) * (0.10 + 0.95 * max(dot(n, sun), 0.0));
        float edge = smoothstep(r, r * 0.985, q);
        c = mix(c, g + c * 0.25, edge);
        if (tr > 1.0) ring = 0.0;
    }
    c = mix(c, vec3(0.95, 0.84, 0.70), ring * 0.75);
    float ridge = 0.05 + 0.10 * f2(vec2(atan(d.x, -d.z) * 5.0, 1.0)) ;
    float ridge2 = 0.02 + 0.06 * f2(vec2(atan(d.x, -d.z) * 9.0, 7.0));
    c = mix(c, vec3(0.50, 0.26, 0.30), smoothstep(ridge + 0.004, ridge, d.y));
    return mix(c, vec3(0.36, 0.17, 0.22), smoothstep(ridge2 + 0.004, ridge2, d.y));
}
vec3 alien(vec3 d) {
    if (d.y > -0.002) return alienSky(d);
    float t = uFrom.y / -d.y;
    vec2 p = uFrom.xz + d.xz * t;
    float w = sin((p.x + f2(p * 0.4) * 5.0) * 5.0 + p.y * 1.5) * 0.5 + 0.5;
    vec3 c = mix(vec3(0.48, 0.24, 0.20), vec3(0.80, 0.46, 0.32), w * 0.5 + f2(p * 1.3) * 0.5);
    vec2 cell = floor(p * 0.8);
    float rock = h2(cell);
    if (rock > 0.80) { float q = length(fract(p * 0.8) - 0.5 + (rock - 0.9) * 1.5); c = mix(vec3(0.25, 0.42, 0.55) * (0.6 + 1.2 * n2(p * 14.0)), c, smoothstep(0.10, 0.16, q)); c += vec3(0.1, 0.5, 0.6) * smoothstep(0.35, 0.0, q) * (0.5 + 0.5 * sin(uTime + rock * 90.0)) * 0.6; }
    return mix(alienSky(vec3(d.x, 0.0, d.z)), c, exp(-t * 0.03));
}
// ----- север -----
vec3 northSky(vec3 d) {
    float y = max(d.y, 0.0);
    vec3 c = mix(vec3(0.05, 0.10, 0.20), vec3(0.008, 0.015, 0.05), smoothstep(0.0, 0.5, y)) + stars(d, 1.6);
    vec3 glow = vec3(0.0);
    for (int i = 0; i < 3; i++) {
        float k = float(i);
        vec2 p = d.xz / (d.y + 0.22) * (0.9 + k * 0.22);
        float x = p.x + 0.7 * sin(p.y * 1.3 + uTime * 0.11 + k * 2.0) + 0.5 * n2(p * 1.6 + uTime * 0.05 + k);
        float band = exp(-pow((x - 0.6 + k * 0.7) * 2.6, 2.0));
        float rays = 0.45 + 0.55 * n2(vec2(p.y * 9.0 + x * 3.0, uTime * 0.35 + k * 5.0));
        glow += band * rays * mix(vec3(0.10, 0.95, 0.50), vec3(0.45, 0.25, 0.95), clamp(y * 1.4 + k * 0.15, 0.0, 1.0));
    }
    c += glow * smoothstep(0.03, 0.26, y) * 1.35;
    float a = atan(d.x, -d.z) * 34.0;
    float tree = 0.0;
    for (int i = 0; i < 2; i++) { float s = a * (i == 0 ? 1.0 : 1.7) + float(i) * 13.0; float id = floor(s); float hgt = 0.05 + 0.07 * h2(vec2(id, float(i))); float w = abs(fract(s) - 0.5) * 2.0; tree = max(tree, smoothstep(0.0, 0.01, hgt * (1.0 - w * (0.75 + 0.25 * sin(d.y * 420.0))) - d.y)); }
    return mix(c, vec3(0.012, 0.022, 0.035), tree);
}
vec3 north(vec3 d) {
    if (d.y > 0.0) return northSky(d);
    float t = uFrom.y / max(-d.y, 0.001);
    vec2 p = uFrom.xz + d.xz * t;
    float b = f2(p * 0.5) + 0.3 * n2(p * 2.0);
    vec3 c = mix(vec3(0.10, 0.17, 0.27), vec3(0.24, 0.36, 0.46), b) + vec3(0.02, 0.12, 0.08) * (0.6 + 0.4 * sin(uTime * 0.2));
    c += step(0.985, h2(floor(p * 60.0))) * 0.35 * exp(-t * 0.3);
    return mix(vec3(0.03, 0.06, 0.11), c, exp(-t * 0.05));
}
// ----- риф -----
vec3 reef(vec3 d) {
    vec3 water = mix(vec3(0.01, 0.10, 0.22), vec3(0.10, 0.52, 0.66), smoothstep(-0.7, 0.9, d.y));
    float shaft = n2(vec2(atan(d.x, -d.z) * 6.0 + uTime * 0.05, uTime * 0.12)) * smoothstep(-0.2, 0.9, d.y);
    vec3 c = water + vec3(0.25, 0.42, 0.40) * shaft * shaft;
    if (d.y > 0.02) {
        // Поверхность воды изнутри.
        vec2 s = d.xz * (5.0 / d.y) + uFrom.xz;
        float w = f2(s * 0.7 + uTime * 0.25);
        c += vec3(0.55, 0.75, 0.70) * smoothstep(0.55, 0.85, w) * smoothstep(0.05, 0.7, d.y) * 0.8;
    } else if (d.y < -0.002) {
        float t = uFrom.y / -d.y;
        vec2 p = uFrom.xz + d.xz * t;
        float ca = pow(1.0 - abs(n2(p * 2.2 + uTime * 0.3) + n2(p * 2.7 - uTime * 0.25) - 1.0), 6.0);
        vec3 sand = mix(vec3(0.44, 0.46, 0.36), vec3(0.62, 0.62, 0.48), f2(p * 2.0)) + ca * 0.35;
        vec2 cell = floor(p * 0.9);
        float id = h2(cell + 4.0);
        if (id > 0.55) {
            float q = length(fract(p * 0.9) - 0.5 - (id - 0.77) * 0.6);
            vec3 coral = 0.5 + 0.5 * cos(vec3(0.0, 1.9, 3.7) + id * 41.0);
            float bump = n2(p * 16.0);
            sand = mix(coral * (0.45 + 0.7 * bump), sand, smoothstep(0.16, 0.24, q + bump * 0.06));
        }
        c = mix(water, sand * vec3(0.45, 0.85, 0.95), exp(-t * 0.16));
    }
    vec2 b = vec2(atan(d.x, -d.z) * 14.0, d.y * 14.0 - uTime * 0.7);
    float id = h2(floor(b));
    if (id > 0.93) c += (1.0 - smoothstep(0.03, 0.05 + 0.10 * fract(id * 77.0), length(fract(b) - 0.5))) * 0.22;
    return c;
}
void main() {
    vec3 d = normalize(vDir);
    vec3 c = uKind == 0 ? sea(d) : uKind == 1 ? alien(d) : uKind == 2 ? north(d) : reef(d);
    o = vec4(clamp(c, 0.0, 1.0), 1.0);
}
"""

    /** Небесные точки и линии: направления вместо координат, глубины у них нет. */
    const val DOME_VS = HEAD + """
layout(location=0) in vec3 aDir;
layout(location=1) in vec4 aColor;
layout(location=2) in float aSize;
uniform mat4 uViewProj;
uniform mat3 uTurn;
uniform vec3 uEyePos;
uniform float uPixel;
uniform float uTime;
out vec4 vColor;
out vec3 vWorld;
void main() {
    vec3 d = uTurn * aDir;
    vWorld = uEyePos + d * 40.0;
    gl_Position = uViewProj * vec4(uEyePos + d * 40.0, 1.0);
    float below = smoothstep(-0.03, 0.02, d.y);
    float twinkle = aSize > 0.0 ? 0.88 + 0.12 * sin(uTime * (2.0 + 3.0 * fract(aDir.x * 91.7)) + aDir.y * 900.0) : 1.0;
    vColor = vec4(aColor.rgb, aColor.a * mix(0.16, 1.0, below) * twinkle);
    gl_PointSize = max(aSize * uPixel, 1.6);
}
"""
    const val DOME_FS = HEAD + P + HAND + """
in vec3 vWorld;
uniform float uRound;
uniform float uAlpha;
in vec4 vColor;
out vec4 o;
void main() {
    float a = vColor.a * uAlpha * (1.0 - hand(vWorld));
    if (uRound > 0.5) { float r = length(gl_PointCoord - 0.5) * 2.0; a *= max(1.0 - smoothstep(0.35, 0.65, r), (1.0 - smoothstep(0.0, 1.0, r)) * 0.55); }
    o = vec4(vColor.rgb * a, a);
}
"""

    /** Точки в комнате: искры, снег, лампочки. Размер задан в метрах. */
    const val DOTS_VS = HEAD + """
layout(location=0) in vec3 aPos;
layout(location=1) in vec4 aColor;
layout(location=2) in float aSize;
uniform mat4 uViewProj;
uniform float uPixel;
out vec4 vColor;
out vec3 vWorld;
void main() {
    vWorld = aPos;
    gl_Position = uViewProj * vec4(aPos, 1.0);
    float px = aSize * uPixel / max(gl_Position.w, 0.05);
    // Точка мельче пикселя не мигает, а просто бледнеет.
    vColor = vec4(aColor.rgb, aColor.a * min(1.0, px * px / 3.0));
    gl_PointSize = clamp(px, 1.8, 200.0);
}
"""
    const val DOTS_FS = HEAD + P + HAND + """
in vec3 vWorld;
in vec4 vColor;
uniform float uGlow;
out vec4 o;
void main() {
    float r = length(gl_PointCoord - 0.5) * 2.0;
    float a = vColor.a * (1.0 - hand(vWorld));
    // Свет складывается с комнатой, снег её закрывает.
    float core = 1.0 - smoothstep(0.16, 0.42, r), halo = pow(max(1.0 - r, 0.0), 2.0) * 0.55;
    a *= uGlow > 0.5 ? max(core, halo) : 1.0 - smoothstep(0.55, 1.0, r);
    o = vec4(vColor.rgb * a, a * (1.0 - uGlow));
}
"""

    /** Кисть поверх виртуальной сцены, где видео с камеры выключено. */
    const val HANDS_ONLY_FS = EXT + P + """
uniform samplerExternalOES uTex;
uniform sampler2D uMask;
uniform vec4 uK;
uniform vec3 uTexU;
uniform vec3 uTexV;
in vec2 vTan;
out vec4 o;
void main() {
    vec2 img = vec2(uK.x * vTan.x + uK.z, -uK.y * vTan.y + uK.w);
    if (img.x < 0.0 || img.y < 0.0 || img.x > 1.0 || img.y > 1.0) discard;
    vec2 m = texture(uMask, img).rg;
    float a = max(m.r, m.g);
    if (a < 0.01) discard;
    vec2 uv = vec2(dot(uTexU, vec3(img, 1.0)), dot(uTexV, vec3(img, 1.0)));
    o = vec4(texture(uTex, uv).rgb, a);
}
"""

    /** Окно: скруглённые углы, рука поверх, сглаженный край. uView это прямоугольник картинки для этого глаза. */
    const val PANEL_FS = HEAD + P + HAND + """
uniform sampler2D uTex;
uniform vec2 uSize;
uniform float uRadius;
uniform float uAlpha;
uniform vec4 uView;
uniform float uGlow;
in vec3 vWorld;
in vec2 vUv;
out vec4 o;
void main() {
    vec2 p = (vUv - 0.5) * uSize;
    vec2 q = abs(p) - uSize * 0.5 + uRadius;
    float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - uRadius;
    float aa = fwidth(d) + 1e-6;
    float a = 1.0 - smoothstep(-aa, 0.0, d);
    if (a < 0.004) discard;
    vec4 c = texture(uTex, uView.xy + vUv * uView.zw);
    float rim = smoothstep(-0.006 - aa, -0.001, d) * uGlow;
    vec3 rgb = mix(c.rgb, vec3(1.0, 0.71, 0.33), rim);
    a *= uAlpha * (1.0 - hand(vWorld));
    o = vec4(rgb * a, a);
}
"""
    /** Деталь пазла: лицо и скошенный край берут цвет из картинки, остальное картон. */
    const val PICTURE_FS = HEAD + P + HAND + """
uniform sampler2D uTex;
uniform vec4 uPlace;
uniform vec4 uLit;
uniform float uFace;
uniform float uGlow;
in vec3 vWorld;
in vec3 vNormal;
in vec3 vLocal;
out vec4 o;
void main() {
    vec2 uv = vec2((vLocal.x + uPlace.x) / uPlace.z + 0.5, 0.5 - (vLocal.y + uPlace.y) / uPlace.w);
    vec3 pic = texture(uTex, uv).rgb;
    vec3 c = vLocal.z > uFace ? pic : vec3(0.60, 0.53, 0.44);
    float l = max(dot(normalize(vNormal), uLit.xyz), 0.0) / uLit.w;
    c = min(c * (0.30 + 0.70 * l), 1.0);
    c = mix(c, vec3(1.0, 0.71, 0.33), uGlow * 0.38);
    float a = 1.0 - hand(vWorld);
    o = vec4(c * a, a);
}
"""
    /** Подпись: текстура с прозрачностью. */
    const val LABEL_FS = HEAD + P + HAND + """
uniform sampler2D uTex;
uniform float uAlpha;
in vec3 vWorld;
in vec2 vUv;
out vec4 o;
void main() {
    o = texture(uTex, vUv) * uAlpha * (1.0 - hand(vWorld));
}
"""

    /** Фигуры интерфейса одной формулой: полоса, кольцо, уголок, крестик, мягкая тень, луч. */
    const val SHAPE_FS = HEAD + P + HAND + """
uniform int uKind;
uniform vec2 uSize;
uniform vec4 uColor;
uniform float uValue;
in vec3 vWorld;
in vec2 vUv;
out vec4 o;
float seg(vec2 p, vec2 a, vec2 b) { vec2 e = b - a; return length(p - a - e * clamp(dot(p - a, e) / dot(e, e), 0.0, 1.0)); }
void main() {
    vec2 p = (vUv - 0.5) * uSize;
    float a;
    vec3 rgb = uColor.rgb;
    float aa = fwidth(p.x) + fwidth(p.y);
    if (uKind == 0) {
        vec2 q = abs(p) - uSize * 0.5 + uSize.y * 0.5;
        float d = length(max(q, 0.0)) - uSize.y * 0.5;
        a = 1.0 - smoothstep(-aa, 0.0, d);
    } else if (uKind == 1) {
        float r = length(p) / (uSize.x * 0.5);
        float w = aa / uSize.x * 2.0;
        float ring = smoothstep(0.62 - w, 0.62, r) * (1.0 - smoothstep(0.80 - w, 0.80, r));
        float dot_ = 1.0 - smoothstep(0.30 - w, 0.30 + w, r);
        float halo = (1.0 - smoothstep(0.5, 1.0, r)) * 0.35;
        a = max(max(ring, dot_), halo);
        rgb = mix(vec3(0.0), rgb, max(ring, dot_));
        if (uValue > 0.0) {
            float ang = atan(p.x, p.y) / 6.28318 + 0.5;
            float arc = smoothstep(0.80, 0.82, r) * (1.0 - smoothstep(0.97, 1.0, r)) * step(ang, uValue);
            rgb = mix(rgb, vec3(1.0, 0.71, 0.33), arc);
            a = max(a, arc);
        }
    } else if (uKind == 2) {
        vec2 c = vUv * uSize;
        float R = uSize.x * 0.62;
        float d = abs(length(c - vec2(R + uSize.x * 0.1)) - R) - uSize.x * 0.055;
        float gate = step(c.x, R + uSize.x * 0.1) * step(c.y, R + uSize.x * 0.1);
        a = (1.0 - smoothstep(-aa, aa, d)) * gate;
    } else if (uKind == 3) {
        float r = uSize.x * 0.5;
        float disc = 1.0 - smoothstep(r - aa * 1.5, r, length(p));
        float k = r * 0.34;
        float d = min(seg(p, vec2(-k), vec2(k)), seg(p, vec2(-k, k), vec2(k, -k)));
        float x = 1.0 - smoothstep(r * 0.09, r * 0.09 + aa, d);
        rgb = mix(uColor.rgb, vec3(1.0), x);
        a = disc;
    } else if (uKind == 4) {
        vec2 q = abs(p) - uSize * 0.5 + uValue;
        float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0);
        a = 1.0 - smoothstep(0.0, uValue, d);
        a *= a;
    } else {
        float across = 1.0 - abs(vUv.x - 0.5) * 2.0;
        a = smoothstep(0.0, 0.7, across) * smoothstep(0.0, 0.25, vUv.y) * (1.0 - 0.55 * vUv.y);
    }
    a *= uColor.a * (1.0 - hand(vWorld));
    if (a < 0.003) discard;
    o = vec4(rgb * a, a);
}
"""

    /** Освещённые предметы. uShadow кладёт их тень на плоскость. */
    const val LIT_VS = HEAD + """
layout(location=0) in vec3 aPos;
layout(location=1) in vec3 aNormal;
// Есть только у кубиков: цвет и затенение углов.
layout(location=2) in vec4 aTint;
uniform mat4 uModel;
uniform mat4 uViewProj;
uniform vec3 uLight;
uniform vec4 uShadowPlane;
uniform float uShadow;
out vec3 vWorld;
out vec3 vNormal;
out vec3 vLocal;
out vec3 vFacet;
out vec4 vTint;
void main() {
    vec4 w = uModel * vec4(aPos, 1.0);
    if (uShadow > 0.5) {
        float h = dot(uShadowPlane.xyz, w.xyz) - uShadowPlane.w;
        w.xyz -= uLight * (h / max(dot(uShadowPlane.xyz, uLight), 0.2));
    }
    vWorld = w.xyz;
    vLocal = aPos;
    vFacet = aNormal;
    vTint = aTint;
    // Вытянутый предмет: нормаль растягивается наоборот, иначе свет ложится неверно.
    mat3 m = mat3(uModel);
    vNormal = normalize(m * (aNormal / max(vec3(dot(m[0], m[0]), dot(m[1], m[1]), dot(m[2], m[2])), 1e-9)));
    gl_Position = uViewProj * w;
}
"""
    const val LIT_FS = HEAD + P + HAND + """
uniform vec3 uLight;
uniform vec3 uEye;
uniform vec4 uColor;
uniform vec4 uColor2;
uniform float uGloss;
uniform float uAmbient;
uniform float uShadow;
uniform int uStyle;
uniform float uParam;
uniform float uEmit;
// Воздушная дымка: цвет и густота на метр.
uniform vec4 uHaze;
in vec3 vWorld;
in vec3 vNormal;
in vec3 vLocal;
in vec3 vFacet;
in vec4 vTint;
out vec4 o;
float hash(vec3 p) { p = fract(p * 0.3183 + 0.1); p *= 17.0; return fract(p.x * p.y * p.z * (p.x + p.y + p.z)); }
float noise(vec3 x) {
    vec3 i = floor(x), f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash(i), hash(i + vec3(1,0,0)), f.x), mix(hash(i + vec3(0,1,0)), hash(i + vec3(1,1,0)), f.x), f.y),
               mix(mix(hash(i + vec3(0,0,1)), hash(i + vec3(1,0,1)), f.x), mix(hash(i + vec3(0,1,1)), hash(i + vec3(1,1,1)), f.x), f.y), f.z);
}
const mat3 TURN = mat3(0.00, 0.80, 0.60, -0.80, 0.36, -0.48, -0.60, -0.48, 0.64);
float fbm(vec3 p) {
    float s = noise(p) * 0.52;
    p = TURN * p * 2.03 + 3.1; s += noise(p) * 0.26;
    p = TURN * p * 2.01 + 1.7; s += noise(p) * 0.14;
    return s + noise(TURN * p * 2.02) * 0.08;
}
void main() {
    float cut = 1.0 - hand(vWorld);
    if (uShadow > 0.5) { o = vec4(0.0, 0.0, 0.0, uColor.a * cut); return; }
    vec3 n = normalize(vNormal);
    vec3 v = normalize(uEye - vWorld);
    vec3 base = uColor.rgb;
    float alpha = uColor.a;
    vec3 emit = vec3(0.0);
    if (uStyle == 1) {
        vec3 q = vLocal * vec3(5.0, 1.2, 5.0);
        float ring = fract((length(q.xz + 0.35) + fbm(q * 2.0) * 0.5) * 3.0);
        base = mix(uColor.rgb, uColor2.rgb, smoothstep(0.1, 0.9, ring) * 0.55 + fbm(vLocal * vec3(60.0, 4.0, 60.0)) * 0.3);
    } else if (uStyle == 2) {
        float bands = uParam > 0.0 ? sin((vLocal.y + fbm(vLocal * 4.0) * 0.12) * uParam * 3.2) * 0.5 + 0.5 : smoothstep(0.46, 0.56, fbm(vLocal * 3.2 + 7.0));
        base = mix(uColor.rgb, uColor2.rgb, bands * 0.85);
        base *= 0.85 + 0.3 * fbm(vLocal * 9.0);
        if (uParam < -0.5) {
            base = mix(base, vec3(0.93), smoothstep(0.80, 0.90, abs(vLocal.y) + fbm(vLocal * 6.0) * 0.12));
            base = mix(base, vec3(1.0), smoothstep(0.55, 0.72, fbm(vLocal * vec3(3.0, 6.0, 3.0) + 21.0)) * 0.75);
        }
    } else if (uStyle == 3) {
        float f = fbm(vLocal * 5.0 + uParam * 0.25) * 0.7 + fbm(vLocal * 11.0 - uParam * 0.4) * 0.3;
        emit = mix(vec3(1.0, 0.42, 0.08), vec3(1.0, 0.93, 0.62), f);
        emit *= 0.85 + 0.5 * pow(max(dot(n, v), 0.0), 0.6);
    } else if (uStyle == 4) {
        float rim = pow(1.0 - max(dot(n, v), 0.0), 2.2);
        base = mix(base, vec3(1.0), rim * 0.35);
        alpha = mix(alpha, 1.0, rim);
    } else if (uStyle == 5) {
        vec3 a = abs(vLocal);
        float seam = min(min(a.x, a.z), abs(length(vLocal.xy - vec2(1.05, 0.0)) - 0.78));
        seam = min(seam, abs(length(vLocal.xy + vec2(1.05, 0.0)) - 0.78));
        base = mix(uColor2.rgb, base, smoothstep(0.022, 0.05, seam)) * (0.92 + 0.16 * noise(vLocal * 60.0));
    } else if (uStyle == 6) {
        float r = length(vLocal.xz);
        alpha *= smoothstep(1.25, 1.32, r) * (1.0 - smoothstep(2.15, 2.25, r)) * (0.55 + 0.45 * noise(vec3(r * 34.0, 0.0, 0.0)));
        n = v;
    } else if (uStyle == 7) {
        if (uParam > 0.0) {
            // Белые полосы с тёмной каймой, как у рыбки-клоуна.
            float s = abs(fract(vLocal.z * uParam * 0.5 + 0.18 * vLocal.y * vLocal.y + 0.30) - 0.5);
            base = mix(vec3(0.05), base, smoothstep(0.17, 0.20, s));
            base = mix(uColor2.rgb, base, smoothstep(0.10, 0.13, s));
        } else base = mix(uColor2.rgb, base, smoothstep(-0.35, 0.15, vLocal.y + 0.08 * sin(vLocal.z * 7.0)));
        base *= 0.97 + 0.05 * sin(vLocal.z * 17.0) * sin(vLocal.y * 15.0);
        base = mix(base, base * 0.75, smoothstep(0.02, 0.0, abs(vLocal.z + 0.48 - 0.2 * vLocal.y * vLocal.y)));
    }
    float glow = uEmit;
    if (uStyle == 9) {
        // Цвет задан в самой сетке: ёлка, игрушки, машинка.
        base = vTint.rgb * min(vTint.a, 1.0);
        if (vTint.a > 1.5) glow = 0.9;
    }
    if (uStyle == 10) {
        // Шерсть: тонкие пряди вдоль тела и мягкий светлый край.
        vec3 q = uParam > 0.5 ? vLocal * vec3(7.0, 6.0, 7.0) : vLocal * vec3(340.0, 340.0, 95.0);
        float s = noise(q) * 0.65 + noise(q * 2.3 + 5.0) * 0.35;
        // Издали отдельные волоски мельче точки экрана и только рябят.
        float near = 1.0 - smoothstep(0.35, 1.1, max(length(dFdx(q)), length(dFdy(q))));
        s = mix(0.5, s, near);
        base = vTint.rgb * (0.70 + 0.42 * s);
        n = normalize(n + (vec3(noise(q + 7.0), noise(q + 19.0), noise(q + 31.0)) - 0.5) * 0.6 * near);
        base += (vTint.rgb * 0.5 + 0.1) * pow(1.0 - max(dot(normalize(vNormal), v), 0.0), 3.0) * 0.4;
    }
    if (uStyle == 8) {
        // Кубики: свой цвет у каждого и скруглённые на вид рёбра.
        vec3 f = abs(fract(vLocal) - 0.5) * (1.0 - abs(vFacet));
        float edge = max(f.x, max(f.y, f.z));
        float line = smoothstep(0.44 - fwidth(edge), 0.5, edge) * clamp(1.6 - fwidth(edge) * 6.0, 0.0, 1.0);
        base = vTint.rgb * min(vTint.a, 1.0) * (1.0 - 0.28 * line);
        if (vTint.a > 1.5) glow = 0.9;
        alpha *= mix(1.0, 1.9, line * step(uColor.a, 0.99));
    }
    float wrap = clamp(dot(n, uLight) * 0.72 + 0.28, 0.0, 1.0);
    float sky = 0.5 + 0.5 * n.y;
    vec3 h = normalize(uLight + v);
    float spec = pow(max(dot(n, h), 0.0), mix(12.0, 90.0, uGloss)) * uGloss;
    float fres = pow(1.0 - max(dot(n, v), 0.0), 4.0) * uGloss * 0.4;
    vec3 rgb = base * (mix(vec3(0.30, 0.28, 0.27), vec3(0.52, 0.55, 0.62), sky) * uAmbient + wrap * vec3(0.80, 0.76, 0.70) * uAmbient) + (spec * 0.8 + fres) * uAmbient;
    rgb = mix(rgb, base, glow) + emit;
    if (uHaze.a > 0.0) rgb = mix(rgb, uHaze.rgb, 1.0 - exp(-length(uEye - vWorld) * uHaze.a));
    alpha *= cut;
    o = vec4(rgb * alpha, alpha);
}
"""

    /** Доска: рисунок из текстуры, подсветка клеток битовыми масками. */
    const val BOARD_FS = HEAD + P + HAND + """
uniform sampler2D uTex;
uniform uvec2 uTargets;
uniform uvec2 uLast;
uniform uvec2 uSelected;
uniform uvec2 uCheck;
uniform uvec2 uHover;
uniform uvec2 uTaken;
uniform float uFrame;
uniform float uTime;
uniform float uAmbient;
in vec3 vWorld;
in vec2 vUv;
out vec4 o;
bool has(uvec2 m, int s) { return ((s < 32 ? m.x >> uint(s) : m.y >> uint(s - 32)) & 1u) == 1u; }
void main() {
    vec3 c = texture(uTex, vUv).rgb;
    vec2 g = vUv * 9.0 - 0.5;
    if (g.x > 0.0 && g.y > 0.0 && g.x < 8.0 && g.y < 8.0) {
        ivec2 q = ivec2(g);
        int s = (7 - q.y) * 8 + q.x;
        vec2 f = fract(g) - 0.5;
        float r = length(f);
        float aa = fwidth(g.x) * 1.5;
        if (has(uLast, s)) c = mix(c, vec3(0.95, 0.78, 0.30), 0.38);
        if (has(uCheck, s)) c = mix(c, vec3(0.95, 0.15, 0.10), (1.0 - smoothstep(0.1, 0.72, r)) * 0.9);
        if (has(uSelected, s)) c = mix(c, vec3(0.32, 0.88, 0.72), 0.5);
        float pulse = 0.85 + 0.15 * sin(uTime * 4.0);
        if (has(uTargets, s)) {
            float k = has(uTaken, s) ? smoothstep(0.38 - aa, 0.38, r) * (1.0 - smoothstep(0.46, 0.46 + aa, r)) : 1.0 - smoothstep(0.15, 0.15 + aa, r);
            c = mix(c, vec3(0.20, 0.78, 0.60), k * pulse);
        }
        if (has(uHover, s)) {
            float e = max(abs(f.x), abs(f.y));
            c = mix(c, vec3(1.0, 0.95, 0.8), smoothstep(0.42 - aa, 0.42, e) * 0.9);
        }
    } else c = mix(c, vec3(1.0, 0.71, 0.33), uFrame * 0.45);
    float a = 1.0 - hand(vWorld);
    o = vec4(c * uAmbient * a, a);
}
"""

    /** Небо: звёзды и туманность либо панорама 360. */
    const val SKY_VS = HEAD + """
layout(location=0) in vec2 aPos;
uniform vec4 uFov;
uniform mat4 uRot;
out vec3 vDir;
void main() {
    vec2 t = mix(uFov.xz, uFov.yw, aPos * 0.5 + 0.5);
    vDir = mat3(uRot) * vec3(t, -1.0);
    gl_Position = vec4(aPos, 0.9999, 1.0);
}
"""
    const val STARS_FS = HEAD + P + """
uniform float uTime;
uniform int uLayers;
in vec3 vDir;
out vec4 o;
float h(vec3 p) { p = fract(p * vec3(0.1031, 0.1030, 0.0973)); p += dot(p, p.yxz + 33.33); return fract((p.x + p.y) * p.z); }
float n(vec3 x) { vec3 i = floor(x), f = fract(x); f = f*f*(3.0-2.0*f);
    return mix(mix(mix(h(i),h(i+vec3(1,0,0)),f.x),mix(h(i+vec3(0,1,0)),h(i+vec3(1,1,0)),f.x),f.y),mix(mix(h(i+vec3(0,0,1)),h(i+vec3(1,0,1)),f.x),mix(h(i+vec3(0,1,1)),h(i+vec3(1,1,1)),f.x),f.y),f.z); }
void main() {
    vec3 d = normalize(vDir);
    vec3 c = mix(vec3(0.010, 0.012, 0.035), vec3(0.02, 0.03, 0.075), smoothstep(-0.6, 0.8, d.y));
    float band = exp(-pow(dot(d, normalize(vec3(0.35, 0.8, 0.2))) * 3.2, 2.0));
    float cloud = n(d * 4.0) * 0.6 + n(d * 9.0) * 0.4;
    c += band * cloud * vec3(0.10, 0.07, 0.17) + band * pow(cloud, 3.0) * vec3(0.22, 0.12, 0.10);
    for (int k = 0; k < uLayers; k++) {
        float s = k == 0 ? 90.0 : 170.0;
        vec3 p = d * s, i = floor(p);
        float r = h(i + float(k) * 71.0);
        if (r > 0.988 - band * 0.012) {
            float size = 0.10 + 0.22 * fract(r * 971.0);
            float q = length(fract(p) - 0.5);
            float tw = 0.75 + 0.25 * sin(uTime * (1.0 + 3.0 * fract(r * 313.0)) + r * 900.0);
            c += (1.0 - smoothstep(0.0, size, q)) * tw * mix(vec3(0.75, 0.85, 1.0), vec3(1.0, 0.85, 0.7), fract(r * 77.0));
        }
    }
    o = vec4(c, 1.0);
}
"""
    const val PANORAMA_FS = HEAD + P + """
uniform sampler2D uTex;
uniform vec4 uView;
uniform float uSpan;
uniform float uYaw;
in vec3 vDir;
out vec4 o;
void main() {
    vec3 d = normalize(vDir);
    float lon = atan(d.x, -d.z) + uYaw;
    lon = mod(lon + 3.14159265, 6.2831853) - 3.14159265;
    vec2 uv = vec2(lon / uSpan + 0.5, 0.5 - asin(clamp(d.y, -1.0, 1.0)) / 3.14159265);
    if (uv.x < 0.0 || uv.x > 1.0) { o = vec4(0.0, 0.0, 0.0, 1.0); return; }
    o = vec4(textureLod(uTex, uView.xy + uv * uView.zw, 0.0).rgb, 1.0);
}
"""

    /** Клеточка на экран: координаты от левого нижнего угла. */
    const val FLAT_VS = HEAD + """
layout(location=0) in vec2 aPos;
out vec2 vUv;
void main() { vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }
"""
    /**
     * Круговой снимок складывается из кадров камеры. В прозрачности хранится качество точки: насколько близко к
     * середине кадра её видели. Лучший кадр вытесняет худший, поэтому картинка резкая, а швы идут посередине.
     */
    const val STITCH_FS = EXT + P + """
uniform sampler2D uOld;
uniform samplerExternalOES uTex;
uniform sampler2D uMask;
uniform mat4 uCam;
uniform float uYaw;
uniform vec4 uK;
uniform vec3 uTexU;
uniform vec3 uTexV;
in vec2 vUv;
out vec4 o;
void main() {
    vec4 old = textureLod(uOld, vUv, 0.0);
    o = old;
    float lon = (vUv.x - 0.5) * 6.2831853 + uYaw;
    float lat = (0.5 - vUv.y) * 3.14159265;
    vec3 c = mat3(uCam) * vec3(sin(lon) * cos(lat), sin(lat), -cos(lon) * cos(lat));
    if (c.z > -0.1) return;
    vec2 t = c.xy / -c.z;
    vec2 img = vec2(uK.x * t.x + uK.z, -uK.y * t.y + uK.w);
    vec2 uv = vec2(dot(uTexU, vec3(img, 1.0)), dot(uTexV, vec3(img, 1.0)));
    vec2 e = min(uv, 1.0 - uv);
    float w = 2.0 * min(e.x, e.y);
    if (w <= 0.01) return;
    // Свои руки в снимок не попадают.
    vec2 m = textureLod(uMask, clamp(img, 0.0, 1.0), 0.0).rg;
    w = max(w * (1.0 - max(m.r, m.g)), 0.012);
    float k = old.a < 0.008 ? 1.0 : smoothstep(-0.05, 0.05, w - old.a);
    o = vec4(mix(old.rgb, texture(uTex, uv).rgb, k), max(old.a, w));
}
"""
    /** Снятое непрозрачно, остальное пусто: из этого делаются уменьшенные копии для заливки дыр. */
    const val MARKS_FS = HEAD + P + """
uniform sampler2D uTex;
in vec2 vUv;
out vec4 o;
void main() { vec4 c = textureLod(uTex, vUv, 0.0); float a = step(0.008, c.a); o = vec4(c.rgb * a, a); }
"""
    /** Дыры заливаются красками соседей: чем дальше от снятого, тем мягче. Картинка заодно встаёт на ноги. */
    const val SEAL_FS = HEAD + P + """
uniform sampler2D uTex;
in vec2 vUv;
out vec4 o;
void main() {
    vec2 uv = vec2(vUv.x, 1.0 - vUv.y);
    vec4 s = vec4(0.0);
    for (int i = 0; i < 12; i++) { s += (1.0 - s.a) * textureLod(uTex, uv, float(i)); if (s.a > 0.995) break; }
    o = vec4(s.rgb / max(s.a, 0.001), 1.0);
}
"""

    /** Маска кистей: набор капсул в координатах кадра. Красный канал для одной руки, зелёный для другой. */
    const val MASK_VS = HEAD + """
layout(location=0) in vec2 aPos;
layout(location=1) in vec2 aA;
layout(location=2) in vec2 aB;
layout(location=3) in vec2 aRadius;
uniform vec2 uScale;
out vec2 vPos;
flat out vec2 vA;
flat out vec2 vB;
flat out vec2 vR;
void main() {
    vPos = aPos; vA = aA; vB = aB; vR = aRadius;
    gl_Position = vec4(aPos.x * uScale.x * 2.0 - 1.0, aPos.y * uScale.y * 2.0 - 1.0, 0.0, 1.0);
}
"""
    const val MASK_FS = HEAD + P + """
uniform vec2 uWhich;
in vec2 vPos;
flat in vec2 vA;
flat in vec2 vB;
flat in vec2 vR;
out vec4 o;
void main() {
    vec2 e = vB - vA;
    float t = clamp(dot(vPos - vA, e) / max(dot(e, e), 1e-4), 0.0, 1.0);
    float r = mix(vR.x, vR.y, t);
    float d = length(vPos - vA - e * t);
    float a = 1.0 - smoothstep(r * 0.86, r * 1.12, d);
    if (a <= 0.0) discard;
    o = vec4(a * uWhich, 0.0, 1.0);
}
"""

    const val COPY_VS = HEAD + """
layout(location=0) in vec2 aPos;
uniform mat4 uTexMatrix;
out vec2 vUv;
void main() {
    vUv = (uTexMatrix * vec4(aPos * 0.5 + 0.5, 0.0, 1.0)).xy;
    gl_Position = vec4(aPos.x, -aPos.y, 0.0, 1.0);
}
"""
    const val COPY_EXT_FS = EXT + P + """
uniform samplerExternalOES uTex;
in vec2 vUv;
out vec4 o;
void main() { o = vec4(texture(uTex, vUv).rgb, 1.0); }
"""

    const val LENS_VS = HEAD + """
layout(location=0) in vec2 aPos;
layout(location=1) in vec2 aR;
layout(location=2) in vec2 aG;
layout(location=3) in vec2 aB;
layout(location=4) in float aShade;
out vec2 vR;
out vec2 vG;
out vec2 vB;
out float vShade;
void main() { vR = aR; vG = aG; vB = aB; vShade = aShade; gl_Position = vec4(aPos, 0.0, 1.0); }
"""
    const val LENS_FS = HEAD + P + """
uniform sampler2D uTex;
in vec2 vR;
in vec2 vG;
in vec2 vB;
in float vShade;
out vec4 o;
void main() {
    o = vec4(texture(uTex, vR).r, texture(uTex, vG).g, texture(uTex, vB).b, 1.0) * clamp(vShade, 0.0, 1.0);
    o.a = 1.0;
}
"""
}
