# Segurança de rede e compilação — Controle Stream

Documento honesto para quem vai usar ou compilar. Resumo em linguagem simples
primeiro, detalhes depois.

## Em linguagem simples 🔒

- O Controle Stream abre portas na **rede da sua casa** para o celular falar
  com o PC. Quem souber o **código de acesso** consegue ver a tela e controlar
  mouse, teclado e controle. Trate o código como a senha do seu PC.
- Use só no seu Wi-Fi, com aparelhos seus. **Nunca** redirecione portas no
  roteador para expor o PC à internet, e não use em Wi-Fi de visitas,
  condomínio, trabalho ou público.
- O aplicativo Android conversa **sem cifragem** na rede local (texto puro):
  alguém na mesma rede com ferramentas de captura poderia ver o código e a
  transmissão. Isso está na lista de correções antes de chamar de estável.
- Para trocar o código: feche o programa, apague o arquivo `codigo.txt` da
  pasta de dados e abra de novo — um código novo é gerado.

## Como a autenticação funciona hoje (revisão de 23/12/2026)

- O código de acesso é gerado com `secrets.token_urlsafe(6)` na primeira vez e
  guardado em `codigo.txt` (pasta do programa rodando do código-fonte, ou
  `%LOCALAPPDATA%\ControleStream` instalado). Ele **não expira** e não há
  limite de tentativas de login.
- Comparações usam `secrets.compare_digest`. O código viaja na URL
  (`?c=...`) nas páginas do navegador e em texto puro no canal TCP do app.
- Portas (todas escutando em `0.0.0.0`): **8080/TCP** HTTP (página do
  controle, QR e download do APK com código), **8443/TCP** HTTPS com
  certificado autoassinado gerado no PC (EC P-256; chave sem senha em
  `chave.pem` na pasta de dados), **9000/TCP** canal do app Android (login com
  o código, depois token de sessão de 32 bits), **9001/UDP** entrada do
  controle/mouse (exige token da sessão e mesmo IP), **9002/UDP** descoberta
  (responde nome do PC e porta a quem mandar o broadcast na rede).
- Vídeo e som vão por UDP **sem cifragem**.
- O painel do PC (`/painel`, `/api/estado`, `/api/opcoes`, `/api/encerrar`)
  só responde para `127.0.0.1`/`::1`, mas sem autenticação nem checagem de
  origem — um site aberto no navegador do PC poderia tentar chamar essas
  rotas locais. Correção pendente (token local + checagem de Host/Origin).
- Comandos remotos aceitos de cliente autenticado: botões/analógicos do
  controle, mouse (relativo e absoluto), roda, teclas, texto digitado, toque
  na segunda tela, troca de qualidade/alvo de transmissão e lista de janelas.
  Não há execução de comandos do sistema a partir da rede.
- A ponte `ControleHID.exe` roda como administrador (tarefa agendada criada
  pelo instalador) para o driver de controle; ela escuta só em `127.0.0.1`.

## Correções de segurança pendentes antes de “estável”

Ver checklist completo em `../PENDENCIAS.md`. Em resumo: cifrar/autenticar o
canal do app (ou documentar e limitar o risco), código com expiração/rotação
fácil e limite de tentativas, proteger as rotas locais do painel, regra de
firewall mínima (só rede privada) removida na desinstalação e testes
negativos (código errado, aparelho não pareado, Wi-Fi de terceiros).

## Compilação (a partir deste código)

Pré-requisitos externos (não estão no repositório; ver
`../THIRD_PARTY_NOTICES.md`): pasta `ferramentas/` ao lado de
`celular-como-controle/` e `app-android/`, com `ffmpeg/bin/ffmpeg.exe`,
`hidmaestro/v2.3.0/` (inclui `HIDMaestro.Core.dll`), `vdd/x64/` (MttVDD),
`dotnet/` (.NET 10 SDK), `gradle-9.9.2/` e `android-sdk/` — ou equivalentes
instalados no sistema, ajustando os caminhos.

1. **Programa do PC (sem instalar):** `celular-como-controle\iniciar.bat`
   cria `.venv`, instala `requirements.txt` e roda `server.py`. Precisa de
   Python, FFmpeg acessível e um driver de controle (HIDMaestro ou ViGEmBus).
2. **Ponte C#:** `dotnet publish celular-como-controle\ponte\ControleHID -c Release -o celular-como-controle\ponte\ControleHID\publicado`
3. **App Android (debug, só teste):** `app-android\compilar.bat` usa o Java do
   Android Studio, o Gradle e o SDK da pasta `ferramentas/` (caminho do SDK em
   `app-android\local.properties`, que **não** vai para o repositório) e gera
   `ControleStream.apk` de debug na raiz. Release exige chave própria fora do
   repositório.
4. **Instalador:** `celular-como-controle\gerar_instalador.bat` (PyInstaller).
   ⚠️ A interface do instalador (`instalador/setup.py`) ainda **não** está
   neste pacote — ver `../PENDENCIAS.md`. Não gere release sem fechar
   licenças de FFmpeg/ViGEmBus/HIDMaestro/VDD e os testes.
