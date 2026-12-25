#!/usr/bin/env python3
"""Junta tudo em ../index.html e faz ../privacidade.html a partir do PRIVACIDADE.md. Só precisa do Python 3. Uso: python3 montar.py
Para trocar uma foto, troque o arquivo em fotos/ pelo seu, com o mesmo nome."""
import base64, html as h, json, pathlib, re
A = pathlib.Path(__file__).parent
ler = lambda n: (A / n).read_text('utf8')
uri = lambda p, t: f'data:{t};base64,' + base64.b64encode(p.read_bytes()).decode()
img = {p.stem: uri(p, 'image/webp') for p in sorted((A / 'fotos').glob('*.webp'))}
img['cubos'] = uri(A / 'dados/cubos.webp', 'image/webp')
fontes = ''.join(f"@font-face{{font-family:'{n}';src:url({uri(A / 'dados' / a, 'font/woff2')}) format('woff2');font-weight:{p};{x}font-display:swap}}" for n, a, p, x in [('Anybody', 'anybody.woff2', '100 900', 'font-stretch:50% 150%;'), ('Instrument Sans', 'instrument.woff2', '400 700', '')])
campos = [{k: f[k] for k in ('id', 'b', 'n', 'g')} for f in json.loads(ler('dados/filmes.json'))]
j = lambda o: json.dumps(o, ensure_ascii=False, separators=(',', ':'))
html = f'''<!DOCTYPE html>
<html lang="pt-BR">
<head>
<meta charset="utf-8">
<title>Haluvox em movimento</title>
<meta name="claude:search" content="Site animado em 3D do Haluvox, editor de fotos com filmes analógicos para Android. A página começa em negativo e o dedo revela a cor como líquido. Uma água-viva nada, vira grão, atravessa tiras de filme, um globo com 105 filmes que mudam a cor do site inteiro, o celular em camadas e o quarto escuro.">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="theme-color" content="#ff8a2b">
<style>{fontes}
{ler('estilo.css')}</style>
</head>
<body data-ato="0">
{ler('pagina.html').replace('{{CREDITOS}}', ler('dados/creditos.txt').strip())}
<script>{ler('three.min.js')}</script>
<script>const IMG={j(img)};
const LETRAS={ler('dados/letras.json')};
const FILMES={j(campos)};
{ler('base.js')}
{ler('cenas.js')}
{ler('roteiro.js')}</script>
</body>
</html>
'''
(A / '../index.html').resolve().write_text(html, 'utf8'); print((A / '../index.html').resolve(), round(len(html.encode()) / 1e6, 1), 'MB')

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
            s += '<table><thead><tr>' + ''.join(f'<th scope="col">{k}</th>' for k in c[0]) + '</tr></thead><tbody>' + ''.join('<tr>' + ''.join(f'<td>{k}</td>' for k in x) + '</tr>' for x in c[2:]) + '</tbody></table>'
        else: s += f'<p>{texto(b)}</p>'
    return s
inicio, *partes = (A / '../../../PRIVACIDADE.md').resolve().read_text('utf8').split('\n## ')
titulo, abre = inicio.lstrip('# ').split('\n', 1)
partes = ''.join(f'<section><h2>{texto(t)}</h2><div>{blocos(c)}</div></section>\n' for t, c in (p.split('\n', 1) for p in partes))
pagina = f"""<!DOCTYPE html>
<html lang="pt-BR">
<head>
<meta charset="utf-8">
<title>Privacidade do Haluvox</title>
<meta name="claude:search" content="Política de privacidade do Haluvox, editor de fotos para Android: o que fica no celular, quando usa a internet, permissões, cópias de segurança e contato. Página clara com uma água-viva em negativo que ganha cor ao toque.">
<meta name="description" content="O que o Haluvox guarda, quando usa a internet e para que serve cada permissão.">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="theme-color" content="#ff8a2b">
<style>{fontes}
{ler('privacidade.css')}</style>
</head>
<body>
<header><a href="index.html">Haluvox</a><img src="{uri(A / 'dados/agua-p.webp', 'image/webp')}" alt=""><h1>{texto(titulo)}</h1></header>
<main><div class="abre">{blocos(abre)}</div>
{partes}</main>
<footer><a href="index.html">Voltar ao site</a><a href="https://github.com/littlerogger/haluvox">GitHub</a></footer>
<script>{{ const t = document.querySelector('header'); t.addEventListener('click', (e) => {{ if (!e.target.closest('a')) t.classList.toggle('revelada'); }}); }}</script>
</body>
</html>
"""
(A / '../privacidade.html').resolve().write_text(pagina, 'utf8'); print((A / '../privacidade.html').resolve(), round(len(pagina.encode()) / 1e3), 'KB')
