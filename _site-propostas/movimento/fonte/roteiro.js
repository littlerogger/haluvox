/* Roteiro: liga a rolagem, o dedo e as seis cenas. */
{
const $ = (q, e = document) => e.querySelector(q), $$ = (q, e = document) => [...e.querySelectorAll(q)];
const LEVE = matchMedia('(pointer: coarse)').matches || (navigator.hardwareConcurrency || 8) <= 4, PROVA = /[?&#]prova/.test(location.href);
tela.parado = matchMedia('(prefers-reduced-motion: reduce)').matches; tela.fraco = LEVE; tela.vel = 0; dedo.forca = 0;
FILMES.forEach((f, i) => { f.i = i; });
const nomeDe = (f) => (f.b === 'Cinema' ? f.n : `${f.b} ${f.n}`), I = (id) => FILMES.findIndex((f) => f.id === id);
const LISTA = ['kodak_portra_400', 'fujifilm_velvia_50', 'kodak_tri_x_400', 'polaroid_px_70', 'lomography_redscale_100', 'kodak_kodachrome_64', 'polaroid_time_zero_expired', 'fujifilm_superia_1600', 'cinema_kodak_2383_print'].map(I).filter((i) => i >= 0);
const atos = $$('.ato'), PLANO = [{ sobre: 0 }, { sobre: .3, tipo: 1 }, { sobre: 0 }, { sobre: .5, tipo: 2 }, { sobre: .5, tipo: 3 }, { sobre: .55, tipo: 4 }];
let r, final, rtA, rtB, liq, cenas = [], y = 0, t = 0, ant = 0, filme = I('kodak_portra_400'), trocaT = 1, abre = 0, tops = [], alt = 1, medido = { w: 0, h: 0 }, visivel = true, morto = false, quadros = 0, acum = 0;

const contador = $('#abre b'); const conta = (n) => { contador.textContent = n; };
const simples = () => { document.body.className = 'simples'; $('#abre')?.remove(); morto = true; $('#filmes .fala').textContent = 'Kodak, Fujifilm, Ilford, Polaroid, Agfa e outros.'; for (const [q, k] of [['#inicio', 'gaguaf'], ['#grao', 'g1074'], ['#revele', 'g823']]) $(q).style.backgroundImage = `url(${IMG[k]})`; };

function mede() {
  const m = $('#medida'), w = innerWidth, h = Math.max(innerHeight, m.offsetHeight); if (w === medido.w && Math.abs(h - medido.h) < 90) return posicoes(); medido = { w, h };
  tela.w = w; tela.h = h; tela.asp = w / h; tela.pe = tela.asp < .85; tela.dpr = PROVA ? (window.DPR || 1) : Math.min(devicePixelRatio || 1, LEVE ? 1.5 : 1.6);
  r.setPixelRatio(tela.dpr); r.setSize(w, h, false); alvos(); if (liq) liq.joga(); liq = new Liquido(r); final.u.asp.value = tela.asp; final.u.res.value.set(w * tela.dpr, h * tela.dpr); cenas.forEach((c) => c.prepara()); posicoes();
}
function alvos() { [rtA, rtB].forEach((a) => a && a.dispose()); const e = tela.dpr * tela.escala, o = { depthBuffer: true, samples: PROVA ? 2 : LEVE ? 2 : 4 }; rtA = alvo(Math.round(tela.w * e), Math.round(tela.h * e), o); rtB = alvo(Math.round(tela.w * e), Math.round(tela.h * e), o); }
function posicoes() { alt = innerHeight; tops = atos.map((a) => a.offsetTop); tops.push(document.documentElement.scrollHeight - alt); }
/* Progresso de cada ato na posição y. */
const prog = (i, yy) => { const ini = tops[i] - (PLANO[i].sobre || 0) * alt, fim = i === 5 ? tops[6] : tops[i + 1]; return lim((yy - ini) / Math.max(1, fim - ini)); };

function pinta(i, p, dt, rt) {
  const c = cenas[i]; let v = null;
  if (i === 1) { if (p < .44) { cenas[0].quadro(1, t, dt); r.setRenderTarget(rtB); r.setClearColor(0, 0); r.clear(); r.render(cenas[0].cena, cenas[0].cam); } v = rtB.texture; }
  const o = c.quadro(p, t, dt, i === 0 ? abre : 1, v, liq.d.a.texture); r.setRenderTarget(rt); r.setClearColor(c.fundo || 0x000000, 1); r.clear(); r.render(c.cena, c.cam); return o;
}
let atual = -1, baixo = null;
function quadro(dt) {
  t += dt; const yy = y; let i = 0; while (i < 5 && yy >= tops[i + 1]) i++;
  dedo.sx += (dedo.x - dedo.sx) * (1 - Math.exp(-dt * 7)); dedo.sy += (dedo.y - dedo.sy) * (1 - Math.exp(-dt * 7)); dedo.forca *= Math.exp(-dt * 1.6);
  if (abre < 1) abre = Math.min(1, abre + dt / 1.5);
  /* dedo fantasma: a página se revela sozinha enquanto ninguém toca */
  if (i === 0 && !tela.parado && abre > .5 && t - dedo.usado > 2.4) { const a = t * .85, x = .5 + .34 * Math.sin(a), z = .52 + .26 * Math.sin(a * 1.63 + .8), vx = Math.cos(a) * .34 * .85, vy = Math.cos(a * 1.63 + .8) * .26 * 1.39; liq.toque(x, z, vx * 330, vy * 330, tela.pe ? 1.3 : 1.7, .16); }
  liq.seca = i === 5 ? .1 : i === 0 ? .42 : .9; liq.passo(tela.parado ? dt * .6 : dt);
  let n = -1, mx = 0; if (i < 5) { const s = PLANO[i + 1].sobre * alt; if (s && yy > tops[i + 1] - s) { n = i + 1; mx = (yy - tops[i + 1] + s) / s; } }
  let a = pinta(i, prog(i, yy), dt, rtA), b = null; if (n >= 0) b = n === 1 ? (() => { const g = cenas[1], o = g.quadro(prog(1, yy), t, dt, 1, rtA.texture); r.setRenderTarget(rtB); r.setClearColor(g.fundo, 1); r.clear(); r.render(g.cena, g.cam); return o; })() : pinta(n, prog(n, yy), dt, rtB);
  const o = b && mx > .5 ? b : a, u = final.u, mm = (k) => (b ? mix(a[k] || 0, b[k] || 0, mx) : a[k] || 0);
  u.tA.value = rtA.texture; u.tB.value = rtB.texture; u.tD.value = liq.d.a.texture; u.uMix.value = b ? Math.max(.0001, mx) : 0; u.uTipo.value = n >= 0 ? PLANO[n].tipo : 0; u.uNeg.value = o.neg; u.uSobe.value = o.sobe || 0; u.uNivel.value = o.nivel || 0; u.uInv.value = mm('inv'); u.uLiq.value = mm('liq');
  if (trocaT < 1) { trocaT = Math.min(1, trocaT + dt / 1.05); if (trocaT === 1) u.uFA.value = u.uFB.value; } u.uFM.value = trocaT < 1 ? vai(trocaT) : 1; u.uFilme.value = mm('filme') * .92; u.uGrao.value = mm('grao') + FILMES[filme].g[0] / 100 * .09; u.uClaro.value = b ? 0 : a.claro || 0; u.uT.value = t; u.uVel.value = lim(tela.vel * .35, -1.4, 1.4) * (tela.parado ? 0 : 1);
  final.faz(r, null);
  const at = mx > .5 ? n : i; if (at !== atual) { atual = at; document.body.dataset.ato = at; $$('.furos a').forEach((x, k) => (k === at ? x.setAttribute('aria-current', 'true') : x.removeAttribute('aria-current'))); }
  document.body.classList.toggle('agua', at === 0 && (a.nivel || 0) > .24); if (cenas[3]) cenas[3].preso = !!baixo && globoLivre(); document.body.classList.toggle('escolhido', at === 3 && cenas[3].sel >= 0); if (at === 3) document.body.style.setProperty('--tinta', cenas[3].tinta || '#0a0a0a'); else document.body.style.removeProperty('--tinta');
}
function laco(agora) {
  if (morto) return; requestAnimationFrame(laco); if (!visivel) { ant = agora; return; } const bruto = (agora - ant) / 1000, dt = Math.min(.05, bruto || .016); ant = agora; const ay = y; y += (scrollY - y) * (tela.parado ? 1 : 1 - Math.exp(-dt * 8)); if (Math.abs(scrollY - y) < .4) y = scrollY; tela.vel += ((y - ay) / alt / Math.max(dt, .008) - tela.vel) * Math.min(1, dt * 8);
  quadro(dt); acum += bruto; if (++quadros === 45) { const m = acum / 45; quadros = 0; acum = 0; if (m > .027 && tela.escala > .5) { tela.escala = Math.max(.5, tela.escala * .8); alvos(); } }
}

/* Troca de filme no site inteiro. */
const aviso = $('#aviso');
function poeFilme(i, x = .5, z = .06) { if (i === filme) return; const u = final.u; u.uFA.value = filme; u.uFB.value = i; u.uFC.value.set(x, z); filme = i; trocaT = 0; cenas[3]?.marca(i); $('#filme span').textContent = nomeDe(FILMES[i]); }
$('#filme').addEventListener('click', (e) => { const k = LISTA.indexOf(filme), b = e.currentTarget.getBoundingClientRect(); poeFilme(LISTA[(k + 1) % LISTA.length], (b.left + b.width / 2) / innerWidth, 1 - (b.top + b.height / 2) / tela.h); if (atual === 3) cenas[3].escolhe(filme); });
let some; const diz = (s) => { aviso.textContent = s; aviso.classList.add('v'); clearTimeout(some); some = setTimeout(() => aviso.classList.remove('v'), 2600); };
$$('[data-falta]').forEach((a) => a.addEventListener('click', (e) => { e.preventDefault(); diz(`Aqui entra ${a.dataset.falta}.`); }));
$$('a[href^="#"]:not([data-falta])').forEach((a) => a.addEventListener('click', (e) => { const s = $(a.getAttribute('href')); if (!s) return; e.preventDefault(); scrollTo({ top: s.offsetTop + (+a.dataset.mais || 0) * alt, behavior: tela.parado ? 'auto' : 'smooth' }); }));
$('#luz').addEventListener('click', (e) => { const l = (cenas[5] ? (cenas[5].luz = 1 - cenas[5].luz) : document.body.classList.toggle('acesa')); e.currentTarget.textContent = l ? 'Apagar a luz' : 'Acender a luz'; e.currentTarget.setAttribute('aria-pressed', !!l); document.body.classList.toggle('acesa', !!l); });

/* Dedo e mouse. */
function move(cx, cy) { const x = cx / innerWidth, z = 1 - cy / tela.h, dx = x - dedo.px, dz = z - dedo.py; dedo.px = x; dedo.py = z; dedo.x = x * 2 - 1; dedo.y = z * 2 - 1; dedo.usado = t; if (!liq || Math.abs(dx) + Math.abs(dz) > .4) return; const v = Math.hypot(dx * tela.asp, dz); dedo.forca = Math.min(1, dedo.forca + v * 6); if (v > 0) liq.toque(x, z, lim(dx * liq.v.a.width * 26, -700, 700), lim(dz * liq.v.a.height * 26, -700, 700), tela.pe ? 1.5 : 1.8, lim(.18 + v * 9, 0, .9)); }
const globoLivre = () => atual === 3 && cenas[3] && prog(3, y) > .12 && prog(3, y) < .7;
addEventListener('pointermove', (e) => { if (e.pointerType !== 'touch') { move(e.clientX, e.clientY); gira(e.clientX); document.body.classList.toggle('mira', globoLivre() && !e.target.closest?.('a,button') && cenas[3].acha(dedo.x, dedo.y) >= 0); } }, { passive: true });
function gira(x) { if (!baixo || !globoLivre()) return; const d = (x - baixo.u) / innerWidth; baixo.u = x; const g = cenas[3]; g.giro += d * 3.4; const ag = performance.now(), dt = Math.max(8, ag - (baixo.q || ag - 16)) / 1000; baixo.q = ag; g.vg = mix(g.vg, lim(d * 3.4 / dt, -5, 5), .5); }
addEventListener('pointerdown', (e) => { if (e.target.closest?.('a,button')) return; dedo.px = e.clientX / innerWidth; dedo.py = 1 - e.clientY / tela.h; baixo = { x: e.clientX, y: e.clientY, u: e.clientX, t: performance.now() }; if (liq) liq.toque(dedo.px, dedo.py, 0, 0, 3.2, .8); }, { passive: true });
addEventListener('touchmove', (e) => { const p = e.touches[0]; move(p.clientX, p.clientY); gira(p.clientX); }, { passive: true });
const solta = (e) => { if (!baixo) return; const b = baixo; baixo = null; if (e.type === 'pointercancel' || Math.hypot(e.clientX - b.x, e.clientY - b.y) > 9 || performance.now() - b.t > 500 || !globoLivre()) return; dedo.x = dedo.sx = e.clientX / innerWidth * 2 - 1; dedo.y = dedo.sy = 1 - e.clientY / tela.h * 2; const g = cenas[3], i = g.acha(dedo.x, dedo.y); if (g.sel >= 0) { g.escolhe(g.sel); return; } if (i >= 0) { g.escolhe(i); poeFilme(i, e.clientX / innerWidth, 1 - e.clientY / tela.h); } };
addEventListener('pointerup', solta); addEventListener('pointercancel', (e) => { if (e.pointerType === 'touch') { const b = baixo; if (b) b.y = -1e4; } });
addEventListener('touchend', () => { baixo = null; }, { passive: true });
addEventListener('keydown', (e) => { if (e.key === 'Escape' && cenas[3]?.sel >= 0) cenas[3].escolhe(cenas[3].sel); });
document.addEventListener('visibilitychange', () => { visivel = !document.hidden; });

async function comeca() {
  try { r = new THREE.WebGLRenderer({ canvas: $('#tela'), antialias: false, alpha: false, powerPreference: 'high-performance', preserveDrawingBuffer: PROVA, failIfMajorPerformanceCaveat: false }); } catch { return simples(); }
  r.outputColorSpace = THREE.LinearSRGBColorSpace; r.autoClear = false; r.debug.checkShaderErrors = PROVA; r.extensions.get('EXT_color_buffer_float'); r.extensions.get('EXT_color_buffer_half_float'); r.extensions.get('OES_texture_float_linear');
  $('#tela').addEventListener('webglcontextlost', (e) => { e.preventDefault(); simples(); });
  const im = {}; let n = 0; const chaves = Object.keys(IMG); conta(3); await Promise.all(chaves.map(async (k) => { im[k] = await carrega(IMG[k]); n++; conta(n < chaves.length / 2 ? 3 : 2); }));
  C.agua = textura(im.agua, { pre: true }); C.foto = {}; C.prof = {}; for (const k of ['322', '1074', '823', 'aguaf']) C.foto[k === 'aguaf' ? 'agua' : k] = textura(im['g' + k]); for (const k of ['322', '1074', '823']) C.prof[k] = textura(im['p' + k], { mip: false });
  C.cubos = textura(im.cubos, { mip: false, vira: false }); C.telas = chaves.filter((k) => k.startsWith('tela')).map((k) => textura(im[k]));
  const fs = chaves.filter((k) => k.startsWith('q')), qw = LEVE ? 384 : 512, qh = LEVE ? 256 : 341, cv = Object.assign(document.createElement('canvas'), { width: qw * 6, height: qh * 4 }), x = cv.getContext('2d'); fs.slice(0, 24).forEach((k, i) => x.drawImage(im[k], (i % 6) * qw, Math.floor(i / 6) * qh, qw, qh)); C.quadros = textura(cv);
  const cb = Object.assign(document.createElement('canvas'), { width: 4096, height: 64 }), z = cb.getContext('2d'); z.fillStyle = '#000'; z.fillRect(0, 0, 4096, 64); z.fillStyle = '#fff'; z.font = '600 46px Anybody, sans-serif'; z.textBaseline = 'middle'; for (let i = 0; i < 8; i++) { z.fillText(`${i + 1}`, i * 512 + 40, 34); z.fillText('HALUVOX', i * 512 + 130, 34); z.fillText(`${i + 1}A`, i * 512 + 410, 34); } C.borda = textura(cb);
  conta(1); await new Promise((ok) => setTimeout(ok, 30));
  const aw = LEVE ? 176 : 256, ah = Math.round(aw * .667); C.atlas = new THREE.WebGLRenderTarget(aw * 15, ah * 7, { depthBuffer: false, generateMipmaps: true, minFilter: THREE.LinearMipmapLinearFilter, magFilter: THREE.LinearFilter, anisotropy: 4 });
  new Passe(`uniform sampler2D tQ; ${FILME_GLSL} void main(){ vec2 g = uv0 * vec2(15., 7.), c = floor(g), q = clamp(fract(g), .004, .996); float k = c.y * 15. + c.x, f = mod(k * 7. + floor(k / 24.) * 5., 24.); vec2 a = vec2(mod(f, 6.), floor(f / 6.)); gl_FragColor = vec4(filme(texture2D(tQ, (a + q) / vec2(6., 4.), -.5).rgb, k), 1.); }`, { tQ: C.quadros, tCubos: C.cubos }).faz(r, C.atlas);
  final = new Passe(FINAL, { tA: null, tB: null, tD: null, tCubos: C.cubos, res: new V2(), asp: 1, uMix: 0, uTipo: 0, uNeg: 1, uNivel: 0, uT: 0, uFA: filme, uFB: filme, uFM: 1, uFC: new V2(.5, .1), uFilme: 1, uGrao: .05, uVel: 0, uSobe: 0, uLiq: 1, uInv: 1, uClaro: 0 });
  cenas = [new Negativo(), new Graos(), new Mesa(), new Globo(), new Bolso(), new Vermelha()]; cenas[3].tinta = MARCA.Kodak[1]; mede(); addEventListener('resize', mede); $('#filme span').textContent = nomeDe(FILMES[filme]); y = scrollY;
  document.body.classList.add('pronto'); new ResizeObserver(posicoes).observe($('main'));
  if (PROVA) { abre = 1; window.HX = { quadro: (yy, dt = 1 / 30, vel = 0) => { y = yy * alt; tela.vel = vel; quadro(dt); }, dedo: (a, b) => move(a * innerWidth, (1 - b) * tela.h), poeFilme, cenas, prog, get tops() { return tops.map((v) => v / alt); }, set abre(v) { abre = v; }, tela, get t() { return t; }, FILMES }; if (!/laco/.test(location.hash)) { $('#abre').remove(); return; } }
  quadro(.016); $('#abre').classList.add('vai'); setTimeout(() => $('#abre').remove(), 900); abre = 0; ant = performance.now(); requestAnimationFrame(laco);
}
(document.fonts?.load ? Promise.race([document.fonts.load('600 46px Anybody'), new Promise((k) => setTimeout(k, 900))]) : Promise.resolve()).then(comeca).catch((e) => { console.error(e); simples(); });
}
