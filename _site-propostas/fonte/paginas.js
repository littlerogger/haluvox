/* ---- Utilidades ---- */
const $ = (s, r = document) => r.querySelector(s), $$ = (s, r = document) => [...r.querySelectorAll(s)];
const palco = $('#palco'), parado = matchMedia('(prefers-reduced-motion: reduce)');
const icone = (n) => `<svg class="icone" aria-hidden="true"><use href="#i-${n}"/></svg>`;
const nomeDe = (id) => { const f = FILME[id]; return f.b === 'Cinema' ? f.n : `${f.b} ${f.n}`; };
const pct = (v) => Math.round(v * 100), sinal = (n) => (n > 0 ? '+' : n < 0 ? '−' : '') + Math.abs(n);
const limita = (v, a, b) => Math.min(Math.max(v, a), b);
const quadro = (el, op) => new Quadro(el.matches('canvas') ? el : $('canvas', el), op);
const legendaFoto = (foto, filme) => `${FOTOS[foto].desc}${filme ? `, revelada em ${nomeDe(filme)}` : ', sem filme'}`;
function escolher(botoes, certo, attr = 'aria-pressed') { botoes.forEach((b) => b.setAttribute(attr, certo(b))); }

/* ---- Régua de precisão: a do aplicativo, com folga no zero, inércia e toque duplo ---- */
class Regua {
  constructor(el, op) {
    Object.assign(this, { min: 0, max: 100, padrao: 0, segurar: null }, op); this.el = el; this.pos = this.padrao; this.valor = this.padrao;
    el.innerHTML = `<div class="linha"><span class="micro"></span><button class="valor" aria-label="Voltar ao padrão"></button></div><div class="trilho" role="slider" tabindex="0"><canvas></canvas></div>`;
    this.trilho = $('.trilho', el); this.x = $('canvas', el).getContext('2d'); this.num = $('.valor', el);
    this.num.onclick = () => this.ir(this.padrao, true);
    new ResizeObserver(() => this.desenhar()).observe(this.trilho);
    this.trilho.onkeydown = (e) => { const d = { ArrowRight: 1, ArrowUp: 1, ArrowLeft: -1, ArrowDown: -1, PageUp: 10, PageDown: -10 }[e.key]; const v = d ? this.valor + d * (e.shiftKey ? 10 : 1) : e.key === 'Home' ? this.min : e.key === 'End' ? this.max : e.key === 'Delete' || e.key === 'Backspace' ? this.padrao : null; if (v === null) return; e.preventDefault(); this.ir(v, true); };
    this.trilho.onpointerdown = (e) => this.pegar(e);
    this.trocar(op);
  }
  trocar(op) { cancelAnimationFrame(this.anim); Object.assign(this, op); this.pos = this.valor; $('.micro', this.el).textContent = this.nome; const t = this.trilho; t.setAttribute('aria-label', this.nome); t.setAttribute('aria-valuemin', this.min); t.setAttribute('aria-valuemax', this.max); this.mostrar(); }
  /* O dedo percorre uma folga em cada encaixe antes de a régua voltar a andar. */
  doDedo(d) { let s = 0; for (const e of this.encaixes()) { if (d < e + s) break; if (d <= e + s + 5) return e; s += 5; } return limita(d - s, this.min, this.max); }
  aoDedo(p) { let s = 0; for (const e of this.encaixes()) { if (p < e) break; if (p === e) return e + s + 2.5; s += 5; } return p + s; }
  encaixes() { return [...new Set([this.min < 0 ? 0 : this.padrao, this.padrao])].filter((e) => e > this.min && e < this.max).sort((a, b) => a - b); }
  pegar(e) {
    if (e.button) return; cancelAnimationFrame(this.anim);
    const x0 = e.clientX, y0 = e.clientY, d0 = this.aoDedo(this.pos), t = this.trilho; let preso = false, ult = [[e.timeStamp, x0]], seguro = this.segurar && setTimeout(() => { seguro = 'foi'; fim(); this.segurar(); }, 550);
    const mover = (m) => { if (!preso) { if (Math.abs(m.clientX - x0) < 5 || Math.abs(m.clientY - y0) > Math.abs(m.clientX - x0)) { if (Math.abs(m.clientY - y0) > 10) clearTimeout(seguro); return; } preso = true; clearTimeout(seguro); t.setPointerCapture(m.pointerId); } ult.push([m.timeStamp, m.clientX]); if (ult.length > 5) ult.shift(); this.para(this.doDedo(d0 - (m.clientX - x0) / 4), false); };
    const fim = (m) => { clearTimeout(seguro); t.removeEventListener('pointermove', mover); ['pointerup', 'pointercancel'].forEach((n) => t.removeEventListener(n, fim)); if (seguro === 'foi') return;
      if (!preso) { const agora = performance.now(); if (agora - (this.toque || 0) < 320) { this.toque = 0; this.ir(this.padrao, true); } else this.toque = agora; return; }
      const a = ult[0], b = ult[ult.length - 1], v = b[0] - a[0] > 8 && m && m.timeStamp - b[0] < 60 ? (a[1] - b[1]) / (b[0] - a[0]) : 0; let alvo = Math.round(this.doDedo(this.aoDedo(this.pos) + v * 26)); const perto = this.encaixes().find((q) => Math.abs(q - alvo) <= 2); this.ir(perto ?? alvo, true); };
    t.addEventListener('pointermove', mover); ['pointerup', 'pointercancel'].forEach((n) => t.addEventListener(n, fim));
  }
  para(p, fim) { this.pos = p; const v = Math.round(p); if (v !== this.valor) { if (v === this.padrao) try { navigator.vibrate?.(6); } catch {} this.valor = v; this.aoMudar?.(v, !fim); } this.mostrar(); if (fim) this.aoSoltar?.(v); }
  ir(v, fim) { v = limita(v, this.min, this.max); cancelAnimationFrame(this.anim); const de = this.pos, t0 = performance.now(), dur = parado.matches ? 1 : 200; const passo = (t) => { const k = Math.min(1, Math.max(0, t - t0) / dur), e = 1 - (1 - k) ** 3; this.para(k === 1 ? v : de + (v - de) * e, k === 1 && fim); if (k < 1) this.anim = requestAnimationFrame(passo); }; this.anim = requestAnimationFrame(passo); }
  mostrar() { const s = this.min < 0 ? sinal(this.valor) : String(this.valor); this.num.textContent = s; this.num.classList.toggle('mudou', this.valor !== this.padrao); this.trilho.setAttribute('aria-valuenow', this.valor); this.trilho.setAttribute('aria-valuetext', s); this.desenhar(); }
  desenhar() {
    const w = this.trilho.clientWidth, h = 52, k = Math.min(devicePixelRatio || 1, 3), c = this.x.canvas; if (!w) return; if (c.width !== Math.round(w * k)) { c.width = Math.round(w * k); c.height = h * k; }
    const g = getComputedStyle(this.el), cor = (n) => g.getPropertyValue(n).trim(), x = this.x, m = w / 2, base = h - 12; x.setTransform(k, 0, 0, k, 0, 0); x.clearRect(0, 0, w, h);
    const some = (q) => { const v = limita((1 - Math.abs(q - m) / m) / .45, 0, 1); return v * v * (3 - 2 * v); };
    for (let i = Math.max(this.min, Math.ceil(this.pos - m / 4)); i <= Math.min(this.max, this.pos + m / 4); i++) { const q = m + (i - this.pos) * 4, [a, n, o] = i % 10 === 0 ? [20, '--text', .9] : i % 5 === 0 ? [15, '--secondary', .7] : [10, '--muted', .6]; x.globalAlpha = o * some(q); x.fillStyle = cor(n); x.fillRect(Math.round(q * k) / k, base - a, i % 10 === 0 ? 1.3 : 1, a); }
    x.fillStyle = cor('--accent'); for (const e of new Set([...this.encaixes(), this.padrao])) { const q = m + (e - this.pos) * 4; if (q > 0 && q < w) { x.globalAlpha = some(q); x.beginPath(); x.arc(q + .5, base - 26, 1.6, 0, 7); x.fill(); } }
    x.globalAlpha = 1; x.fillStyle = this.valor !== this.padrao ? cor('--accent') : cor('--text'); x.fillRect(m - .5, base - 24, 2, 30);
  }
}

/* ================= 01 · Folha de contato ================= */
const P1 = {
  atual: PAGINA.p1.atual,
  montar() {
    const { folha, rolos, copias } = PAGINA.p1, el = $('#p1'), nn = (i) => String(i + 1).padStart(2, '0');
    this.el = el; this.folha = folha.map((q, i) => ({ ...q, filme: rolos[Math.floor(i / 6)], num: nn(i) + 'A' }));
    const riscos = ['M 59.8 8 C 19.0 10 5.4 34 9.5 60 13.6 86 54.4 95 89.8 92 130.6 88 133.3 58 129.2 38 125.1 14 89.8 4 51.7 9', 'M 70.7 6 C 27.2 5 4.1 28 6.8 55 10.9 88 46.2 96 81.6 94 125.1 92 134.6 66 130.6 42 126.5 12 78.9 2 40.8 12'];
    $('.tiras', el).innerHTML = rolos.map((r, t) => `<div class="tira">${[0, 1].map((m) => { const ini = t * 6 + m * 3; return `<div class="meia"><div class="borda" aria-hidden="true">${[0, 1, 2].map((k) => `<i>${k === 0 ? nomeDe(r).toUpperCase() : `▸ ${ini + k + 1}`}</i>`).join('')}</div><div class="linha">${[0, 1, 2].map((k) => { const i = ini + k, q = this.folha[i]; return `<button class="quadro" data-i="${i}" aria-label="Quadro ${q.num}: ${legendaFoto(q.foto, q.filme)}"><span class="foto" data-teste="Teste 3D"><canvas></canvas></span><svg class="lapis" viewBox="0 0 136 100" preserveAspectRatio="none" aria-hidden="true"><path pathLength="1" d="${riscos[i % 2]}"/></svg></button>`; }).join('')}</div><div class="borda baixo" aria-hidden="true">${[0, 1, 2].map((k) => `<i>${nn(ini + k)}A</i>`).join('')}</div></div>`; }).join('')}</div>`).join('');
    this.botoes = $$('.quadro', el); this.botoes.forEach((b, i) => { const q = this.folha[i]; quadro(b, { foto: q.foto, visual: { filme: q.filme, semente: i, ajuste: q.ajuste }, teto: 640 }); b.onclick = () => this.ampliar(i); b.onfocus = () => this.ler(i); });
    $('.copias .grade', el).innerHTML = copias.map((c) => { const q = this.folha[c.i]; return `<figure class="copia ${c.classe}"><button class="foto" style="aspect-ratio:${c.prop};" data-i="${c.i}" data-teste="Teste 3D · trocar por foto real" aria-label="Ampliar: ${legendaFoto(q.foto, q.filme)}"><canvas></canvas></button><figcaption><span class="mono">${q.num}&ensp;${nomeDe(q.filme)}</span><p>${c.texto}</p></figcaption></figure>`; }).join('');
    $$('.copia .foto', el).forEach((b, k) => { const c = copias[k], q = this.folha[c.i]; quadro(b, { foto: q.foto, visual: { filme: q.filme, semente: c.i, ajuste: q.ajuste }, foco: c.foco || [.5, .5] }); b.onclick = () => this.ampliar(c.i); });
    const t = PAGINA.p1.bandeja; this.cuba = quadro($('.cuba', el), { foto: t.foto, visual: { filme: t.filme }, tempo: 0, teto: 1300, urgente: true, foco: t.foco });
    const fixo = $('.so-parado', el); if (parado.matches) { fixo.hidden = false; $('.bandeja', el).style.height = '100cqh'; this.tempo(.55); $('input', fixo).oninput = (e) => this.tempo(e.target.value / 100); }
    this.lupa(); this.telaCheia(); this.marcar(this.atual); this.ler(this.atual);
    const n = document.createElement('canvas'); n.width = n.height = 256; const nx = n.getContext('2d'), nd = nx.createImageData(256, 256); for (let i = 0; i < nd.data.length; i += 4) { nd.data.fill(255, i, i + 3); nd.data[i + 3] = Math.random() * 8; } nx.putImageData(nd, 0, 0); el.style.setProperty('--grao', `url(${n.toDataURL()})`);
  },
  dados(i) { const q = this.folha[i], a = completo({ filme: q.filme, ajuste: q.ajuste }); return { q, a }; },
  ler(i) { const { q, a } = this.dados(i); $('.leitura1', this.el).textContent = `${q.num}  ${nomeDe(q.filme)}  grão ${pct(a.grao)}  halação ${pct(a.halacao)}`; },
  marcar(i) {
    this.atual = i; this.botoes.forEach((b, k) => (k === i ? b.setAttribute('aria-current', 'true') : b.removeAttribute('aria-current')));
    const { q, a } = this.dados(i), f = FILME[q.filme];
    $('.mao', this.el).innerHTML = q.mao; $('.ficha', this.el).innerHTML = [['Quadro', q.num], ['Filme', nomeDe(q.filme)], ['Tipo', f.k], ['Grão', pct(a.grao)], ['Halação', pct(a.halacao)], ['Exposição', sinal(pct(a.exposicao)) || '0']].map(([k, v]) => `<dt>${k}</dt><dd>${v}</dd>`).join('');
  },
  lupa() {
    const tiras = $('.tiras', this.el), folha = $('.folha', this.el), l = $('.lupa', this.el), x = $('canvas', l).getContext('2d'), Z = 3, grandes = new Map(); let ponto = null, pend = false;
    const nitido = (i) => { if (!grandes.has(i)) { const q = this.folha[i], im = imagemPronta.get(q.foto); if (!im) return null; const c = document.createElement('canvas'); c.width = 1200; c.height = 800; c.getContext('2d').drawImage(motor.vivo ? motor.revelar(im, { filme: q.filme, semente: i, ajuste: q.ajuste }, 1200, 800, [0, 0, 1, 1]) : $('canvas', this.botoes[i]), 0, 0, 1200, 800); grandes.set(i, c); if (grandes.size > 5) grandes.delete(grandes.keys().next().value); } return grandes.get(i); };
    const pintar = () => {
      pend = false; if (!ponto) return; const R = folha.getBoundingClientRect(); l.style.transform = `translate(${ponto[0] - R.left - 116}px, ${ponto[1] - R.top - 116}px)`;
      x.fillStyle = '#050504'; x.fillRect(0, 0, 428, 428); const S = 2 * Z, meio = 107 / Z;
      this.botoes.forEach((b, i) => { const r = b.getBoundingClientRect(); if (r.right < ponto[0] - meio || r.left > ponto[0] + meio || r.bottom < ponto[1] - meio || r.top > ponto[1] + meio) return; const dentro = ponto[0] >= r.left && ponto[0] <= r.right && ponto[1] >= r.top && ponto[1] <= r.bottom; if (dentro && this.sob !== i) { this.sob = i; this.ler(i); } x.drawImage((dentro && nitido(i)) || grandes.get(i) || $('canvas', b), 214 + (r.left - ponto[0]) * S, 214 + (r.top - ponto[1]) * S, r.width * S, r.height * S); });
    };
    const mover = (e) => { if (e.pointerType !== 'mouse') return; ponto = [e.clientX, e.clientY]; l.classList.add('on'); if (!pend) { pend = true; requestAnimationFrame(pintar); } };
    tiras.addEventListener('pointermove', mover); tiras.addEventListener('pointerleave', () => { ponto = null; this.sob = null; l.classList.remove('on'); this.ler(this.atual); });
    palco.addEventListener('scroll', () => { if (ponto) { ponto = null; l.classList.remove('on'); } }, { passive: true });
  },
  telaCheia() {
    const a = $('.ampliacao', this.el), foto = $('.foto', a), q = quadro(foto, { foto: this.folha[0].foto, visual: {}, urgente: true }); this.grande = q;
    $('.fechar', a).onclick = () => this.fechar(); $('.antes', a).onclick = () => this.mostrar(this.atual - 1); $('.depois', a).onclick = () => this.mostrar(this.atual + 1);
    document.addEventListener('keydown', (e) => { if (a.hidden || ativa !== 1 || e.target.closest('.barra, .gaveta')) return; if (e.key === 'Escape') this.fechar(); if (e.key === 'ArrowLeft') this.mostrar(this.atual - 1); if (e.key === 'ArrowRight') this.mostrar(this.atual + 1); if (e.key === 'Tab') { const f = $$('button', a), k = f.indexOf(document.activeElement); e.preventDefault(); f[(k + (e.shiftKey ? -1 : 1) + f.length) % f.length].focus(); } });
    let x0 = 0, passou = false; const cru = (v) => { q.mudar({ cru: v }); $('.conta', a).textContent = v ? 'Original' : this.conta(); };
    foto.onpointerdown = (e) => { x0 = e.clientX; passou = false; foto.setPointerCapture(e.pointerId); cru(true); };
    foto.onpointermove = (e) => { if (e.buttons && !passou && Math.abs(e.clientX - x0) > 48) { passou = true; q.cru = false; this.mostrar(this.atual + (e.clientX < x0 ? 1 : -1)); } };
    foto.onpointerup = foto.onpointercancel = () => { if (q.cru) cru(false); }; foto.oncontextmenu = (e) => e.preventDefault();
  },
  conta() { return `${this.folha[this.atual].num} / ${this.folha.length}`; },
  mostrar(i) { i = (i + this.folha.length) % this.folha.length; this.marcar(i); const { q, a } = this.dados(i); this.grande.mudar({ foto: q.foto, cru: false, visual: { filme: q.filme, semente: i, ajuste: q.ajuste } }); $('canvas', $('.ampliacao')).setAttribute('aria-label', legendaFoto(q.foto, q.filme)); $('.conta', this.el).textContent = this.conta(); $('.dados', this.el).innerHTML = `<b>${nomeDe(q.filme)}</b>grão ${pct(a.grao)}, halação ${pct(a.halacao)}<br>Segure a foto para ver o original`; },
  ampliar(i) { this.volta = document.activeElement; $('.ampliacao', this.el).hidden = false; palco.style.overflow = 'hidden'; $$('#p1 > :not(.pousada)').forEach((n) => (n.inert = true)); this.mostrar(i); $('.ampliacao .fechar').focus(); },
  fechar() { const a = $('.ampliacao', this.el); if (a.hidden) return; a.hidden = true; palco.style.overflow = ''; $$('#p1 > :not(.pousada)').forEach((n) => (n.inert = false)); this.ler(this.atual); this.volta?.focus({ preventScroll: true }); },
  tempo(t) { this.cuba.tempo = t; this.cuba.marcar(); $('.relogio', this.el).textContent = `${(t * 7).toFixed(1).replace('.', ',')} s de 7 s`; },
  rolar(y) { if (parado.matches) return; const s = $('.bandeja', this.el), t = limita((y - s.offsetTop) / (s.offsetHeight - palco.clientHeight) * 1.08, 0, 1); if (t !== this.t) { this.t = t; this.tempo(t); } },
};

/* ================= 02 · Bancada ================= */
const REGUAS = [['exposicao', 'Exposição', -100], ['temperatura', 'Temperatura', -100], ['contraste', 'Contraste', -100], ['grao', 'Grão', 0], ['halacao', 'Halação', 0], ['vinheta', 'Vinheta', 0], ['desbotado', 'Desbotado', 0], ['vazamento', 'Vazamento de luz', 0]];
const P2 = {
  est: { foto: PAGINA.p2.cenas[0], filme: PAGINA.p2.filmes[0], ajuste: {}, aba: 'exposicao', corte: 50 },
  montar() {
    const el = $('#p2'), e = this.est; this.el = el; this.quatro = [...PAGINA.p2.filmes];
    this.v = $('.vidraca', el); this.antes = quadro($('.antes', el), { foto: e.foto, cru: true, urgente: true }); this.depois = quadro($('.depois', el), { foto: e.foto, visual: {}, urgente: true });
    $('.cenas', el).innerHTML = PAGINA.p2.cenas.map((c) => `<button data-foto="${c}" aria-label="${FOTOS[c].desc}"><span class="foto"><canvas></canvas></span></button>`).join('');
    $$('.cenas button', el).forEach((b) => { quadro(b, { foto: b.dataset.foto, cru: true, teto: 160 }); b.onclick = () => this.mudar({ foto: b.dataset.foto }); });
    $('.filmes4', el).innerHTML = this.quatro.map((_, i) => `<button data-i="${i}"><span class="foto"><canvas></canvas></span><span class="n"></span></button>`).join('');
    this.chips = $$('.filmes4 button', el); this.chips.forEach((b, i) => { b.q = quadro(b, { foto: e.foto, visual: {}, teto: 260 }); b.onclick = () => this.mudar({ filme: this.quatro[i] }); });
    $('.abinhas', el).innerHTML = REGUAS.map(([k, n]) => `<button role="tab" data-k="${k}">${n}</button>`).join('');
    $$('.abinhas button', el).forEach((b) => (b.onclick = () => { this.fecharTira(); e.aba = b.dataset.k; b.scrollIntoView({ inline: 'nearest', block: 'nearest', behavior: 'smooth' }); this.ajustes(); }));
    this.regua = new Regua($('.regua', el), { nome: '', valor: 0, aoMudar: (v, vivo) => { e.ajuste[e.aba] = v / 100; this.depois.rapido = vivo; this.pintar(); this.pontos(); }, aoSoltar: (v) => { const p = this.padrao(e.aba); if (v === pct(p)) delete e.ajuste[e.aba]; this.depois.rapido = false; this.pintar(); this.pontos(); } });
    $('.voltar', el).onclick = () => { e.ajuste = {}; this.fecharTira(); this.pintar(); this.ajustes(); }; $('.tira5', el).onclick = () => (this.tira ? this.fecharTira() : this.abrirTira());
    this.agulha(); this.nove(9); $$('#p2-nove .segmento button', el).forEach((b, _, t) => (b.onclick = () => { escolher(t, (o) => o === b); this.nove(+b.dataset.n); }));
    this.vidros(); $('.gavetas', el).innerHTML = PAGINA.p2.gavetas.map(([i, t, d]) => `<li>${icone(i)}<h3>${t}</h3><p>${d}</p></li>`).join('');
    this.mudar({});
  },
  padrao(k) { return completo({ filme: this.est.filme })[k]; },
  mudar(op) {
    const e = this.est, trocouFilme = op.filme && op.filme !== e.filme; this.fecharTira(); Object.assign(e, op); if (trocouFilme) for (const k of ['grao', 'halacao']) delete e.ajuste[k];
    if (!this.quatro.includes(e.filme)) this.quatro[3] = e.filme;
    this.antes.mudar({ foto: e.foto }); this.depois.foto = e.foto; this.pintar(); this.ajustes();
    escolher($$('.cenas button', this.el), (b) => b.dataset.foto === e.foto); escolher(this.chips, (b) => this.quatro[b.dataset.i] === e.filme);
    this.chips.forEach((b, i) => { const id = this.quatro[i]; b.q.mudar({ foto: e.foto, visual: { filme: id } }); $('.n', b).textContent = FILME[id].n; b.setAttribute('aria-label', nomeDe(id)); });
    (this.nq || []).forEach((q) => q.mudar({ foto: e.foto })); $('.depois-l', this.el).textContent = nomeDe(e.filme); $('.antes canvas', this.v).setAttribute('aria-label', legendaFoto(e.foto)); $('.depois canvas', this.v).setAttribute('aria-label', legendaFoto(e.foto, e.filme));
  },
  pintar() { const e = this.est; this.depois.mudar({ visual: { filme: e.filme, ajuste: { ...e.ajuste } } }); },
  pontos() { $$('.abinhas button', this.el).forEach((b) => b.classList.toggle('mudou', b.dataset.k in this.est.ajuste && pct(this.est.ajuste[b.dataset.k]) !== pct(this.padrao(b.dataset.k)))); },
  ajustes() { const e = this.est, [k, nome, min] = REGUAS.find((r) => r[0] === e.aba), p = pct(this.padrao(k)); escolher($$('.abinhas button', this.el), (b) => b.dataset.k === k, 'aria-selected'); this.regua.trocar({ nome, min, max: 100, padrao: p, valor: k in e.ajuste ? pct(e.ajuste[k]) : p, segurar: k === 'exposicao' ? () => this.abrirTira() : null }); this.pontos(); },
  agulha() {
    const a = $('.agulha', this.el), por = (p) => { p = limita(p, 0, 100); this.est.corte = p; this.v.style.setProperty('--corte', p + '%'); a.setAttribute('aria-valuenow', Math.round(p)); a.setAttribute('aria-valuetext', `${Math.round(100 - p)}% revelada`); $('.antes-l', this.v).style.opacity = p < 16 ? 0 : 1; $('.depois-l', this.v).style.opacity = p > 78 ? 0 : 1; }; this.porAgulha = por; por(50);
    const seguir = (e) => { const r = this.v.getBoundingClientRect(); por(((e.clientX - r.left) / r.width) * 100); };
    this.v.onpointerdown = (e) => { if (e.button || e.target.closest('.faixas')) return; this.v.setPointerCapture(e.pointerId); if (e.pointerType === 'mouse') { seguir(e); this.v.onpointermove = seguir; return; } const x0 = e.clientX, y0 = e.clientY, c0 = this.est.corte; let vai = false; this.v.onpointermove = (m) => { const dx = m.clientX - x0; vai ||= Math.abs(dx) > 5 && Math.abs(dx) > Math.abs(m.clientY - y0); if (vai) por(c0 + (dx / this.v.clientWidth) * 100); }; }; this.v.onpointerup = this.v.onpointercancel = () => (this.v.onpointermove = null);
    a.onkeydown = (e) => { const d = { ArrowLeft: -2, ArrowRight: 2, PageDown: -10, PageUp: 10, Home: -100, End: 100 }[e.key]; if (d) { e.preventDefault(); por(this.est.corte + d); } };
  },
  abrirTira() {
    this.fecharTira(); const e = this.est, c = limita(e.ajuste.exposicao || 0, -.5, .5), t = document.createElement('div'); t.className = 'faixas'; this.tira = t;
    t.innerHTML = [.5, .25, 0, -.25, -.5].map((d) => { const v = pct(c + d); return `<button data-v="${v}" aria-label="Exposição ${sinal(v) || 0}" aria-pressed="${v === pct(e.ajuste.exposicao || 0)}"><canvas style="width:100%"></canvas><span class="gravado">${sinal(v) || 0}</span></button>`; }).join(''); this.v.append(t);
    $$('button', t).forEach((b, i) => { quadro(b, { foto: e.foto, visual: { filme: e.filme, ajuste: { ...e.ajuste, exposicao: b.dataset.v / 100 } }, faixa: i, urgente: true }); b.onclick = () => { e.ajuste.exposicao = b.dataset.v / 100; if (!+b.dataset.v) delete e.ajuste.exposicao; e.aba = 'exposicao'; this.fecharTira(); this.pintar(); this.ajustes(); }; });
    $('.tira5', this.el).textContent = 'Fechar a tira'; avisar('Toque na faixa com a melhor luz.');
  },
  fecharTira() { if (!this.tira) return; $$('canvas', this.tira).forEach((c) => c._quadro.soltar()); this.tira.remove(); this.tira = null; $('.tira5', this.el).textContent = 'Tira de teste'; },
  nove(n) {
    (this.nq || []).forEach((q) => q.soltar()); const g = $('.nove', this.el), fs = n === 9 ? PAGINA.p2.nove : PAGINA.p2.nove4; g.classList.toggle('quatro', n === 4); $('#p2-nove h2').textContent = n === 9 ? 'Um quadro, nove filmes.' : 'Um quadro, quatro filmes.';
    g.innerHTML = fs.map((f) => `<button data-f="${f}" aria-label="Levar ${nomeDe(f)} à bancada"><span class="foto" data-teste="Teste 3D"><canvas></canvas></span><span class="gravado">${FILME[f].b === 'Cinema' ? '' : `<b>${FILME[f].b} </b>`}${FILME[f].n}</span></button>`).join('');
    this.nq = $$('button', g).map((b) => { b.onclick = () => { this.mudar({ filme: b.dataset.f }); irPara('#p2-topo'); avisar(`${nomeDe(b.dataset.f)} está na bancada.`); }; return quadro(b, { foto: this.est.foto, visual: { filme: b.dataset.f }, teto: 1000 }); });
  },
  vidros() {
    const { foto, filme, lista } = PAGINA.p2.vidro, q = quadro($('.otica .foto', this.el), { foto, visual: { filme }, foco: PAGINA.p2.vidro.foco }), d = $('.discos', this.el); d.innerHTML = lista.map((v) => `<button class="disco" data-v="${v.id}"><i style="--cor:${v.cor}"></i>${v.nome}</button>`).join('');
    const por = (id) => { const v = lista.find((o) => o.id === id); escolher($$('.disco', d), (b) => b.dataset.v === id); q.mudar({ visual: { filme, vidro: id, ajuste: PAGINA.p2.vidro.ajuste } }); $('.efeito', this.el).textContent = v.efeito; q.canvas.setAttribute('aria-label', `${legendaFoto(foto, filme)}, vidro ${v.nome.toLowerCase()}`); }; $$('.disco', d).forEach((b) => (b.onclick = () => por(b.dataset.v))); por(PAGINA.p2.vidro.comeca);
  },
};

/* ================= 03 · Manual técnico ================= */
const P3 = {
  sel: PAGINA.p3.filme, foto: PAGINA.p3.fotos[0], marca: 'Todas', busca: '', ordem: ['num', 1], tudo: false, giro: 0,
  montar() {
    this.el = $('#p3'); this.lente = quadro($('.anel .foto', this.el), { foto: this.foto, visual: {}, urgente: true, teto: 800 }); this.amostra = quadro($('.amostra .foto', this.el), { foto: this.foto, visual: {}, urgente: true, teto: 900 });
    this.anel(); this.filtros(); this.maquete(); this.reguas(); this.saida();
    $('.trocas', this.el).innerHTML = PAGINA.p3.fotos.map((f) => `<button data-foto="${f}" aria-label="${FOTOS[f].desc}"><span class="foto"><canvas></canvas></span></button>`).join(''); $$('.trocas button', this.el).forEach((b) => { quadro(b, { foto: b.dataset.foto, cru: true, teto: 140 }); b.onclick = () => { this.foto = b.dataset.foto; this.mostrar(); }; });
    $('.mais', this.el).onclick = () => { this.tudo = !this.tudo; this.linhas(); if (!this.tudo) irPara('#m1'); };
    const tema = $('.tema', this.el); tema.onclick = () => { const c = this.el.classList.toggle('claro'); tema.setAttribute('aria-pressed', c); $('span', tema).textContent = c ? 'Papel escuro' : 'Papel claro'; $$('.lombada, .folhas', this.el); this.mostrar(); };
    this.escolher(this.sel);
  },
  escolher(id) { const i = FILME[id].i, passo = 360 / FILMES.length, alvo = -i * passo; this.sel = id; this.giro = alvo + 360 * Math.round((this.giro - alvo) / 360); this.girar(this.giro); this.mostrar(); },
  girar(g) { $('.gira', this.el).style.transform = `rotate(${g}deg)`; },
  mostrar() {
    const f = FILME[this.sel], v = { filme: this.sel }, nome = nomeDe(this.sel), a = $('.anel', this.el); this.lente.mudar({ foto: this.foto, visual: v }); this.amostra.mudar({ foto: this.foto, visual: v });
    $$('.t', a).forEach((t, i) => t.classList.toggle('on', i === f.i)); a.setAttribute('aria-valuemax', FILMES.length); a.setAttribute('aria-valuenow', f.i + 1); a.setAttribute('aria-valuetext', nome);
    $('.leitura b', this.el).textContent = nome; $('.leitura .mono', this.el).textContent = `${String(f.i + 1).padStart(3, '0')}  ${f.k}`;
    $('.amostra h3', this.el).textContent = nome; $('.ficha3 > .mono', this.el).textContent = `${f.k}. ${f.y}.`; $('.uso', this.el).textContent = f.u; $('.amostra canvas', this.el).setAttribute('aria-label', legendaFoto(this.foto, this.sel));
    escolher($$('.trocas button', this.el), (b) => b.dataset.foto === this.foto); $$('tr[data-id]', this.el).forEach((r) => r.setAttribute('aria-selected', r.dataset.id === this.sel)); this.curva(f);
  },
  anel() {
    const a = $('.anel', this.el), n = FILMES.length, passo = 360 / n, marcas = {}; FILMES.forEach((f, i) => (marcas[f.b] ??= [i, 0])[1]++);
    const ini = new Set(Object.values(marcas).map((m) => m[0]));
    $('svg', a).innerHTML = `<circle class="fio" cx="300" cy="300" r="296"/><g class="gira"><circle class="forte" cx="300" cy="300" r="282"/>${FILMES.map((f, i) => `<line class="t" x1="300" x2="300" y1="26" y2="${ini.has(i) ? 48 : 37}" transform="rotate(${i * passo} 300 300)"/>`).join('')}${Object.entries(marcas).map(([m, [i, q]]) => `<text x="300" y="${m === 'Lomography' ? 86 : 70}" text-anchor="middle" transform="rotate(${(i + (q - 1) / 2) * passo} 300 300)">${(m === 'Lomography' ? 'Lomo' : m).toUpperCase()}</text>`).join('')}<circle class="fio" cx="300" cy="300" r="214"/></g><circle class="forte" cx="300" cy="300" r="176"/><circle class="fio" cx="300" cy="300" r="168"/><path class="marca" d="M300 22 292 4h16z"/>`;
    const ang = (e) => { const r = a.getBoundingClientRect(); return Math.atan2(e.clientY - r.top - r.height / 2, e.clientX - r.left - r.width / 2) * 180 / Math.PI; };
    a.onpointerdown = (e) => { if (e.button) return; a.setPointerCapture(e.pointerId); let ult = ang(e), g = this.giro, vai = e.pointerType === 'mouse'; const x0 = e.clientX, y0 = e.clientY; a.classList.add('puxando'); a.onpointermove = (m) => { if (!vai) { vai = Math.abs(m.clientX - x0) > 5 && Math.abs(m.clientX - x0) > Math.abs(m.clientY - y0); if (!vai) return; } const z = ang(m); g += ((z - ult + 540) % 360) - 180; ult = z; this.girar(g); const i = ((Math.round(-g / passo) % n) + n) % n; this.giro = g; if (FILMES[i].id !== this.sel) { this.sel = FILMES[i].id; this.mostrar(); } }; };
    a.onpointerup = a.onpointercancel = () => { if (!a.onpointermove) return; a.onpointermove = null; a.classList.remove('puxando'); this.escolher(this.sel); };
    const anda = (d) => this.escolher(FILMES[(FILME[this.sel].i + d + n) % n].id); a.onkeydown = (e) => { const d = { ArrowRight: 1, ArrowUp: 1, ArrowLeft: -1, ArrowDown: -1, PageUp: 10, PageDown: -10 }[e.key]; if (d) { e.preventDefault(); anda(d); } }; $('.objetiva .antes', this.el).onclick = () => anda(-1); $('.objetiva .depois', this.el).onclick = () => anda(1);
  },
  COLUNAS: [['num', 'Nº', '', (f) => f.i], ['nome', 'Filme', '', (f) => nomeDe(f.id)], ['tipo', 'Tipo', 'some', (f) => f.k], ['con', 'Contraste', 'num some', (f) => f.st[1]], ['sat', 'Saturação', 'num some', (f) => (f.m ? -1 : f.st[2])], ['grao', 'Grão', 'num', (f) => f.g[0]], ['hal', 'Halação', 'num some', (f) => f.g[2]], ['carta', 'Carta de cores', '', null]],
  filtros() {
    const conta = {}; FILMES.forEach((f) => (conta[f.b] = (conta[f.b] || 0) + 1)); const el = $('.filtros', this.el);
    el.innerHTML = [['Todas', FILMES.length], ...Object.entries(conta), ['Preto e branco', FILMES.filter((f) => f.m).length]].map(([m, n]) => `<button data-m="${m}" aria-pressed="${m === this.marca}">${m}<span class="n">${n}</span></button>`).join('') + `<input type="search" placeholder="Buscar filme" aria-label="Buscar filme"><span class="mono total" aria-live="polite"></span>`;
    $$('button', el).forEach((b, _, t) => (b.onclick = () => { this.marca = b.dataset.m; escolher(t, (o) => o === b); this.linhas(); })); $('input', el).oninput = (e) => { this.busca = e.target.value; this.linhas(); };
    $('thead', this.el).innerHTML = `<tr>${this.COLUNAS.map(([k, n, c, v]) => (v ? `<th scope="col" class="${c}" data-k="${k}"><button>${n}</button></th>` : `<th scope="col" class="${c}"><button tabindex="-1" style="cursor:default">${n}</button></th>`)).join('')}</tr>`;
    $$('th[data-k]', this.el).forEach((h) => ($('button', h).onclick = () => { const k = h.dataset.k; this.ordem = this.ordem[0] === k ? [k, -this.ordem[1]] : [k, ['con', 'sat', 'grao', 'hal'].includes(k) ? -1 : 1]; this.linhas(); }));
    $('tbody', this.el).onclick = (e) => { const r = e.target.closest('tr[data-id]'); if (r) this.escolher(r.dataset.id); }; this.linhas();
  },
  carta(f) { if (!f.carta) { const c = [[.86, .66, .55], [.76, .20, .16], [.90, .52, .14], [.93, .80, .24], [.30, .52, .22], [.38, .62, .84], [.16, .24, .55], [.5, .5, .5]].map((p) => `rgb(${corDoFilme(f.id, ...p).map(Math.round)})`); f.carta = `linear-gradient(90deg, ${c.map((k, i) => `${k} ${i * 12.5}% ${(i + 1) * 12.5}%`).join(', ')})`; } return f.carta; },
  linhas() {
    const sem = (s) => s.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase(), b = sem(this.busca.trim()), [k, d] = this.ordem, v = this.COLUNAS.find((c) => c[0] === k)[3];
    let r = FILMES.filter((f) => (this.marca === 'Todas' || (this.marca === 'Preto e branco' ? f.m : f.b === this.marca)) && (!b || sem(nomeDe(f.id) + ' ' + f.k).includes(b))); r.sort((x, y) => { const p = v(x), q = v(y); return (typeof p === 'string' ? p.localeCompare(q, 'pt') : p - q) * d || x.i - y.i; });
    const todas = r.length, corta = !this.tudo && todas > 16; if (corta) r = r.slice(0, 14);
    $('tbody', this.el).innerHTML = r.map((f) => `<tr data-id="${f.id}" aria-selected="${f.id === this.sel}"><td class="mono">${String(f.i + 1).padStart(3, '0')}</td><td><button class="nome">${nomeDe(f.id)}</button></td><td class="tipo some">${f.k}</td><td class="num some">${sinal(pct(f.st[1])) || '0'}</td><td class="num some">${f.m ? '<span class="mono0">p&amp;b</span>' : pct(f.st[2])}</td><td class="num">${Math.round(f.g[0])}</td><td class="num some">${Math.round(f.g[2])}</td><td><i class="carta" style="background:${this.carta(f)}"></i></td></tr>`).join('') || `<tr><td colspan="8">Nenhum filme com esse nome. <button class="nome limpa" style="text-decoration:underline">Limpar a busca</button></td></tr>`;
    const l = $('.limpa', this.el); if (l) l.onclick = () => { this.busca = $('.filtros input', this.el).value = ''; $('.filtros button', this.el).click(); };
    $$('th[data-k]', this.el).forEach((h) => (h.dataset.k === k ? h.setAttribute('aria-sort', d > 0 ? 'ascending' : 'descending') : h.removeAttribute('aria-sort'))); $('.total', this.el).textContent = `${todas} de ${FILMES.length}`; const m = $('.mais', this.el); m.hidden = !corta && !(this.tudo && todas > 16); m.textContent = this.tudo ? 'Recolher a tabela' : `Ver as ${todas} linhas`;
  },
  curva(f) {
    const el = $('.curva', this.el), W = 320, H = 200, L = 34, B = 26, T = 30, x = (v) => L + v * (W - L - 6), y = (v) => H - B - (v / 255) * (H - B - T), canais = f.m ? [['', '--text', f.c[1]]] : [['R', '--r', f.c[0]], ['G', '--g', f.c[1]], ['B', '--b', f.c[2]]];
    el.innerHTML = `<svg viewBox="0 0 ${W} ${H}" role="img" aria-label="Curva do filme: quanto de luz sai na cópia para cada quantidade de luz na cena">${[0, .5, 1].map((v) => `<line class="eixo" x1="${L}" x2="${W - 6}" y1="${y(v * 255)}" y2="${y(v * 255)}"/><text x="${L - 7}" y="${y(v * 255) + 4}" text-anchor="end">${v * 100}</text>`).join('')}<path class="ref" d="M${x(0)} ${y(0)}L${x(1)} ${y(255)}"/>${canais.map(([, c, p]) => `<path style="stroke:var(${c})" d="M${p.map((v, i) => `${x(i / 16).toFixed(1)} ${y(v).toFixed(1)}`).join('L')}"/>`).join('')}<text x="${L}" y="${H - 6}">sombra</text><text x="${W - 6}" y="${H - 6}" text-anchor="end">luz na cena</text><line class="mira" y1="${T}" y2="${H - B}" hidden/></svg><output></output>`;
    const sv = $('svg', el), o = $('output', el), mira = $('.mira', el), chave = (vs) => canais.map(([n, c], i) => `<span style="white-space:nowrap"><i style="display:inline-block;width:12px;height:2px;background:var(${c});vertical-align:4px;margin-right:6px"></i>${n}${vs ? (n ? ' ' : '') + vs[i] : f.m ? 'luz na cópia' : ''}</span>`).join('&ensp;'); o.innerHTML = chave();
    sv.onpointermove = (e) => { const r = sv.getBoundingClientRect(), v = limita(((e.clientX - r.left) / r.width * W - L) / (W - L - 6), 0, 1), i = Math.min(15, Math.floor(v * 16)), k = v * 16 - i; mira.removeAttribute('hidden'); mira.style.display = ''; mira.setAttribute('x1', x(v)); mira.setAttribute('x2', x(v)); o.innerHTML = `${pct(v)} → ` + chave(canais.map(([, , p]) => Math.round((p[i] + (p[i + 1] - p[i]) * k) / 2.55))); }; sv.onpointerleave = () => { mira.style.display = 'none'; o.innerHTML = chave(); }; mira.style.display = 'none';
  },
  maquete() {
    const m = PAGINA.p3.maquete, t = $('.tela', this.el), est = { filme: m.filmes[1], ajuste: {}, doca: 'Filmes', aba: 'exposicao' };
    t.innerHTML = `<div class="cima">${icone('Back')}<div><span class="micro"></span><span class="mono">EDITANDO</span></div>${icone('Undo')}${icone('Redo')}<span class="exp">EXPORTAR</span></div><div class="imagem"><div class="foto" data-teste="Teste 3D · trocar por foto real"><canvas role="img" aria-label="${FOTOS[m.foto].desc} no editor"></canvas></div></div><div class="baixo"><div class="conteudo"></div><div class="doca" role="tablist" aria-label="Abas do editor">${m.doca.map(([i, n]) => `<button role="tab" data-n="${n}">${icone(i)}${n}</button>`).join('')}</div></div>`;
    const q = quadro($('.imagem .foto', t), { foto: m.foto, visual: {}, foco: m.foco, teto: 700, urgente: true }), c = $('.conteudo', t), pinta = (vivo) => { q.rapido = vivo; q.mudar({ visual: { filme: est.filme, ajuste: { ...est.ajuste } } }); $('.cima .micro', t).textContent = nomeDe(est.filme); };
    const abre = () => {
      escolher($$('.doca button', t), (b) => b.dataset.n === est.doca, 'aria-selected'); $$('canvas', c).forEach((k) => k._quadro?.soltar());
      if (est.doca === 'Filmes') { c.innerHTML = `<div class="abinhas"><button aria-selected="true" tabindex="-1">Para você</button><button tabindex="-1">Câmeras</button><button tabindex="-1">Favoritos</button></div><div class="fitinha">${m.filmes.map((f) => `<button data-f="${f}"><span class="foto"><canvas></canvas></span>${FILME[f].n}</button>`).join('')}</div>`; const bs = $$('.fitinha button', c), marca = () => escolher(bs, (b) => b.dataset.f === est.filme); bs.forEach((b) => { quadro(b, { foto: m.foto, visual: { filme: b.dataset.f }, foco: m.foco, teto: 180 }); b.onclick = () => { est.filme = b.dataset.f; marca(); pinta(); }; }); marca(); }
      else if (est.doca === 'Ajustes' || est.doca === 'Textura') { const ks = est.doca === 'Ajustes' ? ['exposicao', 'contraste', 'temperatura'] : ['grao', 'halacao', 'vinheta']; if (!ks.includes(est.aba)) est.aba = ks[0]; c.innerHTML = `<div class="abinhas" role="tablist">${ks.map((k) => `<button role="tab" data-k="${k}">${REGUAS.find((r) => r[0] === k)[1]}</button>`).join('')}</div><div class="regua"></div>`; const bs = $$('.abinhas button', c), r = new Regua($('.regua', c), { nome: '', valor: 0, aoMudar: (v, vivo) => { est.ajuste[est.aba] = v / 100; pinta(vivo); }, aoSoltar: () => pinta(false) }), aba = (k) => { est.aba = k; escolher(bs, (b) => b.dataset.k === k, 'aria-selected'); const [, nome, min] = REGUAS.find((o) => o[0] === k), p = pct(completo({ filme: est.filme })[k]); r.trocar({ nome, min, padrao: p, valor: k in est.ajuste ? pct(est.ajuste[k]) : p }); }; bs.forEach((b) => (b.onclick = () => aba(b.dataset.k))); aba(est.aba); }
      else c.innerHTML = `<div class="lista">${m.listas[est.doca].map((s) => `<span>${s}</span>`).join('')}</div>`;
    };
    $$('.doca button', t).forEach((b) => (b.onclick = () => { est.doca = b.dataset.n; abre(); })); abre(); pinta();
    const ap = $('.aparelho', this.el); m.chamadas.forEach(([x, y], i) => ap.insertAdjacentHTML('beforeend', `<span class="chamada" style="left:${x}%;top:${y}%" aria-hidden="true">${i + 1}</span>`)); const ch = $$('.chamada', ap);
    $('.legendas', this.el).innerHTML = m.legendas.map(([n, d], i) => `<li><span class="mono">${i + 1}</span><b>${n}</b><p>${d}</p></li>`).join(''); $$('.legendas li', this.el).forEach((l, i) => { l.onpointerenter = () => ch[i].classList.add('on'); l.onpointerleave = () => ch[i].classList.remove('on'); });
  },
  reguas() {
    const m = [...'Exposição,Contraste,Realces,Sombras,Temperatura,Matiz,Saturação,Vibração,Claridade,Nitidez'.split(',').map((n) => [n, -100, 0]), ['Desbotado', 0, 0], ['Intensidade do filme', 0, 100], ['Grão', 0, null], ['Tamanho do grão', 0, null], ['Halação', 0, null], ['Brilho difuso', 0, null], ...'Vinheta,Vazamento de luz,Aberração,Poeira e riscos,Filme vencido,Bordas queimadas,Papel,VHS'.split(',').map((n) => [n, 0, 0])];
    $('.faixa3', this.el).innerHTML = m.map(([n, a, p]) => { const X = (v) => 8 + ((v + 100) / 200) * 284, tr = []; for (let v = a; v <= 100; v += 10) tr.push(`<line x1="${X(v)}" x2="${X(v)}" y1="${v % 50 ? 6 : 2}" y2="11" stroke="var(--secondary)" opacity="${v % 50 ? .5 : 1}"/>`); return `<li><span>${n}</span><svg viewBox="0 0 300 26" role="img" aria-label="de ${a} a 100, ${p === null ? 'começa no valor do filme' : `começa em ${p}`}"><line x1="${X(a)}" x2="${X(100)}" y1="11" y2="11" stroke="var(--strong)"/>${tr.join('')}${p === null ? '' : `<circle cx="${X(p)}" cy="11" r="2.6" fill="var(--accent)"/>`}<text x="${X(a)}" y="24" text-anchor="middle">${a === 0 ? 0 : '−100'}</text><text x="${X(100)}" y="24" text-anchor="middle">100</text>${p === null ? `<text x="${X(50)}" y="24" text-anchor="middle">valor do filme</text>` : ''}</svg></li>`; }).join('');
  },
  saida() { const e = 560 / 8192, r = (w, n, dy) => `<rect x="0" y="${373.3 - w * e / 1.5}" width="${w * e}" height="${w * e / 1.5}"/><text x="${w * e + 10}" y="${373.3 - w * e / 1.5 + dy}">${n}</text>`; $('.desenho', this.el).innerHTML = `<svg viewBox="-1 -1 562 402" role="img" aria-label="Três retângulos em escala: 8192, 2048 e 1280 pixels no lado maior"><rect width="560" height="373.3"/><text x="14" y="26">Original, até 8192 px</text>${r(2048, '', 12)}<path d="M140 296h9" stroke="var(--secondary)"/><text x="156" y="300">2K, 2048 px</text>${r(1280, '', 14)}<path d="M87.5 344h62" stroke="var(--secondary)"/><text x="156" y="348">Web, 1280 px</text><text x="0" y="396" style="fill:var(--secondary)">proporção 3:2</text></svg>`; },
  rolar(y) { const ids = ['m0', 'm1', 'm2', 'm3', 'm4'], topo = palco.getBoundingClientRect().top; let at = 'm0'; for (const i of ids) if ($('#' + i).getBoundingClientRect().top - topo < palco.clientHeight * .4) at = i; if (y + palco.clientHeight > palco.scrollHeight - 4) at = 'm4'; if (at !== this.at) { this.at = at; $$('.lombada a', this.el).forEach((a) => { if (a.hash !== '#' + at) return a.removeAttribute('aria-current'); a.setAttribute('aria-current', 'true'); a.parentNode.scrollTo({ left: a.offsetLeft - 60, behavior: 'smooth' }); }); } },
};

/* ================= Canvas: abas, largura, gaveta ================= */
const PROPOSTAS = { 1: P1, 2: P2, 3: P3 }, rolagem = {}, montadas = new Set(); let ativa = 0, avisoT;
function avisar(t) { const a = $('.aviso'); const y = palco.scrollTop + palco.clientHeight; a.style.top = `${y - 84}px`; a.style.bottom = 'auto'; a.textContent = t; a.classList.add('on'); clearTimeout(avisoT); avisoT = setTimeout(() => a.classList.remove('on'), 2600); }
function irPara(s) { const a = $(s), topo = s.startsWith('#m') && palco.clientWidth < 1000 ? 48 : 0; palco.scrollTo({ top: palco.scrollTop + a.getBoundingClientRect().top - palco.getBoundingClientRect().top - topo, behavior: parado.matches ? 'auto' : 'smooth' }); }
function mostrarProposta(n) {
  if (n === ativa) return; if (ativa) { rolagem[ativa] = palco.scrollTop; if (ativa === 1) P1.fechar(); if (ativa === 2) P2.fecharTira(); }
  ativa = n; for (const k of [1, 2, 3]) { $('#p' + k).hidden = k !== n; const t = $('#aba' + k); t.setAttribute('aria-selected', k === n); t.tabIndex = k === n ? 0 : -1; }
  if (!montadas.has(n)) { montadas.add(n); PROPOSTAS[n].montar(); } palco.scrollTop = rolagem[n] || 0; $('.aviso').classList.remove('on'); aoRolar(); gaveta(); try { history.replaceState(null, '', '#0' + n); } catch {}
}
function aoRolar() { PROPOSTAS[ativa]?.rolar?.(palco.scrollTop); }
function gaveta() {
  const s = PAGINA.sobre[ativa], g = $('#gaveta'); g.innerHTML = `<div class="topo"><h2>${s.nome}</h2><button class="fechar" aria-label="Fechar">${icone('Close')}</button></div><dl><dt>Ideia central</dt><dd>${s.ideia}</dd><dt>Para quem</dt><dd>${s.publico}</dd><dt>Ponto forte</dt><dd>${s.forte}</dd><dt>Título e texto</dt><dd>“${s.titulo}”<br>${s.texto}</dd><dt>Fotos reais a produzir</dt><dd><ul>${s.fotos.map(([f, t]) => `<li><img src="${FOTOS[f].src}" alt="">${t}</li>`).join('')}</ul></dd></dl><button class="botao curto marcar" aria-pressed="${document.body.classList.contains('marcadas')}"></button><p class="nota">Todas as fotos desta prévia são cenas de teste feitas em 3D. Nenhuma saiu de uma câmera.</p>`;
  const m = $('.marcar', g), rot = () => (m.textContent = document.body.classList.contains('marcadas') ? 'Esconder as etiquetas' : 'Etiquetar as fotos de teste'); rot(); m.onclick = () => { m.setAttribute('aria-pressed', document.body.classList.toggle('marcadas')); rot(); }; $('.fechar', g).onclick = () => abrirGaveta(false);
}
function abrirGaveta(v) { const b = $('.barra .sobre'); $('#gaveta').classList.toggle('aberta', v); b.setAttribute('aria-expanded', v); if (v) $('#gaveta .fechar').focus({ preventScroll: true }); else b.focus({ preventScroll: true }); }

(async () => {
  $$('.rodape').forEach((r) => (r.innerHTML = PAGINA.rodape));
  palco.addEventListener('scroll', aoRolar, { passive: true }); new ResizeObserver(aoRolar).observe(palco);
  document.addEventListener('click', (e) => { const f = e.target.closest('[data-falta]'); if (f) { e.preventDefault(); avisar(`Aqui entra ${f.dataset.falta}.`); return; } const a = e.target.closest('a[data-ir]'); if (a) { e.preventDefault(); irPara(a.hash); } });
  const abas = $$('.abas button'); abas.forEach((b) => (b.onclick = () => mostrarProposta(+b.dataset.p))); $('.abas').onkeydown = (e) => { const d = { ArrowRight: 1, ArrowLeft: -1 }[e.key]; if (d) { const n = ((ativa - 1 + d + 3) % 3) + 1; mostrarProposta(n); $('#aba' + n).focus(); } };
  $$('.largura button').forEach((b, _, t) => (b.onclick = () => { escolher(t, (o) => o === b); const p = palco.scrollTop / Math.max(1, palco.scrollHeight - palco.clientHeight); $('.mesa').classList.toggle('celular', b.dataset.largura === 'mobile'); palco.scrollTop = p * (palco.scrollHeight - palco.clientHeight); }));
  $('.barra .sobre').onclick = () => abrirGaveta(!$('#gaveta').classList.contains('aberta')); $('#gaveta').onkeydown = (e) => { if (e.key === 'Escape') abrirGaveta(false); };
  await abrirCubos(); mostrarProposta(+(location.hash.match(/^#0?([123])$/) || [])[1] || 1);
})();
