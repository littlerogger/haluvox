package com.littlerogger.lensphoto.render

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
vec3 toLinear(vec3 c) { return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(0.04045, c)); }
vec3 toSrgb(vec3 c) { c = max(c, 0.0); return mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c)); }
float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
vec3 whiteBalance() {
    vec3 g = vec3(1.0 + 0.30 * uTemperature + 0.10 * uTint, 1.0 - 0.16 * uTint, 1.0 - 0.34 * uTemperature + 0.10 * uTint);
    return g / luma(g);
}
vec3 expose(vec3 linear) { return linear * exp2(uExposure * 2.0) * whiteBalance(); }
"""

    /** Copia o quadro da câmera já na posição certa; [uMatrix] junta rotação, espelho e recorte. */
    const val CAMERA = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
in vec2 vPos;
out vec4 outColor;
uniform samplerExternalOES uImage;
uniform mat4 uMatrix;
void main() { outColor = vec4(texture(uImage, (uMatrix * vec4(vPos, 0.0, 1.0)).xy).rgb, 1.0); }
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

    const val MAIN = COMMON + """
uniform sampler2D uImage;    // foto (ou um bloco dela)
uniform sampler2D uNear;     // desfoque curto: halação e luz local
uniform sampler2D uFar;      // desfoque longo: brilho difuso e claridade
uniform sampler3D uLut;
uniform vec4 uTile;          // bloco de saída em coordenadas globais (origem, tamanho)
uniform vec4 uSource;        // região coberta por uImage em coordenadas globais
uniform vec2 uSize;          // tamanho total em pixels
uniform float uContrast, uHighlights, uShadows, uSaturation, uVibrance, uClarity, uSharpness, uFade;
uniform float uGrain, uGrainSize, uHalation, uBloom, uVignette, uLeak, uAberration, uDust;
uniform float uStrength, uMono;
uniform int uLeakStyle, uGrainSeed;

// 1 abaixo de a, 0 acima de b. (smoothstep com limites invertidos é indefinido no GLSL e falha em algumas GPUs.)
float falloff(float a, float b, float x) { return 1.0 - smoothstep(a, b, x); }
vec3 fetch(vec2 uv) { return texture(uImage, (uv - uSource.xy) / uSource.zw).rgb; }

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

vec3 lightLeak(vec2 uv) {
    float wobble = noise(uv * 2.3, 11 + uLeakStyle).x * 0.35 + noise(uv * 5.0, 12).y * 0.10;
    float d;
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
        vec3 h = hash(cell, 21), k = hash(cell, 22);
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
        vec3 h = hash(ivec2(i, 5), 23);
        float x = h.x + 0.004 * noise(vec2(p.y * 3.0, float(i)), 24).x;
        v += falloff(0.0003, 0.0011, abs(p.x - x)) * smoothstep(0.45, 0.8, noise(vec2(p.y * 6.0, float(i) * 7.0), 25).y) * 0.55;
    }
    return min(v, 1.0);
}

void main() {
    vec2 uv = uTile.xy + vPos * uTile.zw;
    vec2 unit = uSize / max(uSize.x, uSize.y);
    vec2 p = uv * unit;
    float radius = length(p - 0.5 * unit) / length(0.5 * unit);

    // Lente
    vec2 shift = (uv - 0.5) * radius * uAberration * 0.012;
    vec3 c = vec3(fetch(uv - shift).r, fetch(uv).g, fetch(uv + shift).b);
    if (uSharpness != 0.0) {
        float reach = uSharpness > 0.0 ? 1.0 / 2000.0 : 2.2 / 2000.0;
        vec2 o = max(vec2(reach) / unit, 1.0 / uSize);
        vec3 around = (fetch(uv + vec2(o.x, 0.0)) + fetch(uv - vec2(o.x, 0.0)) + fetch(uv + vec2(0.0, o.y)) + fetch(uv - vec2(0.0, o.y))
            + 0.7 * (fetch(uv + o * 0.7) + fetch(uv - o * 0.7) + fetch(uv + vec2(o.x, -o.y) * 0.7) + fetch(uv + vec2(-o.x, o.y) * 0.7))) / 6.8;
        if (uSharpness > 0.0) c += luma(c - around) * uSharpness * 1.8;
        else c = mix(c, around, -uSharpness);
        c = clamp(c, 0.0, 1.0);
    }

    // Exposição
    vec4 near = texture(uNear, uv), far = texture(uFar, uv);
    vec3 lin = expose(toLinear(c));
    float l = mix(near.a, luma(toSrgb(min(lin, 1.0))), 0.4);
    lin *= exp2(uShadows * 1.5 * (1.0 - smoothstep(0.0, 0.6, l)) + uHighlights * 1.3 * smoothstep(0.4, 1.0, l));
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
    c = mix(c, texture(uLut, c * (32.0 / 33.0) + 0.5 / 33.0).rgb, uStrength);

    // Cópia
    c = c * (1.0 - 0.26 * uFade) + 0.15 * uFade;
    if (uLeak > 0.0) c = 1.0 - (1.0 - c) * (1.0 - lightLeak(uv) * uLeak);
    if (uGrain > 0.0) {
        vec2 g = p * mix(1500.0, 420.0, uGrainSize);
        vec3 n = 0.62 * noise(g, 1 + uGrainSeed) + 0.38 * noise(g * 2.03 + 17.0, 2 + uGrainSeed) - 0.5;
        n = mix(n, vec3(n.g), mix(0.65, 1.0, uMono));
        float tone = luma(c);
        c += n * uGrain * 0.55 * (0.25 + 3.0 * tone * (1.0 - tone));
    }
    if (uDust > 0.0) c = mix(c, vec3(0.93, 0.91, 0.86), dust(p) * uDust);
    c += (hash(ivec2(uv * uSize), 31) - 0.5) / 255.0;      // dithering contra faixas no céu
    outColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
"""
}
