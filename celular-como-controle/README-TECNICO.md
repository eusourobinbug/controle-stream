# Controle Stream — guia técnico (código-fonte)

> Status: código-fonte em preparação para publicação. Ainda **não há download oficial** (sem APK/instalador em Releases). Este guia descreve como o programa funciona e como compilar; veja o README principal e `PENDENCIAS.md` na raiz do repositório.


Há duas formas de usar:

1. **App Android `ControleStream.apk`** (recomendado): transmite a **tela e o som do PC** para o
   celular e usa o seu controle (GameSir X5 Lite etc.) com baixa latência. Tem ajustes de
   resolução, fps, taxa de bits, codec e proteção contra perda de pacotes, além de calibragem e
   remapeamento do controle, e agora também deixa o celular como **segunda tela** do PC (monitor
   extra de verdade no Windows). Veja a seção [App Android](#app-android).
2. **Pelo navegador**: só controle (botões na tela ou controle USB), sem instalar nada. É o resto
   deste documento.

## App Android

### Painel do PC

Ao abrir o `iniciar.bat`, abre também uma janela **Controle Stream — Servidor** (painel no estilo
game). Ela mostra o IP e o código para digitar no app, o QR para o navegador, os jogadores
conectados (com resolução, fps e Mbps ao vivo) e o estado do sistema (driver do controle,
captura, placa de vídeo, HTTPS). O botão **Encerrar** desliga o servidor. Fechar a janela não
desliga o servidor; para reabrir o painel, acesse `http://127.0.0.1:8080/painel` no PC. O painel só
abre no próprio PC, não pela rede.

### Instalar no PC (instalador)

Rode o **`ControleStream-Setup.exe`** (quando a release sair; ainda não há download oficial). Ele não precisa de Python nem de
nada instalado antes:

- instala em `C:\Program Files\Controle Stream` (dá para mudar), com atalho na área de trabalho e
  no menu Iniciar;
- libera o programa no firewall (o celular acha o PC sem perguntas);
- instala o driver **HIDMaestro** (o Windows vê um controle de **Xbox One** de verdade) e, como
  reserva, o driver antigo ViGEmBus (Xbox 360). Veja [Driver do controle](#driver-do-controle);
- coloca o `ControleStream.apk` na pasta do programa, para passar para o celular;
- aparece em **Configurações → Aplicativos instalados**, com desinstalador.

Abrir o atalho de novo com o programa já aberto só reabre o painel. As configurações (código de
acesso, certificado, log) ficam em `%LOCALAPPDATA%\ControleStream`.

Para gerar o instalador de novo depois de mudar o código: `gerar_instalador.bat` (usa o
PyInstaller; o resultado sai na raiz do projeto como `ControleStream-Setup.exe`).
Sem instalar, o `iniciar.bat` continua funcionando como antes.

### Driver do controle

No painel do PC, o cartão **Driver do controle** escolhe como o Windows e os jogos enxergam o
controle do celular. A escolha vale para as próximas conexões (reconecte o celular para trocar):

| Opção | O que o Windows vê | Driver |
|---|---|---|
| **Xbox One S** (padrão) | Xbox One S Controller (045E:02EA), XInput nativo | HIDMaestro |
| Xbox Series X\|S | Xbox Series X\|S Controller (045E:0B12) | HIDMaestro |
| Xbox 360 | Xbox 360 Controller (Wired) (045E:028E), para jogos antigos | HIDMaestro |
| Xbox 360 (ViGEmBus) | Xbox 360 Controller, pelo driver antigo | ViGEmBus |

A vibração do jogo chega ao celular em todas as opções. Se o HIDMaestro falhar, o programa
usa o ViGEmBus sozinho e avisa no celular e no painel.

Como funciona: o HIDMaestro (MIT, driver de modo usuário) só tem API em .NET, então o programa
usa uma ponte própria, `ControleHID.exe` (código em `ponte/ControleHID`), que conversa com o
servidor por `127.0.0.1:9005`. Ela precisa de administrador; o instalador cria a tarefa agendada
**ControleStream HID**, que abre a ponte sem o pedido do UAC. Sem a tarefa (rodando pelo
`iniciar.bat`), o Windows pede permissão uma vez quando o controle conecta. A ponte fecha
sozinha 30 s depois que ninguém mais usa. Log: `C:\ProgramData\ControleStream\controlehid.log`.

O HIDMaestro instala um certificado próprio (`HIDMaestroTestCert`) nas raízes confiáveis do
Windows para o driver carregar. O desinstalador pergunta se quer remover o HIDMaestro e o
certificado também.

Para recompilar a ponte: `..\ferramentas\dotnet\dotnet.exe publish ponte\ControleHID -c Release -o ponte\ControleHID\publicado`
(o `gerar_instalador.bat` já faz isso).

### Instalar no celular

1. **Pelo QR (mais fácil):** aponte a câmera do celular para o **QR do app** no painel do PC. Abre
   uma página do próprio PC com **Baixar e instalar** (baixa o `ControleStream.apk` pelo Wi-Fi) e
   **Abrir e conectar** (abre o app já configurado com o IP e o código). O Android pede para
   permitir "instalar apps desconhecidos" para o navegador na primeira vez.
   Ou copie o `ControleStream.apk` para o celular (cabo, Drive, WhatsApp…) e abra o arquivo.
2. No PC, abra o **Controle Stream**. O painel mostra o **IP do PC**, o **código de acesso** e o QR.
3. Rodando pelo `iniciar.bat` (sem o instalador), na primeira vez o Windows pergunta sobre o
   firewall para o Python: permita (o app usa as portas 9000 TCP e 9001–9002 UDP).

### Fluidez: o que o programa faz sozinho

No PC (card **Desempenho** do painel, chave **Modo desempenho**, ligada por padrão):

- **Plano de energia** no máximo enquanto transmite, se o PC estiver em "Equilibrado" ou
  "Economia". Um plano próprio (como o do fabricante) é mantido. Volta ao original ao parar.
- **Prioridade alta na CPU e na GPU** para a captura e a codificação: jogo pesado usando a placa
  a 100% não engasga a transmissão.
- Threads de vídeo, som e controle no **agendador multimídia do Windows (MMCSS)**, timer de 1 ms
  e sem "modo de eficiência" do Windows 11.
- Codificador NVENC sem olhar quadros à frente e **sem quadro-chave extra em troca de cena**
  (evita picos que engasgam o Wi-Fi).
- **Ritmo exato da captura**: o ddagrab do ffmpeg esperava entre quadros com o relógio padrão do
  Windows (15,6 ms), o que travava em ~64 quadros/s. Agora ele captura sem esperar e o filtro `fps`
  entrega o ritmo certo (120 quadros/s medidos numa tela de 120 Hz).
- **Pacotes espaçados**: cada quadro sai espalhado em ~1–2 ms em vez de numa rajada só. Rajadas enchem
  a fila do roteador e do Wi-Fi do celular e viram perda de pacote (as travadinhas).
- Dica: **resolução Nativa** é a mais leve para o PC (a imagem vai da GPU direto para o
  codificador; resoluções menores precisam passar pela CPU).

No celular:

- Cada quadro decodificado vai para a tela **na hora** (antes esperava o próximo quadro chegar)
  e, se dois ficarem prontos juntos, mostra só o mais novo.
- Tela na **maior taxa de atualização** do celular (90/120/144 Hz) e modo de desempenho estável
  (sem baixar o clock por esquentar), quando o celular tiver.
- Recepção, decodificação e controle com prioridade de tempo real.
- O HUD mostra os Hz da tela.

### Jogar

1. Abra o **Controle Stream**, toque em **Ler QR code do PC** e aponte para o **QR do app** no
   painel do PC (o IP e o código são preenchidos sozinhos). Também dá para ler esse QR com a câmera
   do celular, ou tocar em **Procurar PC na rede** e digitar o código.
2. Escolha um desempenho rápido ou ajuste à mão, e toque em **Conectar e jogar**.
3. Durante o jogo, toque na tela (ou no "voltar" do celular) para abrir o menu: mudar a
   qualidade sem sair, mostrar/esconder estatísticas ou sair.

### Ajustes de desempenho

| Ajuste | O que faz |
|---|---|
| Resolução | Nativa do PC, 1440p, 1080p, 900p, 720p ou 540p. Menor = menos atraso e menos banda. |
| Quadros por segundo | 30, 60, 90, 120 ou 144. Acima de 60 só ajuda se a tela do celular tiver 90/120/144 Hz. |
| Taxa de bits | 2 a 150 Mbps. Mais = imagem mais nítida, mas exige Wi-Fi melhor (acima de ~50 quase não melhora e aumenta o atraso). |
| Ritmo dos quadros | **Menor atraso** (mostra sempre o quadro mais novo), **Equilibrado** (mostra todos) ou **Mais suave** (no ritmo da tela do celular, menos tremido). |
| Decodificador | **Hardware rápido** (modo de baixa latência do chip, Android 11+), **Hardware padrão** (se a imagem falhar) ou **Software** (só compatibilidade). |
| Taxa de atualização da tela | Máxima do celular ou 60 Hz (economia de bateria). |
| Desempenho contínuo | O celular não baixa o clock ao esquentar (quando o aparelho suporta). |
| Prioridade do codificador | NVENC em **Menor atraso** (p1/ull), **Equilibrado** (p3/ll) ou **Qualidade** (p5/hq). |
| Controle da taxa de bits | **Constante (CBR)**, atraso estável, ou **Variável (VBR)**, imagem melhor em cenas paradas. |
| Cursor do mouse na imagem | Desligue em jogos que já desenham a própria mira/cursor. |
| Wi-Fi em baixa latência | Modo de Wi-Fi de baixa latência do Android 10+. |
| Buffer do som | **Mínimo** (som colado na imagem) ou **Seguro** (menos estalos com Wi-Fi oscilando). |
| HUD compacto | Estatísticas numa linha só. |
| Codec | H.264 (funciona em tudo) ou H.265/HEVC (imagem melhor com a mesma taxa). |
| Proteção contra perda (FEC) | Manda pacotes extras de paridade que reconstroem pacotes perdidos no Wi-Fi. Leve = 10% a mais de banda; Forte = 33%. |
| Quadro-chave a cada | Quanto tempo a imagem leva para "se limpar" depois de uma perda grande. |
| Congelar ao perder pacotes | Ligado: a imagem para por um instante, mas nunca borra. Desligado: não trava, mas pode borrar até o próximo quadro-chave. |
| Só controle | Desliga a imagem e o som: o celular vira só controle e você joga olhando o monitor. |
| Onde o som sai | **Só no celular**: o PC fica no mudo enquanto você joga (o programa guarda o volume e o mudo e devolve ao sair, mesmo se fechar de repente). **Celular e PC**: toca nos dois; o volume no celular acompanha o volume do Windows. **Só no PC**: o celular não recebe som. Dá para trocar também no menu de pausa. |

As **estatísticas** mostram os quadros recebidos e exibidos, os Mbps, a perda de pacotes (e
quantos o FEC recuperou), o ping da rede e o tempo de decodificação no celular. Se a perda passar
de 2%, o texto fica amarelo: aumente a proteção (FEC), baixe a taxa de bits ou use o Wi-Fi de
5 GHz perto do roteador.

Dica de Wi-Fi: o PC no cabo de rede e o celular no Wi-Fi de **5 GHz** é o que dá menos atraso.

### Tela cheia, mouse e teclado

No card **Tela, mouse e teclado** do app (e no menu de pausa, durante o jogo):

| Tela | O que faz |
|---|---|
| Ajustar | Imagem inteira, com faixas pretas nas laterais se o celular for mais comprido que 16:9 |
| Preencher | Tela cheia sem deformar; corta um pouco de cima e de baixo |
| Esticar | Tela cheia esticando a imagem |

| Toque na tela | O que faz |
|---|---|
| Desligado | Tocar na tela não faz nada (menu pelo botão ❚❚ ou Voltar) |
| Touchpad | Arrastar move o mouse · toque = clique · 2 dedos = clique direito · 2 dedos arrastando = rolar · segurar parado = segurar o botão (arrastar) |
| Toque direto | O mouse vai onde você toca e clica ali |
| Analógico | Mouse pelo analógico: um analógico aparece onde o dedo encosta e move o mouse sem parar (mais inclinado = mais rápido) · toque rápido = clique · 2 dedos juntos = clique direito · com o analógico na mão, outro dedo = clique (segurando = arrastar) |

Durante o jogo, o botão do canto (🖱 / 🕹 / ⊘) troca na hora: **mouse → mouse pelo analógico → desligado**.

### Controle virtual na tela

Se não houver controle físico ligado ao celular, aparece um **controle de Xbox na tela**: analógicos,
direcional, A/B/X/Y, LB/RB, LT/RT, Back/Guide/Start (toque rápido no analógico = L3/R3). Dá para
deslizar o dedo de um botão para o outro e apertar vários ao mesmo tempo. Tocar fora dos botões
continua controlando o mouse.

- Ligou um controle USB ou Bluetooth (ou apertou um botão dele)? O controle da tela **some sozinho**.
  Desligou o controle? Ele **volta**.
- Botão **🎮** no canto: mostra ou esconde na hora.
- Em **Controle na tela** (tela inicial ou menu de pausa): *Automático*, *Sempre* ou *Nunca*, além de
  tamanho e opacidade dos botões.

- **Teclado do celular:** botão ⌨ no canto da tela. Aparece também uma barra com ESC, TAB, CTRL,
  ALT, WIN, setas e Enter (CTRL e ALT ficam presos até tocar de novo, para atalhos).
- **Mouse e teclado físicos** (USB-C/OTG ou Bluetooth no celular): funcionam direto. Ao mexer o
  mouse, o ponteiro fica preso no jogo; aperte **Voltar** para soltar e abrir o menu.
- Teclas e botões que estiverem apertados quando o celular desconectar são soltos no PC.

### O que transmitir: tela inteira ou um aplicativo

Durante o jogo, toque no botão **🖥** no canto (ou **O que transmitir** no menu de pausa). O PC manda a
lista de monitores e de aplicativos abertos:

- **Tela inteira**: tudo o que aparece no monitor (com mais de um monitor, escolha qual).
- **Aplicativo específico**: o PC traz a janela para a frente (abre se estiver minimizada) e transmite
  só ela. Se a janela mudar de lugar ou de tamanho, a imagem se ajusta; se o aplicativo fechar, volta
  para a tela inteira. No modo *toque direto*, o toque cai dentro da janela.

A janela precisa ficar visível na tela do PC (a captura pega a área dela no monitor, pela placa de vídeo).

### Segunda tela (o celular vira um monitor extra do PC)

Além de controle, o celular pode ser um **segundo monitor de verdade**: o Windows passa a enxergá-lo em
*Configurações → Sistema → Tela*, e dá para arrastar janelas para ele, estender a área de trabalho etc.

1. No app, toque em **📱 Tela 2** (barra de baixo) ou em **Segunda tela** em *Usar o celular como*.
2. O PC liga um monitor virtual **igual à tela do celular**: o Windows mostra o nome do aparelho
   (ex.: "Galaxy S23"), o tamanho físico real e a resolução em que o celular está como a
   **recomendada**, com todas as taxas que a tela aceita (60/90/120 Hz...). A transmissão anda na taxa
   máxima: num celular de 120 Hz, são 120 quadros por segundo.
3. A lista de resoluções também traz modos de jogo que cabem na tela (2560×1440, 1920×1080, 1600×900,
   1280×720), todos nas mesmas taxas. Se um jogo trocar a resolução (ex.: 1920×1080 a 120 Hz), a
   captura acompanha sozinha e o celular mostra a imagem sem distorcer.
4. No cartão **Segunda tela** do app escolha: posição em relação ao monitor principal (direita,
   esquerda, acima, abaixo), orientação (deitado/em pé), **tamanho das letras** (a resolução continua a
   nativa; muda a escala do Windows: 100%, 150% ou a maior que ele deixa), o que o toque faz (padrão:
   **toque de verdade** do Windows, com vários dedos, rolar e pinça para zoom), som e se o controle
   continua ativo junto. Ao desconectar, o monitor some sozinho.

Se em *Ajustes* a tela do celular estiver em economia (60 Hz), a segunda tela também fica em 60 Hz.

Por dentro: usa o **Virtual Display Driver** (MttVDD, código aberto, licença MIT, assinado), que fica em
`..\ferramentas\vdd` e vai junto no instalador (opção *Segunda tela*). Quem liga e desliga o monitor é a
ponte `ControleHID.exe` (que já roda como administrador pela tarefa agendada), com os comandos
`tela <id> ligar <largura> <altura> <hz> <taxas> <edid>` / `desligar` (o EDID de 128 bytes é
montado pelo `tela_virtual.py` e gravado em `C:\VirtualDisplayDriver\user_edid.bin`). Para instalar ou remover o driver na mão:
`ControleHID.exe --instalar-tela` e `ControleHID.exe --remover-tela` (como administrador; registro em
`telavirtual.log`). O painel do PC mostra o estado no cartão **Segunda tela**.

### Controle: configuração e calibragem

Em **Configurar e calibrar o controle**:

- **Teste ao vivo**: os analógicos aparecem em cinza (valor bruto) e verde (o que vai para o PC).
- **Calibrar centro**: corrige o drift (analógico que "anda sozinho").
- **Calibrar alcance**: gire os analógicos até o fim por 5 s, para que eles cheguem a 100%.
- Para cada analógico: **zona morta**, **alcance máximo**, **curva de resposta**, **anti-zona morta**
  e **inverter eixo vertical**. Para os gatilhos: zona morta.
- **Botões**: escolha o que cada botão faz no PC (ou nada). Há um atalho para trocar A↔B e X↔Y.

### Recompilar o app

O código está em `app-android`. Para gerar o APK de novo, rode `app-android\compilar.bat`
(usa o Java do Android Studio, o Gradle de `..\ferramentas\gradle-9.9.2` e o Android SDK de
`..\ferramentas\android-sdk`, apontado em `app-android\local.properties`).

As fontes do Estilo Bug (Chakra Petch, Inter, JetBrains Mono, licença OFL) ficam em
`app-android\app\src\main\assets\fonts`.

O Python do programa do PC fica em `..\ferramentas\python` (3.15, com Tcl/Tk para a janela do
instalador). O `.venv` desta pasta é criado a partir dele; para gerar o instalador rode
`gerar_instalador.bat`.

---

Transforma o celular em um controle de Xbox para os jogos do PC. Um programa no PC cria um
**controle virtual de Xbox 360** (XInput, pelo driver ViGEmBus), e o celular abre uma página no
navegador com analógicos, direcional, ABXY, LB/RB, LT/RT, Back/Guide/Start e L3/R3. No celular
não é preciso instalar nada.

- Cada celular conectado vira um controle diferente (Jogador 1 a 4).
- Quando o jogo vibra, o celular vibra também (no Android; o iPhone não deixa páginas vibrarem).
- O controle some do Windows assim que o celular desconecta, então nenhum botão fica preso.

> **Por que Xbox 360 e não Xbox One?** O ViGEmBus só consegue emular o Xbox 360 e o DualShock 4.
> Para os jogos não há diferença: o controle de Xbox One usa a mesma interface (XInput),
> com os mesmos botões, e os jogos mostram os ícones de Xbox normalmente.

## Como usar

1. No PC, dê dois cliques em **`iniciar.bat`**. Na primeira vez, ele prepara o Python e
   instala as dependências (precisa de internet).
2. Se o Windows perguntar sobre o firewall, permita o acesso em **redes privadas**.
3. Com o celular no **mesmo Wi-Fi** do PC, leia o QR code que aparece na janela ou digite o
   endereço `https://…:8443/?c=…` mostrado.
4. Na primeira vez, o Chrome avisa que "a conexão não é particular". Toque em **Avançado →
   Continuar**: o certificado foi criado pelo próprio programa, no seu PC.
5. Deixe a janela do programa aberta no PC e jogue.

Dica: no Chrome do Android, use **⋮ → Adicionar à tela inicial** para abrir o controle como um app.

## Com o GameSir X5 Lite (ou outro controle USB-C no celular)

1. Encaixe o celular no GameSir e abra o endereço **https** (o http não enxerga controles USB).
2. **Aperte qualquer botão do GameSir.** O navegador só mostra o controle para a página depois
   disso. Aparece uma tela com o nome do controle, os analógicos e os botões apertados.
3. Jogue no PC. A tela do celular fica acesa sozinha enquanto a página está aberta.

Todos os botões viram os do Xbox: A/B/X/Y, LB/RB, LT/RT (analógicos), os dois analógicos com
L3/R3, direcional, View/Menu (Back/Start) e o botão Home (Guide). No Android, o botão Home do
GameSir pode ser capturado pelo sistema em vez de ir para o PC.

Se algum botão sair trocado, ou a tela avisar que o controle não usa o layout padrão, coloque o
GameSir no modo **X-input/Xbox** (veja o manual ou o app GameSir).

## Requisitos

- Windows 10 ou 11 com Python 3.9 ou mais novo.
- Driver do controle: **HIDMaestro** (vem no instalador; precisa do `ControleHID.exe`) ou
  **ViGEmBus** (<https://github.com/nefarius/ViGEmBus/releases>).

## Conferir se o Windows reconheceu o controle

Com o celular conectado, pressione **Win + R**, execute `joy.cpl`, selecione o controle
(Xbox One S, Series ou 360, conforme o driver escolhido) e teste os botões pelo celular.

## Problemas comuns

| Sintoma | O que fazer |
|---|---|
| O celular não abre a página | Confira se os dois estão no mesmo Wi-Fi e se o firewall do Windows liberou o Python em redes privadas. |
| "Sem conexão — confira o código" | Abra o endereço completo, com `?c=`. O código fica salvo em `codigo.txt`; apague esse arquivo para gerar outro. |
| A porta 8080 ou 8443 está ocupada | Rode `set PORTA=9000` (ou `set PORTA_HTTPS=9443`) e depois `.venv\Scripts\python.exe server.py`. |
| O GameSir não aparece na página | Use o endereço **https**, aperte um botão do controle e, se precisar, recarregue a página com ele já encaixado. |
| O aviso de "conexão não particular" voltou | O IP do PC mudou e o programa criou um certificado novo. Toque em Avançado → Continuar de novo. |

## Segurança

Só abre o controle quem tem o código de acesso (que está no link e no QR). O endereço https é
criptografado com um certificado criado no seu PC (`cert.pem` e `chave.pem`); o http não é.
Use apenas na sua rede de casa.

## Arquivos

- `server.py`: servidor no PC (página + WebSocket + controle virtual); também inicia o servidor do app.
- `controles_pc.py`: escolha do driver do controle (HIDMaestro pela ponte ou ViGEmBus).
- `ponte/ControleHID`: a ponte em C# para o HIDMaestro.
- `servidor_app.py`: transmissão para o app Android (captura da tela com NVENC, som, controle por UDP, FEC).
- `..\ferramentas\ffmpeg`: o ffmpeg usado para capturar e codificar a tela.
- `static/index.html`: o controle que aparece no celular (pelo navegador).
- `static/painel.html`: o painel do PC (visual Bug).
- `tela_virtual.py`: liga/desliga o monitor virtual da segunda tela e ajusta resolução e posição.
- `toque_pc.py`: toque de verdade no Windows (vários dedos) para a segunda tela.
- `ponte/ControleHID/TelaVirtual.cs`: instala e liga o driver de tela virtual.
- `iniciar.bat`: prepara o ambiente e inicia o servidor.

---
Controle Stream · por Robin Bug — @eusourobinbug
