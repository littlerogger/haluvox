# LensPhoto

Editor de fotos para Android com simulação de filmes analógicos (Kodak, Fujifilm, Polaroid, Ilford, Agfa, Rollei, Lomography), câmeras antigas e sugestões automáticas. Funciona sem internet: as fotos não saem do celular.

## O que faz

- **Câmera ao vivo:** o filme aparece na tela antes do disparo. Tem foco e claridade por toque, zoom, flash, temporizador, grade, proporções e sugestão de filme para a cena. A última foto pode ser reaberta com o filme ainda editável.
- **Galeria na tela inicial:** fotos do aparelho por álbum, em tela cheia, a um toque do editor.
- **Tela cheia no editor:** toque na foto; segure para ver o original, dois toques para aproximar.
- **Filmes:** 209 filmes e estilos em 376 revelações (puxado −1, normal, +1, +2…), com intensidade, busca e favoritos.
- **Câmeras:** 24 receitas prontas (descartável 90s, instantânea 70s, Lomo, Super 8, Cine Noite 800T, digicam 2003…).
- **Para você:** detecta a cena (retrato, praia, comida, noite…), mede luz e cor e sugere filmes. Aceita pedidos escritos, como "praia anos 70", e climas por botão.
- **Copiar estilo:** cria um filtro a partir das cores de outra foto.
- **Importar filtros:** arquivos `.cube` e imagens HaldCLUT.
- **Ajustes e efeitos:** luz, cor, grão, halação, brilho difuso, vinheta, vazamento de luz, aberração, poeira.
- **Moldura, data no canto, corte, giro e endireitamento.**
- **Minhas receitas:** salva a combinação atual para reutilizar.

## Compilar

Precisa do JDK 17+ e do Android SDK 36.

```
./gradlew :app:assembleRelease        # APKs em app/build/outputs/apk/release
./gradlew :app:testDebugUnitTest      # testes no computador
./gradlew :app:connectedDebugAndroidTest   # testes de GPU, com aparelho ou emulador
```

Sem `keystore.properties` na raiz (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`), o APK é assinado com a chave de depuração: instala no celular, mas não serve para a Play Store.

## Organização

| Pasta | Conteúdo |
|---|---|
| `model/` | Aparência (`Look`), catálogo de filmes, receitas de câmera |
| `render/` | Shader e renderizadores OpenGL ES 3.0 (fotos e câmera ao vivo), molduras, geometria |
| `camera/` | Sessão do CameraX: foco, zoom, disparo |
| `lut/` | Cubos de cor, importação, cópia de estilo |
| `smart/` | Análise da foto, detecção de cena, recomendações |
| `data/` | Biblioteca pessoal, galeria do aparelho e exportação |
| `ui/` | Telas em Jetpack Compose |
| `tools/build_luts.py` | Gera os LUTs do app a partir das coleções originais |

Câmera ao vivo, preview, miniaturas e foto final usam o mesmo shader. A resolução da câmera ao vivo diminui sozinha em aparelhos lentos; a foto final não. Fotos grandes são processadas em blocos de até 2048 px.

Para criar uma câmera nova, acrescente uma entrada em `model/Cameras.kt`.

## Licenças

Os filtros em `app/src/main/assets/luts` são CC BY-SA 4.0; créditos em [LICENSE-LUTS.txt](app/src/main/assets/LICENSE-LUTS.txt). Os nomes de filmes e marcas são só descritivos, sem vínculo com os fabricantes.
