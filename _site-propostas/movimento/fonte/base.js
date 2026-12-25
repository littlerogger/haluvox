/* Peças comuns: tela, líquido revelador, letras elásticas, filmes e acabamento. */
THREE.ColorManagement.enabled = false;
const V2 = THREE.Vector2, V3 = THREE.Vector3, V4 = THREE.Vector4;
const lim = (x, a = 0, b = 1) => Math.min(b, Math.max(a, x)), mix = (a, b, t) => a + (b - a) * t;
const faixa = (x, a, b) => lim((x - a) / (b - a)), suave = (x, a = 0, b = 1) => { const t = faixa(x, a, b); return t * t * (3 - 2 * t); };
const sai = (t) => 1 - Math.pow(1 - lim(t), 3), entra = (t) => Math.pow(lim(t), 3), vai = (t) => (t = lim(t), t < .5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2);
const acaso = (i) => { const s = Math.sin(i * 127.1 + 11.7) * 43758.5453; return s - Math.floor(s); };
const tela = { w: 1, h: 1, asp: 1, pe: false, dpr: 1, escala: 1 };
const dedo = { x: 0, y: 0, px: 0, py: 0, sx: 0, sy: 0, usado: 0, preso: false };

const RUIDO = `
float h11(vec2 p){ p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
float vn(vec2 p){ vec2 i = floor(p), f = fract(p); f = f*f*(3.-2.*f); return mix(mix(h11(i), h11(i+vec2(1,0)), f.x), mix(h11(i+vec2(0,1)), h11(i+vec2(1,1)), f.x), f.y); }
float fbm(vec2 p){ float s = 0., a = .5; for(int i = 0; i < 4; i++){ s += a * vn(p); p = p * 2.03 + 7.1; a *= .5; } return s; }`;
/* Conta de cor do aplicativo: tabela 17x17x17 de cada filme, uma embaixo da outra. */
const FILME_GLSL = `uniform sampler2D tCubos;
vec3 filme(vec3 c, float i){ c = clamp(c, 0., 1.) * 16.; float b = floor(c.b), f = c.b - b; vec2 q = vec2(289., 1785.); float y = (i * 17. + .5 + c.g) / q.y;
  return mix(texture2D(tCubos, vec2((b * 17. + .5 + c.r) / q.x, y)).rgb, texture2D(tCubos, vec2((min(b + 1., 16.) * 17. + .5 + c.r) / q.x, y)).rgb, f); }`;

/* Passe de tela inteira. */
const camPlana = new THREE.OrthographicCamera(-1, 1, 1, -1, 0, 1), trio = new THREE.BufferGeometry();
trio.setAttribute('position', new THREE.BufferAttribute(new Float32Array([-1, -1, 0, 3, -1, 0, -1, 3, 0]), 3));
class Passe {
  constructor(frag, uni) {
    this.u = {}; for (const k in uni) this.u[k] = { value: uni[k] };
    this.m = new THREE.ShaderMaterial({ uniforms: this.u, depthTest: false, depthWrite: false, blending: THREE.NoBlending, vertexShader: 'varying vec2 uv0; void main(){ uv0 = position.xy * .5 + .5; gl_Position = vec4(position.xy, 0., 1.); }', fragmentShader: 'precision highp float; varying vec2 uv0;\n' + frag });
    this.c = new THREE.Scene(); const q = new THREE.Mesh(trio, this.m); q.frustumCulled = false; this.c.add(q);
  }
  faz(r, alvo) { r.setRenderTarget(alvo); r.render(this.c, camPlana); }
}
const alvo = (w, h, o = {}) => new THREE.WebGLRenderTarget(w, h, { minFilter: THREE.LinearFilter, magFilter: THREE.LinearFilter, depthBuffer: false, generateMipmaps: false, colorSpace: THREE.NoColorSpace, ...o });

/* Líquido: velocidade, pressão e revelador, tudo na placa de vídeo. */
class Liquido {
  constructor(r) {
    this.r = r; const f = { type: THREE.HalfFloatType, format: THREE.RGBAFormat }, n = 112, m = tela.pe ? 256 : 384;
    const par = (w, h) => ({ a: alvo(w, h, f), b: alvo(w, h, f), troca() { [this.a, this.b] = [this.b, this.a]; } });
    const s = (k) => (tela.asp > 1 ? [Math.round(k * tela.asp), k] : [k, Math.round(k / tela.asp)]);
    this.v = par(...s(n)); this.p = par(...s(n)); this.d = par(...s(m)); this.div = alvo(...s(n), f);
    const px = new V2(1 / this.v.a.width, 1 / this.v.a.height); this.fila = []; this.seca = .55;
    this.pinga = new Passe('uniform sampler2D t; uniform vec2 p; uniform vec3 c; uniform float asp, r; void main(){ vec2 d = uv0 - p; d.x *= asp; gl_FragColor = vec4(texture2D(t, uv0).xyz + c * exp(-dot(d, d) / r), 1.); }', { t: null, p: new V2(), c: new V3(), asp: 1, r: .001 });
    this.leva = new Passe('uniform sampler2D t, v; uniform vec2 px; uniform float dt, k; void main(){ vec2 q = uv0 - dt * texture2D(v, uv0).xy * px; gl_FragColor = texture2D(t, q) / (1. + k * dt); }', { t: null, v: null, px, dt: .016, k: 0 });
    this.gira = new Passe(`uniform sampler2D v; uniform vec2 px; uniform float dt; float w(vec2 q){ return texture2D(v, q + vec2(px.x, 0)).y - texture2D(v, q - vec2(px.x, 0)).y - texture2D(v, q + vec2(0, px.y)).x + texture2D(v, q - vec2(0, px.y)).x; }
      void main(){ vec2 g = vec2(abs(w(uv0 + vec2(0, px.y))) - abs(w(uv0 - vec2(0, px.y))), abs(w(uv0 - vec2(px.x, 0))) - abs(w(uv0 + vec2(px.x, 0)))); g = g / (length(g) + 1e-4) * w(uv0) * 14.; gl_FragColor = vec4(clamp(texture2D(v, uv0).xy + g * dt, -900., 900.), 0., 1.); }`, { v: null, px, dt: .016 });
    this.diverge = new Passe('uniform sampler2D v; uniform vec2 px; void main(){ float d = texture2D(v, uv0 + vec2(px.x, 0)).x - texture2D(v, uv0 - vec2(px.x, 0)).x + texture2D(v, uv0 + vec2(0, px.y)).y - texture2D(v, uv0 - vec2(0, px.y)).y; gl_FragColor = vec4(.5 * d, 0., 0., 1.); }', { v: null, px });
    this.aperta = new Passe('uniform sampler2D p, d; uniform vec2 px; void main(){ float s = texture2D(p, uv0 + vec2(px.x, 0)).x + texture2D(p, uv0 - vec2(px.x, 0)).x + texture2D(p, uv0 + vec2(0, px.y)).x + texture2D(p, uv0 - vec2(0, px.y)).x; gl_FragColor = vec4((s - texture2D(d, uv0).x) * .25, 0., 0., 1.); }', { p: null, d: null, px });
    this.solta = new Passe('uniform sampler2D p, v; uniform vec2 px; void main(){ vec2 g = vec2(texture2D(p, uv0 + vec2(px.x, 0)).x - texture2D(p, uv0 - vec2(px.x, 0)).x, texture2D(p, uv0 + vec2(0, px.y)).x - texture2D(p, uv0 - vec2(0, px.y)).x); gl_FragColor = vec4(texture2D(v, uv0).xy - .5 * g, 0., 1.); }', { p: null, v: null, px });
  }
  toque(x, y, dx, dy, r = 1, q = 1) { if (this.fila.length < 14) this.fila.push([x, y, dx, dy, r, q]); }
  passo(dt) {
    const { r, v, p, d, div } = this; dt = Math.min(dt, .033);
    for (const [x, y, dx, dy, raio, q] of this.fila.splice(0)) {
      const u = this.pinga.u; u.asp.value = tela.asp; u.p.value.set(x, y);
      u.t.value = v.a.texture; u.c.value.set(dx, dy, 0); u.r.value = .0016 * raio; this.pinga.faz(r, v.b); v.troca();
      u.t.value = d.a.texture; u.c.value.set(q, 0, 0); u.r.value = .0022 * raio; this.pinga.faz(r, d.b); d.troca();
    }
    this.gira.u.v.value = v.a.texture; this.gira.u.dt.value = dt; this.gira.faz(r, v.b); v.troca();
    this.diverge.u.v.value = v.a.texture; this.diverge.faz(r, div); this.aperta.u.d.value = div.texture;
    for (let i = 0; i < 12; i++) { this.aperta.u.p.value = p.a.texture; this.aperta.faz(r, p.b); p.troca(); }
    this.solta.u.p.value = p.a.texture; this.solta.u.v.value = v.a.texture; this.solta.faz(r, v.b); v.troca();
    const l = this.leva.u; l.dt.value = dt; l.v.value = v.a.texture; l.t.value = v.a.texture; l.k.value = .7; this.leva.faz(r, v.b); v.troca();
    l.v.value = v.a.texture; l.t.value = d.a.texture; l.k.value = this.seca; this.leva.faz(r, d.b); d.troca();
  }
  joga() { [this.v, this.p, this.d].forEach((x) => { x.a.dispose(); x.b.dispose(); }); this.div.dispose(); }
}

/* Letras: contorno da fonte Anybody em duas larguras; a placa mistura as duas a cada quadro. */
const formas = {};
function forma(ch) {
  if (formas[ch]) return formas[ch];
  const [adv, A, B] = LETRAS[ch] || LETRAS[' '], pts = (c) => { const o = []; for (let i = 0; i < c.length; i += 2) o.push(new V2(c[i], c[i + 1])); return o; };
  const cs = A.map((a, k) => { const pa = pts(a), pb = pts(B[k]); if (pb[0].distanceTo(pb[pb.length - 1]) < 1e-3) { pa.pop(); pb.pop(); } return { pa, pb, ar: THREE.ShapeUtils.area(pb) }; });
  const maior = cs.reduce((m, c) => (Math.abs(c.ar) > Math.abs(m) ? c.ar : m), 0), fora = cs.filter((c) => c.ar * maior > 0), furos = cs.filter((c) => c.ar * maior < 0);
  const dentro = (p, poly) => { let d = false; for (let i = 0, j = poly.length - 1; i < poly.length; j = i++) if ((poly[i].y > p.y) !== (poly[j].y > p.y) && p.x < (poly[j].x - poly[i].x) * (p.y - poly[i].y) / (poly[j].y - poly[i].y) + poly[i].x) d = !d; return d; };
  const a = [], b = [], idx = [];
  for (const f of fora) {
    const h = furos.filter((x) => dentro(x.pb[0], f.pb)), ini = a.length / 2, tri = THREE.ShapeUtils.triangulateShape(f.pb.slice(), h.map((x) => x.pb.slice()));
    for (const x of [f, ...h]) x.pa.forEach((p, i) => { a.push(p.x, p.y); b.push(x.pb[i].x, x.pb[i].y); });
    tri.forEach((t) => idx.push(ini + t[0], ini + t[1], ini + t[2]));
  }
  return (formas[ch] = { adv, a, b, idx });
}
const MAXL = 26;
class Palavra extends THREE.Mesh {
  constructor(txt, cor = '#000') {
    const g = new THREE.BufferGeometry(), A = [], B = [], I = [], X = []; let n = 0; txt = txt.slice(0, MAXL);
    [...txt].forEach((ch, i) => { const f = forma(ch); A.push(...f.a); B.push(...f.b); for (let k = 0; k < f.a.length / 2; k++) I.push(i); X.push(...f.idx.map((v) => v + n)); n += f.a.length / 2; });
    g.setAttribute('aA', new THREE.BufferAttribute(new Float32Array(A), 2)); g.setAttribute('aB', new THREE.BufferAttribute(new Float32Array(B), 2)); g.setAttribute('aI', new THREE.BufferAttribute(new Float32Array(I), 1)); g.setIndex(X);
    const L = Array.from({ length: MAXL }, () => new V4());
    super(g, new THREE.ShaderMaterial({ side: THREE.DoubleSide, transparent: true, uniforms: { uL: { value: L }, uS: { value: new V2(1, 1) }, uCor: { value: new THREE.Color(cor) }, uA: { value: 1 } },
      vertexShader: `attribute vec2 aA, aB; attribute float aI; uniform vec4 uL[${MAXL}]; uniform vec2 uS; void main(){ vec4 l = uL[int(aI + .5)]; vec2 p = mix(aA, aB, l.z) * uS; p.y *= l.w; gl_Position = projectionMatrix * modelViewMatrix * vec4(p + l.xy, 0., 1.); }`,
      fragmentShader: 'uniform vec3 uCor; uniform float uA; void main(){ gl_FragColor = vec4(uCor * uA, 0.) + vec4(0., 0., 0., uA); }', blending: THREE.CustomBlending, blendEquation: THREE.AddEquation, blendSrc: THREE.OneFactor, blendDst: THREE.OneMinusSrcAlphaFactor, depthWrite: false }));
    this.frustumCulled = false; this.L = L; this.adv = [...txt].map((c) => forma(c).adv); this.n = txt.length; this.larg = 1; this.alt = 1; this.d = new Float32Array(this.n);
  }
  caixa(L, h) { this.larg = L; this.alt = h; return this; }
  /* dev(i, x): quanto a letra engorda; ent(i): [desvio y, escala y] */
  arruma(dev, ent) {
    const { adv, n, larg, alt } = this, sa = adv.reduce((s, a) => s + a[0], 0), sb = adv.reduce((s, a) => s + a[1] - a[0], 0), vao = .035, w0 = lim((larg / alt - sa - vao * (n - 1)) / sb); let soma = 0;
    for (let i = 0; i < n; i++) { this.d[i] = dev ? dev(i, (i + .5) / n - .5) : 0; soma += this.d[i] * (adv[i][1] - adv[i][0]); }
    let tot = 0; for (let i = 0; i < n; i++) { this.d[i] = lim(w0 + this.d[i] - soma / sb, Math.min(w0 * .45, .12), 1.15); tot += mix(adv[i][0], adv[i][1], this.d[i]) + (i ? vao : 0); }
    const sx = larg / tot; this.material.uniforms.uS.value.set(sx, alt); let x = -larg / 2;
    for (let i = 0; i < n; i++) { const e = ent ? ent(i) : null; this.L[i].set(x, -alt / 2 + (e ? e[0] : 0), this.d[i], e ? e[1] : 1); x += (mix(adv[i][0], adv[i][1], this.d[i]) + vao) * sx; }
  }
  set cor(c) { this.material.uniforms.uCor.value.set(c); } set alfa(a) { this.material.uniforms.uA.value = a; this.visible = a > .002; }
}
/* Várias linhas ajustadas à mesma largura. */
class Cartaz extends THREE.Group {
  constructor(deitado, empe, cor) { super(); this.op = [deitado, empe || deitado]; this.k = cor; this.modo = -1; }
  monta(L, h, vao = .09) {
    const m = tela.pe ? 1 : 0; if (m !== this.modo) { this.modo = m; this.clear(); this.op[m].forEach((t) => { const p = new Palavra(t, this.k); p.renderOrder = this.ordem || 0; if (this.livre) p.material.depthTest = false; this.add(p); }); }
    const n = this.children.length, a = h / (n + vao * (n - 1)); this.children.forEach((p, i) => { p.caixa(L, a); p.position.y = h / 2 - a / 2 - i * a * (1 + vao); }); this.L = L; this.a = a;
  }
  /* e: 0 fora, 1 no lugar; s: saída 0..1 */
  anima(e, s = 0, dx = null, forca = .5) {
    this.visible = e > .001 && s < .999; if (!this.visible) return;
    this.children.forEach((p, l) => p.arruma((i, x) => { const g = dx === null ? 0 : Math.exp(-Math.pow((x * this.L - dx) / (this.L * .13), 2)) * forca; return g + Math.sin(i * 1.7 + l * 2.1) * .5 * (1 - sai(e)) + Math.cos(i * 2.3 + l) * .6 * entra(s); },
      (i) => { const k = sai(faixa(e * 1.6 - (i * .05 + l * .12), 0, 1)), q = entra(faixa(s * 1.6 - (i * .05 + l * .1), 0, 1)); return [this.a * (-.5 * (1 - k) + .5 * q) * 0 + this.a * (1 - k) * 0, Math.max(0, k * (1 - q))]; }));
  }
  set cor(c) { this.k = c; this.children.forEach((p) => { p.cor = c; }); } set alfa(a) { this.children.forEach((p) => { p.alfa = a; }); }
}

/* Acabamento: junta as cenas, aplica o filme escolhido, o negativo, o líquido e o grão. */
const FINAL = `uniform sampler2D tA, tB, tD; uniform vec2 res; uniform float asp, uMix, uTipo, uNeg, uNivel, uT, uFA, uFB, uFM, uFilme, uGrao, uVel, uSobe, uLiq, uInv, uClaro; uniform vec2 uFC;
${RUIDO}${FILME_GLSL}
vec3 nega(vec3 c){ vec3 n = pow(clamp(1. - c, 0., 1.), vec3(.5, .92, 1.25)); return n * vec3(1.05, .84, .70); }
void main(){
  vec2 uv = uv0; float e = 1. / 300.;
  float d = texture2D(tD, uv).x, dx = texture2D(tD, uv + vec2(e, 0)).x - texture2D(tD, uv - vec2(e, 0)).x, dy = texture2D(tD, uv + vec2(0, e)).x - texture2D(tD, uv - vec2(0, e)).x;
  float n = fbm(uv * vec2(asp, 1.) * 3.2 + vec2(uT * .11, -uT * .07));
  float m = smoothstep(.2, .3, d + (n - .5) * .16 * step(.02, d)); vec2 g = vec2(dx, dy) * smoothstep(.02, .3, d);
  vec2 q = uv - g * .03 * uLiq;
  float nivel = 0., borda = 0.;
  if (uSobe > .5) { float y = uv.y - uNivel * 1.3 + .12 + (n - .5) * .22 + sin(uv.x * asp * 5. + uT * 1.3) * .012; nivel = 1. - smoothstep(-.004, .004, y); borda = exp(-abs(y) * 60.); q.y += borda * .02; }
  vec2 ab = (uv - .5) * uVel * .012;
  vec3 c = vec3(texture2D(tA, q + ab).r, texture2D(tA, q).g, texture2D(tA, q - ab).b);
  if (uMix > 0.) {
    vec3 b = texture2D(tB, q).rgb; vec2 r = (uv - .5) * vec2(asp, 1.); float L = length(vec2(asp, 1.)) * .5, t = 0.;
    if (uTipo < 1.5) t = length(r) / L * .75 + n * .5;
    else if (uTipo < 2.5) t = (1. - uv.x) * .86 + step(.5, fract(uv.y * 7.)) * .07;
    else if (uTipo < 3.5) t = length(r) / L * 1.05;
    else t = uv.y * .9 + n * .3;
    float k = uMix * 1.25; c = mix(c, b, 1. - smoothstep(k - .006, k + .0001, t)); 
  }
  float fz = uFM * 1.6 - length((uv - uFC) * vec2(asp, 1.)) / max(asp, 1.);
  vec3 f = mix(filme(c, uFA), filme(c, uFB), smoothstep(-.01, .01, fz)); f += vec3(1., .5, .2) * exp(-abs(fz) * 50.) * step(.001, uFM) * (1. - step(.999, uFM)) * .6;
  c = mix(c, f, uFilme);
  m *= uInv; float estado = mix(uNeg, 1. - uNeg, m); if (uSobe > .5) estado = mix(estado, m, nivel);
  vec3 neg = nega(c); c = mix(c, neg, estado);
  float br = smoothstep(.1, .24, d) * (1. - smoothstep(.24, .5, d)); vec3 nn = normalize(vec3(-g * 3., .35));
  c += (pow(max(dot(nn, normalize(vec3(-.5, .7, .6))), 0.), 24.) * .55 * br + borda * .16) * uLiq;
  vec2 px = uv * res / max(1., res.y / 900.);
  float gr = (vn(px * .8 + fract(uT) * 91.) + h11(px + fract(uT * 1.37) * 37.) - 1.); float lum = dot(c, vec3(.3, .59, .11));
  c += gr * uGrao * (.35 + .65 * (1. - abs(lum * 2. - 1.)));
  c = mix(c, vec3(1.), uClaro);
  gl_FragColor = vec4(c, 1.);
}`;

const carrega = (src) => new Promise((ok, no) => { const i = new Image(); i.onload = () => (i.decode ? i.decode().then(() => ok(i), () => ok(i)) : ok(i)); i.onerror = no; i.src = src; });
function textura(im, o = {}) {
  const t = new THREE.Texture(im); t.colorSpace = THREE.NoColorSpace; t.flipY = o.vira ?? true; t.generateMipmaps = o.mip ?? true; t.minFilter = o.mip === false ? THREE.LinearFilter : THREE.LinearMipmapLinearFilter; t.magFilter = THREE.LinearFilter; t.anisotropy = o.mip === false ? 1 : 4; t.premultiplyAlpha = !!o.pre; t.needsUpdate = true; return t;
}
