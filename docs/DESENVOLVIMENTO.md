# Para quem programa

Como compilar, lançar versões e achar cada coisa no código do [Haluvox](../README.pt-BR.md).

## Compilar

Precisa do JDK 17+ e do Android SDK 36.

```
./gradlew :app:assembleGithubRelease        # APKs em app/build/outputs/apk/github/release
./gradlew :app:bundlePlayRelease            # pacote da Play Store em app/build/outputs/bundle/playRelease
./gradlew :app:testGithubDebugUnitTest      # testes no computador
./gradlew :app:connectedGithubDebugAndroidTest   # testes de GPU e do que é guardado, com aparelho ou emulador
```

Há duas edições com o mesmo código: `github`, que procura e instala as próprias atualizações, e `play`, sem atualizador e sem acesso à internet, porque na Play Store quem atualiza é a loja.

Sem `keystore.properties` na raiz (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`), o APK é assinado com a chave de depuração e não serve para atualizar o app publicado.

## Lançar uma versão

1. Em `app/build.gradle.kts`, aumente `versionCode` e `versionName`.
2. Escreva as novidades em `novidades.md`: em português, depois sob `**English**` e `**Español**`. O app mostra as do idioma em uso, e a primeira linha aparece no convite.
3. Envie para a `main`. O GitHub testa, assina e publica em *Releases*, e os celulares recebem a atualização de lá. Se a conexão cair, o download continua de onde parou (`Download`).

A assinatura usa os segredos `HALUVOX_CHAVE` e `HALUVOX_SENHA` do repositório. Se a chave se perder, os celulares não aceitam mais atualizações.

## Organização

| Pasta | Conteúdo |
|---|---|
| `model/` | Edição (`EditState`, `Look`, `Grade`), catálogo de filmes, receitas de câmera |
| `render/` | Shader e renderizadores OpenGL ES 3.0, vídeo, copiadora de vídeos da galeria (`OpticalPrinter`), molduras, carimbos, colagens, carrossel e folhas (`Sheets`), o fundo refeito pelo apagador (`Backing`) |
| `camera/` | Sessão do CameraX: foco, zoom, disparo |
| `lut/` | Cubos de cor, curvas e cores separadas, proteção da pele (`Skin`), importação, cópia de estilo |
| `smart/` | Análise da foto, detecção de cena, recorte de pessoas, recomendações e gosto da pessoa (`Taste`); as IAs do app (`Engine`): apagar (`Eraser`), achar o objeto tocado (`ObjectFinder`) e aumentar (`Enlarger`); bordas de uma foto de papel (`SheetFinder`) |
| `data/` | Negativos, envelope, biblioteca pessoal, galeria, preferências, guia e exportação |
| `ui/` | Telas em Jetpack Compose |
| `ui/DesignTokens.kt`, `ui/kit/` | Cores, letras e medidas; régua de precisão, botões, folhas e ícones |
| `ui/Opening.kt`, `ui/kit/Movement.kt` | Abertura do app; obturador, fusão entre filmes e passagem da foto entre telas |
| `tools/` | Geradores dos LUTs, do corpo dos filmes e dos ícones |

Câmera ao vivo, prévia, miniaturas, vídeo e foto final usam o mesmo shader. Mistura, curvas e cores viram um único cubo, então não pesam na câmera. Enquanto a régua se move, a prévia é feita em 900 px, só com o valor mais recente; ao soltar, em 1600 px. A exportação usa a resolução original, em blocos de até 2048 px.

O acaso de cada negativo (`Chance`) só muda sementes no shader: a mesma edição sempre dá a mesma foto. As passadas de queimar e segurar viram um mapa pequeno, somado à exposição antes do filme.

A pele protegida é um segundo cubo, feito na hora a partir do filme: na área de pele encontrada pelo ML Kit, o shader troca um pelo outro. `Skin.guard` corrige só o matiz e a cor, em Oklab; a luz é a do filme.

As IAs ficam em `assets/ia` e rodam no LiteRT, na placa de vídeo quando ela acerta a conta e no processador quando não. O apagador responde em 512 pontos: `Backing` devolve o grão, copiado do lugar mais parecido da própria foto. Sem memória livre para ele, vale a cópia de retalhos (`Healer`), que também continua nas edições feitas até a 3.5. Os fundos já refeitos ficam em `cacheDir/fundos`.

Um vídeo da galeria passa pelo mesmo shader, quadro a quadro, e o som é copiado sem ser regravado. Vídeos em HDR (HLG e PQ) viram SDR antes do filme. A pele protegida não vale para vídeo.

Para criar uma câmera nova, acrescente uma entrada em `model/Cameras.kt`. O nome dela é um texto traduzido, `camera_<id>`.

## A IA que restaura fotos antigas

É treinada para o Haluvox, no Google Colab, com a pasta `treino/`:

- `estrago.py` envelhece fotos boas de propósito (riscos, mofo, dobras, pedaços soltos, cor desbotada) e guarda onde estragou.
- `treinar.py` tem o modelo e o treino. O modelo responde duas coisas: onde está o estrago e como a cor desbotou. Ele não desenha nada, então não inventa rosto. Quem preenche os buracos é o apagador.
- `restaurar.ipynb` é o caderno do Colab, com tudo dentro: abrir, *Executar tudo* e esperar. Não edite à mão: mude os dois arquivos acima e rode `python3 treino/montar_caderno.py`.

As fotos do treino são do [Open Images](https://storage.googleapis.com/openimages/web/index.html), com licença CC BY 2.0, e a base do modelo é a EfficientNet-Lite0 da biblioteca timm (Apache-2.0). O arquivo pronto vai para `app/src/main/assets/ia/restaurar.tflite`. As notas do treino são de estragos inventados; nas fotos de verdade a IA fica tímida, e por isso o app a faz olhar cada foto de três distâncias e aceita marcas menos seguras (`smart/Restorer.kt`). Nas bordas ela é mais corajosa que no meio, porque ali não há rosto a perder. O que está no app hoje treinou 120 minutos com 6.000 fotos.

## Idiomas

Inglês (`res/values`, também usado quando o celular está em outro idioma), português (`res/values-pt`) e espanhol (`res/values-es`). No código, os textos vêm de `tr(R.string.x)` e `many(R.plurals.x, n)`, em `Words.kt`. As páginas do guia ficam em `guide.json`, nas pastas `res/raw`, `raw-pt` e `raw-es`. O teste `LanguageTest` avisa se faltar algo em um dos idiomas.

Para acrescentar um idioma: copie as duas pastas, traduza, e inclua o idioma em `Language` (`Words.kt`), em `res/xml/locales_config.xml` e em `localeFilters` (`app/build.gradle.kts`).

Os nomes que o app dá aos negativos ficam guardados em português e são traduzidos só na hora de mostrar (`Library.shown`).

## Site

O site fica em `_site-propostas/movimento`. Os arquivos de trabalho estão em `fonte/`, com os textos em `fonte/textos.json`. `python3 fonte/montar.py` junta tudo em `index.html` (português) e `en.html` (inglês), e transforma o [PRIVACIDADE.md](../PRIVACIDADE.md) e o [PRIVACY.md](../PRIVACY.md) em `privacidade.html` e `privacy.html`. Quem abre o endereço com o navegador em outro idioma vai para o inglês; o botão PT volta. O mesmo site fica em três endereços:

- **haluvox.web.app** (Firebase, o principal): publicado à mão, com `firebase deploy --only hosting` dentro de `_site-propostas/movimento`.
- **haluvox.vercel.app** (Vercel, reserva): atualizado sozinho a cada envio para a `main`.
- **littlerogger.github.io/haluvox** (GitHub Pages, reserva): atualizado sozinho a cada envio para a `main`.
