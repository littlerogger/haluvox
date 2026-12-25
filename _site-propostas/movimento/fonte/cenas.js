/* As seis cenas. Cada uma tem prepara(), quadro(p, t, dt) e devolve o que o acabamento precisa saber. */
const C = {}; // texturas carregadas
const FOV = 40, camera = () => new THREE.PerspectiveCamera(FOV, 1, .05, 80);
const vista = (d) => { const h = 2 * d * Math.tan(FOV * Math.PI / 360); return { h, w: h * tela.asp }; };
const mat = (o) => new THREE.ShaderMaterial({ side: THREE.DoubleSide, ...o });
const PRE = { transparent: true, depthWrite: false, blending: THREE.CustomBlending, blendEquation: THREE.AddEquation, blendSrc: THREE.OneFactor, blendDst: THREE.OneMinusSrcAlphaFactor };
const calmo = () => (tela.parado ? .15 : 1);
const COR = { agua: [.0, .37, .95], fundo: [.0, .085, .30] };

/* ---------- 1. Negativo ---------- */
const geoAgua = new THREE.PlaneGeometry(1, 1, 90, 70);
class AguaViva extends THREE.Mesh {
  constructor(nevoa = 0, borra = 0, fase = 0) {
    super(geoAgua, mat({ ...PRE, uniforms: { t: { value: C.agua }, uT: { value: 0 }, uN: { value: nevoa }, uB: { value: borra }, uC: { value: new V3(...COR.agua) }, uF: { value: fase }, uBrilho: { value: 1 } },
      vertexShader: `uniform float uT, uF; varying vec2 vU; varying float vC; void main(){ vU = uv; vec2 q = vec2(uv.x * 1.2976, uv.y), a = vec2(1.205, .759), d = vec2(-.891, -.453), n = vec2(.453, -.891);
        float s = dot(q - a, d), t = dot(q - a, n), f = uT * 1.75 + uF, c = pow(.5 + .5 * sin(f), 2.), sino = 1. - smoothstep(.26, .52, s), A = smoothstep(.28, 1.3, s);
        float z = sino * .2 * sqrt(max(0., 1. - pow(t / .26, 2.) - pow((s - .16) / .36, 2.)));
        t *= 1. - sino * .17 * c * smoothstep(-.02, .32, s); s -= (1. - smoothstep(0., .34, s)) * .055 * c; s += A * .05 * sin(f - 1.);
        t += (sin(s * 6.2 - f * .9 + t * 3.) * .055 + sin(s * 2.8 - f * .5) * .07) * A; z += A * .16 * cos(s * 4.6 - f * .65);
        vC = c * sino; vec2 p = a + d * s + n * t - vec2(.68, .5); gl_Position = projectionMatrix * modelViewMatrix * vec4(p, z, 1.); }`,
      fragmentShader: `uniform sampler2D t; uniform float uN, uB, uBrilho; uniform vec3 uC; varying vec2 vU; varying float vC; void main(){ vec4 c = texture2D(t, vU, uB); c.rgb *= (1. + vC * .28) * uBrilho; c.rgb = mix(c.rgb, uC * c.a, uN); gl_FragColor = c; }` }));
    this.frustumCulled = false;
  }
}
const FUNDO_AGUA = `uniform float uT, uAsp, uP; varying vec2 vU; ${RUIDO}
  void main(){ vec2 u = vU; vec2 q = (u - vec2(.62, 1.15)) * vec2(uAsp, 1.); float a = atan(q.x, -q.y), r = length(q);
    vec3 c = mix(vec3(${COR.fundo}), vec3(${COR.agua}), smoothstep(-.1, 1.05, u.y + .25 * (u.x - .5)) );
    float raio = vn(vec2(a * 9. + uT * .12, uT * .05)) * vn(vec2(a * 23. - uT * .09, 3.)); c += vec3(.02, .40, .5) * raio * smoothstep(1.7, .1, r) * .85;
    for (int i = 0; i < 3; i++) { float k = float(i), e = 7. + k * 6.; vec2 g = u * vec2(uAsp, 1.) * e + vec2(uT * .05 * (k + 1.), -uT * .11 - uP * (1.5 + k)), id = floor(g), f = fract(g) - .5; float h = h11(id + k * 13.); vec2 o = vec2(h - .5, fract(h * 7.) - .5) * .7; c += vec3(.5, .8, 1.) * smoothstep(.055, .0, length(f - o)) * step(.72, h) * (.5 - k * .12); }
    gl_FragColor = vec4(c, 0.); }`;
class Negativo {
  constructor() {
    this.cena = new THREE.Scene(); this.cam = camera(); this.cam.position.z = 6;
    this.agua = new THREE.Mesh(trio, new THREE.ShaderMaterial({ depthTest: false, depthWrite: false, blending: THREE.NoBlending, uniforms: { uT: { value: 0 }, uAsp: { value: 1 }, uP: { value: 0 } }, vertexShader: 'varying vec2 vU; void main(){ vU = position.xy * .5 + .5; gl_Position = vec4(position.xy, .999, 1.); }', fragmentShader: FUNDO_AGUA })); this.agua.frustumCulled = false; this.agua.renderOrder = -10;
    this.nome = new Cartaz(['HALU', 'VOX'], ['HA', 'LU', 'VOX'], '#ffffff'); this.nome.position.z = -1.5; this.nome.ordem = 1;
    this.viva = new AguaViva(); this.viva.renderOrder = 5;
    this.longe = [[-2.6, 1.3, -5, .55, 1], [2.9, -1.7, -7, .68, 2.4], [-.6, -2.2, -9, .8, 4.1]].map(([x, y, z, n, f]) => { const a = new AguaViva(n, 2, f); a.position.set(x, y, z); a.renderOrder = -2; a.userData = { x, y, f }; this.cena.add(a); return a; });
    this.cena.add(this.agua, this.nome, this.viva);
  }
  prepara() { this.cam.aspect = tela.asp; this.cam.updateProjectionMatrix(); const v = vista(7.5); this.nome.monta(v.w * .95, tela.pe ? v.h * .64 : v.h * .78, .06); this.nome.position.y = v.h * (tela.pe ? .085 : .1); const u = vista(6); this.v = u; this.esc = Math.min(u.h * 1.0, u.w * 1.32); }
  quadro(p, t, dt, abre = 1) {
    const a = this.agua.material.uniforms; a.uT.value = t; a.uAsp.value = tela.asp; a.uP.value = p;
    const m = this.viva, k = vai(faixa(p, .12, 1)), im = Math.sin(t * 1.75 - .6) * .07 * calmo();
    m.material.uniforms.uT.value = t; m.scale.setScalar(this.esc * (1 + .12 * (1 - abre)));
    const rz = .74 + Math.sin(t * .31) * .06 - k * .3, cs = Math.cos(rz) * this.esc, sn = Math.sin(rz) * this.esc, ax = mix(this.v.w * (tela.pe ? .27 : .31), 0, k), ay = mix(this.v.h * (tela.pe ? .05 : .14), this.v.h * .1, k); m.position.set(ax - (.45 * cs - .2 * sn) + dedo.sx * .16 + im * .3, ay - (.45 * sn + .2 * cs) + dedo.sy * .1 + im + Math.sin(t * .4) * .06 - (1 - abre) * 2.4, k * 1.2); m.rotation.set(-dedo.sy * .16, dedo.sx * .24 - k * .25, rz);
    this.longe.forEach((x, i) => { const d = x.userData, s = ((t * .03 + i * .37 + p * .3) % 1); x.material.uniforms.uT.value = t; x.position.set(d.x * tela.asp * .8 + (s - .5) * 3, d.y + (s - .5) * 1.8 + p * 2, x.position.z); x.scale.setScalar(1.5); x.rotation.z = Math.sin(t * .2 + d.f) * .2; });
    this.nome.anima(abre * 1.0, suave(p, .5, .95), dedo.usado ? dedo.sx * vista(7.5).w / 2 : Math.sin(t * .7) * vista(7.5).w * .42, .34 * calmo());
    this.nome.position.z = -1.5 - p * .8; this.cam.position.set(dedo.sx * -.12, dedo.sy * -.08, 6);
    return { neg: 1, sobe: p > .015 ? 1 : 0, nivel: suave(p, .015, .52), inv: 1, liq: 1, filme: 1, grao: .05 };
  }
}

/* ---------- 2. Grão ---------- */
class Graos {
  constructor() {
    this.cena = new THREE.Scene(); this.cam = camera(); this.giro = new THREE.Group(); this.cena.add(this.giro); this.fundo = new THREE.Color();
    this.u = { tV: { value: null }, t1: { value: C.foto['322'] }, d1: { value: C.prof['322'] }, t2: { value: C.foto['1074'] }, d2: { value: C.prof['1074'] }, c1: { value: new V4() }, c2: { value: new V4() }, uTan: { value: new V2() }, uE1: { value: 0 }, uE2: { value: 0 }, uE3: { value: 0 }, uSolto: { value: 0 }, uT: { value: 0 }, uTam: { value: 3 }, uDedo: { value: new V3() }, uF: { value: 1 } };
    this.m = new THREE.ShaderMaterial({ uniforms: this.u, vertexShader: `attribute vec4 aR; uniform sampler2D tV, t1, d1, t2, d2; uniform vec4 c1, c2; uniform vec2 uTan; uniform float uE1, uE2, uE3, uSolto, uT, uTam, uF; uniform vec3 uDedo; varying vec3 vC; varying float vR;
      vec3 raio(vec2 u, float d){ return vec3((u * 2. - 1.) * uTan, -1.) * d; } float lon(float d, float n, float f){ return 1. / mix(1. / f, 1. / n, d); }
      float cu(float x){ return x < .5 ? 4. * x * x * x : 1. - pow(-2. * x + 2., 3.) * .5; }
      void main(){ vec2 u = position.xy; vec3 r = aR.xyz - .5; float t = uT;
        vec4 c = texture2D(tV, u); float viva = smoothstep(.12, .5, c.a); float z = lon(c.a * .75, 3.1, 8.); vec3 P = raio(u, z), cor = c.rgb; float D = z, tam = 1.;
        P += (r * vec3(7., 7., 5.) + vec3(sin(aR.w * 40. + t * .3), cos(aR.w * 31. + t * .25), 0.) * .5) * uSolto * (1. - viva); P += vec3(sin(t * 1.3 + aR.x * 60.), cos(t * 1.1 + aR.y * 60.), sin(t + aR.z * 60.)) * .022 * uSolto * viva;
        tam *= mix(1., mix(.5 * step(.55, aR.w), 1.12, viva), uSolto); cor = mix(cor, cor * mix(vec3(.45, .8, 1.3), vec3(1.12), viva), uSolto);
        float e1 = cu(clamp(uE1 * 1.6 - aR.x * .6, 0., 1.)), e2 = cu(clamp(uE2 * 1.6 - aR.y * .6, 0., 1.));
        if (uE1 > 0.) { vec2 q = c1.xy + u * c1.zw; float y = lon(texture2D(d1, q).r, 1.15, 17.); P = mix(P, raio(u, y), e1); D = mix(D, y, e1); cor = mix(cor, texture2D(t1, q).rgb, e1); tam = mix(tam, 1.12, e1); }
        if (uE2 > 0.) { vec2 q = c2.xy + u * c2.zw; float y = lon(texture2D(d2, q).r, 2.7, 7.); P = mix(P, raio(u, y), e2); D = mix(D, y, e2); cor = mix(cor, texture2D(t2, q).rgb * 1.25, e2); tam = mix(tam, 1.12 * step(0., min(q.y, 1. - q.y) - aR.z * aR.z * .16), e2 * step(1.001, c2.w)); tam = mix(tam, 1.12, e2 * (1. - step(1.001, c2.w))); }
        float b = sin(3.14159 * e1) + sin(3.14159 * e2), an = b * (1.6 + aR.w * 2.4) * uF; P.xy = mat2(cos(an), sin(an), -sin(an), cos(an)) * P.xy; P += r * b * vec3(5., 5., 6.) * uF; P.z += b * 1.2;
        P += normalize(P + r * 2.) * uE3 * uE3 * (4. + aR.w * 16.) * vec3(1., 1., -.35);
        vec4 m = modelViewMatrix * vec4(P, 1.); vec4 g = projectionMatrix * m; vec2 dl = g.xy / g.w - uDedo.xy; dl.x *= uTan.x / uTan.y; float f = exp(-dot(dl, dl) * 16.) * uDedo.z; m.xy += dl * f * 1.5 * -m.z * .3; m.z += f * (aR.z - .2) * 1.4;
        gl_Position = projectionMatrix * m; vC = cor; vR = max(uSolto, uE1); gl_PointSize = min(uTam * tam * D / max(-m.z, .05), 70.); }`,
      fragmentShader: 'varying vec3 vC; varying float vR; void main(){ vec2 p = gl_PointCoord - .5; if (dot(p, p) > mix(.6, .25, vR)) discard; gl_FragColor = vec4(vC, 1.); }' });
    this.l1 = new Cartaz(['TODA     FOTO'], ['TODA', 'FOTO'], '#ffffff'); this.l2 = new Cartaz(['É FEITA'], ['É', 'FEITA'], '#ffffff'); this.l2.livre = true; this.l2.ordem = 3; this.l3 = new Cartaz(['DE GRÃOS'], ['DE', 'GRÃOS'], '#ffb800'); this.l3.livre = true; this.l3.ordem = 3; this.cena.add(this.l1, this.l2, this.l3);
  }
  prepara() {
    this.cam.aspect = tela.asp; this.cam.updateProjectionMatrix(); const W = tela.w * tela.dpr, H = tela.h * tela.dpr, max = (tela.fraco ? 70000 : 170000), cel = Math.max(2.6 * tela.dpr, Math.sqrt(W * H / max)), co = Math.ceil(W / cel), li = Math.ceil(H / cel), n = co * li, p = new Float32Array(n * 3), r = new Float32Array(n * 4);
    let s = 1; const rnd = () => ((s = (s * 16807) % 2147483647) / 2147483647);
    for (let i = 0; i < n; i++) { p[i * 3] = ((i % co) + .5 + (rnd() - .5) * .9) / co; p[i * 3 + 1] = (Math.floor(i / co) + .5 + (rnd() - .5) * .9) / li; for (let k = 0; k < 4; k++) r[i * 4 + k] = rnd(); }
    if (this.pts) { this.giro.remove(this.pts); this.pts.geometry.dispose(); }
    const g = new THREE.BufferGeometry(); g.setAttribute('position', new THREE.BufferAttribute(p, 3)); g.setAttribute('aR', new THREE.BufferAttribute(r, 4)); this.pts = new THREE.Points(g, this.m); this.pts.frustumCulled = false; this.giro.add(this.pts);
    const tn = Math.tan(FOV * Math.PI / 360); this.u.uTan.value.set(tn * tela.asp, tn); this.cel = W / co;
    corte(this.u.c1.value, 1.5, .5, .5); corte(this.u.c2.value, 1.5, .5, .5, tela.pe ? .6 : 1.04);
    let v = vista(6.4); this.l1.monta(v.w * .96, tela.pe ? v.h * .74 : v.h * .34, tela.pe ? 1.5 : .09); this.l1.position.set(0, tela.pe ? 0 : v.h * .2, -6.4); v = vista(5); this.l2.monta(v.w * (tela.pe ? .8 : .62), tela.pe ? v.h * .4 : v.h * .3); this.l2.position.z = -5.4; v = vista(6); this.l3.monta(v.w * .96, tela.pe ? v.h * .68 : v.h * .27, tela.pe ? 2.1 : .09); this.l3.position.set(0, v.h * (tela.pe ? .07 : -.1), -6);
  }
  quadro(p, t, dt, _, viva) {
    const u = this.u, k = calmo(); u.tV.value = viva; u.uT.value = t; u.uF.value = k; u.uTam.value = this.cel * tela.escala * 1.4;
    u.uSolto.value = suave(p, .015, .15); u.uE1.value = faixa(p, .27, .42); u.uE2.value = faixa(p, .62, .77); u.uE3.value = faixa(p, .9, 1); u.uDedo.value.set(dedo.sx, dedo.sy, Math.min(1, dedo.forca * 1.2));
    const o = suave(p, .02, .2) * (1 - suave(p, .25, .36)), pv = 3.7; let ang = Math.sin(faixa(p, .02, .34) * 3.6) * .75 * o * k + dedo.sx * .12 * o, cz = 0, cx = 0, cy = 0, rz = 0;
    const voo = faixa(p, .36, .68); cz = -vai(voo) * 6.2 * k * (1 - suave(p, .64, .76)); cx = Math.sin(voo * 6.) * .16 * (1 - suave(p, .62, .72)) * k; rz = Math.sin(voo * 5.) * .06 * k * (1 - suave(p, .62, .72));
    cx -= (tela.pe ? .1 : .52) * o; this.l1.position.x = cx; const rosto = suave(p, .74, .82); ang += dedo.sx * .3 * rosto + Math.sin(t * .5) * .08 * rosto * k; const inc = -dedo.sy * .16 * rosto;
    this.giro.position.set(0, 0, 0); this.giro.rotation.set(inc, ang, 0); const g = new V3(0, 0, -pv), h = g.clone().applyEuler(this.giro.rotation); this.giro.position.copy(g.sub(h));
    this.l2.position.z = Math.min(-5.4, cz - 3.3); this.cam.position.set(cx, cy, cz); this.cam.rotation.set(0, dedo.sx * -.05 * (1 - rosto), rz);
    this.l1.anima(faixa(p, .07, .16), faixa(p, .24, .31), dedo.sx * 3.6, .4 * k); this.l2.anima(faixa(p, .4, .47), faixa(p, .56, .62), dedo.sx * 2, .4 * k); this.l3.anima(faixa(p, .75, .83), faixa(p, .9, .97), dedo.sx * 3.4, .5 * k);
    const f = suave(p, .02, .16); this.fundo.setRGB(mix(COR.agua[0], .012, f), mix(COR.agua[1] * .6, .02, f), mix(COR.agua[2] * .7, .06, f)); const cl = suave(p, .93, 1); this.fundo.r += cl; this.fundo.g += cl; this.fundo.b += cl;
    return { neg: 0, inv: 1, liq: .8, filme: 1, grao: .07, claro: suave(p, .94, 1) };
  }
}
function corte(v, asp, fx = .5, fy = .5, zoom = 1) { let w = 1, h = 1; if (tela.asp > asp) h = asp / tela.asp; else w = tela.asp / asp; w /= zoom; h /= zoom; v.set(w > 1 ? (1 - w) / 2 : lim(fx - w / 2, 0, 1 - w), h > 1 ? (1 - h) / 2 : lim(fy - h / 2, 0, 1 - h), w, h); return v; }

/* ---------- 3. Mesa de luz: medidas reais do filme 35 mm ---------- */
const MM = 1 / 35, PASSO = 38 * MM;
class Tira extends THREE.Mesh {
  constructor(pts, rol, larg, dir, desl, porta) {
    const cu = new THREE.CatmullRomCurve3(pts.map((p) => new V3(...p)), false, 'centripetal'), n = 260, P = [], S = [], L = [], N = [], X = []; let comp = 0, ant = null;
    for (let i = 0; i <= n; i++) {
      const k = i / n, p = cu.getPoint(k), T = cu.getTangent(k), f = k * (rol.length - 1), j = Math.min(rol.length - 2, Math.floor(f)), a = mix(rol[j], rol[j + 1], suave(f - j)); if (ant) comp += p.distanceTo(ant); ant = p;
      const lado = new V3(0, 0, 1).cross(T).normalize(), nor = T.clone().cross(lado).normalize(); lado.multiplyScalar(Math.cos(a)).add(nor.multiplyScalar(Math.sin(a)));
      for (const v of [-.5, .5]) { P.push(p.x + lado.x * v * larg, p.y + lado.y * v * larg, p.z + lado.z * v * larg); S.push(comp / larg); L.push(v); N.push(k); }
      if (i < n) { const b = i * 2; X.push(b, b + 1, b + 2, b + 1, b + 3, b + 2); }
    }
    const g = new THREE.BufferGeometry(); g.setAttribute('position', new THREE.BufferAttribute(new Float32Array(P), 3)); g.setAttribute('aS', new THREE.BufferAttribute(new Float32Array(S), 1)); g.setAttribute('aV', new THREE.BufferAttribute(new Float32Array(L), 1)); g.setIndex(X);
    super(g, mat({ transparent: true, depthWrite: false, depthTest: false, blending: THREE.CustomBlending, blendEquation: THREE.AddEquation, blendSrc: THREE.DstColorFactor, blendDst: THREE.ZeroFactor, uniforms: { tA: { value: C.quadros }, tB: { value: C.borda }, uAnda: { value: 0 }, uMeio: { value: comp / larg * .5 }, uPorta: { value: porta }, uT: { value: 0 }, uOnda: { value: 0 }, uD: { value: desl } },
      vertexShader: 'attribute float aS, aV; varying float vS, vV; uniform float uT, uOnda; void main(){ vS = aS; vV = aV; vec3 p = position; p.z += sin(aS * 1.1 + uT * 1.2) * (.06 + uOnda); p.y += cos(aS * .9 - uT) * (.03 + uOnda * .5); gl_Position = projectionMatrix * modelViewMatrix * vec4(p, 1.); }',
      fragmentShader: `uniform sampler2D tA, tB; uniform float uAnda, uMeio, uPorta, uD; varying float vS, vV; float cx(vec2 p, vec2 b, float r){ vec2 q = abs(p) - b + r; return length(max(q, 0.)) + min(max(q.x, q.y), 0.) - r; }
        void main(){ float u = vS + uAnda + 400., k = floor(u / ${PASSO}), x = (u / ${PASSO} - k - .5) * ${PASSO}, aa = fwidth(vV) * 1.1;
          float furo = cx(vec2((fract(u / ${4.75 * MM}) - .5) * ${4.75 * MM}, abs(vV) - ${.5 - 3.4 * MM}), vec2(${1.4 * MM}, ${.99 * MM * 1.3}), ${.5 * MM});
          float im = cx(vec2(x, vV), vec2(${18 * MM}, ${12 * MM}), ${.3 * MM}); vec3 base = vec3(.985, .60, .30), c = base;
          vec4 tx = texture2D(tB, vec2(fract((k + (x / ${PASSO} + .5)) / 8.), .5 + (abs(vV) - ${.5 - 1.05 * MM}) * sign(vV) / ${1.7 * MM})); c *= 1. - tx.r * .75 * step(abs(abs(vV) - ${.5 - 1.05 * MM}), ${.8 * MM});
          vec2 q = vec2(x / ${36 * MM} + .5, vV / ${24 * MM} + .5); float id = mod(k + uD, 24.); vec2 ce = vec2(mod(id, 6.), floor(id / 6.)); vec3 f = textureGrad(tA, (ce + clamp(q, .004, .996)) / vec2(6., 4.), dFdx(vec2(u / ${36 * MM}, vV / ${24 * MM})) / vec2(6., 4.), dFdy(vec2(u / ${36 * MM}, vV / ${24 * MM})) / vec2(6., 4.)).rgb;
          float d = abs(vS - uMeio) - uPorta, luz = 1. - smoothstep(-fwidth(vS), fwidth(vS), d); vec3 neg = pow(1. - f * .93, vec3(1.15)) * base * 1.02;
          c = mix(c, mix(neg, f, luz), 1. - smoothstep(-aa, aa, im)); c = mix(vec3(1.), c, smoothstep(-aa, aa, furo)); c = mix(c, vec3(1., .42, .05), exp(-abs(d) * 70.) * step(.001, uPorta) * smoothstep(-aa, aa, furo));
          c = mix(vec3(1.), c, smoothstep(.5, .5 - aa, abs(vV))); gl_FragColor = vec4(c, 1.); }` }));
    this.frustumCulled = false; this.dir = dir;
  }
}
class Mesa {
  constructor() {
    this.cena = new THREE.Scene(); this.cam = camera(); this.fundo = new THREE.Color('#f7f5ef'); this.g = new THREE.Group(); this.cena.add(this.g);
    this.tiras = [
      new Tira([[-11, 5.5, -7], [-6, 3.6, -5], [-1, 3.4, -4.4], [4, 2.2, -5], [11, 3.4, -8]], [.9, .2, -.2, .2, 1], 1.9, -1, 5, 0),
      new Tira([[4.6, -9, -5], [3.2, -4, -3.4], [4.6, 0, -3], [3, 4, -3.4], [5, 9, -6]], [-.8, -.2, .25, -.2, .8], 1.5, 1, 11, 0),
      new Tira([[-10, -5, -4], [-5, -2.2, -.6], [-1.6, -.2, .7], [1.6, -.1, .7], [5, 1.2, -.8], [11, 4.6, -5]], [1.5, .55, .06, -.06, -.5, -1.5], 2.5, 1, 0, 1.42),
      new Tira([[-7, 9, -6], [-5.2, 4, -3.6], [-4.4, 0, -3.2], [-5.6, -4, -3.8], [-4, -9, -6]], [.8, .2, -.2, .2, -.8], 1.3, -1, 17, 0)];
    this.tiras.forEach((t, i) => { t.renderOrder = 5 + [0, 1, 3, 2][i]; this.g.add(t); });
    this.l = new Cartaz(['O NEGATIVO', 'FICA'], ['O NEGA', 'TIVO', 'FICA'], '#0a0a0a'); this.l.position.z = -9; this.cena.add(this.l);
  }
  prepara() { this.cam.aspect = tela.asp; this.cam.updateProjectionMatrix(); const v = vista(16); this.l.monta(v.w * (tela.pe ? .86 : .84), v.h * (tela.pe ? .56 : .68), .06); this.l.position.y = tela.pe ? v.h * .06 : 0; this.g.rotation.z = tela.pe ? .62 : 0; this.g.scale.setScalar(tela.pe ? .8 : 1); }
  quadro(p, t) {
    const k = calmo(), fim = vai(faixa(p, .74, 1)); this.tiras.forEach((x) => { const u = x.material.uniforms; u.uAnda.value = x.dir * (p * 7.5 * (x.dir > 0 ? 1 : .7) + t * .07 * k); u.uT.value = t * k; u.uOnda.value = Math.min(.5, Math.abs(tela.vel) * .12) * k; });
    this.cam.position.set(mix(-1.6, .9, vai(p)) * (tela.pe ? .1 : 1) * k * (1 - fim) + dedo.sx * .35, mix(1, -.3, p) * k * (1 - fim) + dedo.sy * .22, mix(8.2, 5.2, vai(faixa(p, .2, .7))) - fim * 1.7); this.cam.rotation.set(0, dedo.sx * -.03, mix(-.1, .1, vai(p)) * k);
    this.l.anima(faixa(p, .03, .2), faixa(p, .42, .58), dedo.sx * 8, .4 * k); return { neg: 0, inv: 1, liq: .8, filme: .0, grao: .03, claro: 1 - suave(p, 0, .08) };
  }
}

/* ---------- 4. Globo dos 105 filmes ---------- */
const MARCA = { Kodak: ['#ffb700', '#0a0a0a'], Fujifilm: ['#00a857', '#ffffff'], Polaroid: ['#ff5fa2', '#0a0a0a'], Ilford: ['#f2f0ea', '#0a0a0a'], Agfa: ['#ff4a1c', '#0a0a0a'], Rollei: ['#1f6bff', '#ffffff'], Lomography: ['#7a35ff', '#ffffff'], Cinema: ['#e6002e', '#ffffff'] };
class Globo {
  constructor() {
    this.cena = new THREE.Scene(); this.cam = camera(); this.fundo = new THREE.Color(MARCA.Kodak[0]); this.alvo = new THREE.Color(MARCA.Kodak[0]); this.giro = 0; this.vg = .25; this.inc = .12; this.sel = -1; this.es = 0; this.ult = -1;
    const g = new THREE.PlaneGeometry(1.08, .74); g.setAttribute('aK', new THREE.InstancedBufferAttribute(new Float32Array(105).map((_, i) => i), 1));
    this.m = new THREE.InstancedMesh(g, mat({ uniforms: { t: { value: C.atlas.texture }, uV: { value: this.verso = new THREE.Color() } }, vertexShader: 'attribute float aK; varying vec2 vU; varying float vK, vN; void main(){ vU = uv; vK = aK; mat4 m = modelViewMatrix * instanceMatrix; vN = normalize(mat3(m) * vec3(0., 0., 1.)).z; gl_Position = projectionMatrix * m * vec4(position, 1.); }',
      fragmentShader: `uniform sampler2D t; uniform vec3 uV; varying vec2 vU; varying float vK, vN; void main(){ vec2 q = (vU - .5) * vec2(1.08, .74) / vec2(1., .66) + .5; float k = floor(vK + .5); vec2 c = vec2(mod(k, 15.), floor(k / 15.)); vec3 f = texture2D(t, (c + clamp(q, .006, .994)) / vec2(15., 7.), -.6).rgb; vec2 b = abs(q - .5); float d = step(max(b.x, b.y), .5);
        vec3 pa = vec3(.965, .955, .93); vec3 cor = gl_FrontFacing ? mix(pa, f, d) : uV; gl_FragColor = vec4(cor * (gl_FrontFacing ? .9 + .1 * vN : 1.), 1.); }` }), 105);
    this.m.frustumCulled = false; this.m.instanceMatrix.setUsage(THREE.DynamicDrawUsage); this.cena.add(this.m);
    this.pos = []; const linhas = [9, 14, 19, 21, 19, 14, 9]; linhas.forEach((n, l) => { for (let c = 0; c < n; c++) this.pos.push([(c + (l % 2) * .5) / n * Math.PI * 2, (3 - l) * .375]); }); { const q = this.pos.slice(); this.pos = q.map((_, i) => q[(i * 37) % 105]); }
    this.ord = this.pos.map((_, i) => (i * 37) % 105);
    this.l = new Cartaz(['105'], ['105'], '#0a0a0a'); this.l.position.z = -4; this.l2 = new Cartaz(['FILMES'], ['FILMES'], '#0a0a0a'); this.l2.position.z = -8; this.cena.add(this.l, this.l2); this.tmp = { p: new V3(), q: new THREE.Quaternion(), s: new V3(), m: new THREE.Matrix4(), e: new THREE.Euler(), q2: new THREE.Quaternion(), p2: new V3() }; this.nome = null; this.telaPos = this.pos.map(() => [0, 0, 0]);
  }
  prepara() { this.cam.aspect = tela.asp; this.cam.updateProjectionMatrix(); const v = vista(12); this.l.monta(v.w * .97, tela.pe ? v.h * .56 : v.h * .94); const v2 = vista(16); this.l2.monta(Math.min(v2.w * .6, v2.h * .46), v2.h * (tela.pe ? .12 : .2)); this.R = tela.pe ? Math.min(2.5, vista(8).w * .44) : 2.35; this.te = this.R * .285; this.l.position.y = tela.pe ? .5 : 0; }
  escolhe(i) { if (i === this.sel) i = -1; this.sel = i; if (i >= 0) { this.ult = i; this.es = 0; const f = FILMES[i]; this.marca(i); if (this.nome) { this.cena.remove(this.nome); } this.nome = new Cartaz([f.n.replace(' (Expired)', '').toUpperCase()], null, this.tinta); this.cena.add(this.nome); this.ajNome(); } return i; }
  marca(i) { const m = MARCA[FILMES[i].b]; this.alvo.set(m[0]); this.tinta = this.l.cor = this.l2.cor = m[1]; }
  ajNome() { const v = vista(4), n = this.nome; n.monta(v.w * .92, Math.min(v.h * .24, v.w * .92 / (n.op[0][0].length * .34))); n.position.set(0, -v.h * (tela.pe ? .23 : .3), 4); }
  quadro(p, t, dt) {
    const T = this.tmp, k = calmo(), R = this.R; if (!this.preso) this.giro += this.vg * dt * (this.sel >= 0 ? .25 : 1); this.vg += (.16 * k - this.vg) * Math.min(1, dt * 1.4); this.fundo.lerp(this.alvo, 1 - Math.exp(-dt * 6)); this.verso.copy(this.fundo).multiplyScalar(.74);
    if (this.sel >= 0 && (p > .68 || p < .12)) this.sel = -1; this.es += ((this.sel >= 0 ? 1 : 0) - this.es) * (1 - Math.exp(-dt * 7));
    const tun = faixa(p, .6, .76), fim = faixa(p, .86, 1), ent = faixa(p, 0, .24), flui = faixa(p, .6, 1) * 7;
    this.cam.position.set(dedo.sx * .2, dedo.sy * .14, 8); this.cam.rotation.set(0, 0, (vai(tun) * .5 + fim * .5) * k);
    for (let i = 0; i < 105; i++) {
      const [lon, lat] = this.pos[i], o = this.ord[i] / 105, a = lon + this.giro, e = sai(faixa(ent * 1.8 - o * .8, 0, 1)), r = R * (1 + (1 - e) * 3.2), cl = Math.cos(lat), y = this.inc;
      T.p.set(Math.sin(a) * cl * r, Math.sin(lat) * r, Math.cos(a) * cl * r); T.q.setFromEuler(T.e.set(-lat, a, 0, 'YXZ')); const s = this.te * (.25 + .75 * e);
      T.p.applyEuler(T.e.set(y, 0, 0)); T.q.premultiply(T.q2.setFromEuler(T.e)); let sc = s;
      const d = vai(faixa(tun * 1.6 - o * .6, 0, 1));
      if (d > 0) { const an = (i % 15) / 15 * Math.PI * 2 + Math.floor(i / 15) * .21 + this.giro * .4, z = 8.6 - ((Math.floor(i / 15) * 2.1 + 15 - flui * 1.4) % 14.7), rt = 2.3 * (1 - .96 * entra(fim)); T.p2.set(Math.sin(an) * rt, Math.cos(an) * rt, z); T.p.lerp(T.p2, d); T.e.set(0, 0, -an); T.q2.setFromEuler(T.e); const inc = new THREE.Quaternion().setFromAxisAngle(new V3(1, 0, 0), Math.PI / 2 - .0); T.q2.multiply(inc); T.q.slerp(T.q2, d); sc = mix(s, .94, d) * (1 - .8 * entra(fim)); }
      if (i === this.ult && this.es > .002) { const v = vista(3.4), w = sai(this.es); T.p2.set(dedo.sx * .06, v.h * (tela.pe ? .1 : .1), 4.6 + dedo.sy * .02); T.p.lerp(T.p2, w); T.e.set(-dedo.sy * .18, dedo.sx * .28 + (1 - w) * 2.5, 0, 'XYZ'); T.q2.setFromEuler(T.e); T.q.slerp(T.q2, w); sc = mix(sc, Math.min(v.w * .86 / 1.08, v.h * .62 / .74), w); }
      else if (this.es > .002) sc *= 1 - .25 * this.es;
      T.s.setScalar(sc); T.m.compose(T.p, T.q, T.s); this.m.setMatrixAt(i, T.m); T.p2.copy(T.p).project(this.cam); this.telaPos[i] = [T.p2.x, T.p2.y, T.p.z];
    }
    this.m.instanceMatrix.needsUpdate = true; this.cam.updateMatrixWorld();
    this.l.anima(faixa(p, .1, .26) * (1 - .0 * this.es), faixa(p, .56, .68), dedo.sx * 5, .5 * k); this.l.alfa = 1 - .9 * suave(this.es); this.l2.anima(faixa(p, .66, .76), faixa(p, .86, .95), dedo.sx * 5, .4 * k); this.l2.rotation.z = this.cam.rotation.z;
    if (this.nome) this.nome.anima(this.es, 0, dedo.sx * 1.4, .4 * k);
    return { neg: 0, inv: 1, liq: .8, filme: 0, grao: .03 };
  }
  acha(x, y) { let m = -1, md = .036; const zc = this.sel >= 0 ? 99 : .3; this.telaPos.forEach(([a, b, z], i) => { if (z < zc) return; const d = Math.pow((a - x) * tela.asp, 2) + Math.pow(b - y, 2) - z * .004; if (d < md) { md = d; m = i; } }); return m; }
}

/* ---------- 5. No bolso ---------- */
const MATERIAL_CORPO = { vertexShader: 'varying vec3 vN, vP; void main(){ vN = normalize(normalMatrix * normal); vec4 m = modelViewMatrix * vec4(position, 1.); vP = m.xyz; gl_Position = projectionMatrix * m; }', fragmentShader: 'varying vec3 vN, vP; void main(){ vec3 n = normalize(vN), v = normalize(-vP), r = reflect(-v, n); float f = pow(1. - max(dot(n, v), 0.), 3.); float l = smoothstep(.2, .9, r.y) * .5 + smoothstep(.75, 1., dot(r, normalize(vec3(-.6, .5, .6)))) * .8; gl_FragColor = vec4(vec3(.035, .036, .04) + l * vec3(.55, .6, .65) + f * .35, 1.); }' };
const placa = (w, h, r) => { const s = new THREE.Shape(), x = -w / 2, y = -h / 2; s.moveTo(x + r, y); s.lineTo(x + w - r, y); s.absarc(x + w - r, y + r, r, -Math.PI / 2, 0); s.lineTo(x + w, y + h - r); s.absarc(x + w - r, y + h - r, r, 0, Math.PI / 2); s.lineTo(x + r, y + h); s.absarc(x + r, y + h - r, r, Math.PI / 2, Math.PI); s.lineTo(x, y + r); s.absarc(x + r, y + r, r, Math.PI, Math.PI * 1.5); return s; };
class Bolso {
  constructor() {
    this.cena = new THREE.Scene(); this.cam = camera(); this.fundo = new THREE.Color('#12cfd6'); this.g = new THREE.Group(); this.cena.add(this.g);
    const W = 1.42, H = 2.93, cor = new THREE.Mesh(new THREE.ExtrudeGeometry(placa(W - .04, H - .04, .2), { depth: .1, bevelEnabled: true, bevelThickness: .03, bevelSize: .03, bevelSegments: 5, curveSegments: 14 }), new THREE.ShaderMaterial(MATERIAL_CORPO)); cor.position.z = -.13;
    this.ut = { a: { value: C.telas[0] }, b: { value: C.telas[0] }, k: { value: 0 }, uL: { value: 0 } };
    const te = new THREE.Mesh(new THREE.PlaneGeometry(W - .06, H - .06), mat({ side: 0, uniforms: this.ut, vertexShader: 'varying vec2 vU; void main(){ vU = uv; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.); }', fragmentShader: `uniform sampler2D a, b; uniform float k, uL; varying vec2 vU; void main(){ vec2 s = vec2(${W - .06}, ${H - .06}), q = abs((vU - .5) * s) - s * .5 + .18; float d = length(max(q, 0.)) - .18; if (d > 0.) discard; vec3 c = mix(texture2D(a, vU).rgb, texture2D(b, vU).rgb, step(1. - vU.x, k * 1.001)); c += vec3(1., .5, .15) * exp(-abs(1. - vU.x - k) * 90.) * step(.001, k) * step(k, .999); gl_FragColor = vec4(mix(c, vec3(1.), uL), 1.); }` })); te.position.z = .004; this.g.add(cor, te); this.tela = te;
    const lw = 1.3, lh = .8667, cam = (tipo, tr) => new THREE.Mesh(new THREE.PlaneGeometry(1, 1), mat({ ...(tr ? PRE : {}), depthWrite: !tr, transparent: true, uniforms: { t: { value: C.foto.agua }, uK: { value: 0 }, uA: { value: 1 }, tB: { value: C.borda } }, vertexShader: 'varying vec2 vU; void main(){ vU = uv; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.); }',
      fragmentShader: `uniform sampler2D t; uniform float uK, uA; varying vec2 vU; float cx(vec2 p, vec2 b, float r){ vec2 q = abs(p) - b + r; return length(max(q, 0.)) + min(max(q.x, q.y), 0.) - r; } void main(){ vec4 c; vec2 u = vU;
        ${tipo === 0 ? 'float r = length(u - .5), aa = fwidth(r); float d = 1. - smoothstep(.5 - aa, .5, r), an = smoothstep(.455 - aa, .455, r); vec3 v = vec3(1., .16, .06); float br = smoothstep(.02, .0, abs((u.x + u.y) - .72)) * .35 + smoothstep(.05, .0, abs((u.x + u.y) - .82)) * .18; c = vec4(vec3(0.), mix(.9, 1., an)) * d; c.rgb = mix((v * .95 + br) * .9, vec3(.05), an) * d;' : ''}
        ${tipo === 1 ? 'vec3 f = texture2D(t, u).rgb; float n = floor(u.x * 5.); f = 1. - pow(1. - f, vec3(exp2((n - 2.) * .75))); c = vec4(f, 1.); float l = smoothstep(.006, .002, abs(fract(u.x * 5. + .5) - .5) / 5.) * step(.1, u.x) * step(u.x, .9); c.rgb = mix(c.rgb, vec3(1.), l);' : ''}
        ${tipo === 2 ? `vec2 p = (u - .5) * vec2(1.3, 1.26); vec2 q = p / vec2(1.3, .8667) + .5; float im = cx(p, vec2(.65, .4333), .01); vec3 b = vec3(1., .56, .22); c = vec4(b, 1.); vec3 f = texture2D(t, clamp(q, 0., 1.)).rgb; c.rgb = mix(c.rgb, (1. - f) * b * 1.05 + .02, step(im, 0.)); float furo = cx(vec2((fract(p.x / .17) - .5) * .17, abs(p.y) - .535), vec2(.05, .045), .018); float aa = fwidth(furo); c *= smoothstep(-aa, aa, furo); c *= .93;` : ''}
        ${tipo === 3 ? 'vec2 q = (u - .5) * vec2(1.09, 1.13) + .5; vec3 f = texture2D(t, clamp(q, 0., 1.)).rgb; f = mix(f, f * f * (3. - 2. * f), .5) * vec3(1.05, 1., .94); c = vec4(mix(vec3(.97, .96, .93), f, step(max(abs(q.x - .5), abs(q.y - .5)), .5)), 1.);' : ''}
        c.rgb += c.a * uK * vec3(1., .75, .4) * .5; gl_FragColor = c * uA; }` }));
    this.cam4 = [cam(3), cam(2, 1), cam(1), cam(0, 1)]; const esc = [[lw * 1.09, lh * 1.13], [lw, 1.26], [lw, lh], [1.12, 1.12]]; this.cam4.forEach((m, i) => { m.scale.set(...esc[i], 1); m.renderOrder = 3 + i * 2; this.g.add(m); });
    this.nomes = ['PAPEL', 'FILME', 'LUZ', 'LENTE'].map((t, i) => { const p = new Palavra(t, '#06292b'); p.caixa(.92, .3); p.renderOrder = 4 + i * 2; this.g.add(p); return p; });
    this.l = new Cartaz(['NO SEU    BOLSO'], ['NO SEU', 'BOLSO'], '#06292b'); this.l.position.z = -3; this.cena.add(this.l);
  }
  prepara() { this.cam.aspect = tela.asp; this.cam.updateProjectionMatrix(); const v = vista(11.5); this.l.monta(v.w * .96, tela.pe ? v.h * .8 : v.h * .5, tela.pe ? 3.2 : .09); this.l.position.y = tela.pe ? v.h * .05 : 0; }
  quadro(p, t) {
    const k = calmo(), en = sai(faixa(p, 0, .16)), ab = vai(faixa(p, .16, .36)) * (1 - vai(faixa(p, .6, .72))), fr = vai(faixa(p, .62, .8)), pe = tela.pe;
    this.cam.position.set(0, 0, 8.5); const g = this.g; g.scale.setScalar((pe ? mix(.98, 1.16, fr) : mix(1.42, 1.62, fr)) * (.2 + .8 * en));
    g.rotation.set(mix(mix(.1, -1.02, ab), 0, fr) + dedo.sy * -.12, mix((1 - en) * -5 * k + dedo.sx * .35, dedo.sx * .3 + Math.sin(t * .6) * .07 * k, fr), mix(ab * (pe ? .5 : .62), 0, fr)); g.position.set(pe ? -.2 * ab : .1 * ab, mix(-ab * (pe ? .95 : 1.25), pe ? .2 : 0, fr) + Math.sin(t * .8) * .04 * k, 0);
    const pulso = (t * .42) % 1.35;
    this.cam4.forEach((m, i) => { const a = suave(ab * 1.3 - (3 - i) * .08), z = .03 + i * .004 + a * (.42 + i * .72); m.position.set(0, .55, z); m.material.uniforms.uA.value = suave(ab, .02, .15); m.visible = ab > .02; m.material.uniforms.uK.value = Math.exp(-Math.pow((1 - pulso) * 4 - i - .3, 2) * 3) * ab * k; const n = this.nomes[i]; const e = faixa(p, .28 + (3 - i) * .045, .36 + (3 - i) * .045) * (1 - faixa(p, .58, .64)); n.visible = e > .01; n.position.set(1.22, .27 + .0, z); n.arruma((j) => (1 - sai(e)) * .8 * Math.sin(j * 2), () => [0, sai(e)]); });
    const n = C.telas.length, q = faixa(p, .78, .99) * 0 + Math.max(0, t * .32) % n, i = Math.floor(q); this.ut.a.value = C.telas[i]; this.ut.b.value = C.telas[(i + 1) % n]; this.ut.k.value = vai(faixa(q - i, .62, 1)); this.ut.uL.value = Math.exp(-Math.pow((p - .72) * 40, 2)) * .9;
    this.l.anima(faixa(p, .7, .84), 0, dedo.sx * 5, .5 * k); return { neg: 0, inv: 1, liq: .8, filme: 1, grao: .03 };
  }
}

/* ---------- 6. Luz vermelha ---------- */
class Vermelha {
  constructor() {
    this.cena = new THREE.Scene(); this.cam = camera(); this.cam.position.z = 6; this.luz = 0; this.luzA = 0;
    this.u = { t: { value: C.foto['823'] }, d: { value: C.prof['823'] }, tD: { value: null }, c: { value: new V4() }, uP: { value: 0 }, uT: { value: 0 }, uL: { value: 0 }, uAsp: { value: 1 }, uD: { value: new V2() } };
    const q = new THREE.Mesh(trio, new THREE.ShaderMaterial({ depthTest: false, depthWrite: false, blending: THREE.NoBlending, uniforms: this.u, vertexShader: 'varying vec2 vU; void main(){ vU = position.xy * .5 + .5; gl_Position = vec4(position.xy, .999, 1.); }', fragmentShader: `uniform sampler2D t, d, tD; uniform vec4 c; uniform vec2 uD; uniform float uP, uT, uL, uAsp; varying vec2 vU; ${RUIDO}
      void main(){ vec2 a = vU * vec2(uAsp, 1.); float n1 = fbm(a * 4. + vec2(uT * .16, uT * .1)), n2 = fbm(a * 4. + vec2(3.1 - uT * .13, uT * .12)); vec2 on = (vec2(n1, n2) - .5) * .02 * (1. - uL); float dy = texture2D(tD, vU).x;
        vec2 q = c.xy + (vU + on) * c.zw; float z = texture2D(d, q).r; q += uD * (z - .35) * .025; vec3 f = texture2D(t, q).rgb; float y = dot(f, vec3(.32, .55, .13)); y = smoothstep(.0, .8, pow(y, .82));
        float te = uP + smoothstep(.12, .6, dy + (n1 - .5) * .2) * .95, e = clamp((te - .1 - .25 * y) / .5, 0., 1.); float pr = 1. - (1. - y) * e; pr = mix(pr, .93, 0.);
        float br = pow(max(0., n1 - n2 + .46), 9.) * 2.2; vec3 v = vec3(.93, .035, .03) * (pr * .92 + .025) + vec3(1., .22, .16) * br * .5; vec3 cor = mix(vec3(pr), f * 1.06, smoothstep(.1, .9, uL)); gl_FragColor = vec4(mix(v, cor, uL), 1.); }` })); q.frustumCulled = false; q.renderOrder = -10; this.cena.add(q);
    this.l = new Cartaz(['REVELE A SUA'], ['REVELE', 'A SUA'], '#ffffff'); this.cena.add(this.l);
  }
  prepara() { this.cam.aspect = tela.asp; this.cam.updateProjectionMatrix(); const v = vista(6); this.l.monta(v.w * .95, tela.pe ? v.h * .26 : v.h * .32); this.l.position.y = v.h * (tela.pe ? -.015 : tela.h < 520 ? .09 : -.03); corte(this.u.c.value, 1.5, .47, .56, 1.06); this.u.uAsp.value = tela.asp; }
  quadro(p, t, dt, _, __, liq) {
    this.luzA += (this.luz - this.luzA) * (1 - Math.exp(-dt * 3.2)); const pisca = this.luz > .5 && this.luzA < .6 ? step2(t) : 1; this.u.tD.value = liq; this.u.uT.value = t * calmo(); this.u.uP.value = suave(p, .12, .8) * .8; this.u.uL.value = this.luzA * pisca; this.u.uD.value.set(dedo.sx, dedo.sy);
    this.l.anima(faixa(p, .42, .72), 0, dedo.sx * vista(6).w / 2, .55 * calmo()); return { neg: 0, inv: 0, liq: .55, filme: this.luzA, grao: .07 };
  }
}
const step2 = (t) => (Math.sin(t * 41) * Math.sin(t * 27) > -.2 ? 1 : .35);
