# Controle Stream — pendências antes de release (atualizado 23/12/2026)

Estado: **pacote limpo de código-fonte montado** a partir de
`E:\Claude\Controle android` (pasta liberada por Jairo em 23/12/2026), por
lista de permissão. **Sem download/release ainda** e sem chamar de estável.
Este arquivo é interno de preparação; pode ir ao repositório como transparência
ou ficar de fora na publicação, a critério do agente principal.

## O que entrou no pacote

- `celular-como-controle/`: programa do PC em Python (11 módulos), páginas
  `static/`, ponte C# `ponte/ControleHID` (código + projeto), gerador do
  instalador (`instalador/gerar.py`, `icone.py`, ícones) e guia técnico.
- `app-android/`: app Android Java 3.1 (16 arquivos Java, manifesto, recursos,
  fontes OFL com licenças), Gradle e `compilar.bat`.
- Raiz: README honesto, LICENSE MIT, THIRD_PARTY_NOTICES, .gitignore
  reforçado e `docs/SEGURANCA-E-COMPILACAO.md`.
- Limpezas feitas na cópia: caminhos locais do guia técnico removidos, IP de
  exemplo genérico no app, `signingConfig = signingConfigs.debug` retirado do
  release do Android.

## O que ficou de fora (e por quê)

- [x] `cert.pem`, `chave.pem`, `codigo.txt`, `opcoes.json` — certificado,
  chave privada, código de acesso e configurações locais. **Nunca publicar.**
  Como já existiram na pasta de desenvolvimento, tratar como material local:
  ao instalar de verdade, gerar novos (o programa gera sozinho se não
  existirem). Se o código/certificado atuais já foram compartilhados em
  prints/vídeos, rotacionar apagando os arquivos.
- [x] `ControleStream.apk` (debug) e `ControleStream-Setup.exe` (instalador
  anterior) — binários antigos, fora do código; release só reconstruída.
- [x] `ferramentas/` inteira — FFmpeg (GPL), HIDMaestro, VDD, ViGEmBus via
  vgamepad, SDKs (Android/.NET/Python/Gradle) e downloads: terceiros, baixar
  das fontes oficiais (ver THIRD_PARTY_NOTICES).
- [x] Builds e caches: `app/build`, `build/`, `bin/`, `obj/`, `publicado/`,
  `__pycache__/`, `instalador/build/`; `local.properties` (caminho local do
  SDK); `SKILL.md` interno (alternativa Sunshine/Moonlight, fora do produto).
- [ ] **`celular-como-controle/instalador/setup.py` NÃO entrou**: o arquivo foi
  sinalizado numa checagem automática de risco de execução ao ser copiado do
  PC, então não foi incluído nem executado. Sem ele, `gerar_instalador.bat`
  não fecha o instalador. Próximo passo: Jairo/agente principal autorizar
  explicitamente a inclusão após revisão, ou reescrever a interface do
  instalador. Não publicar instalador sem resolver isso.

## Segurança de rede (revisão feita no código, correções pendentes)

- [ ] Canal do app Android (9000/TCP + mídia UDP) sem cifragem; código de
  acesso em texto puro e na URL do navegador. Cifrar/autenticar ou limitar e
  documentar o risco antes de “estável”.
- [ ] Código de acesso permanente, sem expiração e sem limite de tentativas:
  adicionar expiração/rotação pela interface e freio de tentativas.
- [ ] Rotas locais do painel (`/api/encerrar`, `/api/opcoes`, `/api/estado`)
  sem autenticação/checagem de origem: proteger contra chamadas de sites
  abertos no navegador do PC (token local + Host/Origin).
- [ ] Firewall: regra mínima só em rede privada, removida na desinstalação;
  conferir o que o instalador cria hoje.
- [ ] Testes negativos: código errado repetido, aparelho não pareado, Wi-Fi
  de convidados/terceiros, reconexão e queda de rede; confirmar que teclas/
  botões são soltos ao desconectar.

## Licenças de terceiros (antes de redistribuir instalador/APK)

- [ ] FFmpeg: build local é GPL v3. Cumprir GPL (licença + fonte/oferta) ou
  trocar por build LGPL cumprindo a LGPL; incluir avisos no instalador.
- [ ] ViGEmBus: confirmar redistribuição dos MSI (vindos do vgamepad) e
  avisos, ou baixar da fonte oficial na instalação.
- [ ] HIDMaestro v2.3.0: confirmar origem/licença MIT, incluir textos (o
  gerador já copia) e explicar o certificado de teste nas raízes confiáveis.
- [ ] Virtual Display Driver 26.12.3: incluir texto MIT completo e crédito.
- [ ] Bibliotecas Python embutidas pelo PyInstaller: lista com versões +
  avisos. Fontes OFL já estão com licenças no pacote. ✅

## Reconstrução e testes (antes de release)

- [ ] Alinhar versão em app (3.1), instalador e README; APK **release
  assinado** com chave própria guardada fora do repositório (hoje só debug).
- [ ] Recompilar ponte C#, programa do PC e instalador a partir deste pacote
  limpo (depende do `setup.py`, acima) e conferir hashes SHA256.
- [ ] Teste limpo: Windows sem o app → instalar → parear por QR e por código
  → jogar/controlar/segunda tela → desinstalar (drivers, tarefa agendada,
  firewall e certificado tratados); Android real com controle físico e na
  tela; navegador como controle.
- [ ] Só então: criar repo público `controle-stream`, publicar código +
  binários fora do snapshot, release com `SHA256SUMS.txt`, baixar do GitHub e
  reinstalar antes de divulgar. Se algo ficar parcial, divulgar como beta.
