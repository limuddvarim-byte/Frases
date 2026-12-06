# Rascunho de Frases

App Android (Java) para guardar frases em inglês do dia, com editor de texto formatado, leitor de texto de imagens (OCR), correção de digitação com IA e contador de metas. Também tem **versão para computador** (Windows, Mac e Linux), e os dois ficam iguais pela **sincronização no Cloudflare**.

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
- **Câmera (OCR)**: ícone ao lado de Configurações. Tire uma foto ou escolha da galeria e toque nas linhas que quer extrair. Quando o texto é encontrado, a imagem abre em **tela cheia** (o botão no canto da imagem entra e sai da tela cheia; o Voltar também sai), já aproximada na parte com texto, e dá para ampliar com dois dedos; o botão **Lista** mostra os mesmos textos em letra grande para marcar. Se o Android fechar a tela enquanto a câmera está aberta, ou se você girar o celular, a foto e a seleção são recuperadas. Se forem legendas empilhadas, ative **Juntar linhas da legenda numa frase** para virarem uma frase só, com espaços.
- **Correção com IA**: antes de salvar, o app pede ao Claude que corrija só os erros de digitação da frase em inglês, sem mudar gírias nem o estilo. Você escolhe quais mudanças aceitar.
- **Contadores do dia**: total, aprendidas e taxa de aprendizado, comparados com a meta diária (10 por padrão, muda em Configurações).
- **Zerar contagem**: em **Configurações → Contadores**, o botão **Zerar** de **Hoje** zera os números do dia e o de **Todos os tempos** zera tudo (e o dia junto). Nenhuma frase é apagada: os números só voltam a contar a partir daquele momento. Com a sincronização ligada, zera no computador também.
- **Botão Apagar** em cada frase:
  - **Frase aprendida**: continua no total e soma +1 em aprendidas.
  - **Apagar**: para frase com erro de digitação. Sai do total e não conta como aprendida.
- **Tocar** numa frase copia ela. **Segurar** abre o menu **Informações**, com a data e a hora em que foi adicionada.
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

- **Copiar para o ChatGPT**: ao clicar numa frase com palavras em **negrito**, o app copia assim: `I **really** mean it`. O ChatGPT (e outros chats) mostra essas palavras em negrito. Para colar no Word, Google Docs ou e-mail com a formatação completa (cores, sublinhado), escolha **Configurações → Copiar frases → Com formatação**. O menu do botão direito numa frase tem as duas opções e "Copiar só o texto".
- **Enviar frase p/ app**: copie um texto em qualquer programa e aperte **Ctrl+Alt+F** (no Mac, **Cmd+Option+F**): o app aparece com a frase no editor. O atalho muda em Configurações.
- **Leitor de texto (OCR)**: cole uma imagem (**Ctrl+V**), arraste um arquivo de imagem para a janela ou abra pelo botão da câmera. Também tem zoom e a lista em letra grande.
- **Atalhos**: **Ctrl+Enter** salva, **Ctrl+B / I / U** formatam, **Ctrl+Z / Ctrl+Y** desfazem e refazem.
- **Janela**: o botão de tela dividida põe o app na metade direita da tela; o alfinete deixa o app sempre por cima das outras janelas.

## Sincronizar celular e computador (Cloudflare)

As frases, a meta diária e o "zerar contagem" ficam iguais no celular e no computador. A chave da IA, o PIN e as outras configurações continuam separadas em cada aparelho. O servidor é seu, na sua conta do Cloudflare (o plano gratuito sobra para isso).

**1. Publicar o servidor (uma vez só)**

1. Crie uma conta grátis em [dash.cloudflare.com](https://dash.cloudflare.com). Se for a primeira vez com Workers, abra **Workers & Pages** e escolha o seu subdomínio `….workers.dev`.
2. Crie um token: clique no seu perfil (canto superior direito) → **My Profile → API Tokens → Create Token** → no modelo **Edit Cloudflare Workers**, clique em **Use template** → **Continue to summary → Create Token**. Copie o token.
3. Copie o **Account ID**: na página inicial do painel, clique nos três pontinhos ao lado do nome da conta → **Copy account ID** (ele também aparece em **Workers & Pages**, na lateral direita).
4. Aqui no GitHub: **Settings → Secrets and variables → Actions → New repository secret**. Crie dois segredos:
   - `CLOUDFLARE_API_TOKEN` com o token;
   - `CLOUDFLARE_ACCOUNT_ID` com o Account ID.
5. Vá em **Actions → Publicar sincronização no Cloudflare → Run workflow**. Quando terminar, abra a execução: o resumo mostra o endereço do servidor, algo como `https://rascunho-sync.seu-nome.workers.dev`.

**2. Ligar nos apps**

1. No celular: **Configurações → Sincronização → Sincronizar com o computador**. Cole o endereço, toque em **Gerar código novo** e em **Salvar e sincronizar**.
2. Ainda no celular, toque em **Copiar código** e passe o código para o computador (digite ou mande para você mesmo de um jeito seguro).
3. No computador: **Configurações → Sincronização**, cole o mesmo endereço e o mesmo código e clique em **Salvar e sincronizar**.

Pronto: com o app aberto, os dois sincronizam logo depois de cada mudança e a cada minuto. Se o mesmo item mudar nos dois aparelhos, fica a mudança mais nova. Sem internet, nada se perde: vai na próxima vez.

> O código é a chave das suas frases: quem tiver o endereço e o código consegue ler e mudar as frases. Não mande para ninguém. Para trocar, gere um código novo num aparelho e coloque o mesmo no outro (as frases vão de novo para o espaço novo).

## Chave da IA

A correção usa a API da Anthropic (modelo Claude Opus 5.5).

1. Crie uma chave em [console.anthropic.com](https://console.anthropic.com) → **API Keys**. O uso é cobrado na sua conta da Anthropic.
2. No app, vá em **Configurações → Correção com IA → Chave da API de IA** e cole a chave.

A chave fica guardada no celular, criptografada pelo Android Keystore. Ela só é enviada para `api.anthropic.com`, junto com a frase que está sendo corrigida. Sem chave, o app salva as frases normalmente, sem correção.

## Dica: legendas de streaming

Netflix, Prime Video e outros apps bloqueiam capturas de tela, então a imagem sai preta. Use o botão **Câmera** e fotografe a tela da TV ou de outro aparelho. Outra opção é usar a **Galeria** com uma foto tirada antes.

## Desenvolvimento

- Android Studio ou `./gradlew assembleDebug` (JDK 17, Android SDK 35).
- Testes: `./gradlew testDebugUnitTest` (Robolectric). O `ScreenshotTest` gera imagens das telas em `app/build/screenshots/`.
- Computador (`desktop/`, Electron): `npm install`, `npm start`; testes com `npm test` e `npm run test:ui` (abre o app e usa como uma pessoa); instaladores com `npm run dist`. O GitHub Actions (**Compilar app de computador**) testa e gera os instaladores de Windows, Mac e Linux.
- Servidor de sincronização (`cloudflare/`, Worker + Durable Object com SQLite): `npm install`, `npm test`. O protocolo está descrito no começo de `cloudflare/src/index.js`.
