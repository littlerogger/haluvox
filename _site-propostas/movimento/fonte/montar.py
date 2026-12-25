#!/usr/bin/env python3
"""Junta tudo em ../index.html. Só precisa do Python 3. Uso: python3 montar.py
Para trocar uma foto, troque o arquivo em fotos/ pelo seu, com o mesmo nome."""
import base64, json, pathlib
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
