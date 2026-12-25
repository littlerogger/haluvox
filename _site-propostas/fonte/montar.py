#!/usr/bin/env python3
"""Junta tudo em ../index.html. Só precisa do Python 3. Uso: python3 montar.py"""
import base64, json, pathlib, struct
A = pathlib.Path(__file__).parent
ler = lambda n: (A / n).read_text('utf8')
uri = lambda p, t: f'data:{t};base64,' + base64.b64encode((A / p).read_bytes()).decode()

DESCRICAO = json.loads(ler('fotos/fotos.json'))

def medida(p):
    b = p.read_bytes()
    if b[:3] == b'\xff\xd8\xff':  # JPEG
        i = 2
        while True:
            m, n = b[i + 1], struct.unpack('>H', b[i + 2:i + 4])[0]
            if m in (0xC0, 0xC1, 0xC2): h, w = struct.unpack('>HH', b[i + 5:i + 9]); return w, h
            i += 2 + n
    if b[12:16] == b'VP8 ': return struct.unpack('<HH', b[26:30])
    if b[12:16] == b'VP8L': n = struct.unpack('<I', b[21:25])[0]; return (n & 0x3FFF) + 1, (n >> 14 & 0x3FFF) + 1
    return int.from_bytes(b[24:27], 'little') + 1, int.from_bytes(b[27:30], 'little') + 1

fotos = {}
for nome, desc in DESCRICAO.items():
    p = next(q for q in (A / 'fotos').glob(nome + '.*'))
    w, h = medida(p)
    fotos[nome] = dict(src=uri(p.relative_to(A), 'image/jpeg' if p.suffix in ('.jpg', '.jpeg') else 'image/webp'), w=w, h=h, desc=desc)

icones = ''.join(f'<symbol id="i-{n}" viewBox="0 0 24 24"><path d="{d}"/></symbol>' for n, d in json.loads(ler('dados/icones.json')).items())
fontes = ''.join(f"@font-face{{font-family:'{n}';src:url({uri('dados/' + a, 'font/woff2')}) format('woff2');font-weight:{p};font-display:swap}}"
                 for n, a, p in [('Inter', 'inter.woff2', '100 900'), ('JetBrains Mono', 'jetbrains_mono.woff2', '100 800'), ('Reenie Beanie', 'reenie_beanie.woff2', '400')])
finos = json.loads(ler('dados/finos.json'))
dados = f"const FOTOS={json.dumps(fotos, ensure_ascii=False)};\nconst FILMES={ler('dados/filmes.json')};\nconst FINOS={json.dumps(finos)};\nconst CUBOS='{uri('dados/cubos.webp', 'image/webp')}';\nconst CUBOS_FINOS='{uri('dados/cubos_finos.webp', 'image/webp')}';"

html = f'''<!DOCTYPE html>
<html lang="pt-BR">
<head>
<meta charset="utf-8">
<title>Propostas do Haluvox</title>
<meta name="claude:search" content="Três propostas navegáveis para o site do Haluvox, editor de fotos com filmes analógicos para Android. Folha de contato com lupa, bancada interativa com antes e depois, e manual técnico com 105 filmes. As fotos são cenas de teste em 3D, à espera das fotos reais.">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="color-scheme" content="dark">
<style>{fontes}
{ler('estilo.css')}</style>
</head>
<body>
<svg width="0" height="0" style="position:absolute" aria-hidden="true">{icones}</svg>
<noscript><p style="padding:24px">Esta prévia precisa de JavaScript para revelar as fotos.</p></noscript>
{ler('corpo.html')}
<script>
{{
{dados}
{ler('conteudo.js')}
{ler('motor.js')}
{ler('paginas.js')}
}}
</script>
</body>
</html>
'''
saida = A.parent / 'index.html'
saida.write_text(html, 'utf8')
print(f'{saida}: {saida.stat().st_size / 1048576:.1f} MB')
