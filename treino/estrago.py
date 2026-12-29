"""Estraga fotos boas do jeito que o tempo estraga, e guarda onde estragou. É daqui que a IA aprende."""
import cv2
import numpy as np


def ruido(rng, h, w, escala, oitavas=3):
    """Nuvem suave de 0 a 1; [escala] é o tamanho das ondas em pontos."""
    out = np.zeros((h, w), np.float32)
    peso = 1.0
    for o in range(oitavas):
        n = max(2, int(max(h, w) / max(2.0, escala / 2 ** o)) + 2)
        out += peso * cv2.resize(rng.random((n, n), dtype=np.float32), (w, h), interpolation=cv2.INTER_CUBIC)
        peso *= 0.5
    out -= out.min()
    return out / max(1e-6, out.max())


def caminho(rng, h, w, comprimento, tortura, inicio=None, angulo=None):
    """Uma linha que anda pela foto entortando aos poucos."""
    passo = 6.0
    n = max(2, int(comprimento / passo))
    a = rng.uniform(0, 2 * np.pi) if angulo is None else angulo
    curva = np.cumsum(rng.normal(0, tortura, n)) + a
    x0, y0 = inicio if inicio is not None else (rng.uniform(0, w), rng.uniform(0, h))
    return np.stack([x0 + np.cumsum(np.cos(curva)) * passo, y0 + np.cumsum(np.sin(curva)) * passo], 1).astype(np.float32)


def traco(alfa, pontos, largura, forca):
    """Desenha a linha em [alfa] com largura e força próprias; largura menor que um ponto vira uma linha mais fraca."""
    camada = np.zeros_like(alfa)
    grosso = max(1, int(round(largura)))
    cv2.polylines(camada, [np.round(pontos * 8).astype(np.int32)], False, 1.0, grosso, cv2.LINE_AA, 3)
    np.maximum(alfa, camada * forca * min(1.0, largura + 0.35), out=alfa)


def papel(rng):
    """A cor do que aparece quando a imagem some: quase sempre o branco sujo do papel, às vezes o preto."""
    sorte = rng.random()
    if sorte < 0.68:
        v = rng.uniform(0.78, 1.0)
        return np.array([v, v * rng.uniform(0.93, 1.0), v * rng.uniform(0.78, 1.0)], np.float32)
    if sorte < 0.9:
        return np.full(3, rng.uniform(0.0, 0.14), np.float32) * np.array([1, rng.uniform(0.8, 1), rng.uniform(0.6, 1)], np.float32)
    return rng.uniform(0.2, 0.9, 3).astype(np.float32)


# ---------- os estragos: cada um devolve onde (0 a 1) e a cor que ficou no lugar

def riscos(rng, h, w):
    alfa = np.zeros((h, w), np.float32)
    lado = max(h, w)
    feixe = rng.random() < 0.25
    base = rng.uniform(0, 2 * np.pi)
    for _ in range(rng.integers(1, 14)):
        p = caminho(rng, h, w, lado * rng.uniform(0.05, 1.1), rng.choice([0.004, 0.02, 0.06]), angulo=base + rng.normal(0, 0.05) if feixe else None)
        traco(alfa, p, rng.choice([0.4, 0.8, 1.2, 2, 3.2]), rng.uniform(0.5, 1))
    if rng.random() < 0.6:  # falhas ao longo do risco
        alfa *= np.clip(ruido(rng, h, w, 40) * 2.2 - 0.35, 0, 1)
    return alfa, papel(rng)


def pelos(rng, h, w):
    alfa = np.zeros((h, w), np.float32)
    for _ in range(rng.integers(1, 7)):
        traco(alfa, caminho(rng, h, w, rng.uniform(20, 160), rng.uniform(0.12, 0.4)), rng.choice([0.8, 1.2, 2]), rng.uniform(0.6, 1))
    return alfa, np.full(3, rng.choice([rng.uniform(0, 0.2), rng.uniform(0.8, 1)]), np.float32)


def pontos(rng, h, w):
    """Poeira e mofo miúdo, quase sempre em nuvem."""
    alfa = np.zeros((h, w), np.float32)
    onde = ruido(rng, h, w, max(h, w) * rng.uniform(0.2, 0.7), 2) ** rng.uniform(1, 5)
    onde /= onde.max()
    maior = rng.choice([1.2, 2.5, 5.0, 9.0])
    for _ in range(rng.integers(8, 260)):
        x, y = rng.integers(0, w), rng.integers(0, h)
        if rng.random() > onde[y, x]:
            continue
        r = 0.5 + maior * rng.random() ** 2.5
        cv2.ellipse(alfa, (int(x * 8), int(y * 8)), (max(4, int(r * 8)), max(4, int(r * rng.uniform(0.5, 1) * 8))), rng.uniform(0, 180), 0, 360, float(rng.uniform(0.6, 1)), -1, cv2.LINE_AA, 3)
    if maior > 3:  # contorno irregular
        alfa *= (ruido(rng, h, w, 7, 2) > rng.uniform(0.2, 0.45)).astype(np.float32)
        alfa = cv2.GaussianBlur(alfa, (0, 0), 0.7)
    return alfa, papel(rng)


def mofo(rng, h, w):
    """Fungo: colônias de grãozinhos, mais cheias no meio, que se juntam umas às outras."""
    alfa = np.zeros((h, w), np.float32)
    grao = ruido(rng, h, w, rng.uniform(2.5, 6), 2)
    grao = (grao - np.quantile(grao, 0.02)) / (np.quantile(grao, 0.98) - np.quantile(grao, 0.02))
    grao = np.minimum(grao, 1)
    cx0, cy0, longe = rng.uniform(0, w), rng.uniform(0, h), max(h, w) * rng.uniform(0.1, 0.5)
    for _ in range(rng.integers(3, 45)):
        cx, cy, r = rng.normal(cx0, longe), rng.normal(cy0, longe), max(h, w) * rng.uniform(0.008, 0.06)
        x0, x1, y0, y1 = [int(np.clip(v, 0, n)) for v, n in ((cx - 1.3 * r, w), (cx + 1.3 * r + 1, w), (cy - 1.3 * r, h), (cy + 1.3 * r + 1, h))]
        if x0 >= x1 or y0 >= y1:
            continue
        d = np.hypot(np.arange(x0, x1, dtype=np.float32)[None] - np.float32(cx), np.arange(y0, y1, dtype=np.float32)[:, None] - np.float32(cy)) / r
        cheio = np.clip(1.25 - d, 0, 1) * rng.uniform(0.5, 1.3)  # no meio quase tudo, na beira só uns grãos
        parte = alfa[y0:y1, x0:x1]
        np.maximum(parte, np.clip((cheio - (1 - grao[y0:y1, x0:x1])) * 5, 0, 1) * rng.uniform(0.6, 1), out=parte)
    return alfa, papel(rng) if rng.random() < 0.5 else np.full(3, rng.uniform(0, 0.15), np.float32)


def raspado(rng, h, w):
    """Marcas largas e fracas: esfregões, dedos, cola. Ainda se vê a foto por baixo."""
    alfa = np.zeros((h, w), np.float32)
    for _ in range(rng.integers(1, 8)):
        traco(alfa, caminho(rng, h, w, max(h, w) * rng.uniform(0.04, 0.3), rng.uniform(0.01, 0.08)), rng.uniform(2, 11), rng.uniform(0.35, 0.8))
    alfa = cv2.GaussianBlur(alfa, (0, 0), rng.uniform(0.8, 2.5)) * np.clip(ruido(rng, h, w, 9, 3) * 2 - rng.uniform(0, 0.7), 0, 1)
    return alfa, papel(rng)


def descolado(rng, h, w):
    """A camada da imagem que soltou: manchas de contorno rasgado, mais comuns nas bordas."""
    n = ruido(rng, h, w, rng.uniform(25, 160), 5)
    y, x = np.mgrid[0:h, 0:w].astype(np.float32)
    if rng.random() < 0.6:
        d = np.min(np.stack([x, y, w - 1 - x, h - 1 - y][:rng.integers(1, 5)] if rng.random() < 0.7 else [x + y, w - x + y]), 0) / max(h, w)
        perto = np.exp(-d / rng.uniform(0.02, 0.16))
    else:
        cx, cy, r = rng.uniform(0, w), rng.uniform(0, h), max(h, w) * rng.uniform(0.05, 0.35)
        perto = np.exp(-((x - cx) ** 2 + (y - cy) ** 2) / (2 * r * r))
    campo = n * 0.6 + perto * 0.7
    corte = np.quantile(campo, 1 - rng.choice([0.004, 0.02, 0.05, 0.12]) * rng.uniform(0.5, 1.4))
    alfa = np.clip((campo - corte) * 60 + 0.5, 0, 1)
    if rng.random() < 0.5:  # ilhas que ficaram coladas
        alfa *= np.clip((ruido(rng, h, w, 12, 3) - rng.uniform(0.1, 0.35)) * 25, 0, 1)
    cor = papel(rng)
    textura = 1 + (ruido(rng, h, w, 9, 3)[..., None] - 0.5) * rng.uniform(0, 0.25)
    return alfa.astype(np.float32), np.clip(cor * textura, 0, 1)


def roida(rng, h, w):
    """A borda que se foi: roída, lascada ou de canto rasgado. Ao contrário da margem do papel, o contorno nunca é reto."""
    y, x = np.mgrid[0:h, 0:w].astype(np.float32)
    lado = max(h, w)
    alfa = np.zeros((h, w), np.float32)
    recorte = (ruido(rng, h, w, lado * rng.uniform(0.05, 0.5), 6) - 0.5) * 2
    miudo = ruido(rng, h, w, rng.uniform(5, 14), 3) - 0.5
    for d in (x, y, w - 1 - x, h - 1 - y):
        if rng.random() < 0.45:
            fundo = lado * rng.choice([0.01, 0.03, 0.08, 0.2]) * rng.uniform(0.5, 1.3)
            falha = np.clip(ruido(rng, h, w, lado * rng.uniform(0.15, 0.6), 2) * 2.4 - rng.uniform(0, 1), 0, 1) if rng.random() < 0.6 else 1.0
            np.maximum(alfa, np.clip(fundo * (1 + 0.9 * recorte) * falha + miudo * min(12, fundo) - d - 1, 0, 1), out=alfa)
    for d in (x + y, w - 1 - x + y, x + h - 1 - y, w - 1 - x + h - 1 - y):  # cantos
        if rng.random() < 0.3:
            np.maximum(alfa, np.clip(lado * rng.uniform(0.02, 0.16) * (1 + 0.5 * recorte) + miudo * 8 - d, 0, 1), out=alfa)
    cor = papel(rng)
    # O papel que aparece tem manchas, restos da imagem e fibras.
    textura = 1 + (ruido(rng, h, w, rng.uniform(6, 60), 4)[..., None] - 0.5) * rng.uniform(0, 0.45)
    if rng.random() < 0.3:
        alfa *= np.clip((ruido(rng, h, w, 14, 3) - rng.uniform(0.05, 0.3)) * 25, 0, 1)
    return alfa.astype(np.float32), np.clip(cor * textura, 0, 1).astype(np.float32)


def trinca(rng, h, w):
    """Vidro quebrado, rasgo ou emulsão rachada: quebrada, de largura desigual."""
    alfa = np.zeros((h, w), np.float32)
    for _ in range(rng.integers(1, 4)):
        p = caminho(rng, h, w, max(h, w) * rng.uniform(0.3, 1.5), rng.uniform(0.05, 0.22))
        largura = rng.uniform(1, 5)
        for a, b in zip(range(0, len(p) - 1, 3), range(3, len(p) + 3, 3)):
            traco(alfa, p[a:b + 1], max(0.6, largura * rng.uniform(0.3, 1.5)), 1.0)
    return alfa, papel(rng)


def rachado(rng, h, w):
    """Rede fina de rachaduras."""
    n = rng.integers(30, 220)
    px = np.stack([rng.uniform(0, w, n), rng.uniform(0, h, n)], 1).astype(np.float32)
    sub = cv2.Subdiv2D((0, 0, w, h))
    for q in px:
        sub.insert((float(min(q[0], w - 1)), float(min(q[1], h - 1))))
    alfa = np.zeros((h, w), np.float32)
    for f in sub.getVoronoiFacetList([])[0]:
        cv2.polylines(alfa, [np.round(f * 8).astype(np.int32)], True, 1.0, 1, cv2.LINE_AA, 3)
    onde = np.clip(ruido(rng, h, w, max(h, w) * 0.4, 2) * 3 - rng.uniform(1, 2), 0, 1)
    return alfa * onde * rng.uniform(0.5, 1), papel(rng)


ESTRAGOS = [(riscos, 0.55), (pontos, 0.5), (pelos, 0.2), (descolado, 0.4), (trinca, 0.22), (rachado, 0.08), (mofo, 0.25), (raspado, 0.2), (roida, 0.35)]


def dobra(rng, img, alfa_total, cor_total):
    """A foto dobrada: sombra dos dois lados e a imagem quebrada no vinco."""
    h, w = img.shape[:2]
    deitada = rng.random() < 0.5
    pos = rng.uniform(0.1, 0.9)
    inclina = rng.normal(0, 0.03)
    y, x = np.mgrid[0:h, 0:w].astype(np.float32)
    d = (y - h * pos - (x - w / 2) * inclina) if deitada else (x - w * pos - (y - h / 2) * inclina)
    d = d + (ruido(rng, h, w, 60, 2) - 0.5) * rng.uniform(0, 8)
    lado = rng.uniform(5, 45)
    luz = np.where(d > 0, rng.uniform(-0.2, 0.2), rng.uniform(-0.2, 0.2)) * np.exp(-np.abs(d) / lado)
    img = np.clip(img * (1 + luz[..., None]), 0, 1)
    largura = rng.uniform(0.6, 4)
    alfa = np.clip(largura - np.abs(d), 0, 1) * np.clip(ruido(rng, h, w, 14, 3) * 2.6 - rng.uniform(0.2, 1.1), 0, 1)
    return img, *junta(alfa_total, cor_total, alfa.astype(np.float32), papel(rng))


def junta(alfa_total, cor_total, alfa, cor):
    """Um estrago por cima dos outros."""
    a = alfa[..., None]
    novo = a + alfa_total[..., None] * (1 - a)
    cor_total = np.where(novo > 1e-4, (cor * a + cor_total * alfa_total[..., None] * (1 - a)) / np.maximum(novo, 1e-4), cor_total)
    return novo[..., 0], cor_total.astype(np.float32)


# ---------- a cor que o tempo levou

def desbota(rng, img, pb):
    """Contraste perdido, cor puxada para um lado, claridade desigual."""
    h, w = img.shape[:2]
    out = img.copy()
    if pb:
        tom = np.array([1.0, rng.uniform(0.86, 1.0), rng.uniform(0.6, 1.0)], np.float32) if rng.random() < 0.65 else np.ones(3, np.float32)
        out = out * (tom / tom.mean()) ** rng.uniform(0.3, 1.2)
    else:
        cinza = out @ np.array([0.299, 0.587, 0.114], np.float32)
        out = cinza[..., None] + (out - cinza[..., None]) * rng.uniform(0.25, 1.0)
    out = np.clip(out, 0, 1) ** (rng.uniform(0.7, 1.45) * (1 + rng.normal(0, 0.0 if pb else 0.09, 3).astype(np.float32)))
    escuro = rng.uniform(0, 0.36) * (1 + rng.normal(0, 0.12, 3)); claro = 1 - rng.uniform(0, 0.24) * (1 + rng.normal(0, 0.25, 3))
    out = escuro + out * (claro - escuro)
    if rng.random() < 0.5:
        out = out * (1 + (ruido(rng, h, w, max(h, w) * rng.uniform(0.4, 1.2), 2)[..., None] - 0.5) * rng.uniform(0.05, 0.35))
    if rng.random() < 0.25:  # mancha de água: some pouco da imagem, muda a cor e deixa um contorno
        n = ruido(rng, h, w, max(h, w) * rng.uniform(0.2, 0.6), 3)
        dentro = np.clip((n - rng.uniform(0.5, 0.75)) * 18, 0, 1)
        beira = np.exp(-((n - rng.uniform(0.5, 0.75)) * 60) ** 2) * 0.5
        tinta = np.array([rng.uniform(0.85, 1), rng.uniform(0.75, 0.95), rng.uniform(0.5, 0.85)], np.float32)
        out = out * (1 - (dentro * 0.6 + beira)[..., None] * (1 - tinta))
    return np.clip(out, 0, 1).astype(np.float32)


def escreve(rng, img):
    """Assinatura, data ou número no filme: faz parte da foto e tem de ficar."""
    h, w = img.shape[:2]
    letras = 'abcdefghijklmnoprstuvz'
    palavra = lambda: ''.join(rng.choice(list(letras), rng.integers(3, 9))).capitalize()
    t = rng.choice([palavra(), f'{palavra()} {palavra()}', str(rng.integers(1890, 1999)), f'{rng.integers(1, 32)}-{rng.integers(1, 13)}-{rng.integers(10, 99)}', f'N. {rng.integers(1, 9999)}'])
    fonte = int(rng.choice([cv2.FONT_HERSHEY_SCRIPT_SIMPLEX, cv2.FONT_HERSHEY_SCRIPT_COMPLEX, cv2.FONT_HERSHEY_SIMPLEX, cv2.FONT_HERSHEY_COMPLEX_SMALL]))
    camada = np.zeros((h, w), np.uint8)
    cv2.putText(camada, str(t), (int(rng.uniform(0.02, 0.6) * w), int(rng.choice([rng.uniform(0.05, 0.15), rng.uniform(0.85, 0.98)]) * h)), fonte, rng.uniform(0.4, 1.6), 255, int(rng.integers(1, 3)), cv2.LINE_AA)
    m = cv2.getRotationMatrix2D((w / 2, h / 2), rng.normal(0, 4), 1)
    camada = cv2.warpAffine(camada.astype(np.float32) / 255, m, (w, h))[..., None] * rng.uniform(0.6, 1)
    return img * (1 - camada) + rng.choice([0.05, 0.95]) * camada


def margem(rng, img):
    """A borda do papel, do slide ou da mesa em volta da foto. Também não é estrago."""
    h, w = img.shape[:2]
    lados = [int(max(h, w) * rng.uniform(0.01, 0.09)) if rng.random() < 0.75 else 0 for _ in range(4)]
    dentro = np.zeros((h, w), np.float32)
    x0, y0, x1, y1 = lados[0], lados[1], w - lados[2], h - lados[3]
    r = int(max(h, w) * rng.uniform(0.01, 0.07)) if rng.random() < 0.3 else 0
    cv2.rectangle(dentro, (x0 + r, y0), (x1 - r, y1), 1.0, -1), cv2.rectangle(dentro, (x0, y0 + r), (x1, y1 - r), 1.0, -1)
    for cx, cy in ((x0 + r, y0 + r), (x1 - r, y0 + r), (x0 + r, y1 - r), (x1 - r, y1 - r)):
        cv2.circle(dentro, (cx, cy), r, 1.0, -1)
    dentro = cv2.GaussianBlur(dentro, (0, 0), rng.uniform(0.5, 1.2))[..., None]
    v = rng.choice([rng.uniform(0, 0.1), rng.uniform(0.85, 1)])
    return (img * dentro + v * (1 - dentro)).astype(np.float32)


def suja(rng, img):
    """O que a câmera e o papel acrescentam, e que não é estrago: a IA precisa saber ignorar."""
    h, w = img.shape[:2]
    if rng.random() < 0.45:
        img = cv2.GaussianBlur(img, (0, 0), rng.uniform(0.4, 1.8))
    if rng.random() < 0.3:  # papel com relevo
        t = rng.normal(0, 1, (h, w)).astype(np.float32)
        img = img + (cv2.GaussianBlur(t, (0, 0), rng.uniform(0.8, 1.8)) * rng.uniform(0.01, 0.05))[..., None]
    if rng.random() < 0.8:
        g = rng.normal(0, rng.uniform(0.004, 0.05), (h, w, 1)).astype(np.float32)
        img = img + (cv2.GaussianBlur(g, (0, 0), 0.7)[..., None] * 1.6 if rng.random() < 0.5 else g)
    img = np.clip(img, 0, 1)
    if rng.random() < 0.5:
        ok, b = cv2.imencode('.jpg', (img * 255).astype(np.uint8), [cv2.IMWRITE_JPEG_QUALITY, int(rng.integers(45, 95))])
        img = cv2.imdecode(b, cv2.IMREAD_COLOR).astype(np.float32) / 255
    return img


def estraga(rng, limpa):
    """[limpa]: RGB de 0 a 1. Devolve a foto velha, o que ela deveria ser e onde está o estrago."""
    h, w = limpa.shape[:2]
    pb = rng.random() < 0.55
    if pb:
        cinza = limpa @ np.array([0.299, 0.587, 0.114], np.float32)
        limpa = np.repeat(cinza[..., None], 3, 2)
    if rng.random() < 0.3:
        limpa = margem(rng, limpa)
    if rng.random() < 0.2:
        limpa = escreve(rng, limpa).astype(np.float32)
    velha = desbota(rng, limpa, pb) if rng.random() < 0.8 else limpa.copy()
    alfa = np.zeros((h, w), np.float32)
    cor = np.zeros((h, w, 3), np.float32)
    if rng.random() < 0.9:  # uma em dez não tem estrago nenhum
        for f, chance in ESTRAGOS:
            if rng.random() < chance:
                alfa, cor = junta(alfa, cor, *f(rng, h, w))
        if rng.random() < 0.2:
            velha, alfa, cor = dobra(rng, velha, alfa, cor)
    antes = velha
    velha = velha * (1 - alfa[..., None]) + cor * alfa[..., None]
    # Um risco branco num céu branco não se vê, e não há o que consertar.
    visivel = np.abs(velha - antes).max(2)
    onde = (np.clip((visivel - 0.04) / 0.08, 0, 1) * (alfa > 0.15)).astype(np.float32)
    return suja(rng, velha).astype(np.float32), limpa.astype(np.float32), onde
