// Segunda tela: o monitor virtual do Windows (Virtual Display Driver, MIT, assinado pela SignPath).
//
// O driver é um adaptador de vídeo "Root\MttVDD" (IddCx). Ele lê C:\VirtualDisplayDriver\vdd_settings.xml
// quando liga. Então, para mudar a resolução: grava o XML com o modo do celular em primeiro e liga
// (ou reinicia) o adaptador. Desligado (desabilitado no Gerenciador de Dispositivos), o monitor some.
// Tudo isso precisa de administrador: por isso fica aqui, na ponte, que já abre elevada.

using System.ComponentModel;
using System.Runtime.InteropServices;
using System.Xml.Linq;

static class TelaVirtual
{
    public const string HWID = @"Root\MttVDD";
    const string PASTA_CFG = @"C:\VirtualDisplayDriver";
    static Guid ClasseDisplay = new("4d36e968-e325-11ce-bfc1-08002be10318");

    public static Action<string> Log = _ => { };

    /// <summary>Pasta com MttVDD.inf (instalado: ..\TelaVirtual; código-fonte: ferramentas\vdd\x64).</summary>
    public static string? PastaDriver()
    {
        string b = AppContext.BaseDirectory;
        foreach (var c in new[] {
            Path.Combine(b, "..", "TelaVirtual"),
            Path.Combine(b, "TelaVirtual"),
            Path.Combine(b, "..", "..", "..", "..", "ferramentas", "vdd", "x64"),
            Path.Combine(b, "..", "..", "..", "..", "..", "ferramentas", "vdd", "x64"),
        })
        {
            if (File.Exists(Path.Combine(c, "MttVDD.inf"))) return Path.GetFullPath(c);
        }
        return null;
    }

    // ------------------------------------------------------------------ estado
    public static bool Instalado() => AcharDispositivo(out _, out _);

    public static bool Ligado()
    {
        if (!AcharDispositivo(out _, out uint inst)) return false;
        return CM_Get_DevNode_Status(out _, out uint problema, inst, 0) == 0 && problema != CM_PROB_DISABLED;
    }

    // ------------------------------------------------------------------ instalar / remover
    /// <summary>Cria o adaptador (se faltar) e instala o driver. Deixa o adaptador desligado.</summary>
    public static void Instalar()
    {
        string pasta = PastaDriver() ?? throw new FileNotFoundException("driver da segunda tela (MttVDD.inf) não encontrado");
        GravarConfig(1920, 1080, 60);
        if (!AcharDispositivo(out _, out _))
        {
            IntPtr lista = SetupDiCreateDeviceInfoList(ref ClasseDisplay, IntPtr.Zero);
            if (lista == INVALIDO) throw new Win32Exception();
            try
            {
                var dev = NovoDevInfo();
                if (!SetupDiCreateDeviceInfoW(lista, "Display", ref ClasseDisplay, null, IntPtr.Zero, DICD_GENERATE_ID, ref dev))
                    throw new Win32Exception();
                byte[] hw = System.Text.Encoding.Unicode.GetBytes(HWID + "\0\0");
                if (!SetupDiSetDeviceRegistryPropertyW(lista, ref dev, SPDRP_HARDWAREID, hw, (uint)hw.Length))
                    throw new Win32Exception();
                if (!SetupDiCallClassInstaller(DIF_REGISTERDEVICE, lista, ref dev))
                    throw new Win32Exception();
                Log("segunda tela: adaptador criado");
            }
            finally { SetupDiDestroyDeviceInfoList(lista); }
        }
        if (!UpdateDriverForPlugAndPlayDevicesW(IntPtr.Zero, HWID, Path.Combine(pasta, "MttVDD.inf"), INSTALLFLAG_FORCE, out bool reiniciar))
        {
            int erro = Marshal.GetLastWin32Error();
            if (erro != ERROR_NO_MORE_ITEMS) throw new Win32Exception(erro);
        }
        Log($"segunda tela: driver instalado (reiniciar o PC: {reiniciar})");
        Mudar(DICS_DISABLE);
    }

    public static void Remover()
    {
        if (!AcharDispositivo(out _, out _)) return;
        IntPtr lista = Lista();
        try
        {
            if (!AcharEm(lista, out var dev)) return;
            if (!SetupDiCallClassInstaller(DIF_REMOVE, lista, ref dev)) throw new Win32Exception();
            Log("segunda tela: adaptador removido");
        }
        finally { SetupDiDestroyDeviceInfoList(lista); }
    }

    // ------------------------------------------------------------------ ligar / desligar
    /// <param name="taxas">taxas de atualização da tela do celular, ex.: "60,90,120"</param>
    /// <param name="edidHex">EDID de 128 bytes (nome, tamanho físico e modo nativo do celular), em hexadecimal</param>
    public static void Ligar(int w, int h, int hz, string taxas = "", string edidHex = "")
    {
        if (!Instalado()) Instalar();
        var lista = new SortedSet<int> { 60, hz };
        foreach (var t in taxas.Split(',', StringSplitOptions.RemoveEmptyEntries))
            if (int.TryParse(t, out int r) && r >= 30 && r <= hz) lista.Add(r);
        byte[]? edid = null;
        try { if (edidHex.Length == 256) edid = Convert.FromHexString(edidHex); } catch { edid = null; }
        GravarConfig(w, h, hz, lista, edid);
        if (Ligado()) Mudar(DICS_PROPCHANGE);   // reinicia: lê o XML de novo
        else Mudar(DICS_ENABLE);
        Log($"segunda tela ligada: {w}x{h} @ {hz} Hz (taxas {string.Join(",", lista)}, EDID {(edid != null ? "do celular" : "padrão")})");
    }

    public static void Desligar()
    {
        if (Instalado() && Ligado())
        {
            Mudar(DICS_DISABLE);
            Log("segunda tela desligada");
        }
    }

    /// <summary>XML do driver: um monitor, com o modo do celular em primeiro (o preferido do Windows).</summary>
    static void GravarConfig(int w, int h, int hz, SortedSet<int>? taxas = null, byte[]? edid = null)
    {
        Directory.CreateDirectory(PASTA_CFG);
        string modelo = Path.Combine(PastaDriver() ?? PASTA_CFG, "vdd_settings.xml");
        XDocument doc;
        try { doc = XDocument.Load(modelo); }
        catch { doc = new XDocument(new XElement("vdd_settings")); }
        var raiz = doc.Root!;
        XElement Filho(XElement pai, string nome)
        {
            var e = pai.Element(nome);
            if (e == null) { e = new XElement(nome); pai.Add(e); }
            return e;
        }
        Filho(Filho(raiz, "monitors"), "count").Value = "1";
        // todas as taxas da tela do celular valem para todas as resoluções (60, 90, 120 Hz...)
        var glob = Filho(raiz, "global");
        glob.RemoveNodes();
        foreach (int r in taxas ?? new SortedSet<int> { 60, hz })
            glob.Add(new XElement("g_refresh_rate", r));
        var res = Filho(raiz, "resolutions");
        res.RemoveNodes();
        var feitos = new HashSet<(int, int)>();
        void Modo(int a, int b)
        {
            if (a < 640 && b < 640 || a > w || b > h || !feitos.Add((a, b))) return;
            res.Add(new XElement("resolution", new XElement("width", a), new XElement("height", b), new XElement("refresh_rate", hz)));
        }
        Modo(w, h);   // a nativa primeiro: é a recomendada
        // resoluções de jogo que cabem na tela (o celular mostra com faixas pretas, sem distorcer)
        bool deitado = w >= h;
        foreach (var (a, b) in new[] { (2560, 1440), (1920, 1080), (1600, 900), (1280, 720) })
            if (deitado) Modo(a, b); else Modo(b, a);
        // e a mesma proporção da tela em tamanhos menores (mais leve para o PC e para o Wi-Fi)
        foreach (double f in new[] { 0.75, 0.5 })
            Modo((int)(w * f) & ~7, (int)(h * f) & ~7);
        // o cursor do mouse desenhado na imagem (o ddagrab captura o cursor de software)
        var cur = raiz.Element("cursor");
        if (cur?.Element("HardwareCursor") is XElement hc) hc.Value = "false";
        // EDID do celular: o Windows mostra o nome dele, o tamanho físico e o modo nativo como recomendado
        string arqEdid = Path.Combine(PASTA_CFG, "user_edid.bin");
        var cfgEdid = Filho(raiz, "edid");
        if (edid != null && edid.Length == 128)
        {
            File.WriteAllBytes(arqEdid, edid);
            Filho(cfgEdid, "CustomEdid").Value = "true";
            Filho(cfgEdid, "PreventSpoof").Value = "false";
        }
        else
        {
            Filho(cfgEdid, "CustomEdid").Value = "false";
            try { File.Delete(arqEdid); } catch { }
        }
        doc.Save(Path.Combine(PASTA_CFG, "vdd_settings.xml"));
    }

    // ------------------------------------------------------------------ SetupAPI
    static IntPtr Lista()
    {
        IntPtr l = SetupDiGetClassDevsW(ref ClasseDisplay, null, IntPtr.Zero, DIGCF_PRESENT);
        if (l == INVALIDO) throw new Win32Exception();
        return l;
    }

    static SP_DEVINFO_DATA NovoDevInfo() => new() { cbSize = (uint)Marshal.SizeOf<SP_DEVINFO_DATA>() };

    static bool AcharEm(IntPtr lista, out SP_DEVINFO_DATA achado)
    {
        var buf = new byte[2048];
        for (uint i = 0; ; i++)
        {
            var dev = NovoDevInfo();
            if (!SetupDiEnumDeviceInfo(lista, i, ref dev)) break;
            if (SetupDiGetDeviceRegistryPropertyW(lista, ref dev, SPDRP_HARDWAREID, out _, buf, (uint)buf.Length, out uint n))
            {
                var ids = System.Text.Encoding.Unicode.GetString(buf, 0, (int)n).Split('\0', StringSplitOptions.RemoveEmptyEntries);
                if (ids.Any(x => x.Equals(HWID, StringComparison.OrdinalIgnoreCase))) { achado = dev; return true; }
            }
        }
        achado = default;
        return false;
    }

    static bool AcharDispositivo(out SP_DEVINFO_DATA dev, out uint instancia)
    {
        IntPtr lista = Lista();
        try
        {
            bool ok = AcharEm(lista, out dev);
            instancia = ok ? dev.DevInst : 0;
            return ok;
        }
        finally { SetupDiDestroyDeviceInfoList(lista); }
    }

    static void Mudar(uint estado)
    {
        IntPtr lista = Lista();
        try
        {
            if (!AcharEm(lista, out var dev)) throw new InvalidOperationException("adaptador da segunda tela não encontrado");
            var p = new SP_PROPCHANGE_PARAMS
            {
                Header = new SP_CLASSINSTALL_HEADER { cbSize = (uint)Marshal.SizeOf<SP_CLASSINSTALL_HEADER>(), InstallFunction = DIF_PROPERTYCHANGE },
                StateChange = estado,
                Scope = DICS_FLAG_GLOBAL,
                HwProfile = 0,
            };
            if (!SetupDiSetClassInstallParamsW(lista, ref dev, ref p, (uint)Marshal.SizeOf<SP_PROPCHANGE_PARAMS>()))
                throw new Win32Exception();
            if (!SetupDiCallClassInstaller(DIF_PROPERTYCHANGE, lista, ref dev))
                throw new Win32Exception();
        }
        finally { SetupDiDestroyDeviceInfoList(lista); }
    }

    static readonly IntPtr INVALIDO = new(-1);
    const uint DIGCF_PRESENT = 0x2, DICD_GENERATE_ID = 0x1, SPDRP_HARDWAREID = 0x1;
    const uint DIF_REGISTERDEVICE = 0x19, DIF_REMOVE = 0x5, DIF_PROPERTYCHANGE = 0x12;
    const uint DICS_ENABLE = 1, DICS_DISABLE = 2, DICS_PROPCHANGE = 3, DICS_FLAG_GLOBAL = 1;
    const uint INSTALLFLAG_FORCE = 1, CM_PROB_DISABLED = 22;
    const int ERROR_NO_MORE_ITEMS = 259;

    [StructLayout(LayoutKind.Sequential)]
    struct SP_DEVINFO_DATA { public uint cbSize; public Guid ClassGuid; public uint DevInst; public IntPtr Reserved; }

    [StructLayout(LayoutKind.Sequential)]
    struct SP_CLASSINSTALL_HEADER { public uint cbSize; public uint InstallFunction; }

    [StructLayout(LayoutKind.Sequential)]
    struct SP_PROPCHANGE_PARAMS { public SP_CLASSINSTALL_HEADER Header; public uint StateChange; public uint Scope; public uint HwProfile; }

    [DllImport("setupapi.dll", SetLastError = true)]
    static extern IntPtr SetupDiCreateDeviceInfoList(ref Guid classGuid, IntPtr hwnd);
    [DllImport("setupapi.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    static extern IntPtr SetupDiGetClassDevsW(ref Guid classGuid, string? enumerator, IntPtr hwnd, uint flags);
    [DllImport("setupapi.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    static extern bool SetupDiCreateDeviceInfoW(IntPtr set, string name, ref Guid classGuid, string? desc, IntPtr hwnd, uint flags, ref SP_DEVINFO_DATA data);
    [DllImport("setupapi.dll", SetLastError = true)]
    static extern bool SetupDiSetDeviceRegistryPropertyW(IntPtr set, ref SP_DEVINFO_DATA data, uint prop, byte[] buf, uint size);
    [DllImport("setupapi.dll", SetLastError = true)]
    static extern bool SetupDiGetDeviceRegistryPropertyW(IntPtr set, ref SP_DEVINFO_DATA data, uint prop, out uint tipo, byte[] buf, uint size, out uint necessario);
    [DllImport("setupapi.dll", SetLastError = true)]
    static extern bool SetupDiCallClassInstaller(uint func, IntPtr set, ref SP_DEVINFO_DATA data);
    [DllImport("setupapi.dll", SetLastError = true)]
    static extern bool SetupDiEnumDeviceInfo(IntPtr set, uint idx, ref SP_DEVINFO_DATA data);
    [DllImport("setupapi.dll", SetLastError = true)]
    static extern bool SetupDiSetClassInstallParamsW(IntPtr set, ref SP_DEVINFO_DATA data, ref SP_PROPCHANGE_PARAMS p, uint size);
    [DllImport("setupapi.dll", SetLastError = true)]
    static extern bool SetupDiDestroyDeviceInfoList(IntPtr set);
    [DllImport("newdev.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    static extern bool UpdateDriverForPlugAndPlayDevicesW(IntPtr hwnd, string hwid, string inf, uint flags, out bool reiniciar);
    [DllImport("cfgmgr32.dll")]
    static extern int CM_Get_DevNode_Status(out uint status, out uint problema, uint devInst, uint flags);
}
