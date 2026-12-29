"""A IA que restaura: acha o estrago e desfaz o desbotado. Não redesenha nada, então não tem como inventar um rosto."""
import glob
import json
import math
import os
import time

import cv2
import numpy as np
import timm
import torch
import torch.nn as nn
import torch.nn.functional as F
from torch.utils.data import DataLoader, Dataset

from estrago import estraga

LADO = 512
FATIAS = 8  # a correção de cor muda conforme a claridade (fatias) e o lugar da foto (16 x 16 células)


# ---------- fotos

class Fotos(Dataset):
    """Cada foto boa vira uma foto velha diferente a cada vez. Metade é um pedaço de perto, metade é a foto inteira."""

    def __init__(self, arquivos, semente=None, lado=LADO):
        self.arquivos, self.semente, self.lado = arquivos, semente, lado

    def __len__(self):
        return len(self.arquivos)

    def __getitem__(self, i):
        rng = np.random.default_rng(None if self.semente is None else self.semente + i)
        img = cv2.imread(self.arquivos[i], cv2.IMREAD_COLOR)
        if img is None:
            return self[(i + 1) % len(self)]
        img = img[..., ::-1]
        h, w = img.shape[:2]
        perto = rng.random() < 0.65
        if perto:
            z = max(self.lado / min(h, w), rng.uniform(0.75, 1.5))
            img = cv2.resize(img, (max(self.lado, round(w * z)), max(self.lado, round(h * z))), interpolation=cv2.INTER_AREA if z < 1 else cv2.INTER_CUBIC)
            y, x = rng.integers(0, img.shape[0] - self.lado + 1), rng.integers(0, img.shape[1] - self.lado + 1)
            img = img[y:y + self.lado, x:x + self.lado]
        else:
            img = cv2.resize(img, (self.lado, self.lado), interpolation=cv2.INTER_AREA)
        if rng.random() < 0.5:
            img = img[:, ::-1]
        velha, limpa, onde = estraga(rng, np.ascontiguousarray(img).astype(np.float32) / 255)
        t = lambda a: torch.from_numpy(np.ascontiguousarray(a))
        return t(velha).permute(2, 0, 1), t(limpa).permute(2, 0, 1), t(onde)[None], torch.tensor(0.0 if perto else 1.0)


# ---------- modelo

def bloco(entra, sai, passo=1):
    return nn.Sequential(
        nn.Conv2d(entra, entra, 3, passo, 1, groups=entra, bias=False), nn.BatchNorm2d(entra), nn.ReLU6(True),
        nn.Conv2d(entra, sai, 1, bias=False), nn.BatchNorm2d(sai), nn.ReLU6(True),
    )


class Restaurador(nn.Module):
    """Entra a foto (RGB, 0 a 1, 512 x 512). Saem o mapa do estrago e a grade de correção de cor."""

    def __init__(self, pronto=True):
        super().__init__()
        self.olho = timm.create_model('efficientnet_lite0.ra_in1k', pretrained=pronto, features_only=True)
        c = self.olho.feature_info.channels()  # 16, 24, 40, 112, 320
        self.register_buffer('media', torch.tensor([0.485, 0.456, 0.406]).view(1, 3, 1, 1))
        self.register_buffer('desvio', torch.tensor([0.229, 0.224, 0.225]).view(1, 3, 1, 1))
        self.fino = nn.Sequential(nn.Conv2d(3, 16, 3, 1, 1, bias=False), nn.BatchNorm2d(16), nn.ReLU6(True), bloco(16, 16))
        larguras = [160, 96, 64, 40]
        self.sobe = nn.ModuleList()
        antes = c[4]
        for pula, sai in zip([c[3], c[2], c[1], c[0]], larguras):
            self.sobe.append(nn.Sequential(bloco(antes + pula, sai), bloco(sai, sai)))
            antes = sai
        self.fim = nn.Sequential(bloco(antes + 16, 32), bloco(32, 24), nn.Conv2d(24, 1, 1))
        self.cor1 = nn.Sequential(nn.Conv2d(c[4], 128, 1, bias=False), nn.BatchNorm2d(128), nn.ReLU6(True), bloco(128, 128))
        self.geral = nn.Sequential(nn.Conv2d(128, 128, 1), nn.ReLU6(True), nn.Conv2d(128, 128, 1))
        self.cor2 = nn.Sequential(nn.ReLU6(True), nn.Conv2d(128, 12 * FATIAS, 1))
        nn.init.zeros_(self.cor2[1].weight), nn.init.zeros_(self.cor2[1].bias)  # começa sem mudar nada
        nn.init.constant_(self.fim[-1].bias, -2.5)

    def forward(self, x):
        f = self.olho((x - self.media) / self.desvio)
        cor = self.cor1(f[4])
        grade = self.cor2(cor + self.geral(cor.mean((2, 3), keepdim=True)))
        y = f[4]
        for sobe, pula in zip(self.sobe, [f[3], f[2], f[1], f[0]]):
            y = sobe(torch.cat([F.interpolate(y, scale_factor=2.0, mode='nearest'), pula], 1))
        y = self.fim(torch.cat([F.interpolate(y, scale_factor=2.0, mode='nearest'), self.fino(x)], 1))
        return y, grade


class ParaCelular(nn.Module):
    def __init__(self, m):
        super().__init__()
        self.m = m

    def forward(self, x):
        y, grade = self.m(x)
        return torch.sigmoid(y), grade


def corrige(img, grade):
    """Aplica a grade: em cada ponto, uma conta de 3 x 4 escolhida pelo lugar e pela claridade. É suave por construção."""
    b, _, h, w = img.shape
    g = grade.view(b, 12, FATIAS, *grade.shape[-2:])
    luz = (img * img.new_tensor([0.299, 0.587, 0.114]).view(1, 3, 1, 1)).sum(1)
    y, x = torch.meshgrid(torch.linspace(-1, 1, h, device=img.device), torch.linspace(-1, 1, w, device=img.device), indexing='ij')
    onde = torch.stack([x.expand(b, h, w), y.expand(b, h, w), luz * 2 - 1], -1)[:, None]
    c = F.grid_sample(g, onde.to(g.dtype), mode='bilinear', padding_mode='border', align_corners=True)[:, :, 0]
    r = [img[:, k] + (c[:, 4 * k:4 * k + 3] * img).sum(1) + c[:, 4 * k + 3] for k in range(3)]
    return torch.stack(r, 1)


# ---------- treino

def perda(y, grade, velha, limpa, onde, inteira):
    p = torch.sigmoid(y)
    peso = 1 + 3 * onde
    ponto = (F.binary_cross_entropy_with_logits(y, onde, reduction='none') * peso).mean()
    dice = 1 - (2 * (p * onde).sum((1, 2, 3)) + 20) / (p.sum((1, 2, 3)) + onde.sum((1, 2, 3)) + 20)
    livre = (onde < 0.05).float()
    dif = (corrige(velha, grade) - limpa).abs() * livre
    cor = dif.sum((1, 2, 3)) / (livre.sum((1, 2, 3)) * 3 + 1)
    cor = (cor * (0.3 + 0.7 * inteira)).mean()  # a cor se decide olhando a foto inteira
    return ponto + dice.mean() + 4 * cor, dict(ponto=ponto.item(), dice=dice.mean().item(), cor=cor.item())


@torch.no_grad()
def confere(modelo, lote, aparelho):
    modelo.eval()
    certo = achou = havia = 0.0
    antes, depois = [], []
    for velha, limpa, onde, inteira in lote:
        velha, limpa, onde = velha.to(aparelho), limpa.to(aparelho), onde.to(aparelho)
        y, grade = modelo(velha)
        p, o = torch.sigmoid(y) > 0.5, onde > 0.5
        # Um ponto de folga: a borda do risco é macia, e quem preenche passa um pouco dela de qualquer jeito.
        certo += (p & (F.max_pool2d(onde, 5, 1, 2) > 0.5)).sum().item()
        achou += p.sum().item()
        havia += o.sum().item()
        visto = (o & (F.max_pool2d(p.float(), 5, 1, 2) > 0.5)).sum().item()
        confere.visto = getattr(confere, 'visto', 0) + visto
        livre = (onde < 0.05).float()
        n = livre.sum((1, 2, 3)) * 3 + 1
        antes += (((velha - limpa).abs() * livre).sum((1, 2, 3)) / n)[inteira.to(aparelho) > 0].tolist()
        depois += (((corrige(velha, grade).clamp(0, 1) - limpa).abs() * livre).sum((1, 2, 3)) / n)[inteira.to(aparelho) > 0].tolist()
    preciso, completo = certo / max(1, achou), confere.visto / max(1, havia)
    confere.visto = 0
    modelo.train()
    return dict(preciso=preciso, completo=completo, nota=2 * preciso * completo / max(1e-6, preciso + completo), cor_antes=float(np.mean(antes)), cor_depois=float(np.mean(depois)))


def so_um(_):
    cv2.setNumThreads(1)  # cada ajudante já é um processo; mais linhas só brigam entre si


def leva(fotos, lote, ajudantes, **resto):
    """Os ajudantes nascem do zero (spawn): copiados de um caderno que já usou o OpenCV, eles travam para sempre."""
    if ajudantes:
        resto.update(worker_init_fn=so_um, multiprocessing_context='spawn')
    return DataLoader(fotos, lote, num_workers=ajudantes, **resto)


def treina(pasta_fotos, pasta_saida, minutos, lote=None, cada=5, trabalhadores=None, lado=LADO, limite=None):
    """Treina por [minutos] de relógio. Se parar no meio e rodar de novo, continua de onde estava."""
    aparelho = 'cuda' if torch.cuda.is_available() else 'cpu'
    if lote is None:  # cada foto ocupa uns 0,7 GB da placa
        lote = 4 if aparelho == 'cpu' else 16 if torch.cuda.get_device_properties(0).total_memory > 20e9 else 10
    arquivos = sorted(glob.glob(os.path.join(pasta_fotos, '*.jpg')))[:limite]
    prova = arquivos[:96 if aparelho == 'cuda' else 24]
    treino = arquivos[len(prova):]
    trabalhadores = min(12, os.cpu_count()) if trabalhadores is None else trabalhadores
    dados = leva(Fotos(treino, lado=lado), lote, trabalhadores, shuffle=True, drop_last=True, persistent_workers=trabalhadores > 0, pin_memory=aparelho == 'cuda')
    prova = list(leva(Fotos(prova, semente=7, lado=lado), 8, trabalhadores))
    modelo = Restaurador().to(aparelho)
    media = Restaurador(pronto=False).to(aparelho)  # a média dos últimos passos é mais firme que o último
    media.load_state_dict(modelo.state_dict())
    olho = set(map(id, modelo.olho.parameters()))
    otimo = torch.optim.AdamW([dict(params=[p for p in modelo.parameters() if id(p) in olho], lr=4e-4), dict(params=[p for p in modelo.parameters() if id(p) not in olho], lr=2e-3)], weight_decay=0.01)
    escala = torch.amp.GradScaler(enabled=aparelho == 'cuda')
    feito, passo, historia = 0.0, 0, []
    guardado = os.path.join(pasta_saida, 'andamento.pt')
    os.makedirs(pasta_saida, exist_ok=True)
    if os.path.exists(guardado):
        g = torch.load(guardado, map_location=aparelho, weights_only=False)
        modelo.load_state_dict(g['modelo']), media.load_state_dict(g['media']), otimo.load_state_dict(g['otimo'])
        feito, passo, historia = g['feito'], g['passo'], g['historia']
        print(f'Continuando de onde parou: {feito:.0f} de {minutos} minutos.')
    base = [g['lr'] for g in otimo.param_groups]
    if historia and 'base' in historia[0]:
        base = historia[0]['base']
    inicio = ultimo = time.time()
    comeco = feito
    soma, vezes = {}, 0
    while feito < minutos:
        for velha, limpa, onde, inteira in dados:
            feito = comeco + (time.time() - inicio) / 60
            if feito >= minutos:
                break
            t = feito / minutos
            ritmo = min(1.0, (passo + 1) / 200) * (0.02 + 0.98 * 0.5 * (1 + math.cos(math.pi * t)))
            for g, b in zip(otimo.param_groups, base):
                g['lr'] = b * ritmo
            velha, limpa, onde, inteira = [v.to(aparelho, non_blocking=True) for v in (velha, limpa, onde, inteira)]
            with torch.autocast(aparelho, dtype=torch.float16 if aparelho == 'cuda' else torch.bfloat16, enabled=aparelho == 'cuda'):
                y, grade = modelo(velha)
            total, partes = perda(y.float(), grade.float(), velha, limpa, onde, inteira)
            otimo.zero_grad(set_to_none=True)
            escala.scale(total).backward()
            escala.unscale_(otimo)
            nn.utils.clip_grad_norm_(modelo.parameters(), 2.0)
            escala.step(otimo), escala.update()
            passo += 1
            with torch.no_grad():
                d = min(0.999, (1 + passo) / (10 + passo))
                for a, b in zip(media.state_dict().values(), modelo.state_dict().values()):
                    a.lerp_(b, 1 - d) if a.dtype.is_floating_point else a.copy_(b)
            vezes += 1
            for k, v in partes.items():
                soma[k] = soma.get(k, 0) + v
            if time.time() - ultimo > cada * 60:
                ultimo = time.time()
                n = confere(media, prova, aparelho)
                historia.append(dict(minuto=round(feito, 1), passo=passo, base=base, **{k: v / vezes for k, v in soma.items()}, **n))
                soma, vezes = {}, 0
                torch.save(dict(modelo=modelo.state_dict(), media=media.state_dict(), otimo=otimo.state_dict(), feito=feito, passo=passo, historia=historia), guardado)
                falta = minutos - feito
                print(f"{feito:5.1f} min | acha {n['completo']:.0%} do estrago, acerta {n['preciso']:.0%} do que marca | cor: erro {n['cor_antes']:.3f} -> {n['cor_depois']:.3f} | faltam {falta:.0f} min", flush=True)
    n = confere(media, prova, aparelho)
    historia.append(dict(minuto=round(feito, 1), passo=passo, base=base, **{k: v / max(1, vezes) for k, v in soma.items()}, **n))
    torch.save(dict(modelo=modelo.state_dict(), media=media.state_dict(), otimo=otimo.state_dict(), feito=feito, passo=passo, historia=historia), guardado)
    json.dump(historia, open(os.path.join(pasta_saida, 'numeros.json'), 'w'))
    print(f"Pronto: {passo} passos. Acha {n['completo']:.0%} do estrago e acerta {n['preciso']:.0%} do que marca.")
    return media.eval(), historia


# ---------- uso em uma foto inteira, como o app vai fazer

@torch.no_grad()
def restaura(modelo, foto, corte=0.5):
    """[foto]: RGB de 8 bits. Devolve o mapa do estrago e a foto pronta (aqui o preenchimento é simples; no app é o apagador)."""
    aparelho = next(modelo.parameters()).device
    h, w = foto.shape[:2]
    z = 1400 / max(h, w)
    if z < 1:
        foto = cv2.resize(foto, (round(w * z), round(h * z)), interpolation=cv2.INTER_AREA)
        h, w = foto.shape[:2]
    x = foto.astype(np.float32) / 255
    para = lambda a: torch.from_numpy(np.ascontiguousarray(a)).permute(2, 0, 1)[None].to(aparelho)
    _, grade = modelo(para(cv2.resize(x, (LADO, LADO), interpolation=cv2.INTER_AREA)))
    ph, pw = max(LADO, h), max(LADO, w)
    cheia = cv2.copyMakeBorder(x, 0, ph - h, 0, pw - w, cv2.BORDER_REFLECT_101)
    mapa, conta = np.zeros((ph, pw), np.float32), np.zeros((ph, pw), np.float32)
    janela = np.outer(np.hanning(LADO + 2)[1:-1], np.hanning(LADO + 2)[1:-1]).astype(np.float32) + 1e-3
    cortes = lambda n: sorted({min(k, n - LADO) for k in range(0, n, LADO - 96)})
    for y0 in cortes(ph):
        for x0 in cortes(pw):
            y, _ = modelo(para(cheia[y0:y0 + LADO, x0:x0 + LADO]))
            mapa[y0:y0 + LADO, x0:x0 + LADO] += torch.sigmoid(y)[0, 0].cpu().numpy() * janela
            conta[y0:y0 + LADO, x0:x0 + LADO] += janela
    mapa = (mapa / conta)[:h, :w]
    buraco = cv2.dilate((mapa > corte).astype(np.uint8), np.ones((3, 3), np.uint8))
    cheio = cv2.inpaint(foto[..., ::-1].copy(), buraco, 4, cv2.INPAINT_TELEA)[..., ::-1]
    pronta = corrige(para(cheio.astype(np.float32) / 255), grade)[0].permute(1, 2, 0).clamp(0, 1).cpu().numpy()
    return foto, mapa, (pronta * 255).astype(np.uint8)


def exporta(modelo, destino):
    """O arquivo que vai no app. Confere que ele responde igual ao modelo treinado."""
    import litert_torch
    m = ParaCelular(modelo.eval().cpu()).eval()
    exemplo = (torch.rand(1, 3, LADO, LADO),)
    pronto = litert_torch.convert(m, exemplo)
    pronto.export(destino)
    a = [t.detach().numpy() for t in m(*exemplo)]
    b = pronto(*exemplo)
    dif = max(float(np.abs(u - np.asarray(v)).max()) for u, v in zip(a, b))
    print(f'{destino}: {os.path.getsize(destino) / 1e6:.1f} MB, diferença máxima {dif:.5f}')
    assert dif < 0.02, 'o arquivo não responde como o modelo treinado'
    return dif
