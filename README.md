# Rascunho de Frases

App Android (Java) para guardar frases em inglês do dia, com editor de texto formatado, leitor de texto de imagens (OCR), correção de digitação, tradução linha a linha e explicações em inglês com o ChatGPT, e contador de metas. Também tem **versão para computador** (Windows, Mac e Linux), e os dois ficam iguais pela **sincronização no Cloudflare**.

## Instalar e atualizar

1. Abra a aba **Releases** deste repositório no celular.
2. Baixe o arquivo `RascunhoDeFrases-v1.0.N.apk` da versão mais nova e abra.
3. Na primeira vez o Android pede para permitir "instalar apps desconhecidos" para o navegador ou para o gerenciador de arquivos.

Cada versão nova **instala por cima da antiga** e mantém as frases e as configurações, porque todas são assinadas com a mesma chave. O próprio app procura versões novas uma vez por dia e em **Configurações → Atualizações → Verificar atualizações**.

## Compilação automática (GitHub Actions)

A cada `push` o GitHub compila o APK assinado. O arquivo fica na aba **Actions**, dentro da execução, em *Artifacts*. Na branch padrão, o GitHub também cria uma versão em **Releases**, que é onde o app procura atualizações.

### Configurar uma única vez: segredo `SIGNING_PASSWORD`

A chave de assinatura está no repositório, mas criptografada (`signing/release.jks.enc`). O GitHub precisa da senha para abri-la:

1. No repositório: **Settings → Secrets and variables → Actions → New repository secret**.
2. Em *Name*, escreva `SIGNING_PASSWORD`.
3. Em *Secret*, cole a senha que você recebeu.
4. Salve. Depois vá em **Actions → Compilar APK → Run workflow** (ou faça um novo push).

> Guarde essa senha num lugar seguro. Sem ela não dá para assinar versões novas, e uma versão com outra chave **não instala por cima** da que já está no celular: seria preciso desinstalar e perder as frases.

## Funções

- **Editor formatado** (fica recolhido no topo): negrito, itálico, sublinhado, tachado, cor da letra, cor de fundo (marca-texto), tamanho e "Mais cores". Selecione com o seletor do Android (uma letra, uma palavra ou o texto todo) e toque no estilo ou na cor; dá para pôr uma cor diferente em cada letra e combinar vários estilos. Sem nada selecionado, o estilo vale para o que você digitar em seguida. Depois de formatar uma seleção, o que você digitar ao lado dela volta ao estilo padrão (digitar no meio de uma palavra formatada continua com o estilo dela). A barra de formatação e o botão Salvar ficam logo acima do teclado. Tem desfazer e refazer.
- **Câmera (OCR)**: ícone no topo, ao lado do fone do Treino. A tela abre na escolha entre **Câmera** (tirar uma foto) e **Galeria** (escolher uma imagem); depois é só tocar nas linhas que quer extrair. Quando o texto é encontrado, a imagem abre em **tela cheia** (o botão no canto da imagem entra e sai da tela cheia; o Voltar também sai), já aproximada na parte com texto, e dá para ampliar com dois dedos; o botão **Lista** mostra os mesmos textos em letra grande para marcar. Se o Android fechar a tela enquanto a câmera está aberta, ou se você girar o celular, a foto e a seleção são recuperadas. Se forem legendas empilhadas, ative **Juntar linhas da legenda numa frase** para virarem uma frase só, com espaços. O leitor (PP-OCR) roda no próprio aparelho, sem internet, e foi feito para texto em cima de foto. Depois de ler, o app arruma sozinho os enganos comuns: letras e riscos soltos, maiúsculas do nada no meio da frase, "l" no lugar de "I" e palavras coladas. Nomes, siglas e gírias ficam como estão. **Duas fotos**: quando a legenda do streaming continua na cena seguinte, toque em **2ª foto** (ou marque duas na galeria, ou compartilhe duas com o app) e o texto da segunda completa a frase da primeira. Com duas de uma vez, a mais antiga é o começo; os botões em cima da imagem mudam de foto, trocam a ordem e tiram uma delas. As reticências que só ligam uma parte à outra ("I knew…" / "…you'd come") saem.
- **Corretor**: antes de salvar, o app sugere correções e você escolhe quais aceitar. Em **Configurações → Correção antes de salvar → Corretor**, um menu escolhe qual usar:
  - **Sem internet** (o usado quando não há chave da OpenAI): palavras (vocabulário de cerca de 280 mil palavras em inglês), espaços, pontuação, maiúsculas e gramática, no próprio aparelho e sem gastar nada. "hello ,my friend .how  are you" vira "Hello, my friend. How are you?", e "she dont like it" vira "She doesn't like it.". Gírias como "gonna" e "ain't" ficam, e uma expressão de duas palavras ("take off") não ganha ponto. Ele não entende o contexto: um erro que forma outra palavra certa ("form" no lugar de "from") e as vírgulas que dependem do sentido podem passar.
  - **IA (ChatGPT)**: entende o contexto e corrige os erros de digitação, sem mudar gírias nem o estilo. Precisa da chave e gasta tokens.
  - **Desligado**: salva como você escreveu.
- **Tradução linha a linha** (ChatGPT, opcional): ligada em **Configurações → Auxílio de aprendizado → Tradução linha a linha**, aparece o botão de tradução entre o alto-falante e a contagem de frases. Tocar nele faz a tradução linha a linha das frases que ainda não têm (as que já têm nunca vão de novo para a API). Feita para quem está começando no inglês:
  - **Primeiro o que a pessoa quis dizer:** cada frase vai sozinha para o ChatGPT, que lê ela inteira e escreve para si, numa frase, o que quem fala quis dizer (a intenção, não as palavras). A tradução, os blocos e as explicações seguem esse sentido. Essa frase não aparece no app.
  - **No seu nível de inglês:** em **Configurações → Auxílio de aprendizado → Nível de inglês** escolha de **A1** (não sei nada, o padrão) a **C2** (quase nativo). Do A1 ao B1, **toda palavra da frase** tem tradução e explicação, em português simples; do B2 em diante, só o que não é básico (phrasal verbs, expressões, sentidos difíceis). O nível vale também para o **Entender significado** e o **Meaning**. Mudar o nível não muda as frases já traduzidas: use **Refazer**.
  - **A frase natural primeiro:** o ChatGPT escreve a tradução natural, como uma boa legenda em português, com todos os sentidos da fala e cada palavra no sentido da cena ("We need to move" quando alguém está chegando → "Precisamos sair daqui", nunca "nos mudar"). Palavrão vira um palavrão de mesma força, no mesmo lugar ("all the fuckin' padlocks?" → "tantos malditos cadeados?").
  - **Blocos na ordem do português:** a frase é dividida em blocos curtos, e embaixo de cada um, no azul do app, vem o português daquele bloco. Lidos em ordem, os blocos são a própria frase natural, e nenhum fica sem português.
    - **Quando a ordem muda:** as palavras que o português diz em outra ordem ficam juntas no mesmo bloco ("walking home." → "indo para casa a pé."), para nenhum português ficar embaixo do inglês errado.
    - **Ao pé da letra:** phrasal verbs, idioms, gírias e expressões ficam inteiros num bloco, em laranja, traduzidos pelo sentido ("I'll pass" → "Não, valeu"). Embaixo, numa linha cinza pequena, vem a tradução ao pé da letra, para mostrar por que não dá para traduzir palavra por palavra ("broke down" → "enguiçou", ao pé da letra "quebrou para baixo"). Quando o ao pé da letra é igual à tradução, a linha não aparece.
    - **Tocar num bloco** (no computador, passar o mouse) destaca o bloco e o pedaço dele na frase natural. No celular, o toque também copia a frase, como antes, e o destaque some em 3 segundos.
  - **"Como entender", palavra por palavra:** cada item traz a palavra em inglês, a tradução dela **nesta frase** e uma explicação curta ("home: para casa — Indica o destino"). Phrasal verbs, idioms e expressões ficam num item só, com o sentido do conjunto, mesmo separados ("let ... down: decepcionar"). Palavras que o português não diz, como o "Does" de uma pergunta, têm a explicação do que fazem na frase.
  - **A frase natural** em português vem embaixo de todos os blocos, separada por uma linha fina, quando ela é diferente do que já está embaixo dos blocos (por exemplo, quando a ordem muda; a mesma tradução não aparece duas vezes).
  - **Frases com várias frases** (legendas costumam ter): os blocos, a frase natural e o "como entender" cobrem todas, da primeira à última palavra. As falas são lidas como diálogo de filme ou série, com o sentido e o tom que têm na fala, e a ironia vira o que a pessoa quis dizer ("Took you long enough" → "Até que enfim").
  - **Conferência da resposta:** cada tradução é conferida duas vezes antes de aparecer.
    - **A montagem**, pelo próprio app: os blocos cobrem a frase inteira, juntos formam a frase natural, nenhum "não" se perdeu e, do A1 ao B1, toda palavra tem explicação.
    - **O sentido**, por um segundo pedido ao ChatGPT, que relê a frase em inglês, corrige as explicações erradas e diz se a tradução não quer dizer a mesma coisa.
    - Com um problema, a frase vai de novo, com o aviso do que veio errado, até 2 vezes. Se continuar faltando um pedaço, ela fica sem tradução (meia tradução ensina errado) e dá para tentar de novo. Uma tradução bem mais curta que o inglês só fica de fora quando a conferência diz que falta mesmo alguma coisa.
    - Uma falha que passa sozinha (a internet caiu, a OpenAI está ocupada, a resposta não coube) não deixa mais a frase sem tradução: o app pede de novo até 2 vezes antes de avisar. A conferência diminui muito os erros, mas o ChatGPT ainda pode errar: se algo não fizer sentido, use **Refazer**.
  - **Como entender** aparece em cinza e itálico, embaixo da frase natural.
  - Frases traduzidas por outras versões continuam como estavam; para traduzir de novo, use **Refazer a tradução linha a linha**. Tocar de novo no botão enquanto traduz para; com todas já traduzidas, o botão oferece **Refazer a tradução linha a linha de todas**. Para refazer uma frase só ou tirar a tradução, segure a frase.
  - **Refazer a tradução linha a linha** numa frase já traduzida pede **outra tradução possível**: o ChatGPT recebe a tradução que não fez sentido e procura outro sentido (uma palavra com outro significado, uma expressão lida de outro jeito) ou, se não houver outro, explica do mesmo jeito com um português mais claro. O **Refazer de todas** continua traduzindo do zero.
  - **Tradução linha a linha automática** (opcional, em **Configurações → Auxílio de aprendizado**): com ela ligada, cada frase nova vai para o ChatGPT logo depois de salvar e já aparece traduzida, sem tocar no botão. Frases salvas uma atrás da outra são traduzidas na ordem. Se a tradução falhar (sem internet, OpenAI ocupada, resposta errada ou app fechado no meio), a frase fica guardada numa fila e o app tenta de novo sozinho, também ao ser aberto outra vez. As frases que já estavam na lista continuam pelo botão. Ligar a automática liga a tradução linha a linha; desligar a tradução linha a linha desliga a automática. Gasta tokens a cada frase nova (cerca de US$ 0,001 cada).
- **Meaning** (ChatGPT): em frases com uma palavra ou expressão em **negrito** ou **sublinhada**, segure a frase e escolha **Meaning (em inglês)**. A explicação do que ela quer dizer naquela frase, em inglês simples e didático, com um exemplo, aparece embaixo da frase, em itálico cinza (a expressão em laranja).
- **Definição em inglês** (ChatGPT, opcional): ligada em **Configurações → Auxílio de aprendizado → Definição em inglês**, cada frase nova vem com o **How to understand** no lugar da tradução em português: a frase inteira num inglês mais fácil (**In other words**) e a definição, em inglês, das palavras e expressões, no seu nível. Ligar a definição desliga a tradução automática, e ligar a tradução automática desliga a definição. As frases já traduzidas continuam com a tradução; para trocar uma, abra o menu da frase → **Trocar pela definição em inglês**. No mesmo menu dá para **refazer** ou **tirar** a definição.
- **Explicar estrutura em partes (Inglês)** (ChatGPT, opcional): ligada em **Configurações → Auxílio de aprendizado**, cada frase nova vem com o **Structure in parts** embaixo: nada é traduzido, e a frase é separada em partes (phrasal verbs, expressões, colocações, formas verbais), cada uma com o que ela é, por exemplo *(phrasal verb)* ou *(collocation)*, e a explicação em inglês no seu nível. Uma segunda leitura confere as explicações. Funciona no lugar da **Definição em inglês** e da tradução automática (ligar uma desliga as outras). Para uma frase que já está na lista, use o menu dela.
- **Identificador de expressões** (opcional): ligado em **Configurações → Auxílio de aprendizado → Identificador de expressões**, as expressões, phrasal verbs, idioms e gírias que a tradução linha a linha marcou (as partes em laranja) ficam sublinhadas, no inglês em cima e no português embaixo. Ele só faz isso: não manda nada para o ChatGPT nem gasta tokens. Ligar o Identificador liga também a tradução linha a linha.
- **Selecionador de contexto** (ChatGPT, opcional): ligado em **Configurações → Auxílio de aprendizado → Selecionador de contexto**, dá para selecionar qualquer parte da frase: uma palavra, uma letra, um pedaço da palavra ou uma parte maior. No menu da seleção aparece **Entender significado**, que abre um pop-up quadrado, em cinza claro e itálico. Em **Explicações do Selecionador em** escolha **Português (Brasil)** ou **Inglês**:
  - **Explicação com gramática**: no mesmo menu da seleção, explica a gramática da parte marcada: o nome da estrutura, como ela se forma, por que foi usada ali e um exemplo. Se a parte marcada for só um pedaço (“turned” em “turned it down”), explica a estrutura inteira. Vem sempre em inglês, no seu nível, mesmo com o Selecionador em português.
  - **Português (Brasil)**: a tradução da parte marcada e uma explicação simples e didática da estrutura, em português.
  - **Inglês**: sem tradução, só a explicação, toda em inglês simples.
  - O ChatGPT lê a frase inteira e primeiro acha a estrutura de que a parte marcada faz parte ("turned" em "turned down", "let" em "let ... down"), que tem de estar mesmo na frase. Um segundo pedido confere a resposta e corrige o que estiver errado antes de ela aparecer. Leva alguns segundos e custa em torno de US$ 0,0005.
  - **Se a parte marcada for só um pedaço** de uma estrutura maior (como "take" de "take off"), o pop-up mostra primeiro a estrutura completa, e a explicação ajuda a reconhecê-la e entender o que ela quer dizer.
  - No celular, segure o texto para selecionar e arraste as alças; tocar na frase continua copiando.
- **Só um dos dois de cada vez**: o Identificador de expressões e o Selecionador de contexto não ficam ligados juntos. Ligar um desliga o outro.
- **Gerador de exemplos de uso** (ChatGPT, opcional): ligado em **Configurações → Auxílio de aprendizado → Gerador de exemplos de uso**, aparece o ícone do gerador (só o ícone, para não ocupar espaço) ao lado de **Frases** (no celular) ou da contagem de frases (no computador). Na tela do gerador:
  - **Palavra / Expressão / Phrasal verb**: por exemplo "pick", "back away" ou "get off your high horse".
  - **Definição** (opcional, em inglês): os exemplos ficam todos dentro dessa definição. Se ela estiver errada para a palavra, não estiver em inglês ou a palavra não existir, nenhum exemplo é gerado e o app mostra o porquê, para o estudante não aprender errado.
  - **Sem definição, o app ensina:** cada significado comum da palavra vem num cartão, em inglês e no seu nível, com o que ela é naquele significado (*adjective*, *verb*, *phrasal verb*…), a transcrição fonética, a definição completa e **How to use it** (as preposições que vão junto, se é informal, se o phrasal verb se separa, um erro comum). O ChatGPT pensa antes de responder, e um segundo pedido relê as definições e os exemplos, corrige o que estiver errado e tira um significado que a palavra não tem.
  - **Quantidade de exemplos** (1 a 20): com definição, é o total; sem definição, os exemplos vêm separados por significado (até 6) e a quantidade vale para cada um.
  - Depois de gerar, a tela mostra só os exemplos, numerados ("1 - …", "2 - …"), em itálico, do mais curto e fácil ao mais longo e difícil. A palavra ou expressão pedida fica sublinhada ou em negrito, e os exemplos vêm na cor escolhida (em **Destaque da expressão nos exemplos** e **Cor dos exemplos**). Tocar num exemplo copia o texto; **Nova busca** volta aos campos.
  - **▶** em cada exemplo: ouve o exemplo com a voz do ElevenLabs (gasta créditos só na primeira vez). O **ícone do Anki** ao lado faz um card do exemplo: veja [Anki](#anki).
  - **Ícone de tradução** em cada exemplo: pede a tradução linha a linha daquele exemplo ao ChatGPT. O exemplo fica dividido em blocos, cada um com o português logo embaixo (a expressão pedida em laranja), com o ao pé da letra como nas frases da lista. A frase natural aparece embaixo quando a ordem muda, e depois vem o "como entender". Tocar num bloco destaca o pedaço dele na frase natural. Tocar de novo esconde; tocar mais uma vez mostra de novo sem gastar tokens. A tradução não fica guardada: some ao fazer uma nova busca. Cada exemplo traduzido custa em torno de US$ 0,001.
  - **Cor dos exemplos**: as sete cores prontas, uma **paleta** com 60 cores (12 tons, do mais claro ao mais escuro) ou qualquer outra cor (no computador, em **Outra cor**; no celular, pelo **Código da cor**, como 0E7490). Uma prévia mostra como fica, e uma cor clara demais avisa que pode ficar difícil de ler no fundo branco.
  - Tudo vai e volta em inglês. Cada busca custa em torno de US$ 0,0001 a 0,0005 (medido com a API de verdade); com 20 exemplos para cada significado, chega perto de US$ 0,002. Sem definição, a busca gasta mais, porque o ChatGPT pensa antes e as definições são conferidas; o gasto aparece no consumo do ChatGPT.
- **Contadores do dia**: total, aprendidas e taxa de aprendizado, comparados com a meta diária (10 por padrão, muda em Configurações). Tocar neles esconde o cartão; a barra **Meta do dia**, que fica no lugar, mostra de novo.
- **Zerar contagem**: em **Configurações → Contadores**, o botão **Zerar** de **Hoje** zera os números do dia e o de **Todos os tempos** zera tudo (e o dia junto). Nenhuma frase é apagada: os números só voltam a contar a partir daquele momento. Com a sincronização ligada, zera no computador também.
- **Apagar frases**: em **Configurações → Apagar frases**:
  - **Frases de um dia → Escolher dia** mostra os dias que têm frases na lista ("Hoje", "Ontem", "Sexta-feira, 11 de dezembro"), cada um com quantas frases tem. Escolha o dia e confirme.
  - **Frases de todos os dias → Apagar todas** apaga todas as frases da lista, depois de confirmar.
  - As frases apagadas saem da lista e do total, como **Apagar** numa frase. As já marcadas como aprendidas não são apagadas e continuam contando. Com a sincronização ligada, somem no computador também.
- **Botão Apagar** em cada frase:
  - **Frase aprendida**: continua no total e soma +1 em aprendidas.
  - **Apagar**: para frase com erro de digitação. Sai do total e não conta como aprendida.
- **Tocar** numa frase copia ela. **Segurar** abre o menu da frase:
  - **Escutar áudio** (só com o áudio ligado, veja abaixo).
  - **Tradução linha a linha** / **Refazer a tradução linha a linha** e **Tirar a tradução linha a linha** (com a tradução linha a linha ligada), **Meaning (em inglês)** e **Tirar o meaning**.
  - **Revisar gramática e pontuação**: escolha **ChatGPT**, **Claude** ou **Gemini**. A frase vai com um pedido em inglês para a IA corrigir erros de gramática, ortografia e pontuação (se houver), mantendo o seu jeito de escrever, e explicar cada mudança. A resposta vem em inglês.
  - **Significado do negrito** (só em frases com negrito): pede à IA o significado da expressão em negrito naquele contexto. Se a expressão estiver errada ou incompleta (por exemplo, faltou uma palavra ou a preposição está errada), a IA corrige e mostra a expressão completa e a frase corrigida, com mais 2 exemplos. Pedido e resposta em inglês.
  - **Informações**: a data e a hora em que a frase foi adicionada.

  Com o app da IA instalado no celular, a frase vai direto para ele. Sem o app, abre o site (ChatGPT e Claude já abrem com o pedido escrito). O pedido também fica copiado: se o app ou o site não preencher sozinho (o Gemini não preenche), é só colar e enviar.
- **Áudio das frases** (ElevenLabs): ligado em **Configurações → Áudio das frases**, aparece um alto-falante ao lado da contagem de frases. Tocar nele baixa o áudio de todas as frases da lista (tocar de novo enquanto baixa para). Para ouvir uma frase, segure-a e escolha **Escutar áudio**. A voz é escolhida nas configurações. Cada frase vira um arquivo mp3 com o texto no nome, na pasta escolhida em **Configurações → Áudio das frases → Pasta dos áudios**. Desligado, o alto-falante some.
- **Enviar ao Anki** (ícone do Anki, ao lado do gerador de exemplos): transforma em cards todas as frases da lista que têm **tradução linha a linha**. Para enviar uma só, use **Enviar ao Anki** no menu da frase. Veja [Anki](#anki).
- **Treino** (fone ao lado da câmera; no computador, Ctrl+T): todas as frases da lista que já têm áudio, sem tradução nem explicação, na mesma ordem da lista (a mais nova em cima). O play no meio, embaixo, toca todas, de cima para baixo; o ▶ de cada frase toca só ela. A frase que está tocando fica com o contorno azul, e a lista acompanha sozinha. Ver [Treino](#treino).
- **Tema** (no celular e no computador, em **Configurações → Aparência → Tema**): **Claro**; **Preto AMOLED**, com o fundo preto de verdade (#000000), que poupa bateria em tela AMOLED; ou **Automático**, que segue o sistema (Preto AMOLED no modo escuro). No preto, as cores escolhidas para o texto aparecem mais claras e o marca-texto mais escuro, só na tela: a cor guardada na frase não muda. Cada aparelho tem o seu tema.
- **Bloqueio** com PIN de 4 dígitos e, se quiser, biometria (Configurações → Segurança → Bloquear o app).
- **Enviar frase p/ app**: em qualquer app, selecione um texto e escolha **Enviar frase p/ app** no menu de copiar e colar do Android (às vezes fica dentro dos três pontinhos ⋮). O app abre com a frase no editor, numa linha só. Funciona bem com a tela dividida: a frase cai direto no app ao lado.
- **Tela dividida** com outros apps: ícone ao lado de Configurações na tela inicial. Em **Configurações → Tela dividida → App padrão (opcional)** dá para escolher um app que abre direto ao lado (ou segure o ícone da tela inicial); sem app padrão, o app pergunta qual abrir. Também funciona pelos apps recentes do Android (a partir do Android 12L o app abre o outro sozinho; antes disso, use os apps recentes).

## App de computador (Windows, Mac e Linux)

O mesmo app, com a mesma cara e as mesmas animações, para usar no computador. Fica na pasta `desktop/`.

**Instalar:** na aba **Releases**, abra a versão **Computador 1.0.N** mais nova e baixe o arquivo do seu sistema:

- **Windows**: `Rascunho-de-Frases-…-win-x64.exe`. Se aparecer o aviso azul do Windows, clique em **Mais informações → Executar assim mesmo** (o app não tem certificado pago da Microsoft).
- **Mac**: `…-mac-arm64.dmg` (Mac com chip Apple: M1, M2…) ou `…-mac-x64.dmg` (Mac com Intel). Arraste para **Aplicativos**. Na primeira vez, clique com o botão direito no app → **Abrir** (se o Mac não deixar, vá em **Ajustes do Sistema → Privacidade e Segurança → Abrir mesmo assim**).
- **Linux**: `.AppImage` (marque como executável e abra) ou `.deb`.

Para atualizar, é só instalar a versão nova por cima: as frases continuam. O app avisa quando sai uma versão nova (**Configurações → Atualizações**).

**Diferenças do celular:**

- **Copiar para o ChatGPT**: ao clicar numa frase com palavras em **negrito**, o app copia assim: `I **really** mean it`. O ChatGPT (e outros chats) mostra essas palavras em negrito. Para colar no Word, Google Docs ou e-mail com a formatação completa (cores, sublinhado), escolha **Configurações → Copiar frases → Com formatação**. O "Copiar" do botão direito segue a mesma escolha.
- **Enviar frase p/ app**: copie um texto em qualquer programa e aperte **Ctrl+Alt+F** (no Mac, **Cmd+Option+F**): o app aparece com a frase no editor. O atalho muda em Configurações.
- **Leitor de texto (OCR)**: cole uma imagem (**Ctrl+V**), arraste um arquivo de imagem para a janela ou abra pelo botão da câmera. Também tem zoom e a lista em letra grande. Para uma legenda em duas partes, use **2ª imagem** (ou abra/arraste duas de uma vez): a segunda completa a frase da primeira, como no Android.
- **Menu da frase**: abre com o botão direito ou segurando o clique sobre a frase. Os itens **Tradução linha a linha** e **Meaning**, e o botão de tradução ao lado da contagem, funcionam como no celular. Com o **Selecionador de contexto** ligado, selecione uma parte da frase com o mouse: aparecem os botões **Entender significado** e **Explicação com gramática** perto da seleção (eles também ficam no topo do menu do botão direito). **Revisar gramática e pontuação** e **Significado do negrito** abrem o ChatGPT ou o Claude no navegador já com o pedido; o Gemini abre vazio: cole o pedido com **Ctrl+V** (no Mac, **Cmd+V**) e envie.
- **Atalhos**: **Ctrl+Enter** salva, **Ctrl+B / I / U** formatam, **Ctrl+Z / Ctrl+Y** desfazem e refazem.
- **Janela**: o botão de tela dividida põe o app na metade direita da tela; o alfinete deixa o app sempre por cima das outras janelas.
- **Iniciar com o Windows**: em **Configurações → Janela**. O app abre minimizado quando você liga o computador, e o atalho **Ctrl+Alt+F** já fica funcionando. No Mac a opção se chama **Abrir ao ligar o Mac**.

## Sincronizar celular e computador (Cloudflare)

As frases (com a tradução linha a linha e o meaning), a meta diária e o "zerar contagem" ficam iguais no celular e no computador. A chave da OpenAI, o consumo de tokens, o PIN e as outras configurações continuam separados em cada aparelho.

O servidor do app, `https://rascunho-sync.limuddvarim.workers.dev`, **já vem preenchido** nos dois apps. Para ligar, só falta um código:

1. No celular: **Configurações → Sincronização → Sincronizar com o computador**, toque em **Gerar código novo** e em **Salvar e sincronizar**.
2. Ainda no celular, toque em **Copiar código** e passe o código para o computador (digite ou mande para você mesmo de um jeito seguro).
3. No computador: **Configurações → Sincronização**, cole o código no campo **Código de sincronização** e clique em **Salvar e sincronizar**.

Também dá para fazer ao contrário: gerar o código no computador e colar no celular.

Com o app aberto, os dois sincronizam logo depois de cada mudança e a cada minuto. Se o mesmo item mudar nos dois aparelhos, fica a mudança mais nova. Sem internet, nada se perde: vai na próxima vez.

> O código é a chave das suas frases: quem tiver o código consegue ler e mudar as frases. Não mande para ninguém. Para trocar, gere um código novo num aparelho e coloque o mesmo no outro (as frases vão de novo para o espaço novo).

### O servidor

O código do servidor fica na pasta `cloudflare/` e roda na conta do Cloudflare do dono do repositório. O GitHub Actions (**Publicar sincronização no Cloudflare**) publica de novo sozinho sempre que algo muda nessa pasta, usando os segredos `CLOUDFLARE_API_TOKEN` e `CLOUDFLARE_ACCOUNT_ID` (**Settings → Secrets and variables → Actions**).

**Usar outro servidor (opcional):** publique o mesmo código em outra conta do Cloudflare (token com o modelo **Edit Cloudflare Workers** e o Account ID nos dois segredos acima; depois **Actions → Publicar sincronização no Cloudflare → Run workflow**) e cole o endereço novo em **Endereço do servidor** nos dois apps. Para voltar ao servidor do app, apague o campo (vazio volta ao padrão) ou use **Usar o padrão**.

## ChatGPT (API da OpenAI)

A correção de digitação, a tradução linha a linha, o meaning, o Selecionador de contexto e o Gerador de exemplos de uso usam o ChatGPT pela API da OpenAI, **sempre com o modelo `gpt-6-luna`** (o mais barato da OpenAI). A tradução e as explicações usam o raciocínio do modelo e uma segunda leitura, que confere a resposta; a correção de digitação e os exemplos, não. A tradução manda uma frase por pedido, 4 ao mesmo tempo. Uma frase traduzida leva de 10 a 20 segundos e custa em torno de US$ 0,001 (medido com a API de verdade).

1. Crie uma chave em [platform.openai.com](https://platform.openai.com/api-keys) → **API keys**. A conta precisa ter créditos (**Billing**); o uso é cobrado pela OpenAI.
2. No app: **Configurações → ChatGPT (API da OpenAI) → Chave da API da OpenAI**, cole a chave e salve. O app confere a chave na OpenAI (sem gastar tokens) antes de guardar. A chave da Anthropic das versões antigas não serve mais.
3. Em **Configurações → Auxílio de aprendizado**, ligue o que quiser: **Tradução linha a linha** (e, se quiser, a **automática**), **Definição em inglês** ou **Explicar estrutura em partes (Inglês)**, **Identificador de expressões** ou **Selecionador de contexto** (um dos dois) e **Gerador de exemplos de uso**.

A chave fica guardada criptografada no aparelho (no celular, pelo Android Keystore) e só é enviada para `api.openai.com`, junto com a frase. Sem chave, o app funciona normalmente, sem tradução nem meaning, e a correção é a do corretor **Sem internet**.

### Consumo do ChatGPT

Em **Configurações → Consumo do ChatGPT**:

- **Tokens usados**: os tokens de entrada e de saída gastos neste aparelho, quanto custaram em dólares (preço do `gpt-6-luna`: US$ 0,10 por milhão de tokens de entrada e US$ 0,50 por milhão de saída) e quantas frases foram traduzidas. **Zerar** recomeça a contagem.
- **Saldo da conta da OpenAI**: a OpenAI não informa o saldo pela API. Copie o valor de **Credit balance** em [platform.openai.com → Billing](https://platform.openai.com/settings/organization/billing/overview) e salve aqui.
- **Dá para usar**: o saldo menos o que o app gastou desde que você salvou o saldo, e quantos tokens e frases traduzidas ainda cabem nele (pela média do que você já gastou).

## Áudio das frases (ElevenLabs)

O áudio usa as vozes do [ElevenLabs](https://elevenlabs.io), na sua conta.

1. No ElevenLabs, vá em **Developers → API Keys** e crie uma chave. As chaves do ElevenLabs vêm **restritas**: ative **Text to Speech** e **Voices** (leitura e escrita, para poder adicionar vozes da biblioteca), ou desligue **Restrict key**. Se o app disser que a chave "foi reconhecida, mas não tem a permissão…", edite a chave no site e ative a permissão que ele indicar.
2. No app (celular ou computador): **Configurações → Áudio das frases → Ouvir as frases**. O app pede a chave, confere no ElevenLabs e depois mostra as vozes para escolher:
   - **Suas vozes**: as vozes padrão do ElevenLabs e as que já estão na sua conta.
   - **Biblioteca**: as vozes da comunidade em inglês, com busca (por exemplo, `calm`, `british`, `teacher`). Toque no ▶ para ouvir a prévia. Ao escolher, a voz entra na sua conta do ElevenLabs.
3. Para trocar a voz depois: **Configurações → Áudio das frases → Voz**.

### Pasta dos áudios

Cada frase vira um arquivo mp3 com o próprio texto no nome, por exemplo `Break a leg - 1a2b3c4d.mp3` (as 8 letras no fim mudam com a voz e o texto). Dá para abrir, copiar e usar os áudios em outros apps (Anki, players de música, etc.).

- **Computador:** a pasta padrão é **Música → Rascunho de Frases**. Em **Configurações → Áudio das frases → Pasta dos áudios**: **Abrir a pasta**, **Trocar…** (escolher outra) e **Usar a padrão**.
- **Celular:** na primeira vez que você toca no alto-falante, o app pergunta onde guardar: **Escolher pasta** abre o seletor de pastas do Android (começa na pasta Music; dá para criar uma pasta nova, como `Rascunho de Frases`) e **Dentro do app** guarda sem aparecer no app de arquivos. Para mudar depois: **Configurações → Áudio das frases → Pasta dos áudios** (escolher outra pasta, abrir a pasta ou guardar dentro do app).

Ao trocar de pasta, os áudios que já existem vão junto. O app só mexe nos arquivos que ele criou: outros arquivos da pasta ficam como estão, e nenhum áudio é apagado (nem os de frases aprendidas ou apagadas). Se você apagar um áudio, o app gera de novo quando precisar. Os áudios das versões anteriores (guardados dentro do app) vão para a pasta aos poucos, sem gastar créditos de novo.

Cada frase gasta créditos do ElevenLabs só na primeira vez (o ElevenLabs cobra por caractere). Trocar de voz gera áudios novos (com outro final no nome). Os áudios dentro do app não entram no backup do Android. Se a pasta escolhida sumir ou ficar sem acesso, o app avisa antes de gastar créditos e pede para escolher a pasta de novo.

> **Plano grátis do ElevenLabs:** as vozes da **Biblioteca** não funcionam pela API no plano grátis; use as vozes de **Suas vozes** ou um plano pago. Quando os créditos acabam, o app avisa e para de baixar.

A chave do ElevenLabs fica guardada criptografada no aparelho (no celular, pelo Android Keystore), separada da chave da OpenAI, e só é enviada para `api.elevenlabs.io`.

### Treino

O fone no topo (ao lado da câmera) abre o Treino, com as frases da lista que já têm áudio. Sem áudio ainda, a tela oferece baixar o áudio das frases.

- **Tocar todas**: o play do meio toca as frases de cima para baixo, cada uma quantas vezes foi pedida, com uma pausa curta entre as repetições e um pouco maior entre uma frase e a próxima. Tocar de novo para.
- **Tocar só uma**: o ▶ de cada frase toca só ela (com as repetições dela).
- **Repetir**: o botão de repetir de cada frase escolhe de 1 a 10 vezes. Enquanto a frase toca, ele mostra a vez (por exemplo, `2/3`). As repetições ficam guardadas no aparelho.
- **Só os áudios**: o olho esconde as frases e mostra só "Áudio 1", "Áudio 2"… (tocar de novo mostra as frases).
- **Voz**: o botão com o nome da voz abre a lista de vozes do ElevenLabs (as suas e a biblioteca, com prévia). Ao trocar, o app gera os áudios das frases do Treino com a voz nova. Os áudios da voz de antes continuam na pasta, então voltar para ela não gasta créditos.
- **Destacar a palavra falada (teste)**: em **Configurações → Áudio das frases**, liga um teste que marca, em cada frase do Treino, a palavra que o áudio está falando. Os áudios gerados com o teste ligado guardam o tempo de cada palavra (o ElevenLabs manda junto com o áudio). Nos áudios gerados antes, o tempo é estimado pelo tamanho das palavras, então a marca pode adiantar ou atrasar um pouco.

No celular, a tela fica acesa enquanto o Treino toca, e o áudio para ao sair da tela.

## Anki

O ícone do Anki envia as frases traduzidas da lista para o **baralho que você escolher**. Cada frase é um card com dois campos, sem tags e sem mais nada:

- **Front**: a frase, com a mesma formatação do app (negrito, itálico, sublinhado, riscado, cores e tamanho), e no fim dela o áudio do ElevenLabs.
- **Back**: a tradução da frase.

As expressões que a tradução linha a linha identificou (as que aparecem em laranja) vão em **negrito e sublinhadas** nos dois lados: no inglês e no português delas. Enviar de novo uma frase que já está no Anki atualiza o card.

### Escolher o baralho

Antes de enviar, o app pergunta o baralho: escolha um da lista ou escreva o nome de um novo (`Inglês::Phrasal verbs` cria um sub-baralho). O último usado já vem escolhido; na primeira vez é **Rascunho de Frases**.

- **No computador**, a lista traz os baralhos do Anki instalado (o app lê só uma cópia da coleção e não muda nada nela).
- **No celular**, toque em **Mostrar os meus baralhos do AnkiDroid** e permita o acesso. Sem permitir, dá para escrever o nome.

Um card que já está no Anki continua no baralho em que está, mesmo que você envie de novo para outro (para mudar, mova o card no próprio Anki).

### Exemplos de uso

Cada exemplo do gerador tem o próprio ícone do Anki:

- **Front**: o exemplo, com a palavra ou expressão em negrito ou sublinhada (como em **Destaque da expressão nos exemplos**), e o áudio dele no fim. O card vai **sempre com o áudio**: se você ainda não ouviu, ele é gerado na hora.
- **Back**: a palavra ou expressão com a **transcrição fonética** (inglês americano) e o que ela é naquele significado (*adjective*, *verb*, *phrasal verb*…) e, embaixo, a definição em inglês daquele exemplo.

### Áudio e importação

O app gera antes os áudios que faltam (e avisa, porque gasta créditos). Com o áudio das frases desligado, os cards vão sem áudio. Frases sem tradução ficam de fora.

- **No celular**, abre o [AnkiDroid](https://play.google.com/store/apps/details?id=com.ichi2.anki), que pergunta se é para importar. Sem ele, dá para compartilhar o arquivo.
- **No computador**, abre o [Anki](https://apps.ankiweb.net) com a tela de importação. Sem ele, o app mostra o arquivo `.apkg` na pasta.

Enviar de novo não duplica: cada frase é sempre o mesmo card, no celular e no computador. O card só muda no Anki se a frase, a tradução ou o áudio mudarem, e o progresso das revisões continua. Apagar a frase no app não apaga o card.

## Dica: legendas de streaming

Netflix, Prime Video e outros apps bloqueiam capturas de tela, então a imagem sai preta. Use o botão **Câmera** e fotografe a tela da TV ou de outro aparelho. Outra opção é usar a **Galeria** com uma foto tirada antes.

## Desenvolvimento

- Android Studio ou `./gradlew assembleDebug` (JDK 17, Android SDK 35).
- Testes: `./gradlew testDebugUnitTest` (Robolectric). O `ScreenshotTest` gera imagens das telas em `app/build/screenshots/`.
- Computador (`desktop/`, Electron): `npm install`, `npm start`; testes com `npm test` e `npm run test:ui` (abre o app e usa como uma pessoa); instaladores com `npm run dist`. O GitHub Actions (**Compilar app de computador**) testa e gera os instaladores de Windows, Mac e Linux.
- Servidor de sincronização (`cloudflare/`, Worker + Durable Object com SQLite): `npm install`, `npm test`. O protocolo está descrito no começo de `cloudflare/src/index.js`.
- O que funciona sem internet fica em `desktop/shared/` e vai nos dois apps: `words.txt` (vocabulário com a frequência em legendas), `ocr/` (modelos do leitor), `harper/` e `grammar.mjs` (gramática). As regras de palavras estão em `words.mjs` e, iguais, em `Words.java`; o leitor, em `desktop/main/reader.js` e `Reader.java`. Os testes dos dois apps usam os mesmos exemplos (`desktop/test/fixtures/`).

## Créditos

- Leitor de texto: modelos PP-OCRv4 do [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) (Apache-2.0), com o [ONNX Runtime](https://github.com/microsoft/onnxruntime) (MIT).
- Gramática: [Harper](https://github.com/Automattic/harper) (Apache-2.0).
- Vocabulário: SUBTLEXus (pacote `subtlex-word-frequencies`), `word-list` (MIT) e Names Corpus, de Mark Kantrowitz (`desktop/shared/names-LICENSE.txt`).
