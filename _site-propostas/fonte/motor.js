/* Motor de revelação: a mesma ordem e a mesma conta do Shaders.kt do aplicativo, em WebGL2.
   Sem WebGL2, cai para uma revelação simplificada no processador (só cor, luz e grão). */
const COMUM = `#version 300 es
precision highp float; precision highp int; precision highp sampler3D;
in vec2 vPos; out vec4 outColor;
uniform float uExposure, uTemperature, uTint; uniform vec4 uGlass;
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
`;
const RUIDO = `
uvec3 pcg(uvec3 v) {
  v = v * 1664525u + 1013904223u;
  v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
  v ^= v >> 16u;
  v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
  return v;
}
vec3 hash(ivec2 p, int seed) { return vec3(pcg(uvec3(ivec3(p, seed) + 32768)) >> 8u) / 16777215.0; }
vec3 noise(vec2 p, int seed) {
  ivec2 i = ivec2(floor(p)); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
  return mix(mix(hash(i, seed), hash(i + ivec2(1, 0), seed), f.x), mix(hash(i + ivec2(0, 1), seed), hash(i + ivec2(1, 1), seed), f.x), f.y);
}
`;
const GLSL = {
  vertice: `#version 300 es
in vec2 aPos; out vec2 vPos; uniform float uFlipY;
void main() { vPos = aPos; gl_Position = vec4((aPos * 2.0 - 1.0) * vec2(1.0, 1.0 - 2.0 * uFlipY), 0.0, 1.0); }`,
  realce: COMUM + `uniform sampler2D uImage;
void main() {
  vec3 c = expose(toLinear(texture(uImage, vPos).rgb)); float m = max(c.r, max(c.g, c.b));
  outColor = vec4(min(c, 1.0) * smoothstep(0.45, 1.0, m), luma(toSrgb(min(c, 1.0))));
}`,
  desfoque: COMUM + `uniform sampler2D uImage; uniform vec2 uStep;
void main() {
  vec4 sum = vec4(0.0); float total = 0.0;
  for (int i = -12; i <= 12; i++) { float x = float(i) / 12.0, w = exp(-4.5 * x * x); sum += texture(uImage, vPos + uStep * x) * w; total += w; }
  outColor = sum / total;
}`,
  bandeja: COMUM + RUIDO + `uniform sampler2D uImage; uniform float uTime, uAspect;
void main() {
  vec2 p = vPos * vec2(uAspect, 1.0) * 3.0;
  float wet = 1.0 - smoothstep(0.80, 0.97, uTime);
  float flow = noise(p + vec2(uTime * 2.2, -uTime), 91).x * 0.6 + noise(p * 2.3 - vec2(uTime, uTime * 2.6), 92).y * 0.4;
  vec2 ripple = vec2(noise(p * 1.7 + uTime * 5.0, 93).x, noise(p * 1.7 - uTime * 4.0, 94).y) - 0.5;
  vec3 c = texture(uImage, clamp(vPos + ripple * 0.012 * wet, 0.0, 1.0)).rgb;
  float late = noise(p * 0.6, 95).x * 0.6 + noise(p * 1.9, 96).x * 0.4;
  float light = dot(c, vec3(0.2126, 0.7152, 0.0722));
  float k = smoothstep(0.0, 1.0, clamp((uTime - 0.04 - 0.16 * late - 0.18 * light) / 0.50, 0.0, 1.0));
  vec3 paper = vec3(0.965, 0.955, 0.93);
  vec3 image = paper * pow(clamp(c / paper, 0.004, 1.1), vec3(k * k));
  c = mix(image, c, smoothstep(0.90, 1.0, uTime));
  float sheen = pow(1.0 - abs(flow * 2.0 - 1.0), 14.0);
  c += sheen * 0.07 * wet;
  vec3 safe = vec3(0.80, 0.13, 0.06) * (0.10 + 0.90 * dot(c, vec3(0.30, 0.50, 0.20)));
  outColor = vec4(mix(c, safe, wet), 1.0);
}`,
  revelar: COMUM + RUIDO + `uniform sampler2D uImage, uNear, uFar; uniform sampler3D uLut;
uniform vec4 uTile; uniform vec2 uSize; uniform float uN;
uniform float uContrast, uHighlights, uShadows, uSaturation, uFade, uGrain, uGrainSize, uHalation, uBloom, uVignette, uLeak, uAberration, uDust, uMono;
uniform int uSeed;
float falloff(float a, float b, float x) { return 1.0 - smoothstep(a, b, x); }
vec3 fetch(vec2 uv) { return texture(uImage, uv).rgb; }
vec3 lightLeak(vec2 uv) {
  float wobble = noise(uv * 2.3, 11 + uSeed).x * 0.35 + noise(uv * 5.0, 12 + uSeed).y * 0.10;
  float f = falloff(0.0, 0.62, 1.0 - uv.x + wobble);
  vec3 hot = mix(vec3(0.85, 0.10, 0.06), vec3(1.0, 0.50, 0.12), smoothstep(0.15, 0.65, f));
  return mix(hot, vec3(1.0, 0.88, 0.62), smoothstep(0.65, 1.0, f)) * f;
}
float dust(vec2 p) {
  float v = 0.0; vec2 g = p * 11.0; ivec2 base = ivec2(floor(g));
  for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
    ivec2 cell = base + ivec2(x, y); vec3 h = hash(cell, 21 + uSeed), k = hash(cell, 22 + uSeed); vec2 d = g - vec2(cell) - h.xy;
    if (h.z < 0.45) { float r = 0.008 + 0.028 * k.x * k.x; v += falloff(r * 0.4, r, length(d * vec2(1.0, 0.6 + k.y))) * 0.9; }
    else if (h.z > 0.90) { float R = 0.25 + 0.4 * k.x, a = atan(d.y, d.x) + 3.14159 * k.y; v += falloff(0.004, 0.014, abs(length(d) - R)) * falloff(0.55, 0.75, abs(a)) * 0.7; }
  }
  return min(v, 1.0);
}
void main() {
  vec2 uv = uTile.xy + vPos * uTile.zw, unit = uSize / max(uSize.x, uSize.y), p = uv * unit;
  float radius = length(p - 0.5 * unit) / length(0.5 * unit);
  vec2 shift = (uv - 0.5) * radius * uAberration * 0.012;
  vec3 c = vec3(fetch(uv - shift).r, fetch(uv).g, fetch(uv + shift).b);
  vec4 near = texture(uNear, uv), far = texture(uFar, uv);
  vec3 lin = expose(toLinear(c));
  float l = mix(near.a, luma(toSrgb(min(lin, 1.0))), 0.4);
  lin *= exp2(uShadows * 1.5 * (1.0 - smoothstep(0.0, 0.6, l)) + uHighlights * 1.3 * smoothstep(0.4, 1.0, l));
  lin *= 1.0 - uVignette * 0.88 * smoothstep(0.25, 1.1, radius);
  float glow = max(max(near.r, max(near.g, near.b)) - 0.6 * smoothstep(0.5, 1.0, l), 0.0);
  glow = 1.0 - exp(-glow * 5.0);
  lin += vec3(0.80, 0.17, 0.035) * glow * uHalation * (1.0 - 0.7 * min(lin, 1.0));
  lin += far.rgb * uBloom * 0.75 * (1.0 - min(lin, 1.0));
  c = clamp(toSrgb(lin), 0.0, 1.0);
  c = uContrast > 0.0 ? mix(c, c * c * (3.0 - 2.0 * c), uContrast * 0.9) : mix(c, 0.5 + (c - 0.5) * 0.45, -uContrast);
  float y = luma(c);
  c = clamp(y + (c - y) * (1.0 + uSaturation), 0.0, 1.0);
  c = texture(uLut, c * ((uN - 1.0) / uN) + 0.5 / uN).rgb;
  c = c * (1.0 - 0.26 * uFade) + 0.15 * uFade;
  if (uLeak > 0.0) c = 1.0 - (1.0 - c) * (1.0 - lightLeak(uv) * uLeak);
  if (uGrain > 0.0) {
    vec2 g = p * mix(1500.0, 420.0, uGrainSize);
    vec3 n = 0.62 * noise(g, 1 + uSeed) + 0.38 * noise(g * 2.03 + 17.0, 2 + uSeed) - 0.5;
    n = mix(n, vec3(n.g), mix(0.65, 1.0, uMono));
    float tone = luma(c);
    c += n * uGrain * 0.55 * (0.25 + 3.0 * tone * (1.0 - tone));
  }
  if (uDust > 0.0) c = mix(c, vec3(0.93, 0.91, 0.86), dust(p) * uDust);
  c += (hash(ivec2(uv * uSize), 31) - 0.5) / 255.0;
  outColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}`,
};

/* ---- Fotos e cubos de cor ---- */
const imagens = new Map();
function carregar(url) {
  if (!imagens.has(url)) imagens.set(url, (async () => { const i = new Image(); i.src = url; await i.decode(); return i; })());
  return imagens.get(url);
}
const FILME = Object.fromEntries(FILMES.map((f, i) => [f.id, Object.assign(f, { i })]));
const cubos = { fino: null, base: null };
async function abrirCubos() {
  const ler = async (url) => {
    const im = await carregar(url), c = document.createElement('canvas'); c.width = im.naturalWidth; c.height = im.naturalHeight;
    const x = c.getContext('2d', { willReadFrequently: true }); x.drawImage(im, 0, 0); return x.getImageData(0, 0, c.width, c.height);
  };
  [cubos.base, cubos.fino] = await Promise.all([ler(CUBOS), ler(CUBOS_FINOS)]);
}
/* Tira [g][b*n+r] do arquivo para a ordem r, g, b da textura 3D. */
function cubo(id) {
  const fino = FINOS.indexOf(id), n = fino >= 0 ? 33 : 17, d = fino >= 0 ? cubos.fino : cubos.base, linha = (fino >= 0 ? fino : FILME[id].i) * n;
  const out = new Uint8Array(n * n * n * 3);
  let o = 0;
  for (let b = 0; b < n; b++) for (let g = 0; g < n; g++) for (let r = 0; r < n; r++) {
    const q = ((linha + g) * d.width + b * n + r) * 4;
    out[o++] = d.data[q]; out[o++] = d.data[q + 1]; out[o++] = d.data[q + 2];
  }
  return { n, dados: out };
}
/* Cor de saída de um filme para uma entrada 0–1; interpolação trilinear. */
const cubosProntos = new Map();
function corDoFilme(id, r, g, b) {
  if (!id) return [r * 255, g * 255, b * 255];
  if (!cubosProntos.has(id)) cubosProntos.set(id, cubo(id));
  const { n, dados } = cubosProntos.get(id), m = n - 1, p = [r, g, b].map((v) => Math.min(Math.max(v, 0), 1) * m), i = p.map((v) => Math.min(Math.floor(v), m - 1)), f = p.map((v, k) => v - i[k]), s = [0, 0, 0];
  for (let k = 0; k < 8; k++) {
    const a = k & 1, e = (k >> 1) & 1, h = k >> 2, w = (a ? f[0] : 1 - f[0]) * (e ? f[1] : 1 - f[1]) * (h ? f[2] : 1 - f[2]), q = ((i[2] + h) * n * n + (i[1] + e) * n + i[0] + a) * 3;
    s[0] += w * dados[q]; s[1] += w * dados[q + 1]; s[2] += w * dados[q + 2];
  }
  return s;
}

const VIDROS = { nenhum: null, amarelo: [.36, .62, .02], laranja: [.68, .40, -.08], vermelho: [1.06, .08, -.14], verde: [.10, .86, .04] };
const NEUTRO = { exposicao: 0, contraste: 0, realces: 0, sombras: 0, temperatura: 0, matiz: 0, saturacao: 0, desbotado: 0, grao: 0, tamanho: .3, halacao: 0, brilho: 0, vinheta: 0, vazamento: 0, aberracao: 0, poeira: 0 };
/* O filme traz o próprio corpo (grão, tamanho, halação, brilho); o que foi mexido à mão vale por cima. */
function completo(v) {
  const f = v.filme && FILME[v.filme], corpo = f ? { grao: f.g[0] / 100, tamanho: f.g[1] / 100, halacao: f.g[2] / 100, brilho: f.g[3] / 100 } : {};
  return { ...NEUTRO, ...corpo, ...v.ajuste };
}

const motor = (() => {
  const tela = document.createElement('canvas');
  let gl, prog, texturas, lutTex, alvos, tick = 0, naBandeja = '';
  function programa(frag) {
    const p = gl.createProgram();
    for (const [t, s] of [[gl.VERTEX_SHADER, GLSL.vertice], [gl.FRAGMENT_SHADER, frag]]) { const h = gl.createShader(t); gl.shaderSource(h, s); gl.compileShader(h); gl.attachShader(p, h); }
    gl.bindAttribLocation(p, 0, 'aPos'); gl.linkProgram(p);
    if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(p) || gl.getAttachedShaders(p).map((s) => gl.getShaderInfoLog(s)).join());
    const onde = {}, u = (n) => (n in onde ? onde[n] : (onde[n] = gl.getUniformLocation(p, n)));
    return { usar: () => gl.useProgram(p), f: (n, ...v) => gl['uniform' + v.length + 'f'](u(n), ...v), i: (n, v) => gl.uniform1i(u(n), v) };
  }
  const textura = (alvo = gl.TEXTURE_2D, min = gl.LINEAR) => {
    const t = gl.createTexture(); gl.bindTexture(alvo, t);
    for (const [k, v] of [[gl.TEXTURE_MIN_FILTER, min], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_R, gl.CLAMP_TO_EDGE]]) gl.texParameteri(alvo, k, v);
    return t;
  };
  function novoAlvo() { const t = textura(), f = gl.createFramebuffer(); return { t, f, w: 0, h: 0 }; }
  function ligar(a, w, h) {
    if (!a) { gl.bindFramebuffer(gl.FRAMEBUFFER, null); gl.viewport(0, 0, w, h); return; }
    gl.activeTexture(gl.TEXTURE0);
    if (a.w !== w || a.h !== h) {
      gl.bindTexture(gl.TEXTURE_2D, a.t); gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, w, h, 0, gl.RGBA, gl.UNSIGNED_BYTE, null);
      gl.bindFramebuffer(gl.FRAMEBUFFER, a.f); gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, a.t, 0); a.w = w; a.h = h;
    }
    gl.bindFramebuffer(gl.FRAMEBUFFER, a.f); gl.viewport(0, 0, w, h);
  }
  const entrada = (unidade, t, alvo = gl.TEXTURE_2D) => { gl.activeTexture(gl.TEXTURE0 + unidade); gl.bindTexture(alvo, t); };
  function iniciar() {
    gl = tela.getContext('webgl2', { alpha: false, antialias: false, powerPreference: 'low-power' });
    if (!gl) return false;
    const b = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, b); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([0, 0, 1, 0, 0, 1, 1, 1]), gl.STATIC_DRAW); gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0);
    gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1);
    naBandeja = ''; texturas = new Map(); lutTex = new Map(); prog = {};
    for (const k of ['realce', 'desfoque', 'bandeja', 'revelar']) prog[k] = programa(GLSL[k]);
    alvos = { a: novoAlvo(), b: novoAlvo(), perto: novoAlvo(), longe: novoAlvo(), foto: novoAlvo() };
    return true;
  }
  let vivo = false;
  try { vivo = iniciar(); } catch (e) { console.warn('Sem revelação por GPU:', e.message); }
  tela.addEventListener('webglcontextlost', (e) => { e.preventDefault(); vivo = false; });
  tela.addEventListener('webglcontextrestored', () => { vivo = iniciar(); refazerTudo(); });
  function fotoNaGpu(im) {
    let t = texturas.get(im);
    if (!t) {
      if (texturas.size >= 7) { const [velha, v] = [...texturas].sort((a, b) => a[1].uso - b[1].uso)[0]; gl.deleteTexture(v.t); texturas.delete(velha); }
      t = { t: textura(gl.TEXTURE_2D, gl.LINEAR_MIPMAP_LINEAR) }; gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, im); gl.generateMipmap(gl.TEXTURE_2D); texturas.set(im, t);
    }
    t.uso = ++tick; return t.t;
  }
  function filmeNaGpu(id) {
    if (!lutTex.has(id)) {
      const c = id ? cubo(id) : { n: 2, dados: new Uint8Array([0, 0, 0, 255, 0, 0, 0, 255, 0, 255, 255, 0, 0, 0, 255, 255, 0, 255, 0, 255, 255, 255, 255, 255]) };
      const t = textura(gl.TEXTURE_3D); gl.texImage3D(gl.TEXTURE_3D, 0, gl.RGB8, c.n, c.n, c.n, 0, gl.RGB, gl.UNSIGNED_BYTE, c.dados); lutTex.set(id, { t, n: c.n });
    }
    return lutTex.get(id);
  }
  const luz = (p, a, v, mono) => { const g = VIDROS[v.vidro || 'nenhum']; p.f('uGlass', ...(g || [0, 0, 0]), g && mono ? 1 : 0); p.f('uExposure', a.exposicao); p.f('uTemperature', a.temperatura); p.f('uTint', a.matiz); };
  /* corte = [x, y, l, a] da foto inteira, 0–1. */
  function revelar(im, v, w, h, corte, destino = null) {
    const a = completo(v), f = v.filme ? FILME[v.filme] : null, mono = f ? f.m : 0, iw = im.naturalWidth, ih = im.naturalHeight, k = 384 / Math.max(iw, ih), sw = Math.round(iw * k), sh = Math.round(ih * k), foto = fotoNaGpu(im), lut = filmeNaGpu(v.filme || null);
    const passo = (p, t, alvo) => { entrada(0, t); p.i('uImage', 0); p.f('uFlipY', 0); ligar(alvo, sw, sh); entrada(0, t); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4); };
    prog.realce.usar(); luz(prog.realce, a, v, mono); passo(prog.realce, foto, alvos.a);
    prog.desfoque.usar();
    const borrar = (de, para, r) => { prog.desfoque.f('uStep', r / sw, 0); passo(prog.desfoque, de.t, alvos.b); prog.desfoque.f('uStep', 0, r / sh); passo(prog.desfoque, alvos.b.t, para); };
    borrar(alvos.a, alvos.perto, 384 * .022); borrar(alvos.perto, alvos.longe, 384 * .085);
    const p = prog.revelar; p.usar(); luz(p, a, v, mono);
    const total = [w / corte[2], h / corte[3]], miudo = Math.min(1, .35 + Math.max(...total) / 1400);   // em miniatura o grão vira chuvisco: diminui
    p.f('uTile', ...corte); p.f('uSize', ...total); p.f('uN', lut.n); p.f('uMono', mono); p.i('uSeed', v.semente || 0);
    for (const [n, c] of [['uContrast', 'contraste'], ['uHighlights', 'realces'], ['uShadows', 'sombras'], ['uSaturation', 'saturacao'], ['uFade', 'desbotado'], ['uGrainSize', 'tamanho'], ['uHalation', 'halacao'], ['uBloom', 'brilho'], ['uVignette', 'vinheta'], ['uLeak', 'vazamento'], ['uAberration', 'aberracao'], ['uDust', 'poeira']]) p.f(n, a[c]);
    p.f('uGrain', a.grao * miudo);
    p.i('uImage', 0); p.i('uNear', 1); p.i('uFar', 2); p.i('uLut', 3);
    if (!destino) mesa(w, h);
    p.f('uFlipY', destino ? 0 : 1); ligar(destino, w, h);
    entrada(1, alvos.perto.t); entrada(2, alvos.longe.t); entrada(3, lut.t, gl.TEXTURE_3D); entrada(0, foto);
    gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    return tela;
  }
  const mesa = (w, h) => { if (tela.width !== w) tela.width = w; if (tela.height !== h) tela.height = h; };
  function bandeja(im, v, w, h, corte, tempo) {
    const chave = [im.src.length, JSON.stringify(v), w, h, corte].join();
    if (naBandeja !== chave) { revelar(im, v, w, h, corte, alvos.foto); naBandeja = chave; }
    const p = prog.bandeja; p.usar(); p.f('uTime', tempo); p.f('uAspect', w / h); p.i('uImage', 0); p.f('uFlipY', 1); mesa(w, h); ligar(null, w, h); entrada(0, alvos.foto.t); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    return tela;
  }
  return { get vivo() { return vivo; }, revelar, bandeja };
})();

/* Sem GPU: até 480 px, só exposição, temperatura, vinheta, filme, desbotado e grão. */
const reserva = document.createElement('canvas');
function revelarNaCpu(im, v, w, h, corte, tempo = 1) {
  const k = Math.min(1, 480 / Math.max(w, h)), W = Math.max(1, Math.round(w * k)), H = Math.max(1, Math.round(h * k)), a = completo(v), f = v.filme && FILME[v.filme], g = f && f.m && VIDROS[v.vidro || 'nenhum'];
  reserva.width = W; reserva.height = H;
  const x = reserva.getContext('2d', { willReadFrequently: true }), iw = im.naturalWidth, ih = im.naturalHeight; x.drawImage(im, corte[0] * iw, corte[1] * ih, corte[2] * iw, corte[3] * ih, 0, 0, W, H);
  const d = x.getImageData(0, 0, W, H), ex = 2 ** (a.exposicao * 2), wb = [1 + .3 * a.temperatura, 1, 1 - .34 * a.temperatura], lin = (c) => (c / 255) ** 2.2, srgb = (c) => Math.max(c, 0) ** (1 / 2.2);
  for (let j = 0, q = 0; j < H; j++) for (let i = 0; i < W; i++, q += 4) {
    const r = Math.hypot(i / W - .5, j / H - .5) / .707, vg = ex * (1 - a.vinheta * .88 * Math.min(1, Math.max(0, (r - .25) / .85)));
    let c = [0, 1, 2].map((n) => lin(d.data[q + n]) * vg * wb[n]); if (g) { const y = Math.max(0, c[0] * g[0] + c[1] * g[1] + c[2] * g[2]); c = [y, y, y]; }
    const s = corDoFilme(v.filme, srgb(c[0]), srgb(c[1]), srgb(c[2])), n = (Math.random() - .5) * a.grao * 70;
    for (let m = 0; m < 3; m++) d.data[q + m] = s[m] * (1 - .26 * a.desbotado) + 38 * a.desbotado + n;
    if (tempo < 1) { const y = (d.data[q] * .3 + d.data[q + 1] * .5 + d.data[q + 2] * .2) / 255, e = Math.min(1, Math.max(0, (tempo - .1 - .25 * y) / .5)), z = 1 - (1 - y) * e, mo = Math.min(1, Math.max(0, (.97 - tempo) / .17)); [204, 33, 15].forEach((t, m) => { d.data[q + m] = d.data[q + m] * (1 - mo) + t * (.1 + .9 * z) * mo; }); }
  }
  x.putImageData(d, 0, 0); return reserva;
}

/* ---- Cada foto da página é um Quadro: revela quando aparece, no tamanho em que aparece ---- */
const quadros = new Set(), fila = new Set();
const olho = new IntersectionObserver((es) => es.forEach((e) => { const q = e.target._quadro; q.visivel = e.isIntersecting; if (q.visivel && q.sujo) pedir(q); }), { root: document.getElementById('palco'), rootMargin: '35% 0px' });
const regua = new ResizeObserver((es) => es.forEach((e) => { const q = e.target._quadro, w = Math.round(e.contentRect.width), h = Math.round(e.contentRect.height); if (w && h && (w !== q.cw || h !== q.ch)) { q.cw = w; q.ch = h; q.marcar(); } }));
let agendado = false;
function pedir(q) { fila.add(q); if (!agendado) { agendado = true; requestAnimationFrame(rodar); } }
async function rodar() {
  agendado = false;
  let n = 0;
  for (const q of [...fila]) { if (n >= 4 && !q.urgente) break; fila.delete(q); if (q.visivel && q.sujo && q.revelar()) n++; }
  if (fila.size) { agendado = true; requestAnimationFrame(rodar); }
}
function refazerTudo() { quadros.forEach((q) => q.marcar()); }
const acaba = (v) => Math.max(1, Math.round(v));
class Quadro {
  constructor(canvas, op) {
    Object.assign(this, { canvas, cw: 0, ch: 0, foco: [.5, .5], teto: 1600, rapido: false, sujo: true, tempo: null }, op); canvas._quadro = this;
    this.x = canvas.getContext('2d'); quadros.add(this); regua.observe(canvas); olho.observe(canvas);
  }
  mudar(op) { Object.assign(this, op); this.marcar(); }
  marcar() { this.sujo = true; if (this.visivel) pedir(this); }
  soltar() { quadros.delete(this); fila.delete(this); regua.unobserve(this.canvas); olho.unobserve(this.canvas); }
  corte(prop) {
    if (this.faixa !== undefined) { const i = this.faixa; this.faixa = undefined; const c = this.corte(prop * 5); this.faixa = i; return [c[0] + c[2] * i / 5, c[1], c[2] / 5, c[3]]; }
    const f = FOTOS[this.foto], p = f.w / f.h; return p > prop ? [(1 - prop / p) * this.foco[0], 0, prop / p, 1] : [0, (1 - p / prop) * this.foco[1], 1, p / prop];
  }
  revelar() {
    const im = imagemPronta.get(this.foto);
    if (!im) { this.abrir(); return false; }
    if (!this.cw) return false;
    const k = Math.min(devicePixelRatio || 1, 2, (this.rapido ? 900 : this.teto) / Math.max(this.cw, this.ch)), w = acaba(this.cw * k), h = acaba(this.ch * k), c = this.corte(this.cw / this.ch);
    if (this.canvas.width !== w || this.canvas.height !== h) { this.canvas.width = w; this.canvas.height = h; }
    this.sujo = false;
    if (this.cru) this.x.drawImage(im, c[0] * im.naturalWidth, c[1] * im.naturalHeight, c[2] * im.naturalWidth, c[3] * im.naturalHeight, 0, 0, w, h);
    else {
      const t = this.tempo, s = motor.vivo ? (t === null ? motor.revelar(im, this.visual, w, h, c) : motor.bandeja(im, this.visual, w, h, c, t)) : revelarNaCpu(im, this.visual, w, h, c, t === null ? 1 : t);
      this.x.drawImage(s, 0, 0, w, h);
    }
    this.canvas.classList.add('revelada');
    return true;
  }
  async abrir() {
    const nome = this.foto;
    if (!imagemPronta.has(nome)) imagemPronta.set(nome, await carregar(FOTOS[nome].src));
    this.marcar();
  }
}
const imagemPronta = new Map();
