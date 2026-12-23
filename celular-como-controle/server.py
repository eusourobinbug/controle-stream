"""Controle pelo celular: cria um controle virtual de Xbox 360 no Windows.

O celular abre uma página no navegador (mesma rede Wi-Fi) e manda os botões
e analógicos por WebSocket. Cada celular conectado vira um controle separado
(até 4 jogadores, como num Xbox). A vibração do jogo é repassada ao celular.

Uso:  python server.py           (porta padrão 8080)
      set PORTA=9000 & python server.py
"""

import asyncio
import contextlib
import json
import logging
import mimetypes
import os
import secrets
import socket
import ssl
import subprocess
import sys
import threading
import time
from pathlib import Path

from websockets.asyncio.server import serve
from websockets.datastructures import Headers
from websockets.http11 import Response

from caminhos import CONGELADO, DADOS, RECURSOS

# Instalado (.exe sem console): tudo o que seria impresso vai para um arquivo de log.
if CONGELADO and len(sys.argv) == 1:
    try:
        _log = open(DADOS / "servidor.log", "w", encoding="utf-8", buffering=1)
        sys.stdout = sys.stderr = _log
    except OSError:
        pass

ESTATICOS = RECURSOS / "static"
mimetypes.add_type("image/webp", ".webp")  # o registro do Windows nem sempre conhece
ARQUIVO_CODIGO = DADOS / "codigo.txt"
PORTA = int(os.environ.get("PORTA", "8080"))
PORTA_HTTPS = int(os.environ.get("PORTA_HTTPS", "8443"))
ARQUIVO_CERT = DADOS / "cert.pem"
ARQUIVO_CHAVE = DADOS / "chave.pem"

# Erros de conexão (ex.: o celular recusando o certificado na 1ª vez) não interessam.
logging.getLogger("websockets").setLevel(logging.CRITICAL)

# --- Driver do controle virtual (HIDMaestro ou ViGEmBus: ver controles_pc.py) ---
import controles_pc  # noqa: E402

# Botões no padrão XInput
BOTOES = {
    "UP": 0x0001, "DOWN": 0x0002, "LEFT": 0x0004, "RIGHT": 0x0008,
    "START": 0x0010, "BACK": 0x0020, "L3": 0x0040, "R3": 0x0080,
    "LB": 0x0100, "RB": 0x0200, "GUIDE": 0x0400,
    "A": 0x1000, "B": 0x2000, "X": 0x4000, "Y": 0x8000,
}


def driver_disponivel():
    """(algum driver funciona?, detalhe do problema)"""
    est = controles_pc.estado()
    if any(o["disponivel"] for o in est["opcoes"]):
        return True, None
    return False, controles_pc._erro_vg or "ControleHID.exe e ViGEmBus não encontrados"


# --- Código de acesso (fica salvo para o link não mudar a cada execução) ---
def ler_codigo() -> str:
    if ARQUIVO_CODIGO.exists():
        codigo = ARQUIVO_CODIGO.read_text(encoding="utf-8").strip()
        if codigo:
            return codigo
    codigo = secrets.token_urlsafe(6)
    ARQUIVO_CODIGO.write_text(codigo, encoding="utf-8")
    return codigo


CODIGO = ler_codigo()


def ip_local() -> str:
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))  # não envia nada, só escolhe a interface
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


def limitar(v, minimo=-1.0, maximo=1.0) -> float:
    try:
        v = float(v)
    except (TypeError, ValueError):
        return 0.0
    return max(minimo, min(maximo, v))


def codigo_da_url(caminho: str) -> str:
    from urllib.parse import parse_qs, urlsplit

    return parse_qs(urlsplit(caminho).query).get("c", [""])[0]


# --- HTTP: serve a página do controle --------------------------------------
def responder(status: int, motivo: str, corpo: bytes, tipo: str) -> Response:
    cabecalhos = Headers(
        [
            ("Content-Type", tipo),
            ("Content-Length", str(len(corpo))),
            ("Cache-Control", "no-cache"),
        ]
    )
    return Response(status, motivo, cabecalhos, corpo)


def processar_http(conexao, pedido):
    caminho = pedido.path.split("?", 1)[0]
    if caminho in ("/painel", "/api/estado", "/api/encerrar", "/api/opcoes"):
        ip = conexao.remote_address[0] if conexao.remote_address else ""
        if ip not in ("127.0.0.1", "::1"):  # o painel só abre no próprio PC
            return responder(403, "Forbidden", "Somente no PC".encode(), "text/plain; charset=utf-8")
        if caminho == "/painel":
            return responder(200, "OK", (ESTATICOS / "painel.html").read_bytes(), "text/html; charset=utf-8")
        if caminho == "/api/encerrar":
            asyncio.get_running_loop().call_later(0.3, SAIR.set)
            return responder(200, "OK", b"{}", "application/json")
        if caminho == "/api/opcoes":
            from urllib.parse import parse_qs, urlsplit

            import desempenho_pc

            q = parse_qs(urlsplit(pedido.path).query)
            if "modo_desempenho" in q:
                ligado = q["modo_desempenho"][0] == "1"
                desempenho_pc.salvar_opcoes(modo_desempenho=ligado)
                if not ligado:
                    threading.Thread(target=desempenho_pc.PlanoEnergia.restaurar, daemon=True).start()
                print(f"    modo desempenho: {'ligado' if ligado else 'desligado'}")
            if "controle" in q:
                try:
                    controles_pc.escolher(q["controle"][0])
                    print(f"    driver do controle: {controles_pc.DRIVERS[q['controle'][0]][0]} (vale para as próximas conexões)")
                except ValueError:
                    return responder(400, "Bad Request", b"{}", "application/json")
            corpo = dict(desempenho_pc.resumo(), controle=controles_pc.estado())
            return responder(200, "OK", json.dumps(corpo, ensure_ascii=False).encode(), "application/json; charset=utf-8")
        corpo = json.dumps(estado_painel(), ensure_ascii=False).encode()
        return responder(200, "OK", corpo, "application/json; charset=utf-8")
    if caminho in ("/app", "/ControleStream.apk"):
        # QR do app: a câmera do celular abre esta página, que instala (ou abre) o app
        if not secrets.compare_digest(codigo_da_url(pedido.path), CODIGO):
            return responder(403, "Forbidden", "Código inválido".encode(), "text/plain; charset=utf-8")
        if caminho == "/app":
            return responder(200, "OK", (ESTATICOS / "app.html").read_bytes(), "text/html; charset=utf-8")
        from caminhos import achar_apk

        apk = achar_apk()
        if not apk:
            return responder(404, "Not Found", "APK não encontrado no PC".encode(), "text/plain; charset=utf-8")
        r = responder(200, "OK", apk.read_bytes(), "application/vnd.android.package-archive")
        r.headers["Content-Disposition"] = 'attachment; filename="ControleStream.apk"'
        print("    celular baixando o app (ControleStream.apk)")
        return r
    if caminho == "/ws":
        if not secrets.compare_digest(codigo_da_url(pedido.path), CODIGO):
            return responder(403, "Forbidden", "Código inválido".encode(), "text/plain; charset=utf-8")
        return None  # segue para o WebSocket

    if caminho == "/":
        caminho = "/index.html"
    arquivo = (ESTATICOS / caminho.lstrip("/")).resolve()
    if ESTATICOS not in arquivo.parents or not arquivo.is_file():
        return responder(404, "Not Found", b"Nao encontrado", "text/plain; charset=utf-8")
    tipo = mimetypes.guess_type(arquivo.name)[0] or "application/octet-stream"
    if tipo.startswith("text/") or tipo in ("application/javascript", "application/json"):
        tipo += "; charset=utf-8"
    return responder(200, "OK", arquivo.read_bytes(), tipo)


# --- WebSocket: um controle virtual por celular ----------------------------
async def controle(ws):
    endereco = ws.remote_address[0] if ws.remote_address else "?"
    loop = asyncio.get_running_loop()
    fila: asyncio.Queue = asyncio.Queue()

    # Chamado pelo driver (em outra thread) quando o jogo vibra ou define o jogador.
    def vibrar(grande, pequeno, jogador):
        loop.call_soon_threadsafe(fila.put_nowait, (grande, pequeno, jogador))

    pad, aviso = await asyncio.to_thread(controles_pc.criar_pad, vibrar)
    if pad is None:
        print(f"[!] Não foi possível criar o controle: {controles_pc.ultimo_erro}")
        await ws.send(json.dumps({"t": "erro", "msg": "O PC não conseguiu criar o controle virtual."}))
        await ws.close()
        return

    chave = id(ws)
    CLIENTES_WEB[chave] = {"tipo": "web", "ip": endereco, "desde": time.time(), "jogador": None,
                           "controle": pad.nome}

    async def repassar_notificacoes():
        jogador = None
        while True:
            grande, pequeno, j = await fila.get()
            if j:
                jogador = j
                if chave in CLIENTES_WEB:
                    CLIENTES_WEB[chave]["jogador"] = j
            msg = {"t": "vib", "v": max(grande, pequeno)}
            if jogador:
                msg["j"] = jogador
            try:
                await ws.send(json.dumps(msg))
            except Exception:
                return

    tarefa = asyncio.create_task(repassar_notificacoes())
    # Estado atual do controle (o navegador manda só o que mudou)
    botoes, gat = 0, {"LT": 0, "RT": 0}
    analog = {"L": (0, 0), "R": (0, 0)}
    print(f"[+] Celular conectado: {endereco} ({pad.nome}, {pad.driver})")
    await ws.send(json.dumps({"t": "ok"}))
    if aviso:
        print(f"    {aviso}")

    try:
        async for mensagem in ws:
            try:
                dados = json.loads(mensagem)
            except (TypeError, ValueError):
                continue
            for d in dados if isinstance(dados, list) else [dados]:
                if not isinstance(d, dict):
                    continue
                if "b" in d:  # botão
                    botao = BOTOES.get(d["b"])
                    if botao is not None:
                        botoes = (botoes | botao) if d.get("v") else (botoes & ~botao)
                elif "s" in d:  # analógico (y do navegador cresce para baixo)
                    x, y = limitar(d.get("x")), -limitar(d.get("y"))
                    analog["L" if d["s"] == "L" else "R"] = (round(x * 32767), round(y * 32767))
                elif "g" in d:  # gatilho
                    gat["LT" if d["g"] == "LT" else "RT"] = round(limitar(d.get("v"), 0.0, 1.0) * 255)
            (lx, ly), (rx, ry) = analog["L"], analog["R"]
            pad.atualizar(botoes, gat["LT"], gat["RT"], lx, ly, rx, ry)
    except Exception:
        pass
    finally:
        tarefa.cancel()
        CLIENTES_WEB.pop(chave, None)
        try:
            pad.fechar()
        except Exception:
            pass
        print(f"[-] Celular desconectado: {endereco}")


# --- HTTPS: o navegador só libera controle físico e "tela acesa" em HTTPS ---
def contexto_https(ip: str):
    """Cria (ou reaproveita) um certificado próprio para o IP do PC."""
    try:
        import datetime
        import ipaddress

        from cryptography import x509
        from cryptography.hazmat.primitives import hashes, serialization
        from cryptography.hazmat.primitives.asymmetric import ec
        from cryptography.x509.oid import NameOID
    except ImportError as e:
        return None, f"pacote 'cryptography' não carregou ({e})"

    agora = datetime.datetime.now(datetime.timezone.utc)
    valido = False
    if ARQUIVO_CERT.exists() and ARQUIVO_CHAVE.exists():
        try:
            cert = x509.load_pem_x509_certificate(ARQUIVO_CERT.read_bytes())
            ips = cert.extensions.get_extension_for_class(x509.SubjectAlternativeName).value.get_values_for_type(
                x509.IPAddress
            )
            valido = ipaddress.ip_address(ip) in ips and cert.not_valid_after_utc > agora + datetime.timedelta(days=7)
        except Exception:
            valido = False

    if not valido:
        chave = ec.generate_private_key(ec.SECP256R1())
        nome = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "Controle pelo celular")])
        cert = (
            x509.CertificateBuilder()
            .subject_name(nome)
            .issuer_name(nome)
            .public_key(chave.public_key())
            .serial_number(x509.random_serial_number())
            .not_valid_before(agora - datetime.timedelta(days=1))
            .not_valid_after(agora + datetime.timedelta(days=825))
            .add_extension(
                x509.SubjectAlternativeName(
                    [
                        x509.DNSName("localhost"),
                        x509.IPAddress(ipaddress.ip_address(ip)),
                        x509.IPAddress(ipaddress.ip_address("127.0.0.1")),
                    ]
                ),
                critical=False,
            )
            .add_extension(x509.BasicConstraints(ca=False, path_length=None), critical=True)
            .sign(chave, hashes.SHA256())
        )
        ARQUIVO_CHAVE.write_bytes(
            chave.private_bytes(
                serialization.Encoding.PEM,
                serialization.PrivateFormat.PKCS8,
                serialization.NoEncryption(),
            )
        )
        ARQUIVO_CERT.write_bytes(cert.public_bytes(serialization.Encoding.PEM))

    ctx = ssl.create_default_context(ssl.Purpose.CLIENT_AUTH)
    ctx.load_cert_chain(ARQUIVO_CERT, ARQUIVO_CHAVE)
    return ctx, None


def mostrar_qr(url: str) -> None:
    try:
        import qrcode
    except ImportError:
        return
    qr = qrcode.QRCode(border=1)
    qr.add_data(url)
    qr.make(fit=True)
    qr.print_ascii(invert=True)


# --- Painel do PC (janela própria) -----------------------------------------
CLIENTES_WEB = {}
INFO = {"gpu": "detectando…"}
APP = None
SAIR: asyncio.Event = None  # criado dentro do loop


def qr_svg(url: str) -> str:
    try:
        import qrcode
        import qrcode.image.svg

        return qrcode.make(url, image_factory=qrcode.image.svg.SvgPathImage, border=1).to_string(encoding="unicode")
    except Exception:
        return ""


def detectar_gpu():
    try:
        saida = subprocess.run(
            ["powershell", "-NoProfile", "-Command", "(Get-CimInstance Win32_VideoController).Name"],
            capture_output=True, text=True, encoding="oem", errors="replace", timeout=15,
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        ).stdout
        # a "placa" do monitor virtual da segunda tela não conta como placa de vídeo
        nomes = [n.strip() for n in saida.splitlines() if n.strip() and "virtual display" not in n.lower()]
        INFO["gpu"] = ", ".join(nomes) or "não identificada"
    except Exception:
        INFO["gpu"] = "não identificada"


def estado_painel():
    import desempenho_pc
    from servidor_app import Video, achar_ffmpeg

    jogadores = list(CLIENTES_WEB.values())
    if APP:
        jogadores = APP.estado() + jogadores
    driver_ok, driver_erro = driver_disponivel()
    try:
        import tela_virtual

        segunda = tela_virtual.estado()
    except Exception as e:
        segunda = {"disponivel": False, "instalado": False, "ligada": False, "erro": str(e)}
    return dict(INFO, jogadores=jogadores, agora=time.time(), driver=driver_ok, segunda_tela=segunda,
                driver_erro=driver_erro, ffmpeg=bool(achar_ffmpeg()), captura=Video.METODO_OK,
                desempenho=desempenho_pc.resumo(), controle=controles_pc.estado())


def abrir_painel(url: str) -> None:
    if os.environ.get("SEM_PAINEL"):
        return
    candidatos = [
        os.path.expandvars(r"%ProgramFiles(x86)%\Microsoft\Edge\Application\msedge.exe"),
        os.path.expandvars(r"%ProgramFiles%\Microsoft\Edge\Application\msedge.exe"),
        os.path.expandvars(r"%LocalAppData%\Google\Chrome\Application\chrome.exe"),
        os.path.expandvars(r"%ProgramFiles%\Google\Chrome\Application\chrome.exe"),
    ]
    for exe in candidatos:
        if os.path.exists(exe):
            perfil = DADOS / ".painel"
            subprocess.Popen([exe, f"--app={url}", "--window-size=1200,800", f"--user-data-dir={perfil}",
                              "--no-first-run", "--no-default-browser-check"])
            return
    import webbrowser

    webbrowser.open(url)


async def principal():
    global APP, SAIR
    SAIR = asyncio.Event()
    ip = ip_local()
    url_http = f"http://{ip}:{PORTA}/?c={CODIGO}"
    url_https = f"https://{ip}:{PORTA_HTTPS}/?c={CODIGO}"
    opcoes = dict(process_request=processar_http, ping_interval=5, ping_timeout=5)
    threading.Thread(target=detectar_gpu, daemon=True).start()

    try:
        ctx, erro_https = contexto_https(ip)
    except Exception as erro:
        ctx, erro_https = None, str(erro)

    erro_app = None
    try:
        from servidor_app import ServidorApp

        APP = ServidorApp(CODIGO)
        await APP.iniciar()
    except Exception as erro:
        APP = None
        erro_app = str(erro)

    url_nav = url_https if ctx else url_http
    INFO.update(ip=ip, codigo=CODIGO, porta_app=9000, url_navegador=url_nav, url_http=url_http,
                https=bool(ctx), erro_https=erro_https, app_ok=erro_app is None, erro_app=erro_app,
                qr=qr_svg(url_nav), nome_pc=socket.gethostname(),
                qr_app=qr_svg(f"http://{ip}:{PORTA}/app?c={CODIGO}"))

    async with contextlib.AsyncExitStack() as pilha:
        await pilha.enter_async_context(serve(controle, "0.0.0.0", PORTA, **opcoes))
        if ctx:
            await pilha.enter_async_context(serve(controle, "0.0.0.0", PORTA_HTTPS, ssl=ctx, **opcoes))

        print()
        print("=" * 60)
        print(f"  Controle pelo celular ({controles_pc.DRIVERS[controles_pc.escolhido()][0]})")
        print("=" * 60)
        driver_ok, driver_erro = driver_disponivel()
        if not driver_ok:
            print("[!] Driver do controle virtual NÃO encontrado.")
            print("    Reinstale o Controle Stream (ele traz o HIDMaestro e o ViGEmBus).")
            print(f"    Detalhe: {driver_erro}")
            print()
        if erro_app:
            print(f"[!] Servidor do app Android desligado: {erro_app}")
        else:
            print("APP ANDROID (ControleStream.apk): transmissão de tela + som + controle")
            print(f"  IP do PC: {ip}     Código de acesso: {CODIGO}")
            print()
            print("-" * 60)
        print("PELO NAVEGADOR (sem instalar nada, só controle):")
        if ctx:
            print("No celular (mesmo Wi-Fi), leia o QR ou abra este endereço:")
            print(f"  {url_https}")
            print()
            print("Na 1ª vez o navegador avisa que a conexão não é particular:")
            print("toque em 'Avançado' e depois em 'Continuar'. É o seu próprio PC.")
            print("Esse endereço aceita o controle USB do celular (GameSir etc.).")
            print()
            print(f"Só botões na tela, sem aviso:  {url_http}")
            print()
            mostrar_qr(url_https)
        else:
            print(f"[!] HTTPS desligado ({erro_https}); o controle USB do celular não vai funcionar.")
            print("No celular (mesmo Wi-Fi), abra este endereço ou leia o QR:")
            print(f"  {url_http}")
            print()
            mostrar_qr(url_http)
        painel = f"http://127.0.0.1:{PORTA}/painel"
        print(f"Painel: {painel}")
        print("Deixe esta janela aberta. Para sair: botão Encerrar no painel ou Ctrl+C.")
        abrir_painel(painel)
        await SAIR.wait()
        if APP:
            for s in list(APP.sessoes.values()):
                s.fechar()
        print("Servidor encerrado.")


def devolver_som():
    """Garante que o som e o plano de energia do PC voltam ao normal ao sair."""
    try:
        from servidor_app import SomPC

        if SomPC.estado == "so-celular":  # só se foi este programa que mutou
            SomPC.definir(False, esperar=True)
    except Exception:
        pass
    try:
        import desempenho_pc

        desempenho_pc.PlanoEnergia.restaurar()
    except Exception:
        pass


def ja_aberto() -> bool:
    """Se o programa já está rodando (porta ocupada por ele), só reabre o painel."""
    try:
        with socket.create_connection(("127.0.0.1", PORTA), timeout=1) as s:
            s.sendall(b"GET /api/estado HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n")
            return b"codigo" in s.recv(4096)
    except OSError:
        return False


if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "--som_pc":  # processo auxiliar do som (versão instalada)
        import som_pc

        som_pc.main(sys.argv[2] if len(sys.argv) > 2 else "estado")
        sys.exit(0)
    if len(sys.argv) > 1 and sys.argv[1] == "--desinstalar":
        import desinstalar

        desinstalar.main()
        sys.exit(0)
    if sys.platform != "win32":
        print("Aviso: o controle virtual só funciona no Windows.")
    if ja_aberto():
        print("O programa já está aberto: abrindo o painel.")
        abrir_painel(f"http://127.0.0.1:{PORTA}/painel")
        sys.exit(0)
    try:
        asyncio.run(principal())
    except KeyboardInterrupt:
        pass
    except OSError as erro:
        print(f"Não foi possível abrir a porta {PORTA}: {erro}")
        print("Tente outra porta:  set PORTA=9000 & python server.py")
    finally:
        devolver_som()
