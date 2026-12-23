// ControleHID: ponte do Controle Stream para o HIDMaestro.
//
// Escuta só em 127.0.0.1 (TCP, porta 9005 por padrão). Um cliente por vez (o servidor do
// Controle Stream). Protocolo em linhas de texto UTF-8:
//   ping                                   -> pong <versão>
//   criar <id> <perfil>                    -> ok <id> <nome do controle>   |  erro <id> <mensagem>
//   estado <id> <botões> <lt> <rt> <lx> <ly> <rx> <ry>   (botões no padrão XInput, lt/rt 0-255,
//                                             analógicos -32768..32767 com Y para cima positivo)
//   remover <id>
//   tela <id> ligar <largura> <altura> <hz>   -> ok <id> ligada   |  erro <id> <mensagem>
//   tela <id> desligar                        -> ok <id> desligada
//   tela <id> estado                          -> ok <id> <instalada|ausente> <ligada|desligada>
// A ponte manda:  vib <id> <motor grande 0-255> <motor pequeno 0-255>
//                 log <texto>
// Ao desconectar o cliente, todos os controles dele são removidos.
//
// Outros modos:  ControleHID.exe --instalar   (instala/atualiza o driver e sai)
//                ControleHID.exe --remover    (remove todos os controles virtuais e sai)
//                ControleHID.exe --instalar-tela / --remover-tela   (driver da segunda tela)
// Ao desconectar o cliente, a segunda tela (se ele ligou) é desligada.

using System.Collections.Concurrent;
using System.Net;
using System.Net.Sockets;
using System.Text;
using HIDMaestro;

const string VERSAO = "1.2.0";
const HMOutputSource HidOutputSrc = HMOutputSource.HidOutput;
int porta = 9005;
bool sairSemCliente = false;
for (int i = 0; i < args.Length; i++)
{
    if (args[i] == "--porta" && i + 1 < args.Length) porta = int.Parse(args[++i]);
    else if (args[i] == "--sair-sem-cliente") sairSemCliente = true;
}
string pastaLog = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.CommonApplicationData), "ControleStream");
Directory.CreateDirectory(pastaLog);
bool soTela = args.Contains("--instalar-tela") || args.Contains("--remover-tela");
var log = new StreamWriter(Path.Combine(pastaLog, soTela ? "telavirtual.log" : "controlehid.log"), append: false) { AutoFlush = true };
void Log(string s) { try { lock (log) log.WriteLine($"{DateTime.Now:HH:mm:ss.fff} {s}"); } catch { } }
TelaVirtual.Log = Log;

// Segunda tela (monitor virtual): só o driver, sem o HIDMaestro
if (soTela)
{
    try
    {
        if (args.Contains("--remover-tela")) TelaVirtual.Remover();
        else TelaVirtual.Instalar();
        return 0;
    }
    catch (Exception e)
    {
        Log($"segunda tela: falha: {e}");
        return 4;
    }
}

using var ctx = new HMContext();
try
{
    ctx.LoadDefaultProfiles();
    if (args.Contains("--remover"))
    {
        HMContext.RemoveAllVirtualControllers();
        Log("controles virtuais removidos");
        return 0;
    }
    ctx.InstallDriver();
    Log($"driver: {ctx.LastDriverInstall}");
    if (args.Contains("--instalar")) return 0;
}
catch (Exception e)
{
    Log($"falha ao preparar o driver: {e}");
    return 2;
}

// Tarefas agendadas começam com prioridade baixa: o controle não pode atrasar
try { System.Diagnostics.Process.GetCurrentProcess().PriorityClass = System.Diagnostics.ProcessPriorityClass.AboveNormal; } catch { }

var ouvinte = new TcpListener(IPAddress.Loopback, porta);
try { ouvinte.Start(); }
catch (SocketException e)
{
    Log($"porta {porta} ocupada ({e.SocketErrorCode}): outra ponte já está rodando");
    return 3;
}
Log($"ControleHID {VERSAO} ouvindo em 127.0.0.1:{porta}");

while (true)
{
    if (sairSemCliente)
    {
        // Sem ninguém usando por 30 s: fecha sozinho (o servidor abre de novo quando precisar)
        var espera = ouvinte.AcceptTcpClientAsync();
        if (!espera.Wait(TimeSpan.FromSeconds(30)))
        {
            Log("ninguém conectado há 30 s: saindo");
            return 0;
        }
        Atender(espera.Result);
    }
    else
    {
        Atender(ouvinte.AcceptTcpClient());
    }
}

void Atender(TcpClient cliente)
{
    cliente.NoDelay = true;
    Log("cliente conectado");
    var controles = new ConcurrentDictionary<string, HMController>();
    using var fluxo = cliente.GetStream();
    var leitor = new StreamReader(fluxo, new UTF8Encoding(false));
    var escritor = new StreamWriter(fluxo, new UTF8Encoding(false)) { AutoFlush = true, NewLine = "\n" };
    var travaEscrita = new object();
    void Enviar(string s) { lock (travaEscrita) { try { escritor.WriteLine(s); } catch { } } }
    int pacotesLogados = 0;
    bool usouTela = false;

    try
    {
        string? linha;
        while ((linha = leitor.ReadLine()) != null)
        {
            var p = linha.Split(' ', 3);
            switch (p[0])
            {
                case "ping":
                    Enviar($"pong {VERSAO}");
                    break;
                case "criar" when p.Length == 3:
                {
                    string id = p[1];
                    try
                    {
                        var perfil = ctx.GetProfile(p[2]) ?? throw new ArgumentException($"perfil desconhecido: {p[2]}");
                        var c = ctx.CreateController(perfil, $"controlestream-{id}");
                        c.OutputReceived += (ctrl, pk) =>
                        {
                            var d = pk.Data.Span;
                            if (pacotesLogados++ < 20)
                                Log($"saída {id}: fonte={pk.Source} id={pk.ReportId} dados={Convert.ToHexString(d)}");
                            int grande = -1, pequeno = -1;
                            if (pk.Source == HMOutputSource.XInput)
                            {   // Xbox 360: [0, 0, motor grande, motor pequeno, 2]; os outros pacotes são LED/estado
                                if (d.Length == 5 && d[4] == 2) { grande = d[2]; pequeno = d[3]; }
                            }
                            else if (pk.Source == HidOutputSrc && pk.ReportId == 3 && d.Length >= 5)
                            {   // Xbox One/Series (Bluetooth): ativar, gat. esq., gat. dir., forte, fraco (0-100)
                                grande = Math.Min(255, d[3] * 255 / 100); pequeno = Math.Min(255, d[4] * 255 / 100);
                            }
                            else if (pk.Source == HidOutputSrc && d.Length >= 4)
                            {   // Xbox One/Series (xinputhid, relatório 15): gat. esq., gat. dir., forte, fraco (0-100)
                                grande = Math.Min(255, d[2] * 255 / 100); pequeno = Math.Min(255, d[3] * 255 / 100);
                            }
                            if (grande >= 0) Enviar($"vib {id} {grande} {pequeno}");
                        };
                        if (controles.TryRemove(id, out var antigo)) antigo.Dispose();
                        controles[id] = c;
                        Log($"criado {id}: {perfil.Name} ({perfil.VendorId:X4}:{perfil.ProductId:X4}) via {c.Backend}");
                        Enviar($"ok {id} {perfil.Name}");
                    }
                    catch (Exception e)
                    {
                        Log($"erro ao criar {id}: {e}");
                        Enviar($"erro {id} {e.Message.Replace('\n', ' ')}");
                    }
                    break;
                }
                case "estado" when p.Length == 3:
                {
                    if (!controles.TryGetValue(p[1], out var c)) break;
                    var v = p[2].Split(' ');
                    if (v.Length < 7) break;
                    int botoes = int.Parse(v[0]);
                    float lt = int.Parse(v[1]) / 255f, rt = int.Parse(v[2]) / 255f;
                    // HID: 0..1 com 0,5 no centro; Y do HID cresce para baixo
                    float Eixo(string s) => (int.Parse(s) + 32768) / 65535f;
                    float lx = Eixo(v[3]), ly = 1f - Eixo(v[4]), rx = Eixo(v[5]), ry = 1f - Eixo(v[6]);
                    var estado = new HMGamepadState
                    {
                        Buttons = Botoes(botoes),
                        Hat = Direcional(botoes),
                        Axes = HMGamepadStateHelpers.StandardAxes(c.Profile, lx, ly, rx, ry, lt, rt),
                    };
                    c.SubmitState(in estado);
                    break;
                }
                case "tela" when p.Length == 3:
                {
                    string id = p[1];
                    var v = p[2].Split(' ');
                    try
                    {
                        switch (v[0])
                        {
                            case "ligar" when v.Length >= 4:
                                TelaVirtual.Ligar(int.Parse(v[1]), int.Parse(v[2]), int.Parse(v[3]),
                                    v.Length > 4 ? v[4] : "", v.Length > 5 ? v[5] : "");
                                usouTela = true;
                                Enviar($"ok {id} ligada");
                                break;
                            case "desligar":
                                TelaVirtual.Desligar();
                                Enviar($"ok {id} desligada");
                                break;
                            default:
                                Enviar($"ok {id} {(TelaVirtual.Instalado() ? "instalada" : "ausente")} {(TelaVirtual.Ligado() ? "ligada" : "desligada")}");
                                break;
                        }
                    }
                    catch (Exception e)
                    {
                        Log($"segunda tela: erro: {e}");
                        Enviar($"erro {id} {e.Message.Replace('\n', ' ')}");
                    }
                    break;
                }
                case "remover" when p.Length >= 2:
                    if (controles.TryRemove(p[1], out var r)) { r.Dispose(); Log($"removido {p[1]}"); }
                    break;
            }
        }
    }
    catch (Exception e)
    {
        Log($"conexão encerrada: {e.Message}");
    }
    finally
    {
        foreach (var c in controles.Values) { try { c.Dispose(); } catch { } }
        controles.Clear();
        if (usouTela) { try { TelaVirtual.Desligar(); } catch (Exception e) { Log($"segunda tela: {e.Message}"); } }
        Log("cliente desconectado: controles removidos");
    }
}

static HMButton Botoes(int b)
{
    var r = HMButton.None;
    if ((b & 0x1000) != 0) r |= HMButton.A;
    if ((b & 0x2000) != 0) r |= HMButton.B;
    if ((b & 0x4000) != 0) r |= HMButton.X;
    if ((b & 0x8000) != 0) r |= HMButton.Y;
    if ((b & 0x0100) != 0) r |= HMButton.LeftBumper;
    if ((b & 0x0200) != 0) r |= HMButton.RightBumper;
    if ((b & 0x0020) != 0) r |= HMButton.Back;
    if ((b & 0x0010) != 0) r |= HMButton.Start;
    if ((b & 0x0040) != 0) r |= HMButton.LeftStick;
    if ((b & 0x0080) != 0) r |= HMButton.RightStick;
    if ((b & 0x0400) != 0) r |= HMButton.Guide;
    return r;
}

static HMHat Direcional(int b)
{
    bool c = (b & 1) != 0, bx = (b & 2) != 0, e = (b & 4) != 0, d = (b & 8) != 0;
    if (c && d) return HMHat.NorthEast;
    if (c && e) return HMHat.NorthWest;
    if (bx && d) return HMHat.SouthEast;
    if (bx && e) return HMHat.SouthWest;
    if (c) return HMHat.North;
    if (bx) return HMHat.South;
    if (e) return HMHat.West;
    if (d) return HMHat.East;
    return HMHat.None;
}
