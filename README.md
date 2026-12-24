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
- **Câmera (OCR)**: ícone no topo, ao lado do fone do Treino. A tela abre na escolha entre **Câmera** (tirar uma foto) e **Galeria** (escolher uma imagem); depois é só tocar nas linhas que quer extrair. Quando o texto é encontrado, a imagem abre em **tela cheia** (o botão no canto da imagem entra e sai da tela cheia; o Voltar também sai), já aproximada na parte com texto, e dá para ampliar com dois dedos; o botão **Lista** mostra os mesmos textos em letra grande para marcar. Se o Android fechar a tela enquanto a câmera está aberta, ou se você girar o celular, a foto e a seleção são recuperadas. Se forem legendas empilhadas, ative **Juntar linhas da legenda numa frase** para virarem uma frase só, com espaços.
- **Correção com o ChatGPT**: antes de salvar, o app pede ao ChatGPT que corrija só os erros de digitação da frase em inglês, sem mudar gírias nem o estilo. Você escolhe quais mudanças aceitar.
- **Tradução linha a linha** (ChatGPT, opcional): ligada em **Configurações → ChatGPT → Tradução linha a linha**, aparece o botão de tradução entre o alto-falante e a contagem de frases. Tocar nele faz a tradução linha a linha das frases que ainda não têm (as que já têm nunca vão de novo para a API). Feita para quem está começando no inglês:
  - **Primeiro o que a pessoa quis dizer:** antes de tudo, o ChatGPT escreve para si, numa frase, o que quem fala quis dizer naquela cena (a intenção, não as palavras). A explicação, os blocos e a frase natural seguem esse sentido. Essa frase não aparece no app.
  - **A frase natural primeiro:** o ChatGPT escreve a tradução natural, como uma boa legenda em português, com todos os sentidos da fala e cada palavra no sentido da cena ("We need to move" quando alguém está chegando → "Precisamos sair daqui", nunca "nos mudar"). Palavrão vira um palavrão de mesma força, no mesmo lugar ("all the fuckin' padlocks?" → "tantos malditos cadeados?").
  - **Blocos com pedaços da frase natural:** a frase é dividida, na ordem, em blocos curtos (de uma a quatro palavras): quem faz e a ação com o "not" ("I don't know"), o que recebe a ação, a expressão, o lugar ou o tempo. Embaixo de cada bloco, no azul do app, vem **o pedaço exato da frase natural** que diz aquilo, sem inventar palavra. Juntos, os pedaços são a própria frase natural, então nada se perde ao juntar. Uma frase de mais de três palavras nunca vira um bloco só, a não ser que seja uma expressão inteira ("Knock yourself out").
    - **Números quando a ordem muda:** quando o português põe os pedaços em outra ordem que o inglês, cada pedaço ganha um número pequeno com a posição dele na frase em português ("My mom's" → "da minha mãe ②", "car" → "O carro ①", "broke down" → "quebrou ③"). Na mesma ordem do inglês, não aparece número.
    - **Pedaço em dois lugares:** quando o português separa o que o inglês diz junto, o bloco traz os dois pedaços ligados por "…" ("I don't think" → "Acho ① … não ③" em "Acho que ele não vem."). O mesmo vale para as duas negações que o português usa no lugar de uma ("nothing" → "não … nada" em "Ele não tem nada a perder.").
    - **"—":** um bloco que o português não diz, como o "Does" que abre uma pergunta, fica com um traço cinza, e o "como entender" explica por quê.
    - **Ao pé da letra:** phrasal verbs, idioms, gírias e expressões ficam inteiros num bloco, em laranja, traduzidos pelo sentido ("I'll pass" → "Não, valeu"). Embaixo, numa linha cinza pequena, vem a tradução ao pé da letra, para mostrar por que não dá para traduzir palavra por palavra ("ran into" → "Encontrei … por acaso", ao pé da letra "eu corri para dentro"). Quando o ao pé da letra é igual à tradução, a linha não aparece.
    - **Tocar num bloco** (no computador, passar o mouse) destaca o bloco e o pedaço dele na frase natural. No celular, o toque também copia a frase, como antes, e o destaque some em 3 segundos.
  - **"Como entender" comparando com o português:** explica todas as partes que um iniciante traduziria errado palavra por palavra e todos os lugares em que o inglês se monta diferente do português, no formato "em inglês ...; em português ...": phrasal verbs e expressões; gonna, gotta e 's no lugar de "has"; do, does e did nas perguntas e negações, e "it" ou "there" sem tradução ("There's" → "Tem"); have + particípio, have been + -ing, used to, should have, be about to; get/have/make/let + alguém + ação; a ordem diferente ("a red car" → "um carro vermelho", "tell you" → "te contar", a preposição no fim em "what are you talking about" → "do que você está falando", "my sister's car" → "o carro da minha irmã"); e o verbo com -ing onde o português usa outra forma ("thanks for coming" → "obrigado por vir"). Vai até 6 itens, os mais importantes primeiro, sempre com as partes marcadas em negrito ou sublinhado.
  - **A frase natural** em português vem embaixo de todos os blocos, separada por uma linha fina, quando ela é diferente do que já está embaixo dos blocos (por exemplo, quando a ordem muda; a mesma tradução não aparece duas vezes).
  - **Frases com várias frases** (legendas costumam ter): os blocos, a frase natural e o "como entender" cobrem todas, da primeira à última palavra. As falas são lidas como diálogo de filme ou série, com o sentido e o tom que têm na fala, e a ironia vira o que a pessoa quis dizer ("Took you long enough" → "Até que enfim").
  - **Conferência da resposta:** o app confere cada tradução antes de guardar. Se os blocos não cobrem a frase inteira, se a frase natural parou no meio (por exemplo, só a primeira de duas frases) ou se os blocos perderam um "não" que o inglês e a frase natural têm ("This is | none of your business" → "Isso é | da sua conta") ou se o português de um bloco não é um pedaço da frase natural, aquela frase vai de novo ao ChatGPT, sozinha e com o aviso do que veio errado, até 2 vezes. Uma expressão sem "not" no inglês pode ter "não" na frase natural ("Nice try" → "Boa tentativa, mas não") sem ir de novo. Se continuar faltando um pedaço, ela fica sem tradução (meia tradução ensina errado) e dá para tentar de novo; se só os blocos estiverem certos, ficam só os blocos; se só a frase natural estiver certa, fica só ela. Os blocos que cobrem a frase sempre ficam. Nos testes com a API de verdade, menos de 10% das frases precisaram ir de novo. Se o pedaço de um bloco continuar fora da frase natural, a tradução fica, mas sem os números.
  - **Como entender** aparece em cinza e itálico, embaixo da frase natural. Uma frase montada igual ao português, com todas as palavras no sentido de sempre, não tem.
  - Frases traduzidas por outras versões continuam como estavam; para traduzir de novo, use **Refazer a tradução linha a linha**. Tocar de novo no botão enquanto traduz para; com todas já traduzidas, o botão oferece **Refazer a tradução linha a linha de todas**. Para refazer uma frase só ou tirar a tradução, segure a frase.
  - **Refazer a tradução linha a linha** numa frase já traduzida pede **outra tradução possível**: o ChatGPT recebe a tradução que não fez sentido e procura outro sentido (uma palavra com outro significado, uma expressão lida de outro jeito) ou, se não houver outro, explica do mesmo jeito com um português mais claro. O **Refazer de todas** continua traduzindo do zero.
  - **Tradução linha a linha automática** (opcional, em **Configurações → ChatGPT**): com ela ligada, cada frase nova vai para o ChatGPT logo depois de salvar e já aparece traduzida, sem tocar no botão. Frases salvas uma atrás da outra são traduzidas na ordem. As frases que já estavam na lista continuam pelo botão. Ligar a automática liga a tradução linha a linha; desligar a tradução linha a linha desliga a automática. Gasta tokens a cada frase nova (cerca de US$ 0,0001 a 0,0002 cada).
- **Meaning** (ChatGPT): em frases com uma palavra ou expressão em **negrito** ou **sublinhada**, segure a frase e escolha **Meaning (em inglês)**. A explicação do que ela quer dizer naquela frase, em inglês simples e didático, com um exemplo, aparece embaixo da frase, em itálico cinza (a expressão em laranja).
- **Identificador de expressões** (opcional): ligado em **Configurações → ChatGPT → Identificador de expressões**, as expressões, phrasal verbs, idioms e gírias que a tradução linha a linha marcou (as partes em laranja) ficam sublinhadas, no inglês em cima e no português embaixo. Ele só faz isso: não manda nada para o ChatGPT nem gasta tokens. Ligar o Identificador liga também a tradução linha a linha.
- **Selecionador de contexto** (ChatGPT, opcional): ligado em **Configurações → ChatGPT → Selecionador de contexto**, dá para selecionar qualquer parte da frase: uma palavra, uma letra, um pedaço da palavra ou uma parte maior. No menu da seleção aparece **Entender significado**, que abre um pop-up quadrado, em cinza claro e itálico. Em **Explicações do Selecionador em** escolha **Português (Brasil)** ou **Inglês**:
  - **Português (Brasil)**: a tradução da parte marcada e uma explicação simples e didática da estrutura, em português.
  - **Inglês**: sem tradução, só a explicação, toda em inglês simples.
  - **Se a parte marcada for só um pedaço** de uma estrutura maior (como "take" de "take off"), o pop-up mostra primeiro a estrutura completa, e a explicação ajuda a reconhecê-la e entender o que ela quer dizer.
  - No celular, segure o texto para selecionar e arraste as alças; tocar na frase continua copiando.
- **Só um dos dois de cada vez**: o Identificador de expressões e o Selecionador de contexto não ficam ligados juntos. Ligar um desliga o outro.
- **Gerador de exemplos de uso** (ChatGPT, opcional): ligado em **Configurações → ChatGPT → Gerador de exemplos de uso**, aparece o botão **Exemplos de uso** ao lado de **Frases** (no celular) ou da contagem de frases (no computador). Na tela do gerador:
  - **Palavra / Expressão / Phrasal verb**: por exemplo "pick", "back away" ou "get off your high horse".
  - **Definição** (opcional, em inglês): os exemplos ficam todos dentro dessa definição. Se ela estiver errada para a palavra, não estiver em inglês ou a palavra não existir, nenhum exemplo é gerado e o app mostra o porquê, para o estudante não aprender errado.
  - **Quantidade de exemplos** (1 a 20): com definição, é o total; sem definição, os exemplos vêm separados por significado (até 6) e a quantidade vale para cada um.
  - Depois de gerar, a tela mostra só os exemplos, numerados ("1 - …", "2 - …"), em itálico, do mais curto e fácil ao mais longo e difícil. A palavra ou expressão pedida fica sublinhada ou em negrito, e os exemplos vêm na cor escolhida (em **Destaque da expressão nos exemplos** e **Cor dos exemplos**). Tocar num exemplo copia o texto; **Nova busca** volta aos campos.
  - **Ícone de tradução** em cada exemplo: pede a tradução linha a linha daquele exemplo ao ChatGPT. O exemplo fica dividido em blocos, cada um com o pedaço da frase natural logo embaixo (a expressão pedida em laranja), com os números, o "—" e o ao pé da letra como nas frases da lista. A frase natural aparece embaixo quando a ordem muda, e depois vem o "como entender". Tocar num bloco destaca o pedaço dele na frase natural. Tocar de novo esconde; tocar mais uma vez mostra de novo sem gastar tokens. A tradução não fica guardada: some ao fazer uma nova busca. Cada exemplo traduzido custa em torno de US$ 0,0001 a 0,0002.
  - **Cor dos exemplos**: as sete cores prontas, uma **paleta** com 60 cores (12 tons, do mais claro ao mais escuro) ou qualquer outra cor (no computador, em **Outra cor**; no celular, pelo **Código da cor**, como 0E7490). Uma prévia mostra como fica, e uma cor clara demais avisa que pode ficar difícil de ler no fundo branco.
  - Tudo vai e volta em inglês. Cada busca custa em torno de US$ 0,0001 a 0,0005 (medido com a API de verdade); com 20 exemplos para cada significado, chega perto de US$ 0,002.
- **Contadores do dia**: total, aprendidas e taxa de aprendizado, comparados com a meta diária (10 por padrão, muda em Configurações).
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
- **Treino** (fone ao lado da câmera; no computador, Ctrl+T): todas as frases da lista que já têm áudio, sem tradução nem explicação, na mesma ordem da lista (a mais nova em cima). O play no meio, embaixo, toca todas, de cima para baixo; o ▶ de cada frase toca só ela. A frase que está tocando fica com o contorno azul, e a lista acompanha sozinha. Ver [Treino](#treino).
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
- **Leitor de texto (OCR)**: cole uma imagem (**Ctrl+V**), arraste um arquivo de imagem para a janela ou abra pelo botão da câmera. Também tem zoom e a lista em letra grande.
- **Menu da frase**: abre com o botão direito ou segurando o clique sobre a frase. Os itens **Tradução linha a linha** e **Meaning**, e o botão de tradução ao lado da contagem, funcionam como no celular. Com o **Selecionador de contexto** ligado, selecione uma parte da frase com o mouse: aparece o botão **Entender significado** perto da seleção (ele também fica no topo do menu do botão direito). **Revisar gramática e pontuação** e **Significado do negrito** abrem o ChatGPT ou o Claude no navegador já com o pedido; o Gemini abre vazio: cole o pedido com **Ctrl+V** (no Mac, **Cmd+V**) e envie.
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

A correção de digitação, a tradução linha a linha, o meaning, o Selecionador de contexto e o Gerador de exemplos de uso usam o ChatGPT pela API da OpenAI, **sempre com o modelo `gpt-6-luna`** (o mais barato da OpenAI), sem raciocínio extra e com respostas curtas em JSON, para gastar o mínimo de tokens. A tradução manda até 8 frases por pedido (as instruções vão uma vez só). Uma frase traduzida, com os blocos, a frase natural e o "como entender", custa em torno de US$ 0,0001 a 0,0002 (medido com a API de verdade).

1. Crie uma chave em [platform.openai.com](https://platform.openai.com/api-keys) → **API keys**. A conta precisa ter créditos (**Billing**); o uso é cobrado pela OpenAI.
2. No app: **Configurações → ChatGPT (API da OpenAI) → Chave da API da OpenAI**, cole a chave e salve. O app confere a chave na OpenAI (sem gastar tokens) antes de guardar. A chave da Anthropic das versões antigas não serve mais.
3. Ligue o que quiser: **Sugerir correções antes de salvar**, **Tradução linha a linha** (e, se quiser, a **automática**), **Identificador de expressões** ou **Selecionador de contexto** (um dos dois) e **Gerador de exemplos de uso**.

A chave fica guardada criptografada no aparelho (no celular, pelo Android Keystore) e só é enviada para `api.openai.com`, junto com a frase. Sem chave, o app funciona normalmente, sem correção, tradução nem meaning.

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

## Dica: legendas de streaming

Netflix, Prime Video e outros apps bloqueiam capturas de tela, então a imagem sai preta. Use o botão **Câmera** e fotografe a tela da TV ou de outro aparelho. Outra opção é usar a **Galeria** com uma foto tirada antes.

## Desenvolvimento

- Android Studio ou `./gradlew assembleDebug` (JDK 17, Android SDK 35).
- Testes: `./gradlew testDebugUnitTest` (Robolectric). O `ScreenshotTest` gera imagens das telas em `app/build/screenshots/`.
- Computador (`desktop/`, Electron): `npm install`, `npm start`; testes com `npm test` e `npm run test:ui` (abre o app e usa como uma pessoa); instaladores com `npm run dist`. O GitHub Actions (**Compilar app de computador**) testa e gera os instaladores de Windows, Mac e Linux.
- Servidor de sincronização (`cloudflare/`, Worker + Durable Object com SQLite): `npm install`, `npm test`. O protocolo está descrito no começo de `cloudflare/src/index.js`.
