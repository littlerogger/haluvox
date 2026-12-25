/* Textos e escolhas das propostas. Para trocar uma foto, mude o arquivo em fotos/ e rode montar.py. */
const PAGINA = {
  p1: {
    atual: 2,
    rolos: ['kodak_portra_400', 'kodak_tri_x_400', 'fujifilm_superia_1600'],
    folha: [
      { foto: 'cobogo', mao: 'meio-dia no corredor' }, { foto: 'dunas', mao: 'vento o dia inteiro' }, { foto: 'mesa', mao: 'café e laranjas' }, { foto: 'lagoa', mao: 'água doce, lá embaixo' }, { foto: 'patio', mao: 'sombra redonda' }, { foto: 'laranja', mao: 'a última metade' },
      { foto: 'escada', mao: 'copiar maior!' }, { foto: 'araucaria', mao: 'seis da manhã' }, { foto: 'degraus', mao: 'contar os degraus' }, { foto: 'mata', mao: 'neblina até as dez' }, { foto: 'dunas', mao: 'a mesma duna' }, { foto: 'coqueiros', mao: 'só o contorno' },
      { foto: 'costa', mao: 'fim de tarde' }, { foto: 'centro', mao: 'do último andar' }, { foto: 'bar', mao: 'esta aqui!<br>copiar maior' }, { foto: 'balcao', mao: 'mesa da calçada' }, { foto: 'avenida', mao: 'seis e meia, trânsito' }, { foto: 'bar', mao: 'outra do bar', ajuste: { exposicao: -.18, halacao: .6 } },
    ],
    copias: [
      { i: 6, classe: 'a', prop: '4 / 5', texto: 'Rua, retrato direto, reportagem. Grão visível faz parte.' },
      { i: 2, classe: 'b', prop: '1 / 1', foco: [.72, .5], texto: 'O filme de retrato mais querido de hoje.' },
      { i: 14, classe: 'larga', prop: '2 / 1', texto: 'Noite, ginásio, festa. O grão aparece e ajuda.' },
      { i: 11, classe: 'c', prop: '4 / 5', foco: [.35, .5], texto: 'Guerras, protestos e bastidores de rock passaram por ele.' },
      { i: 0, classe: 'd', prop: '3 / 2', texto: 'Aceita erros enormes de exposição sem reclamar.' },
    ],
    bandeja: { foto: 'araucaria', filme: 'kodak_tri_x_400', foco: [.3, .5] },
  },
  p2: {
    cenas: ['cobogo', 'bar', 'mesa', 'costa', 'dunas', 'centro'],
    filmes: ['kodak_portra_400', 'fujifilm_velvia_50', 'kodak_tri_x_400', 'polaroid_time_zero_expired'],
    nove: ['kodak_portra_400', 'fujifilm_velvia_50', 'kodak_kodachrome_64', 'cinema_kodak_2383_print', 'kodak_tri_x_400', 'polaroid_px_70', 'lomography_redscale_100', 'ilford_delta_3200', 'polaroid_time_zero_expired'],
    nove4: ['kodak_portra_400', 'kodak_tri_x_400', 'cinema_kodak_2383_print', 'polaroid_px_70'],
    vidro: { foto: 'cobogo', filme: 'kodak_tri_x_400', foco: [.5, .12], ajuste: { exposicao: -.32, contraste: .5 }, comeca: 'vermelho', lista: [
      { id: 'nenhum', nome: 'Sem vidro', cor: 'transparent', efeito: 'O filme como ele vê, sem ajuda.' },
      { id: 'amarelo', nome: 'Amarelo', cor: '#E8C22E', efeito: 'Escurece o céu de leve. É o vidro de todo dia.' },
      { id: 'laranja', nome: 'Laranja', cor: '#E8842A', efeito: 'Céu mais fechado, parede quente mais clara.' },
      { id: 'vermelho', nome: 'Vermelho', cor: '#D0342C', efeito: 'Céu bem escuro e parede acesa. O mais dramático dos quatro.' },
      { id: 'verde', nome: 'Verde', cor: '#4E9A4A', efeito: 'Clareia as folhas e segura o que é vermelho.' } ] },
    gavetas: [
      ['Curve', 'Curva de tons', 'Geral, ou separada em vermelho, verde e azul.'], ['Drops', 'Oito cores, uma a uma', 'Matiz, saturação e luz de cada cor da foto.'],
      ['Mix', 'Mistura de dois filmes', 'Dois filmes somados na mesma foto.'], ['Sun', 'Queimar e segurar', 'O dedo na foto escurece ou clareia só aquele lugar.'],
      ['Person', 'Pessoa e fundo', 'Fundo desfocado, preto e branco, mais escuro ou com outro filme.'], ['Eraser', 'Apagar objetos', 'Passe o dedo e o fundo é reconstruído.'],
      ['Images', 'Várias fotos de uma vez', 'O mesmo filme em todas, com a luz acertada em cada uma.'], ['Collage', 'Colagens', 'Folha de contato, cabine, díptico, álbum e grade.'],
      ['Camera', 'Câmera ao vivo', 'Foto e vídeo com o filme já aplicado.'], ['Search', 'Pedido por escrito', 'Escreva “praia anos 70” e receba filmes que combinam.'],
      ['Frame', 'Molduras', 'Instantânea, filme 35mm, médio formato, slide, cinema e mais.'], ['Save', 'Envelope de negativos', 'Um arquivo com originais e ajustes, para abrir em outro celular.'],
    ],
  },
  p3: {
    filme: 'kodak_kodachrome_64', fotos: ['mesa', 'cobogo', 'costa', 'bar', 'escada'],
    maquete: {
      foto: 'mesa', foco: [.4, .5], filmes: ['kodak_portra_400', 'kodak_kodachrome_64', 'kodak_tri_x_400', 'polaroid_px_70'],
      doca: [['Film', 'Filmes'], ['Sliders', 'Ajustes'], ['Texture', 'Textura'], ['Crop', 'Quadro'], ['Brush', 'Retoque']],
      listas: { Quadro: ['Cortar', 'Moldura', 'Texto', 'Carimbos', '1:1', '4:5', '3:2', '16:9', 'Data'], Retoque: ['Apagar', 'Luz', 'Fundo', 'Queimar', 'Segurar'] },
      chamadas: [[37, 0], [65, 0], [85, 0], [100, 38], [0, 69], [100, 80], [0, 92]],
      legendas: [['Nome do filme', 'Toque para ler a história do filme, salvar como receita ou voltar à foto original.'], ['Desfazer e refazer', 'Cada passo da edição, para trás e para a frente.'], ['Exportar', 'Formato, qualidade, tamanho ou vídeo curto.'], ['Foto', 'Dois dedos aproximam. Segurar mostra o original. Um toque abre em tela cheia, e deslizar troca de filme.'], ['Grupos', 'Para você, câmeras, favoritos e uma aba por marca.'], ['Filmes e réguas', 'Em Ajustes e Textura, este espaço vira a régua. Segure a da Exposição para ver uma tira de teste.'], ['Cinco abas', 'O ponto embaixo do nome avisa que ali algo já mudou.']],
    },
  },
  rodape: `<div style="display:grid;gap:14px"><p>Imagens de teste feitas em 3D, no lugar das fotos reais. As cores são as do aplicativo.</p><p>Nomes de filmes e marcas são só descritivos, sem vínculo com os fabricantes. Tabelas de cor sob licença CC BY-SA 4.0: RawTherapee Film Simulation (Pat David, Pavlov Dmitry, Michael Ezra) e coleção cyangraphics (Marc Roovers, Juan Melara), adaptadas.</p></div><p class="ligacoes"><a href="#" data-falta="a política de privacidade">Privacidade</a><a href="#" data-falta="o seu e-mail de contato">Contato</a><a href="#" data-falta="o seu perfil">Instagram</a></p>`,
  sobre: {
    1: { nome: 'Folha de contato', ideia: 'O site é uma folha de negativos sobre a mesa. A pessoa passa a lupa, circula um quadro e amplia. O texto fica de lado e a foto fala.', publico: 'Quem já gosta de fotografia e escolhe um editor pelo resultado, não pela lista de funções.', forte: 'Atmosfera. É a proposta que mais parece um ensaio e a que melhor mostra o que os filmes fazem.', titulo: 'Toda foto guarda um negativo.', texto: 'Um laboratório de filme no celular. Escolha um quadro da folha e amplie.', fotos: [['cobogo', '6 fotos de dia, coloridas, na horizontal (3:2)'], ['escada', '6 fotos com luz e sombra fortes, para o preto e branco'], ['bar', '6 fotos de fim de tarde e noite, com luzes acesas'], ['araucaria', '1 foto com silhueta clara, para a bandeja'], ['mesa', '5 dessas em tamanho grande, com 2400 px ou mais']] },
    2: { nome: 'Bancada', ideia: 'O site já é o aplicativo funcionando. A pessoa troca o filme e gira a régua antes de baixar qualquer coisa.', publico: 'Quem nunca ouviu falar do Haluvox e quer ver em dez segundos se serve.', forte: 'Convence pela mão. A cor, o grão e a halação daqui são calculados na hora, com as tabelas do aplicativo.', titulo: 'Escolha o filme depois da foto.', texto: 'Arraste a agulha, troque o filme e gire a régua. A conta de cor é a mesma do aplicativo.', fotos: [['cobogo', '1 foto de sol forte com céu azul'], ['bar', '1 foto de noite com lâmpadas ou letreiro'], ['mesa', '1 foto de interior com luz de janela'], ['costa', '1 fim de tarde'], ['dunas', '1 paisagem clara'], ['centro', '1 retrato: hoje não há nenhum, e é o que mais falta']] },
    3: { nome: 'Manual técnico', ideia: 'O site é o manual que viria na caixa de uma câmera mecânica: tabela, desenho cotado e legenda numerada.', publico: 'Quem compara antes de escolher: gente de filme, de câmera antiga e de ficha técnica.', forte: 'Confiança. Tudo o que está escrito pode ser conferido no aplicativo, filme por filme. Tem versão em papel claro.', titulo: 'Filme por filme, número por número.', texto: 'Manual do Haluvox: as emulsões, as réguas do editor, os formatos de saída e o caminho que a luz faz até virar cópia.', fotos: [['mesa', '1 foto de cena parada, com várias cores, para a amostra'], ['cobogo', '1 foto de sol forte'], ['costa', '1 fim de tarde'], ['bar', '1 foto de noite'], ['escada', '1 foto com textura e sombra']] },
  },
};
