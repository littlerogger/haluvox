# Haluvox

Câmera e editor de fotos para Android com simulação de filmes analógicos (Kodak, Fujifilm, Polaroid, Ilford, Agfa, Rollei, Lomography), câmeras antigas e sugestões automáticas. Funciona sem internet: as fotos não saem do celular.

## O que faz

**Filmes**
- 209 filmes e estilos em 376 revelações (puxado −1, normal, +1, +2…), com intensidade, busca, favoritos e guia com a história e o uso de cada filme de marca.
- 24 câmeras prontas (descartável 90s, instantânea 70s, Lomo, Super 8, Cine Noite 800T, digicam 2003…).
- "Para você": detecta a cena, mede luz e cor e sugere filmes. Aceita pedidos escritos, como "praia anos 70".
- Mistura de dois filmes, comparação de 4 ou 9 lado a lado e troca deslizando em tela cheia.
- Importa `.cube` e HaldCLUT, e cria um filtro com as cores de outra foto.

**Edição**
- Luz, cor, curva de tons (geral, R, G e B) e ajuste separado de oito cores.
- Grão, halação, brilho difuso, vazamentos de luz, papel, filme vencido, borda queimada, VHS, poeira.
- Pessoa separada do fundo: desfocado, preto e branco, escurecido ou com outro filme.
- Apagar objetos com o dedo, textos, carimbos e adesivos, molduras, data, corte e giro.
- Toda edição fica guardada como negativo e pode ser reaberta com os ajustes.

**Câmera ao vivo:** foto e vídeo com o filme já aplicado, foco e claridade por toque, zoom, flash, temporizador, grade e proporções.

**Galeria:** álbuns, favoritas, apagar, enviar, revelar várias juntas com o mesmo filme e montar colagens (folha de contato, cabine, díptico, álbum, grade).

**Exportação:** JPG, PNG ou WEBP, qualidade, resolução e EXIF (sem a localização); ou vídeo de 4 segundos com o grão e a luz em movimento.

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
| `model/` | Edição (`EditState`, `Look`, `Grade`), catálogo de filmes, receitas de câmera |
| `render/` | Shader e renderizadores OpenGL ES 3.0, vídeo, molduras, carimbos, colagens, apagador |
| `camera/` | Sessão do CameraX: foco, zoom, disparo |
| `lut/` | Cubos de cor, curvas e cores separadas, importação, cópia de estilo |
| `smart/` | Análise da foto, detecção de cena, recorte de pessoas, recomendações |
| `data/` | Negativos, biblioteca pessoal, galeria, preferências, guia e exportação |
| `ui/` | Telas em Jetpack Compose |
| `ui/DesignTokens.kt`, `ui/kit/` | Cores, letras e medidas; régua de precisão, botões, folhas e ícones |
| `tools/` | Geradores dos LUTs e dos ícones |

O nome do pacote continua `com.littlerogger.lensphoto`, para atualizar por cima das versões anteriores.

Câmera ao vivo, prévia, miniaturas, vídeo e foto final usam o mesmo shader. Mistura, curvas e cores viram um único cubo, então não pesam na câmera. Enquanto a régua se move, a prévia é feita em 900 px, só com o valor mais recente; ao soltar, em 1600 px. A exportação usa a resolução original, em blocos de até 2048 px.

Para criar uma câmera nova, acrescente uma entrada em `model/Cameras.kt`. As páginas do guia ficam em `app/src/main/assets/guide.json`.

## Licenças

Os filtros em `app/src/main/assets/luts` são CC BY-SA 4.0; créditos em [LICENSE-LUTS.txt](app/src/main/assets/LICENSE-LUTS.txt). As licenças das letras (Inter, JetBrains Mono, Reenie Beanie, Special Elite) e dos ícones (Lucide) estão em [licenses/](licenses). A foto de exemplo do guia é "Chelsea", de Stéfan van der Walt (CC0). Os nomes de filmes e marcas são só descritivos, sem vínculo com os fabricantes.
