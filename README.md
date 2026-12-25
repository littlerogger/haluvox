# Haluvox

Câmera e editor de fotos para Android com simulação de filmes analógicos (Kodak, Fujifilm, Polaroid, Ilford, Agfa, Rollei, Lomography), câmeras antigas e sugestões automáticas. As fotos não saem do celular: a internet só é usada para o app se atualizar.

## O que faz

**Filmes**
- 209 filmes e estilos em 376 revelações (puxado −1, normal, +1, +2…), com intensidade, busca, favoritos e guia com a história e o uso de cada filme de marca. As receitas de cor sem um filme por trás ficam em "Laboratório".
- Cada filme de marca traz o próprio corpo (grão, halação, brilho), que engrossa ao puxar. O que a pessoa muda à mão continua valendo.
- Vidro amarelo, laranja, vermelho ou verde na lente, para filme preto e branco.
- 24 câmeras prontas (descartável 90s, instantânea 70s, Lomo, Super 8, Cine Noite 800T, digicam 2003…).
- "Para você": detecta a cena, mede luz e cor e sugere filmes. Aceita pedidos escritos, como "praia anos 70".
- Mistura de dois filmes, comparação de 4 ou 9 lado a lado e, em tela cheia, deslizar para passar pelos filmes da aba aberta.
- Importa `.cube` e HaldCLUT, e cria um filtro com as cores de outra foto.

**Edição**
- Luz, cor, curva de tons (geral, R, G e B) e ajuste separado de oito cores.
- Grão, halação, brilho difuso, vazamentos de luz, papel, filme vencido, borda queimada, VHS, poeira. Cada negativo tem o seu desenho de defeitos; tocar de novo em um deles sorteia outro.
- Tira de teste: segurar a régua da Exposição mostra a foto em cinco exposições.
- Queimar e segurar: com o dedo na foto, o lugar escurece ou clareia aos poucos, como no ampliador.
- Pessoa separada do fundo: desfocado, preto e branco, escurecido ou com outro filme.
- Apagar objetos com o dedo, textos, carimbos e adesivos, molduras, data, corte e giro.
- Toda edição fica guardada como negativo e pode ser reaberta com os ajustes.

**Câmera ao vivo:** foto e vídeo com o filme já aplicado, foco e claridade por toque, zoom, flash, temporizador, grade e proporções.

**Galeria:** álbuns, favoritas, apagar, enviar, revelar várias juntas com o mesmo filme (ou iguais a uma foto-guia, com correção de luz e cor em cada uma) e montar colagens (folha de contato, cabine, díptico, álbum, grade).

**Exportação:** JPG, PNG ou WEBP, qualidade, resolução e EXIF (sem a localização); ou vídeo curto, com o grão e a luz em movimento ou com a foto surgindo no papel, na bandeja do laboratório.

**Envelope de negativos:** um `.zip` com fotos originais, ajustes, receitas e filtros, para guardar no Drive ou no computador e abrir em outro celular. Fica em Preferências.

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
2. Escreva as novidades em `novidades.md`; a primeira linha aparece no convite dentro do app.
3. Envie para a `main`. O GitHub testa, assina e publica em *Releases*, e os celulares recebem a atualização de lá.

A assinatura usa os segredos `HALUVOX_CHAVE` e `HALUVOX_SENHA` do repositório. Se a chave se perder, os celulares não aceitam mais atualizações.

## Organização

| Pasta | Conteúdo |
|---|---|
| `model/` | Edição (`EditState`, `Look`, `Grade`), catálogo de filmes, receitas de câmera |
| `render/` | Shader e renderizadores OpenGL ES 3.0, vídeo, molduras, carimbos, colagens, apagador |
| `camera/` | Sessão do CameraX: foco, zoom, disparo |
| `lut/` | Cubos de cor, curvas e cores separadas, importação, cópia de estilo |
| `smart/` | Análise da foto, detecção de cena, recorte de pessoas, recomendações |
| `data/` | Negativos, envelope, biblioteca pessoal, galeria, preferências, guia e exportação |
| `ui/` | Telas em Jetpack Compose |
| `ui/DesignTokens.kt`, `ui/kit/` | Cores, letras e medidas; régua de precisão, botões, folhas e ícones |
| `tools/` | Geradores dos LUTs, do corpo dos filmes e dos ícones |

Câmera ao vivo, prévia, miniaturas, vídeo e foto final usam o mesmo shader. Mistura, curvas e cores viram um único cubo, então não pesam na câmera. Enquanto a régua se move, a prévia é feita em 900 px, só com o valor mais recente; ao soltar, em 1600 px. A exportação usa a resolução original, em blocos de até 2048 px.

O acaso de cada negativo (`Chance`) só muda sementes no shader: a mesma edição sempre dá a mesma foto. As passadas de queimar e segurar viram um mapa pequeno, somado à exposição antes do filme.

Para criar uma câmera nova, acrescente uma entrada em `model/Cameras.kt`. As páginas do guia ficam em `app/src/main/assets/guide.json`.

## Licenças

Os filtros em `app/src/main/assets/luts` são CC BY-SA 4.0; créditos em [LICENSE-LUTS.txt](app/src/main/assets/LICENSE-LUTS.txt). As licenças das letras (Inter, JetBrains Mono, Reenie Beanie, Special Elite) e dos ícones (Lucide) estão em [licenses/](licenses). A foto de exemplo do guia é "Chelsea", de Stéfan van der Walt (CC0). Os nomes de filmes e marcas são só descritivos, sem vínculo com os fabricantes.
