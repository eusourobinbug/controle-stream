# Componentes de terceiros — Controle Stream

O código próprio do Controle Stream é MIT (veja `LICENSE`). Os componentes
abaixo são de terceiros, mantêm as próprias licenças e **não** estão incluídos
neste repositório (salvo as fontes com licença OFL, indicadas). Baixe cada um
da fonte oficial. Antes de qualquer release com instalador/APK, esta lista
precisa estar fechada: texto de licença incluído no pacote e obrigações
cumpridas (ver `PENDENCIAS.md`).

## Não incluídos no repositório — baixar da fonte oficial

| Componente | Uso | Licença / estado |
|---|---|---|
| **FFmpeg** (build usada localmente é GPL v3 — o arquivo `LICENSE` da pasta local é a GPL-3.0) | Captura e codificação da tela no PC | ⚠️ **Pendente antes de redistribuir:** se o instalador juntar o `ffmpeg.exe`, é preciso cumprir a GPL da build exata (incluir licença, avisos e oferta/código-fonte correspondente) ou trocar por build LGPL e cumprir a LGPL. Preferência: baixar da fonte oficial e não redistribuir sem cumprir. Fonte: https://ffmpeg.org/download.html |
| **HIDMaestro v2.3.0** | Driver de controle Xbox One/Series/360 (ponte C# referencia `HIDMaestro.Core.dll`) | MIT segundo o guia técnico; o gerador do instalador já copia `LICENSE` e `THIRD-PARTY-NOTICES.txt` do pacote. ⚠️ Conferir texto/origem oficial e o certificado de teste que ele instala nas raízes confiáveis antes da release. |
| **ViGEmBus** (instaladores MSI vindos do pacote Python `vgamepad`) | Driver reserva de controle Xbox 360 | ⚠️ **Pendente:** confirmar licença/termos de redistribuição dos MSI e incluir avisos, ou orientar instalação a partir da fonte oficial: https://github.com/nefarius/ViGEmBus/releases |
| **Virtual Display Driver (MttVDD) 26.12.3** | Segunda tela (monitor virtual) | MIT segundo o guia técnico/gerador, assinado via SignPath; o gerador escreve um LEIA-ME com crédito. ⚠️ Incluir o texto MIT completo no pacote e conferir a fonte: https://github.com/VirtualDrivers/Virtual-Display-Driver |
| **Google Play Services Code Scanner 16.1.0** | Leitura de QR no app Android | Termos do Google Play Services / SDK; dependência baixada pelo Gradle, não redistribuída no código. |
| **Android Gradle Plugin 9.5.2, Gradle, Android SDK, JDK/Android Studio** | Compilar o app Android | Apache-2.0 (AGP/Gradle) e termos do Android SDK; ferramentas de build, não incluídas. |
| **.NET 10 SDK / runtime** | Compilar/publicar a ponte `ControleHID` | MIT (runtime/SDK da Microsoft); não incluído. A publicação single-file embute o runtime — manter avisos da Microsoft no pacote. |

## Bibliotecas Python (instaladas pelo `iniciar.bat`/pip, não incluídas)

`vgamepad`, `websockets`, `qrcode`, `cryptography`, `soundcard`, `numpy`,
`pycaw` (e, para gerar o instalador, `pyinstaller` e `pillow`). Cada uma com
a própria licença (em geral MIT/BSD/Apache). ⚠️ Antes da release, gerar a
lista exata com versões do ambiente de build e incluir os avisos exigidos no
instalador (o PyInstaller junta essas bibliotecas no executável).

## Incluídos no repositório

| Componente | Onde | Licença |
|---|---|---|
| Fontes **Chakra Petch**, **Inter** e **JetBrains Mono** | `app-android/app/src/main/assets/fonts/` | SIL Open Font License 1.1 — textos `OFL-*.txt` junto das fontes. ✅ |
| Arte do Robin Bug (`robin-bug.webp`, `robin_bug.webp`, ícones) | `celular-como-controle/static/`, `app-android/.../res/drawable/`, `celular-como-controle/instalador/` | Arte do projeto: **não** coberta pela MIT do código (ver `LICENSE`). |
| Fontes web via Google Fonts (painel/páginas) | `celular-como-controle/static/*.html` | Carregadas do Google na hora do uso; as famílias são OFL. ⚠️ Avaliar servir localmente para funcionar sem internet. |

Marcas citadas (Xbox, Windows, Android, PlayStation etc.) pertencem aos
respectivos donos; projeto independente, sem afiliação.
