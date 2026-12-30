package com.littlerogger.haluvox.render

/**
 * Pipeline de cor. A ordem imita o caminho físico da luz:
 * lente (aberração, vinheta) -> exposição -> filme (halação, LUT) -> cópia (desbotado, grão, vazamentos, poeira).
 */
internal object Shaders {
    const val VERTEX = """#version 300 es
in vec2 aPos;
out vec2 vPos;
uniform float uFlipY;   // 1 ao desenhar na tela, cuja origem fica embaixo
void main() { vPos = aPos; gl_Position = vec4((aPos * 2.0 - 1.0) * vec2(1.0, 1.0 - 2.0 * uFlipY), 0.0, 1.0); }
"""

    private const val COMMON = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler3D;
in vec2 vPos;
out vec4 outColor;
uniform float uExposure, uTemperature, uTint;
uniform vec4 uGlass;         // vidro colorido na lente: peso de cada cor e quanto do filme é preto e branco
vec3 toLinear(vec3 c) { return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(0.04045, c)); }
vec3 toSrgb(vec3 c) { c = max(c, 0.0); return mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c)); }
float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
vec3 whiteBalance() {
    vec3 g = vec3(1.0 + 0.30 * uTemperature + 0.10 * uTint, 1.0 - 0.16 * uTint, 1.0 - 0.34 * uTemperature + 0.10 * uTint);
    return g / luma(g);
}
vec3 expose(vec3 linear) {
    vec3 c = linear * exp2(uExposure * 2.0) * whiteBalance();
    return uGlass.a > 0.0 ? mix(c, vec3(max(dot(c, uGlass.rgb), 0.0)), uGlass.a) : c;
}
"""

    private const val NOISE = """
// Hash inteiro (PCG): dá o mesmo resultado em qualquer GPU, ao contrário do sin() clássico.
uvec3 pcg(uvec3 v) {
    v = v * 1664525u + 1013904223u;
    v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
    v ^= v >> 16u;
    v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
    return v;
}
vec3 hash(ivec2 p, int seed) { return vec3(pcg(uvec3(ivec3(p, seed) + 32768)) >> 8u) / 16777215.0; }
vec3 noise(vec2 p, int seed) {
    ivec2 i = ivec2(floor(p));
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i, seed), hash(i + ivec2(1, 0), seed), f.x),
               mix(hash(i + ivec2(0, 1), seed), hash(i + ivec2(1, 1), seed), f.x), f.y);
}
"""

    /**
     * HDR para a tela comum: desfaz a curva do vídeo, põe o branco de referência (203 nits) no branco e dobra só o que passa
     * dele, para o céu não estourar. Depois troca as cores do BT.2020 pelas do sRGB.
     */
    private const val HDR = """
vec3 toneMap(vec3 v, int transfer) {
    vec3 nits;
    if (transfer == 1) {
        vec3 scene = mix(v * v / 3.0, (exp((v - 0.55991073) / 0.17883277) + 0.28466892) / 12.0, step(0.5, v));
        nits = 1000.0 * pow(max(dot(scene, vec3(0.2627, 0.6780, 0.0593)), 1e-6), 0.2) * scene;
    } else {
        vec3 p = pow(clamp(v, 0.0, 1.0), vec3(1.0 / 78.84375));
        nits = 10000.0 * pow(max(p - 0.8359375, 0.0) / (18.8515625 - 18.6875 * p), vec3(1.0 / 0.1593017578));
    }
    vec3 c = mat3(1.6605, -0.1246, -0.0182, -0.5876, 1.1329, -0.1006, -0.0728, -0.0083, 1.1187) * (nits / 203.0);
    c = max(c, 0.0);
    float m = max(c.r, max(c.g, c.b));
    if (m > 0.7) c *= (0.7 + 0.3 * (1.0 - exp((0.7 - m) / 0.6))) / m;
    return mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c));
}
"""

    /** Copia o quadro da câmera já na posição certa; [uMatrix] junta rotação, espelho e recorte. */
    const val CAMERA = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
in vec2 vPos;
out vec4 outColor;
uniform samplerExternalOES uImage;
uniform mat4 uMatrix;
uniform int uTransfer; // 0: comum; 1: HLG; 2: PQ
""" + HDR + """
void main() {
    vec3 c = texture(uImage, (uMatrix * vec4(vPos, 0.0, 1.0)).xy).rgb;
    outColor = vec4(uTransfer == 0 ? c : toneMap(c, uTransfer), 1.0);
}
"""

    /** Bitmap pronto para uma superfície de vídeo. */
    const val COPY = """#version 300 es
precision highp float;
in vec2 vPos;
out vec4 outColor;
uniform sampler2D uImage;
void main() { outColor = vec4(texture(uImage, vPos).rgb, 1.0); }
"""

    /** Separa os realces (rgb) e a luminância (a) antes do desfoque. */
    const val BRIGHT = COMMON + """
uniform sampler2D uImage;
void main() {
    vec3 c = expose(toLinear(texture(uImage, vPos).rgb));
    float m = max(c.r, max(c.g, c.b));
    outColor = vec4(min(c, 1.0) * smoothstep(0.45, 1.0, m), luma(toSrgb(min(c, 1.0))));
}
"""

    const val BLUR = COMMON + """
uniform sampler2D uImage;
uniform vec2 uStep;
void main() {
    vec4 sum = vec4(0.0);
    float total = 0.0;
    for (int i = -12; i <= 12; i++) {
        float x = float(i) / 12.0;
        float w = exp(-4.5 * x * x);
        sum += texture(uImage, vPos + uStep * x) * w;
        total += w;
    }
    outColor = sum / total;
}
"""

    /**
     * A lente aberta. Cada ponto da foto vira um disco do tamanho do seu desfoque; aqui a conta é feita ao contrário: cada ponto
     * da tela junta os vizinhos cujo disco chega até ele. Quem está atrás não suja quem está em foco, e quem está na frente e
     * fora de foco se espalha por cima, como numa lente de verdade. As luzes fortes pesam mais na
     * mistura e viram bolinhas, sem ficar mais claras do que são.
     */
    const val LENS = COMMON + """
uniform sampler2D uImage;    // o bloco da foto, com versões reduzidas
uniform sampler2D uDepth;    // 1 perto, 0 longe
uniform vec4 uTile;
uniform vec4 uSource;
uniform vec2 uSize;          // da foto, em pontos
uniform float uFocus;
uniform float uReach;        // raio do maior disco, em pontos
uniform float uLod;
const int TAPS = 80;
float disc(float d) { return clamp((abs(d - uFocus) - 0.035) * 1.9, 0.0, 1.0) * uReach; }
void main() {
    vec2 at = uTile.xy + vPos * uTile.zw;
    vec3 sharp = toLinear(textureLod(uImage, (at - uSource.xy) / uSource.zw, 0.0).rgb);
    float d = texture(uDepth, at).r;
    float mine = disc(d);
    vec3 sum = sharp;
    float total = 1.0, covered = 0.0;
    for (int i = 1; i < TAPS; i++) {
        float r = sqrt(float(i) / float(TAPS)) * uReach;
        float t = float(i) * 2.39996323;
        vec2 p = at + vec2(cos(t), sin(t)) * r / uSize;
        p = 1.0 - abs(1.0 - abs(p));                        // fora da foto, o espelho dela
        float there = texture(uDepth, p).r;
        float size = disc(there);
        if (there < d - 0.02) size = min(size, mine * 1.5); // o fundo não passa por cima do que está na frente
        float w = clamp(size - r + 1.0, 0.0, 1.0);
        covered += w;
        vec3 c = toLinear(textureLod(uImage, (p - uSource.xy) / uSource.zw, uLod).rgb);
        w *= 1.0 + 5.0 * smoothstep(0.7, 1.0, max(c.r, max(c.g, c.b)));
        sum += c * w;
        total += w;
    }
    float over = clamp(covered / float(TAPS - 1) * 2.5, 0.0, 1.0);
    outColor = vec4(toSrgb(mix(sharp, sum / total, max(clamp(mine / 1.5, 0.0, 1.0), over))), 1.0);
}
"""

    /** Só o fundo da foto, pesado pela máscara: assim a pessoa não deixa uma aura no desfoque. */
    const val SOFT = COMMON + """
uniform sampler2D uImage;
uniform sampler2D uMask;
void main() {
    vec3 c = texture(uImage, vPos).rgb;
    float y = luma(c);
    float w = (1.0 - smoothstep(0.25, 0.6, texture(uMask, vPos).r)) * (0.4 + 0.6 * y * y);
    outColor = vec4(c * w, w);
}
"""

    /**
     * A cópia saindo do revelador. A densidade cresce com o tempo, mais devagar onde o líquido demora a chegar: as
     * sombras aparecem primeiro e o branco do papel fica para o fim. No instantâneo não há bandeja nem luz vermelha,
     * e a imagem sai de um véu esverdeado.
     */
    const val TRAY = COMMON + NOISE + """
uniform sampler2D uImage;
uniform float uTime;       // 0 no papel branco, 1 na foto pronta
uniform float uInstant;
uniform float uAspect;     // largura / altura
void main() {
    vec2 p = vPos * vec2(uAspect, 1.0) * 3.0;
    float wet = (1.0 - uInstant) * (1.0 - smoothstep(0.80, 0.97, uTime));
    float flow = noise(p + vec2(uTime * 2.2, -uTime), 91).x * 0.6 + noise(p * 2.3 - vec2(uTime, uTime * 2.6), 92).y * 0.4;
    vec2 ripple = vec2(noise(p * 1.7 + uTime * 5.0, 93).x, noise(p * 1.7 - uTime * 4.0, 94).y) - 0.5;
    vec3 c = texture(uImage, clamp(vPos + ripple * 0.012 * wet, 0.0, 1.0)).rgb;
    float late = noise(p * 0.6, 95).x * 0.6 + noise(p * 1.9, 96).x * 0.4;
    float light = dot(c, vec3(0.2126, 0.7152, 0.0722));
    float k = smoothstep(0.0, 1.0, clamp((uTime - 0.04 - 0.16 * late - 0.18 * light) / 0.50, 0.0, 1.0));
    vec3 paper = mix(vec3(0.965, 0.955, 0.93), vec3(0.70, 0.76, 0.73), uInstant * (1.0 - smoothstep(0.75, 1.0, light)));
    vec3 image = uInstant > 0.5
        ? mix(paper, mix(vec3(light), c, smoothstep(0.35, 0.95, k)), k)
        : paper * pow(clamp(c / vec3(0.965, 0.955, 0.93), 0.004, 1.1), vec3(k * k));
    c = mix(image, c, smoothstep(0.90, 1.0, uTime));
    // Fios de luz na superfície do líquido, como no fundo de uma piscina.
    float sheen = pow(1.0 - abs(flow * 2.0 - 1.0), 14.0);
    c += sheen * 0.07 * wet;
    vec3 safe = vec3(0.80, 0.13, 0.06) * (0.10 + 0.90 * dot(c, vec3(0.30, 0.50, 0.20)));
    outColor = vec4(mix(c, safe, wet), 1.0);
}
"""

    const val MAIN = COMMON + NOISE + """
uniform sampler2D uImage;    // foto (ou um bloco dela)
uniform sampler2D uNear;     // desfoque curto: halação e luz local
uniform sampler2D uFar;      // desfoque longo: brilho difuso e claridade
uniform sampler3D uLut;
uniform vec4 uTile;          // bloco de saída em coordenadas globais (origem, tamanho)
uniform vec4 uSource;        // região coberta por uImage em coordenadas globais
uniform vec2 uSize;          // tamanho total em pixels
uniform float uContrast, uHighlights, uShadows, uSaturation, uVibrance, uClarity, uSharpness, uFade;
uniform float uGrain, uGrainSize, uHalation, uBloom, uVignette, uLeak, uAberration, uDust;
uniform float uExpired, uBurn, uPaper, uVhs;
uniform float uStrength, uMono;
uniform int uLeakStyle;
uniform int uGrainSeed, uDustSeed, uLeakSeed, uStainSeed, uBurnSeed, uPaperSeed;  // o acaso deste negativo
uniform highp sampler2D uLight;  // pontos de luz a queimar ou segurar
uniform float uLighted;
uniform vec2 uDrift;         // movimento da luz na foto animada
uniform sampler2D uMask;     // 1 na pessoa, 0 no fundo
uniform sampler2D uSoft;     // fundo desfocado
uniform sampler3D uLutBack;  // filme só do fundo
uniform int uBackMode;       // 1 desfocado, 2 P&B, 3 escuro, 4 outro filme
uniform float uBackAmount;
uniform sampler2D uSkinArea; // 1 onde há gente
uniform sampler3D uLutSkin;  // o mesmo filme, sem estragar a pele
uniform float uSkin;         // quanto da pele fica protegida

// 1 abaixo de a, 0 acima de b. (smoothstep com limites invertidos é indefinido no GLSL e falha em algumas GPUs.)
float falloff(float a, float b, float x) { return 1.0 - smoothstep(a, b, x); }
vec3 fetch(vec2 uv) { return texture(uImage, (uv - uSource.xy) / uSource.zw).rgb; }

vec3 lightLeak(vec2 uv) {
    if (uLeakSeed != 0) {                                   // cada negativo abre a tampa de um jeito
        vec3 h = hash(ivec2(3, 7), 15 + uLeakSeed);
        if (h.x > 0.5) uv.x = 1.0 - uv.x;
        if (h.y > 0.5 && (uLeakStyle == 1 || uLeakStyle == 3 || uLeakStyle == 8)) uv.y = 1.0 - uv.y;
        uv += (h.yz - 0.5) * vec2(0.14, 0.10);
    }
    float wobble = noise(uv * 2.3 + uDrift, 11 + uLeakStyle + uLeakSeed).x * 0.35 + noise(uv * 5.0 - uDrift, 12 + uLeakSeed).y * 0.10;
    float d;
    if (uLeakStyle == 5) {                                  // fim de rolo: tudo queimado depois de uma linha torta
        float e = uv.x - 0.20 - 0.05 * wobble * 3.0 - 0.02 * noise(uv * vec2(3.0, 26.0), 14).x;
        return vec3(1.0, 0.95, 0.82) * falloff(0.0, 0.03, e) + vec3(1.0, 0.36, 0.08) * falloff(0.0, 0.16, e) * 0.9;
    }
    if (uLeakStyle == 6) {                                  // prisma: arco-íris diagonal
        float t = (uv.x * 0.8 + uv.y * 0.6 - 0.42 + (wobble - 0.2) * 0.35) / 0.42;
        vec3 rainbow = clamp(abs(fract(t * 0.8 + vec3(0.0, 0.67, 0.33)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
        return rainbow * smoothstep(0.0, 0.35, t) * falloff(0.65, 1.0, t) * 0.75;
    }
    if (uLeakStyle == 7) d = length((uv - vec2(0.5, -0.05)) * vec2(0.9, 1.1)) * 0.85;
    else if (uLeakStyle == 8) {                             // névoa colorida em cantos opostos
        float a = falloff(0.0, 0.95, length(uv) + wobble - 0.2), b = falloff(0.0, 0.95, length(1.0 - uv) + wobble - 0.2);
        return vec3(0.90, 0.32, 0.45) * a * 0.8 + vec3(0.20, 0.55, 0.62) * b * 0.7;
    } else
    if (uLeakStyle == 0) d = 1.0 - uv.x;
    else if (uLeakStyle == 1) d = length(uv * vec2(1.0, 0.8)) * 0.8;
    else if (uLeakStyle == 2) d = 1.0 - uv.y;
    else if (uLeakStyle == 3) d = abs(uv.x - 0.32 - 0.12 * uv.y) * 1.6;
    else d = min(uv.x, 1.0 - uv.x) * 1.5;
    float f = falloff(0.0, 0.62, d + wobble);
    vec3 hot = mix(vec3(0.85, 0.10, 0.06), vec3(1.0, 0.50, 0.12), smoothstep(0.15, 0.65, f));
    return mix(hot, vec3(1.0, 0.88, 0.62), smoothstep(0.65, 1.0, f)) * f;
}

float dust(vec2 p) {
    float v = 0.0;
    vec2 g = p * 11.0;
    ivec2 base = ivec2(floor(g));
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        ivec2 cell = base + ivec2(x, y);
        vec3 h = hash(cell, 21 + uDustSeed), k = hash(cell, 22 + uDustSeed);
        vec2 d = g - vec2(cell) - h.xy;
        if (h.z < 0.45) {                                   // ciscos
            float r = 0.008 + 0.028 * k.x * k.x;
            v += falloff(r * 0.4, r, length(d * vec2(1.0, 0.6 + k.y))) * 0.9;
        } else if (h.z > 0.90) {                            // fiapos curvos
            float R = 0.25 + 0.4 * k.x, a = atan(d.y, d.x) + 3.14159 * k.y;
            v += falloff(0.004, 0.014, abs(length(d) - R)) * falloff(0.55, 0.75, abs(a)) * 0.7;
        }
    }
    for (int i = 0; i < 4; i++) {                           // riscos verticais do transporte do filme
        vec3 h = hash(ivec2(i, 5), 23 + uDustSeed);
        float x = h.x + 0.004 * noise(vec2(p.y * 3.0, float(i)), 24).x;
        v += falloff(0.0003, 0.0011, abs(p.x - x)) * smoothstep(0.45, 0.8, noise(vec2(p.y * 6.0, float(i) * 7.0), 25).y) * 0.55;
    }
    return min(v, 1.0);
}

/** Borda comida pelo fogo: chamusco, brasa e carvão. */
vec3 burn(vec3 c, vec2 p, vec2 unit) {
    float d = min(min(p.x, unit.x - p.x), min(p.y, unit.y - p.y));
    float n = noise(p * 5.0, 61 + uBurnSeed).x * 0.55 + noise(p * 16.0, 62 + uBurnSeed).x * 0.3 + noise(p * 60.0, 63 + uBurnSeed).x * 0.15;
    float e = d - uBurn * (0.005 + 0.17 * n * n);
    float scorch = falloff(0.0, 0.02 + 0.07 * uBurn, e);
    c *= mix(vec3(1.0), vec3(0.42, 0.24, 0.11), scorch * scorch);
    c += vec3(0.95, 0.38, 0.08) * exp(-e * e / 0.000012) * 0.55 * min(uBurn * 3.0, 1.0);
    return mix(c, vec3(0.035, 0.024, 0.018), falloff(-0.006, 0.0, e));
}

/** Papel fotográfico guardado na gaveta: fibras e vincos. */
vec3 paper(vec3 c, vec2 p) {
    float t = noise(p * vec2(90.0, 700.0), 71).x * 0.35 + noise(p * vec2(700.0, 90.0), 72).y * 0.35 + noise(p * 260.0, 73).z * 0.3 - 0.5;
    c = mix(c, c * vec3(0.97, 0.94, 0.86) + vec3(0.05, 0.042, 0.03), uPaper);
    c *= 1.0 + t * 0.5 * uPaper;
    for (int i = 0; i < 3; i++) {
        vec3 h = hash(ivec2(i, 9), 74 + uPaperSeed);
        float a = h.x * 3.14159;
        float s = dot(p - vec2(0.2 + 0.6 * h.y, 0.2 + 0.6 * h.z), vec2(cos(a), sin(a))) + 0.012 * (noise(p * 9.0, 75 + i + uPaperSeed).x - 0.5);
        float wear = smoothstep(0.35, 0.75, noise(p * 30.0, 78 + i + uPaperSeed).y);
        c += (exp(-abs(s) / 0.0012) * wear * 0.55 - exp(-abs(s + 0.004) / 0.004) * 0.10) * uPaper;
    }
    return c;
}

void main() {
    vec2 uv = uTile.xy + vPos * uTile.zw;
    vec2 unit = uSize / max(uSize.x, uSize.y);
    vec2 p = uv * unit;
    float radius = length(p - 0.5 * unit) / length(0.5 * unit);

    // Lente
    vec2 shift = (uv - 0.5) * radius * uAberration * 0.012;
    vec2 at = uv;
    float lines = smoothstep(260.0, 620.0, uSize.y) * uVhs;
    if (uVhs > 0.0) {                                       // sincronismo ruim: cada linha escorrega um pouco
        float row = floor(uv.y * 240.0);
        float bar = smoothstep(0.90, 0.97, uv.y);
        at.x += (hash(ivec2(int(row), uGrainSeed), 41).x - 0.5) * uVhs * (0.0016 + 0.009 * bar);
    }
    vec3 c = vec3(fetch(at - shift).r, fetch(at).g, fetch(at + shift).b);
    if (uVhs > 0.0) {                                       // a fita guarda menos cor do que luz
        vec2 o = vec2(0.0016, 0.0);
        vec3 wide = (fetch(at - o) + fetch(at + o) + fetch(at + o * 2.0) + fetch(at + o * 3.0)) * 0.25;
        float yy = mix(luma(c), luma((fetch(at - o * 0.5) + fetch(at + o * 0.5)) * 0.5), 0.6);
        c = mix(c, clamp(yy + (wide - luma(wide)) * 1.25, 0.0, 1.0), uVhs);
    }
    if (uSharpness != 0.0) {
        float reach = uSharpness > 0.0 ? 1.0 / 2000.0 : 2.2 / 2000.0;
        vec2 o = max(vec2(reach) / unit, 1.0 / uSize);
        vec3 around = (fetch(uv + vec2(o.x, 0.0)) + fetch(uv - vec2(o.x, 0.0)) + fetch(uv + vec2(0.0, o.y)) + fetch(uv - vec2(0.0, o.y))
            + 0.7 * (fetch(uv + o * 0.7) + fetch(uv - o * 0.7) + fetch(uv + vec2(o.x, -o.y) * 0.7) + fetch(uv + vec2(-o.x, o.y) * 0.7))) / 6.8;
        if (uSharpness > 0.0) c += luma(c - around) * uSharpness * 1.8;
        else c = mix(c, around, -uSharpness);
        c = clamp(c, 0.0, 1.0);
    }

    // Pessoa e fundo
    float back = 0.0;
    if (uBackMode > 0) back = 1.0 - smoothstep(0.35, 0.65, texture(uMask, uv).r);
    if (uBackMode == 1) {
        vec4 soft = texture(uSoft, uv);
        c = mix(c, soft.rgb / max(soft.a, 0.01), back * smoothstep(0.0, 0.2, uBackAmount));
    }

    // Exposição
    vec4 near = texture(uNear, uv), far = texture(uFar, uv);
    vec3 lin = expose(toLinear(c));
    float l = mix(near.a, luma(toSrgb(min(lin, 1.0))), 0.4);
    lin *= exp2(uShadows * 1.5 * (1.0 - smoothstep(0.0, 0.6, l)) + uHighlights * 1.3 * smoothstep(0.4, 1.0, l));
    if (uLighted > 0.0) lin *= exp2(texture(uLight, uv).r);
    if (uBackMode == 3) lin *= 1.0 - 0.9 * uBackAmount * back;
    lin *= 1.0 - uVignette * 0.88 * smoothstep(0.25, 1.1, radius);

    // Luz que se espalha na emulsão e na lente
    float glow = max(max(near.r, max(near.g, near.b)) - 0.6 * smoothstep(0.5, 1.0, l), 0.0);
    glow = 1.0 - exp(-glow * 5.0);                          // luzes pequenas também precisam de halo
    lin += vec3(0.80, 0.17, 0.035) * glow * uHalation * (1.0 - 0.7 * min(lin, 1.0));
    lin += far.rgb * uBloom * 0.75 * (1.0 - min(lin, 1.0));

    c = clamp(toSrgb(lin), 0.0, 1.0);
    c = clamp(c + (luma(c) - far.a) * uClarity * 0.45 * (1.0 - pow(abs(2.0 * luma(c) - 1.0), 2.0)), 0.0, 1.0);
    c = uContrast > 0.0 ? mix(c, c * c * (3.0 - 2.0 * c), uContrast * 0.9) : mix(c, 0.5 + (c - 0.5) * 0.45, -uContrast);
    float y = luma(c);
    float chroma = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
    c = clamp(y + (c - y) * (1.0 + uSaturation) * (1.0 + uVibrance * 0.9 * (1.0 - chroma)), 0.0, 1.0);

    // Filme
    vec3 cell = c * (32.0 / 33.0) + 0.5 / 33.0;
    vec3 film = texture(uLut, cell).rgb;
    if (uSkin > 0.0) film = mix(film, texture(uLutSkin, cell).rgb, uSkin * smoothstep(0.25, 0.65, texture(uSkinArea, uv).r));
    c = mix(c, film, uStrength);
    if (uBackMode == 4) c = mix(c, texture(uLutBack, cell).rgb, back * uBackAmount);
    if (uBackMode == 2) c = mix(c, vec3(luma(c)), back * uBackAmount);

    // Cópia
    c = c * (1.0 - 0.26 * uFade) + 0.15 * uFade;
    if (uExpired > 0.0) {                                   // base velada, sombras magenta e manchas da química
        float dark = 1.0 - luma(c);
        vec3 stain = noise(p * 2.6, 51 + uStainSeed) * 0.6 + noise(p * 7.0, 52 + uStainSeed) * 0.4 - 0.5;
        c = mix(c, vec3(luma(c)), 0.22 * uExpired);
        c += uExpired * (stain * vec3(0.26, 0.20, 0.30) + vec3(0.12, 0.03, 0.09) * dark + vec3(0.02, 0.03, -0.05) * (1.0 - dark));
        c = clamp(c, 0.0, 1.0) * (1.0 - 0.14 * uExpired) + 0.08 * uExpired;
    }
    if (uLeak > 0.0) c = 1.0 - (1.0 - c) * (1.0 - lightLeak(uv) * uLeak);
    if (uGrain > 0.0) {
        vec2 g = p * mix(1500.0, 420.0, uGrainSize);
        vec3 n = 0.62 * noise(g, 1 + uGrainSeed) + 0.38 * noise(g * 2.03 + 17.0, 2 + uGrainSeed) - 0.5;
        n = mix(n, vec3(n.g), mix(0.65, 1.0, uMono));
        float tone = luma(c);
        c += n * uGrain * 0.55 * (0.25 + 3.0 * tone * (1.0 - tone));
    }
    if (uDust > 0.0) c = mix(c, vec3(0.93, 0.91, 0.86), dust(p) * uDust);
    if (uVhs > 0.0) {
        c = c * (1.0 - 0.10 * uVhs) + vec3(0.045, 0.045, 0.06) * uVhs;
        c *= 1.0 - 0.13 * lines * (0.5 + 0.5 * cos(uv.y * 480.0 * 3.14159));
        float snow = step(0.985, hash(ivec2(uv * vec2(260.0, 240.0)), 42 + uGrainSeed).x) * smoothstep(0.93, 0.99, uv.y);
        c = mix(c, vec3(0.9), snow * uVhs * 0.7);
    }
    if (uPaper > 0.0) c = paper(c, p);
    if (uBurn > 0.0) c = burn(c, p, unit);
    c += (hash(ivec2(uv * uSize), 31) - 0.5) / 255.0;      // dithering contra faixas no céu
    outColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
"""
}
