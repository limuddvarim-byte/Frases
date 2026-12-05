# Rascunho de Frases

App Android (Java) para guardar frases em inglês do dia, com editor de texto formatado, leitor de texto de imagens (OCR), correção de digitação com IA e contador de metas.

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
- **Botão Apagar** em cada frase:
  - **Frase aprendida**: continua no total e soma +1 em aprendidas.
  - **Apagar**: para frase com erro de digitação. Sai do total e não conta como aprendida.
- **Tocar** numa frase copia ela. **Segurar** abre o menu **Informações**, com a data e a hora em que foi adicionada.
- **Bloqueio** com PIN de 4 dígitos e, se quiser, biometria (Configurações → Segurança → Bloquear o app).
- **Enviar frase p/ app**: em qualquer app, selecione um texto e escolha **Enviar frase p/ app** no menu de copiar e colar do Android (às vezes fica dentro dos três pontinhos ⋮). O app abre com a frase no editor, numa linha só. Funciona bem com a tela dividida: a frase cai direto no app ao lado.
- **Tela dividida** com outros apps: ícone ao lado de Configurações na tela inicial. Em **Configurações → Tela dividida → App padrão (opcional)** dá para escolher um app que abre direto ao lado (ou segure o ícone da tela inicial); sem app padrão, o app pergunta qual abrir. Também funciona pelos apps recentes do Android (a partir do Android 12L o app abre o outro sozinho; antes disso, use os apps recentes).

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
