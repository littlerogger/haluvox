#!/usr/bin/env python3
"""Monta o site nas duas línguas: ../index.html e ../en.html, mais as páginas de privacidade feitas a partir do PRIVACIDADE.md e do PRIVACY.md.
Só precisa do Python 3. Uso: python3 montar.py
Os textos ficam em textos.json. Para trocar uma foto, troque o arquivo em fotos/ pelo seu, com o mesmo nome; o que estiver em fotos/en/ vale só para o inglês."""
import base64, html as h, json, pathlib, re
A = pathlib.Path(__file__).resolve().parent
SITE = 'https://haluvox.web.app/'
ler = lambda n: (A / n).read_text('utf8')
uri = lambda p, t: f'data:{t};base64,' + base64.b64encode(p.read_bytes()).decode()
fotos = lambda pasta: {p.stem: uri(p, 'image/webp') for p in sorted((A / pasta).glob('*.webp'))}
j = lambda o: json.dumps(o, ensure_ascii=False, separators=(',', ':'))
fontes = ''.join(f"@font-face{{font-family:'{n}';src:url({uri(A / 'dados' / a, 'font/woff2')}) format('woff2');font-weight:{p};{x}font-display:swap}}" for n, a, p, x in [('Anybody', 'anybody.woff2', '100 900', 'font-stretch:50% 150%;'), ('Instrument Sans', 'instrument.woff2', '400 700', '')])
campos = [{k: f[k] for k in ('id', 'b', 'n', 'g')} for f in json.loads(ler('dados/filmes.json'))]
textos = json.loads(ler('textos.json'))
# Quem não usa o navegador em português vai para o inglês; o "?pt" do botão PT desliga isso. Buscadores ficam na página que pediram.
desvio = "<script>if (!/[?&]pt\\b/.test(location.search) && !/^pt/i.test(navigator.language || 'pt') && !/bot|crawl|spider|preview/i.test(navigator.userAgent)) location.replace('en.html' + location.search + location.hash);</script>\n"

def grava(nome, t): (A.parent / nome).write_text(t, 'utf8'); print(nome, round(len(t.encode()) / 1e6, 2), 'MB')
def cabeca(t, pt, en, estilo, extra=''):
    um = lambda n: SITE + n.replace('index.html', '')
    eu = um(pt if t['codigo'] == 'pt-BR' else en)
    return f'''<!DOCTYPE html>
<html lang="{t['codigo']}">
<head>
<meta charset="utf-8">
{extra}<title>{t['titulo']}</title>
<meta name="description" content="{t['descricao']}">
<link rel="canonical" href="{eu}"><link rel="alternate" hreflang="pt" href="{um(pt)}"><link rel="alternate" hreflang="en" href="{um(en)}"><link rel="alternate" hreflang="x-default" href="{um(en)}">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="theme-color" content="#ff8a2b">
<style>{fontes}
{estilo}</style>
</head>
'''
def preenche(modelo, t):
    v = {**t, 'acende': t['js']['acende'], 'politica': t['politica']['arquivo'], 'creditos': t['creditos'].replace('{{CREDITOS}}', ler('dados/creditos.txt').strip())}
    return re.sub(r'\{\{(\w+)\}\}', lambda m: v[m[1]], modelo)

def pagina(lingua):
    t = textos[lingua]
    img = {**fotos('fotos'), **fotos(f'fotos/{lingua}'), 'cubos': uri(A / 'dados/cubos.webp', 'image/webp')}
    return cabeca(t, 'index.html', 'en.html', ler('estilo.css'), desvio if lingua == 'pt' else '') + f'''<body data-ato="0">
{preenche(ler('pagina.html'), t)}
<script>{ler('three.min.js')}</script>
<script>const IMG={j(img)};
const LETRAS={ler('dados/letras.json')};
const FILMES={j(campos)};
const T={j(t['js'])};
{ler('base.js')}
{ler('cenas.js')}
{ler('roteiro.js')}</script>
</body>
</html>
'''

def texto(t):
    t = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', h.escape(t, False))
    return re.sub(r'\[(.+?)\]\((.+?)\)', r'<a href="\2">\1</a>', t)
def blocos(t):
    s = ''
    for b in filter(None, re.split(r'\n\s*\n', t.strip())):
        l = b.split('\n')
        if b.startswith('- '): s += '<ul>' + ''.join(f'<li>{texto(x[2:])}</li>' for x in l) + '</ul>'
        elif b.startswith('|'):
            c = [[texto(k.strip()) for k in x.strip('|').split('|')] for x in l]
            s += '<table><thead><tr>' + ''.join(f'<th scope="col">{k}</th>' for k in c[0]) + '</tr></thead><tbody>' + ''.join('<tr>' + ''.join(f'<td data-r="{r}">{k}</td>' for r, k in zip(c[0], x)) + '</tr>' for x in c[2:]) + '</tbody></table>'
        else: s += f'<p>{texto(b)}</p>'
    return s
def privacidade(lingua):
    t = textos[lingua]; p = {**t, **t['politica']}
    inicio, *partes = (A.parents[2] / p['de']).read_text('utf8').split('\n## ')
    titulo, abre = inicio.lstrip('# ').split('\n', 1)
    partes = ''.join(f'<section><h2>{texto(a)}</h2><div>{blocos(c)}</div></section>\n' for a, c in (x.split('\n', 1) for x in partes))
    return cabeca(p, 'privacidade.html', 'privacy.html', ler('privacidade.css')) + f'''<body>
<header><a href="{p['site']}">Haluvox</a><img src="{uri(A / 'dados/agua-p.webp', 'image/webp')}" alt=""><h1>{texto(titulo)}</h1></header>
<main><div class="abre">{blocos(abre)}</div>
{partes}</main>
<footer><a href="{p['site']}">{p['voltar']}</a><a href="https://github.com/littlerogger/haluvox">GitHub</a><a href="{p['outra']}" hreflang="{p['outra_codigo']}" lang="{p['outra_codigo']}">{p['outra_nome']}</a></footer>
<script>{{ const t = document.querySelector('header'); t.addEventListener('click', (e) => {{ if (!e.target.closest('a')) t.classList.toggle('revelada'); }}); }}</script>
</body>
</html>
'''

for lingua, t in textos.items():
    grava(t['arquivo'], pagina(lingua)); grava(t['politica']['arquivo'], privacidade(lingua))
