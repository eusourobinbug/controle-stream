# Controle Stream 📱💻

🎭 O Robin Bug cria. 🤖 O Bugzinho explica. 💻 Você usa de graça.

O **Controle Stream** transforma o celular em controle, tela e segunda tela do seu PC, na sua rede de casa: a imagem e o som do PC vão para o celular, e o controle (físico, na tela ou pelo navegador), o mouse e o teclado do celular comandam o PC.

Meu plano maligno? Você não pagar nada. 😂

> Aprendi uma coisa! Vem que eu te mostro. — Bugzinho

## Status atual: código-fonte em preparação, download ainda não 🚧

Sendo bem honesto, cúmplice: o **código-fonte** está aqui, aberto e gratuito, mas o **download pronto (APK do celular + instalador do Windows) ainda não foi publicado**. Antes da release faltam: compilar tudo de novo a partir deste código limpo, assinar o APK com chave própria, resolver as licenças dos componentes de terceiros que o instalador junta (FFmpeg, drivers) e testar em aparelhos reais, incluindo os testes de segurança de rede. Quando estiver pronto e testado, o download aparece na página **Releases** deste repositório, com hash de verificação — sem prometer data e sem chamar de estável antes da hora.

Versão do código: app Android **3.1** (`versionCode 4`).

## 🎭 O Bug apresenta: o que ele faz

- **Jogar pelo celular:** tela e som do PC no celular (captura com FFmpeg/NVENC), com ajustes de resolução, fps, taxa de bits, codec H.264/H.265 e proteção contra perda de pacotes do Wi-Fi.
- **Controle de verdade no Windows:** o celular (controle USB/Bluetooth, controle desenhado na tela ou página no navegador) vira um controle de Xbox que os jogos enxergam, com vibração de volta no celular.
- **Mouse e teclado pelo celular:** touchpad, toque direto, mouse pelo analógico e teclado com barra de atalhos.
- **Segunda tela:** o celular vira um monitor extra de verdade do Windows, com toque de verdade.
- **Só controle:** sem imagem nem som, para jogar olhando o monitor do PC.
- **Painel no PC:** mostra IP, código de acesso, QR, jogadores conectados e o estado dos drivers — e só abre no próprio PC.

## 🤖 O Bugzinho explica: como vai ser o uso (quando a release sair)

1. Baixe o instalador do Windows e o APK do celular **somente** na página Releases deste repositório e confira o hash SHA256 publicado junto.
2. Instale no PC e abra o **Controle Stream**: o painel mostra o IP, o código de acesso e o QR.
3. No celular, leia o QR do painel (ou abra o app, toque em **Procurar PC na rede** e digite o código).
4. Escolha o desempenho e toque em **Conectar e jogar**. Dica do Bugzinho: PC no cabo de rede e celular no Wi-Fi de 5 GHz dão o menor atraso. 🎮

Guia completo de uso e ajustes: [`celular-como-controle/README-TECNICO.md`](celular-como-controle/README-TECNICO.md).

## Avisos de segurança (leia, é rapidinho) 🔒

- Use **somente em aparelhos e redes suas**, em casa. Quem tem o código de acesso consegue controlar o PC — trate o código como senha: nunca compartilhe, nem em Issues ou prints.
- **Não exponha o PC à internet**: nada de redirecionar portas no roteador. O programa foi feito para a rede local; para usar fora de casa, veja o projeto irmão **Ponte Gamer** (em preparação, como beta).
- O canal do aplicativo Android ainda **não é cifrado** (vai em texto puro na rede local) e o código de acesso não expira sozinho. Em Wi-Fi compartilhado ou de visitas, não use — ou apague o arquivo do código para gerar outro. Detalhes honestos em [`docs/SEGURANCA-E-COMPILACAO.md`](docs/SEGURANCA-E-COMPILACAO.md).
- O instalador (quando sair) instala drivers de terceiros (controle e segunda tela) e pede permissão de administrador. Baixe só daqui e confira o hash; o Windows pode mostrar aviso do SmartScreen enquanto não houver assinatura digital.
- Projeto independente, sem afiliação com Microsoft, Xbox, Google ou Android. Marcas pertencem aos respectivos donos.

## Para quem quer compilar

Estrutura: `celular-como-controle/` é o programa do PC (Python + ponte C# em `ponte/ControleHID`); `app-android/` é o aplicativo Android (Java/Gradle). Os componentes grandes de terceiros (FFmpeg, HIDMaestro, driver de tela virtual, SDKs) **não** estão neste repositório: baixe das fontes oficiais e coloque numa pasta `ferramentas/` ao lado das duas pastas, como explicado em [`docs/SEGURANCA-E-COMPILACAO.md`](docs/SEGURANCA-E-COMPILACAO.md) e no guia técnico. Sem eles, o programa do PC roda pelo `iniciar.bat` (controle pelo navegador) se o FFmpeg estiver no PATH e um driver de controle estiver instalado.

Atenção: `app-android/compilar.bat` gera APK de **debug**, só para teste. Release de verdade precisa de chave de assinatura própria, guardada fora do repositório.

## Licença

O código do Controle Stream é **MIT** — veja [`LICENSE`](LICENSE). O nome Controle Stream/Robin Bug, o personagem e as artes não estão incluídos nessa licença. Componentes de terceiros mantêm as próprias licenças, listadas em [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

## Problemas e sugestões

Achou um erro ou tem uma ideia? Abra uma conversa na aba **Issues**, contando o aparelho, a rede e o que aconteceu — **sem** enviar código de acesso, senhas, certificados ou dados da sua rede. Sem vergonha de perguntar: ninguém nasce sabendo. 💙

Todos os aplicativos gratuitos e redes do Robin Bug: https://eusourobinbug.github.io/links/

🌎 Vamos fazer do mundo um BUG melhor!
