"""Junta estrago.py e treinar.py no caderno do Colab. Rode depois de mudar qualquer um dos dois: python3 treino/montar_caderno.py"""
import json
import pathlib

AQUI = pathlib.Path(__file__).parent
celulas = []


def texto(t):
    celulas.append(dict(cell_type='markdown', metadata={}, source=t.strip('\n')))


def codigo(t, titulo=None):
    fonte = t.strip('\n')
    if titulo:
        fonte = f'#@title {titulo}\n' + fonte
    celulas.append(dict(cell_type='code', metadata=dict(cellView='form') if titulo else {}, execution_count=None, outputs=[], source=fonte))


texto('''
# Haluvox: a IA que restaura fotos antigas

**O que fazer:** no menu, toque em **Ambiente de execução** e depois em **Executar tudo**. Só isso.

- O Colab avisa que o caderno não foi feito pelo Google. Toque em **Executar assim mesmo**.
- Ele pede para usar o seu Google Drive. É para guardar o treino: se a conexão cair, rode tudo de novo e ele **continua de onde parou**.
- Leva cerca de **1 hora e 20 minutos**. Deixe esta página aberta.
- **Já treinou antes?** Ele aproveita o que está no seu Drive e treina só os minutos que faltam até o número escolhido abaixo.
- No fim ele baixa o arquivo **haluvox-restaurar.zip**. É esse arquivo que vai para o app. Uma cópia fica no Drive, na pasta **Haluvox**.

A IA aprende com fotos boas estragadas de propósito: riscos, dobras, mofo, bordas roídas, pedaços soltos e cor desbotada. Ela só marca o estrago e corrige a cor. Não redesenha a foto, então não inventa rosto.
''')

codigo('''
#@markdown Quantos minutos treinar, contando os que já foram feitos. Do zero, uma hora já dá um bom resultado.
MINUTOS = 120 #@param {type:"slider", min:10, max:240, step:10}
#@markdown Quantas fotos usar no treino.
FOTOS = 6000 #@param {type:"slider", min:1000, max:12000, step:1000}

import subprocess, torch
if not torch.cuda.is_available():
    raise SystemExit('Falta a placa de vídeo. No menu: Ambiente de execução > Alterar o tipo de ambiente de execução > escolha L4 ou T4 > Salvar. Depois, Executar tudo de novo.')
print('Placa de vídeo:', torch.cuda.get_device_name(0))
subprocess.run('pip install -q timm==1.0.32', shell=True, check=True)
''', '1. Preparar')

codigo('''
import os
SAIDA = '/content/haluvox'
try:
    from google.colab import drive
    drive.mount('/content/drive')
    SAIDA = '/content/drive/MyDrive/Haluvox/restaurar'
except Exception as e:
    print('Sem o Drive: o treino funciona, mas recomeça do zero se a conexão cair.', e)
os.makedirs(SAIDA, exist_ok=True)
print('Guardando em', SAIDA)
''', '2. Onde guardar')

for nome in ('estrago.py', 'treinar.py'):
    codigo(f'%%writefile {nome}\n' + (AQUI / nome).read_text())

codigo('''
# Open Images, do Google: fotos de pessoas do mundo todo, com licença Creative Commons Atribuição (CC BY 2.0).
import concurrent.futures, csv, io, os, urllib.request
os.makedirs('fotos', exist_ok=True)
lista = urllib.request.urlopen('https://storage.googleapis.com/openimages/2018_04/validation/validation-images-with-rotation.csv').read().decode('utf-8', 'ignore')
lista = [r for r in csv.DictReader(io.StringIO(lista)) if r['License'] == 'https://creativecommons.org/licenses/by/2.0/'][:FOTOS]

def traz(r):
    destino = f"fotos/{r['ImageID']}.jpg"
    if os.path.exists(destino): return True
    for _ in range(3):
        try:
            dados = urllib.request.urlopen(f"https://open-images-dataset.s3.amazonaws.com/validation/{r['ImageID']}.jpg", timeout=30).read()
            open(destino, 'wb').write(dados)
            return True
        except Exception: pass
    return False

with concurrent.futures.ThreadPoolExecutor(32) as fila: vieram = sum(fila.map(traz, lista))
print(vieram, 'fotos prontas')
assert vieram > FOTOS * 0.8, 'Vieram poucas fotos. Rode esta parte de novo.'
''', '3. Baixar fotos livres')

codigo('''
import glob, cv2, numpy as np
from IPython.display import Image, display
from estrago import estraga
linhas = []
for n, f in enumerate(sorted(glob.glob('fotos/*.jpg'))[:8]):
    i = cv2.imread(f)[..., ::-1].astype(np.float32) / 255
    z = 384 / min(i.shape[:2]); i = cv2.resize(i, None, fx=z, fy=z)[:384, :384]
    velha, limpa, onde = estraga(np.random.default_rng(n + 3), i)
    marca = velha.copy(); marca[..., 0] = np.maximum(marca[..., 0], onde); marca[..., 1:] *= 1 - onde[..., None]
    linhas.append(np.hstack([velha, marca]))
cv2.imwrite('exemplos.jpg', (np.vstack([np.hstack(linhas[k:k + 4]) for k in (0, 4)])[..., ::-1] * 255).astype(np.uint8))
print('Fotos boas envelhecidas de propósito. Em vermelho, o que a IA tem de achar:')
display(Image('exemplos.jpg', width=1100))
''', '4. Ver o que ela vai estudar')

codigo('''
from treinar import *
modelo, historia = treina('fotos', SAIDA, MINUTOS)
''', '5. Treinar (a parte demorada)')

codigo('''
import json, time, urllib.parse
velhas = VELHAS_AQUI
def baixa(nome):
    q = urllib.parse.urlencode(dict(action='query', format='json', titles=nome, prop='imageinfo', iiprop='url', iiurlwidth=1280, maxlag=5))
    cabeca = {'User-Agent': 'photo-restoration-research/1.0 (non-commercial test)'}
    for _ in range(4):
        try:
            p = json.load(urllib.request.urlopen(urllib.request.Request('https://commons.wikimedia.org/w/api.php?' + q, headers=cabeca), timeout=20))
            u = next(iter(p['query']['pages'].values()))['imageinfo'][0]['thumburl']
            d = urllib.request.urlopen(urllib.request.Request(u, headers=cabeca), timeout=30).read()
            return cv2.imdecode(np.frombuffer(d, np.uint8), cv2.IMREAD_COLOR)[..., ::-1]
        except Exception: time.sleep(6)

quadros = []
for nome in velhas:
    foto = baixa(nome); time.sleep(1)
    if foto is None: continue
    foto, mapa, pronta = restaura(modelo, np.ascontiguousarray(foto))
    marca = foto.astype(np.float32); m = mapa[..., None]; marca = marca * (1 - m) + np.array([255, 40, 20], np.float32) * m
    q = np.hstack([foto, marca.astype(np.uint8), pronta]); quadros.append(cv2.resize(q, (1500, round(1500 * q.shape[0] / q.shape[1])), interpolation=cv2.INTER_AREA))
if quadros:
    cv2.imwrite(SAIDA + '/relatorio.jpg', np.vstack(quadros)[..., ::-1], [cv2.IMWRITE_JPEG_QUALITY, 88])
    print('Fotos antigas de verdade, que ela nunca viu: como estão, o que ela marcou e como ficam.')
    print('No app o preenchimento é melhor que este: quem preenche lá é o apagador.')
    display(Image(SAIDA + '/relatorio.jpg', width=1100))
else: print('Não consegui baixar as fotos de prova agora. Não faz falta para o arquivo do app.')
''', '6. A prova: fotos antigas de verdade')

codigo('''
# A conversão para celular usa ferramentas próprias, separadas das do Colab para uma não estragar a outra.
torch.save(modelo.state_dict(), 'pesos.pt')
open('converte.py', 'w').write("""
import torch
from treinar import Restaurador, exporta
m = Restaurador(pronto=False); m.load_state_dict(torch.load('pesos.pt', map_location='cpu')); exporta(m, 'restaurar.tflite')
""")
passos = ['pip install -q uv', 'uv venv -q --clear conv --python 3.12',
          'uv pip install -q --python conv/bin/python torch==TORCH_AQUI torchvision --index-url https://download.pytorch.org/whl/cpu',
          'uv pip install -q --python conv/bin/python litert-torch==LITERT_AQUI timm==1.0.32 opencv-python-headless',
          'conv/bin/python converte.py']
for p in passos:
    r = subprocess.run(p, shell=True, capture_output=True, text=True)
    if r.returncode: raise SystemExit(f'Parou em: {p}\\n{r.stderr[-1500:]}')
print([l for l in r.stdout.splitlines() if 'restaurar.tflite' in l][-1])

import shutil, zipfile
zipado = SAIDA + '/haluvox-restaurar.zip'
with zipfile.ZipFile(zipado, 'w', zipfile.ZIP_DEFLATED) as z:
    z.write('restaurar.tflite')
    for f in ('numeros.json', 'relatorio.jpg'):
        if os.path.exists(f'{SAIDA}/{f}'): z.write(f'{SAIDA}/{f}', f)
print('Pronto! O arquivo do app é o haluvox-restaurar.zip. Ele também está no seu Drive, na pasta Haluvox/restaurar.')
try:
    from google.colab import files
    files.download(zipado)
except Exception as e: print('Baixe pelo Drive:', zipado, e)
''', '7. Preparar o arquivo do app')


def monta(velhas, torch_versao, litert_versao):
    for c in celulas:
        c['source'] = c['source'].replace('VELHAS_AQUI', json.dumps(velhas, ensure_ascii=False)).replace('TORCH_AQUI', torch_versao).replace('LITERT_AQUI', litert_versao)
        c['source'] = c['source'].splitlines(keepends=True)
    caderno = dict(nbformat=4, nbformat_minor=0, cells=celulas, metadata=dict(
        accelerator='GPU', colab=dict(name='Haluvox: restaurar fotos antigas', provenance=[], gpuType='L4', machine_shape='hm'),
        kernelspec=dict(name='python3', display_name='Python 3'), language_info=dict(name='python')))
    (AQUI / 'restaurar.ipynb').write_text(json.dumps(caderno, ensure_ascii=False, indent=1))
    print('restaurar.ipynb', len(celulas), 'partes')


if __name__ == '__main__':
    monta(json.loads((AQUI / 'velhas.json').read_text()), '2.16.0', '0.12.0')
