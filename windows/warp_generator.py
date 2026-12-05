# -*- coding: utf-8 -*-
"""
WARP VPN - генерирует Cloudflare WARP прямо в приложении и подключается одной кнопкой
(через движок AmneziaWG с обфускацией для обхода DPI).
Запуск:  python warp_generator.py        (графический интерфейс)
         python warp_generator.py --cli  (вывод конфига в консоль)
"""
import base64, datetime, json, os, random, sys, threading, urllib.request

API = "https://api.cloudflareclient.com/v0i1909051800"

# ---------- X25519 (чистый Python, без внешних зависимостей) ----------
_P = 2 ** 255 - 19
_A24 = 121665

def _x25519(k: bytes, u: bytes) -> bytes:
    k = bytearray(k); k[0] &= 248; k[31] &= 127; k[31] |= 64
    k = int.from_bytes(k, "little")
    x1 = int.from_bytes(u, "little") & ((1 << 255) - 1)
    x2, z2, x3, z3, swap = 1, 0, x1, 1, 0
    for t in reversed(range(255)):
        kt = (k >> t) & 1
        swap ^= kt
        if swap:
            x2, x3, z2, z3 = x3, x2, z3, z2
        swap = kt
        a = (x2 + z2) % _P; aa = a * a % _P
        b = (x2 - z2) % _P; bb = b * b % _P
        e = (aa - bb) % _P
        c = (x3 + z3) % _P; d = (x3 - z3) % _P
        da = d * a % _P; cb = c * b % _P
        x3 = (da + cb) ** 2 % _P
        z3 = x1 * (da - cb) ** 2 % _P
        x2 = aa * bb % _P
        z2 = e * (aa + _A24 * e) % _P
    if swap:
        x2, z2 = x3, z3
    return (x2 * pow(z2, _P - 2, _P) % _P).to_bytes(32, "little")

def gen_keys():
    priv = os.urandom(32)
    pub = _x25519(priv, (9).to_bytes(32, "little"))
    return base64.b64encode(priv).decode(), base64.b64encode(pub).decode()

# ---------- Настройки ----------
DNS_PRESETS = {
    "Cloudflare (1.1.1.1)": "1.1.1.1, 1.0.0.1, 2606:4700:4700::1111, 2606:4700:4700::1001",
    "Google (8.8.8.8)": "8.8.8.8, 8.8.4.4, 2001:4860:4860::8888, 2001:4860:4860::8844",
    "AdGuard (без рекламы)": "94.140.14.14, 94.140.15.15, 2a10:50c0::ad1:ff, 2a10:50c0::ad2:ff",
    "Quad9 (защита)": "9.9.9.9, 149.112.112.112, 2620:fe::fe, 2620:fe::9",
}

ENDPOINTS = [
    "162.159.192.1:2408", "162.159.195.1:500", "188.114.97.66:3138",
    "188.114.98.224:4500", "162.159.192.5:894", "188.114.96.1:1701",
    "engage.cloudflareclient.com:2408",
]

MODES = {
    "AmneziaWG (обход DPI)": "awg",
    "WireGuard (обычный)": "wg",
}

def _req(url, data=None, method="POST", token=None):
    headers = {"User-Agent": "okhttp/3.12.1", "Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    body = json.dumps(data).encode() if data is not None else None
    r = urllib.request.Request(url, data=body, headers=headers, method=method)
    with urllib.request.urlopen(r, timeout=20) as resp:
        return json.loads(resp.read().decode())

def generate(dns="Cloudflare (1.1.1.1)", endpoint="Случайный", mode="AmneziaWG (обход DPI)", mtu=1280):
    priv, pub = gen_keys()
    tos = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z")
    reg = _req(API + "/reg", {"install_id": "", "tos": tos, "key": pub,
                              "fcm_token": "", "type": "ios", "locale": "en_US"})
    res = reg["result"]
    upd = _req(API + "/reg/" + res["id"], {"warp_enabled": True}, "PATCH", res["token"])
    cfg = upd["result"]["config"]
    peer_pub = cfg["peers"][0]["public_key"]
    v4 = cfg["interface"]["addresses"]["v4"]
    v6 = cfg["interface"]["addresses"]["v6"]
    ep = random.choice(ENDPOINTS[:-1]) if endpoint == "Случайный" else endpoint

    lines = ["[Interface]", "PrivateKey = " + priv]
    if MODES.get(mode, "awg") == "awg":
        lines += ["Jc = 4", "Jmin = 40", "Jmax = 70", "S1 = 0", "S2 = 0",
                  "H1 = 1", "H2 = 2", "H3 = 3", "H4 = 4"]
    lines += ["Address = %s/32, %s/128" % (v4, v6),
              "DNS = " + DNS_PRESETS.get(dns, dns),
              "MTU = %d" % int(mtu), "",
              "[Peer]", "PublicKey = " + peer_pub,
              "AllowedIPs = 0.0.0.0/0, ::/0",
              "Endpoint = " + ep,
              "PersistentKeepalive = 25", ""]
    return "\n".join(lines)

# ---------- Подключение (Windows, движок AmneziaWG) ----------
import subprocess, tempfile
IS_WIN = os.name == "nt"
TUNNEL = "warp"
NOWIN = 0x08000000 if IS_WIN else 0

def app_dir():
    base = os.environ.get("APPDATA") if IS_WIN else os.path.expanduser("~")
    p = os.path.join(base or ".", "WarpVPN")
    os.makedirs(p, exist_ok=True)
    return p

CONF = os.path.join(app_dir(), TUNNEL + ".conf")
SETTINGS = os.path.join(app_dir(), "settings.json")

def load_settings():
    try:
        with open(SETTINGS, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return {}

def save_settings(d):
    with open(SETTINGS, "w", encoding="utf-8") as f:
        json.dump(d, f, ensure_ascii=False)

def is_admin():
    if not IS_WIN:
        return True
    try:
        import ctypes
        return bool(ctypes.windll.shell32.IsUserAnAdmin())
    except Exception:
        return False

def relaunch_as_admin():
    import ctypes
    if getattr(sys, "frozen", False):
        exe, args = sys.executable, ""
    else:
        exe, args = sys.executable, '"%s"' % os.path.abspath(__file__)
    ctypes.windll.shell32.ShellExecuteW(None, "runas", exe, args, None, 1)
    sys.exit(0)

def find_awg():
    for env in ("ProgramFiles", "ProgramW6432", "ProgramFiles(x86)"):
        base = os.environ.get(env)
        if base:
            p = os.path.join(base, "AmneziaWG", "amneziawg.exe")
            if os.path.exists(p):
                return p
    return None

def install_awg(log):
    arch = os.environ.get("PROCESSOR_ARCHITEW6432") or os.environ.get("PROCESSOR_ARCHITECTURE", "AMD64")
    key = {"AMD64": "amd64", "ARM64": "arm64", "X86": "x86"}.get(arch.upper(), "amd64")
    log("Ищу последнюю версию движка AmneziaWG...")
    r = urllib.request.Request("https://api.github.com/repos/amnezia-vpn/amneziawg-windows-client/releases/latest",
                               headers={"User-Agent": "WarpVPN"})
    with urllib.request.urlopen(r, timeout=30) as resp:
        rel = json.loads(resp.read().decode())
    url = next(a["browser_download_url"] for a in rel["assets"]
               if a["name"].endswith(".msi") and key in a["name"])
    msi = os.path.join(tempfile.gettempdir(), "amneziawg.msi")
    log("Скачиваю движок (" + rel.get("tag_name", "") + ")...")
    urllib.request.urlretrieve(url, msi)
    log("Устанавливаю движок...")
    subprocess.run(["msiexec", "/i", msi, "/qn", "/norestart"], check=True, creationflags=NOWIN)
    p = find_awg()
    if not p:
        raise RuntimeError("Не удалось установить AmneziaWG")
    return p

def tunnel_running():
    if not IS_WIN:
        return False
    try:
        out = subprocess.run(["sc", "query", "state=", "all"], capture_output=True, text=True,
                             creationflags=NOWIN).stdout
        blocks = out.split("SERVICE_NAME:")
        return any(("Tunnel$" + TUNNEL) in b.splitlines()[0] and "RUNNING" in b for b in blocks if b.strip())
    except Exception:
        return False

def connect(log):
    if not IS_WIN:
        raise RuntimeError("Подключение из приложения работает только в Windows. "
                           "На других системах импортируйте warp.conf в AmneziaWG.")
    awg = find_awg() or install_awg(log)
    if tunnel_running():
        subprocess.run([awg, "/uninstalltunnelservice", TUNNEL], creationflags=NOWIN)
    log("Поднимаю туннель...")
    res = subprocess.run([awg, "/installtunnelservice", CONF], capture_output=True, text=True,
                         creationflags=NOWIN)
    if res.returncode != 0:
        raise RuntimeError((res.stderr or res.stdout or "ошибка запуска туннеля").strip())

def disconnect():
    awg = find_awg()
    if awg:
        subprocess.run([awg, "/uninstalltunnelservice", TUNNEL], creationflags=NOWIN)

# ---------- Интерфейс ----------
def run_gui():
    import tkinter as tk
    from tkinter import ttk, filedialog, messagebox

    BG, CARD, FG, MUTED, LINE = "#0d1117", "#161b22", "#e6edf3", "#8b949e", "#30363d"
    ACC, ACC2, OK, ERR, WAIT = "#f38020", "#ffa94d", "#3fb950", "#f85149", "#d29922"

    root = tk.Tk()
    root.title("WARP VPN")
    root.geometry("460x760")
    root.minsize(420, 700)
    root.configure(bg=BG)

    st = ttk.Style(root)
    st.theme_use("clam")
    st.configure("TCombobox", fieldbackground=CARD, background=CARD, foreground=FG,
                 arrowcolor=ACC, bordercolor=LINE, lightcolor=CARD, darkcolor=CARD)
    st.map("TCombobox", fieldbackground=[("readonly", CARD)], foreground=[("readonly", FG)],
           selectbackground=[("readonly", CARD)], selectforeground=[("readonly", FG)])
    root.option_add("*TCombobox*Listbox.background", CARD)
    root.option_add("*TCombobox*Listbox.foreground", FG)
    root.option_add("*TCombobox*Listbox.selectBackground", ACC)

    head = tk.Frame(root, bg=BG); head.pack(pady=(22, 0))
    tk.Label(head, text="WARP", font=("Segoe UI", 24, "bold"), fg=ACC, bg=BG).pack(side="left")
    tk.Label(head, text=" VPN", font=("Segoe UI", 24), fg=FG, bg=BG).pack(side="left")
    tk.Label(root, text="Cloudflare WARP + AmneziaWG", font=("Segoe UI", 10), fg=MUTED, bg=BG).pack()

    # --- большая круглая кнопка ---
    S = 220
    cv = tk.Canvas(root, width=S, height=S, bg=BG, highlightthickness=0, cursor="hand2")
    cv.pack(pady=(18, 6))
    ring = cv.create_oval(10, 10, S - 10, S - 10, outline=LINE, width=6)
    disc = cv.create_oval(28, 28, S - 28, S - 28, fill=CARD, outline="")
    icon = cv.create_text(S / 2, S / 2 - 14, text="\u23FB", font=("Segoe UI Symbol", 46), fill=MUTED)
    cap = cv.create_text(S / 2, S / 2 + 44, text="ПОДКЛЮЧИТЬ", font=("Segoe UI", 11, "bold"), fill=MUTED)

    state = {"conn": False, "busy": False}
    status = tk.Label(root, text="", font=("Segoe UI", 11), fg=MUTED, bg=BG, wraplength=400)
    status.pack(pady=(4, 10))

    def paint(kind):
        col = {"off": MUTED, "busy": WAIT, "on": OK, "err": ERR}[kind]
        cv.itemconfig(ring, outline=col if kind != "off" else LINE)
        cv.itemconfig(icon, fill=col if kind != "off" else ACC)
        cv.itemconfig(cap, fill=col if kind != "off" else FG,
                      text={"off": "ПОДКЛЮЧИТЬ", "busy": "ПОДОЖДИТЕ", "on": "ОТКЛЮЧИТЬ", "err": "ПОВТОРИТЬ"}[kind])

    def say(text, color=MUTED):
        root.after(0, lambda: status.config(text=text, fg=color))

    # --- настройки ---
    card = tk.Frame(root, bg=CARD, highlightbackground=LINE, highlightthickness=1)
    card.pack(fill="x", padx=22, pady=6)
    card.columnconfigure(1, weight=1)
    saved = load_settings()

    def row(label, values, key, default, r):
        tk.Label(card, text=label, font=("Segoe UI", 10, "bold"), fg=FG, bg=CARD).grid(
            row=r, column=0, sticky="w", padx=14, pady=7)
        v = tk.StringVar(value=saved.get(key, default))
        ttk.Combobox(card, textvariable=v, values=values, state="readonly").grid(
            row=r, column=1, sticky="ew", padx=14, pady=7)
        return v

    v_mode = row("Протокол", list(MODES), "mode", "AmneziaWG (обход DPI)", 0)
    v_dns = row("DNS", list(DNS_PRESETS), "dns", "Cloudflare (1.1.1.1)", 1)
    v_ep = row("Endpoint", ["Случайный"] + ENDPOINTS, "ep", "Случайный", 2)
    v_mtu = row("MTU", ["1280", "1360", "1420"], "mtu", "1280", 3)

    def opts():
        d = {"mode": v_mode.get(), "dns": v_dns.get(), "ep": v_ep.get(), "mtu": v_mtu.get()}
        save_settings(d)
        return d

    bar = tk.Frame(root, bg=BG); bar.pack(fill="x", padx=22, pady=(10, 4))

    def hover(b, a, c):
        b.bind("<Enter>", lambda e: b.config(bg=c)); b.bind("<Leave>", lambda e: b.config(bg=a))

    def btn(parent, text, cmd, main=False):
        a, c = (ACC, ACC2) if main else ("#21262d", LINE)
        b = tk.Button(parent, text=text, command=cmd, font=("Segoe UI", 10, "bold" if main else "normal"),
                      fg="#0d1117" if main else FG, bg=a, activebackground=c, activeforeground=FG,
                      relief="flat", bd=0, cursor="hand2", padx=12, pady=8)
        hover(b, a, c)
        return b

    def read_conf():
        try:
            with open(CONF, encoding="utf-8") as f:
                return f.read()
        except Exception:
            return ""

    def regen_worker(then_connect=False):
        o = opts()
        say("Генерирую новый WARP-конфиг...", WAIT)
        cfg = generate(o["dns"], o["ep"], o["mode"], o["mtu"])
        with open(CONF, "w", encoding="utf-8") as f:
            f.write(cfg)
        say("Новый конфиг готов" + (", подключаюсь..." if then_connect else ""), OK)

    def run_bg(fn):
        if state["busy"]:
            return
        state["busy"] = True
        paint("busy")
        def wrap():
            try:
                fn()
            except Exception as e:
                msg = str(e)
                root.after(0, lambda: (paint("err"), status.config(text="Ошибка: " + msg, fg=ERR)))
                state["conn"] = False
            finally:
                state["busy"] = False
        threading.Thread(target=wrap, daemon=True).start()

    def do_connect():
        if not read_conf():
            regen_worker(True)
        connect(lambda t: say(t, WAIT))
        state["conn"] = True
        root.after(0, lambda: paint("on"))
        say("Подключено. Трафик идет через Cloudflare WARP", OK)

    def do_disconnect():
        say("Отключаюсь...", WAIT)
        disconnect()
        state["conn"] = False
        root.after(0, lambda: paint("off"))
        say("Отключено")

    def toggle(_=None):
        run_bg(do_disconnect if state["conn"] else do_connect)

    def regen():
        def job():
            was = state["conn"]
            regen_worker(was)
            if was:
                connect(lambda t: say(t, WAIT))
                say("Переподключено с новым конфигом", OK)
                root.after(0, lambda: paint("on"))
            else:
                root.after(0, lambda: paint("off"))
        run_bg(job)

    def save():
        txt = read_conf()
        if not txt:
            return messagebox.showinfo("WARP VPN", "Сначала сгенерируйте конфиг.")
        p = filedialog.asksaveasfilename(defaultextension=".conf", initialfile="warp.conf",
                                         filetypes=[("Config", "*.conf")])
        if p:
            with open(p, "w", encoding="utf-8") as f:
                f.write(txt)
            say("Сохранено: " + p, OK)

    def qr():
        txt = read_conf()
        if not txt:
            return messagebox.showinfo("WARP VPN", "Сначала сгенерируйте конфиг.")
        try:
            import qrcode
            from PIL import ImageTk
        except ImportError:
            return messagebox.showerror("WARP VPN", "Установите: pip install qrcode[pil]")
        w = tk.Toplevel(root); w.title("QR для телефона"); w.configure(bg=BG)
        ph = ImageTk.PhotoImage(qrcode.make(txt).resize((380, 380)))
        l = tk.Label(w, image=ph, bg=BG); l.image = ph; l.pack(padx=20, pady=20)
        tk.Label(w, text="Отсканируйте в AmneziaWG на телефоне", fg=MUTED, bg=BG,
                 font=("Segoe UI", 10)).pack(pady=(0, 16))

    btn(bar, "Новый WARP-конфиг", regen, main=True).pack(fill="x")
    bar2 = tk.Frame(root, bg=BG); bar2.pack(fill="x", padx=22, pady=(4, 20))
    for t, c in (("Сохранить .conf", save), ("QR-код", qr)):
        btn(bar2, t, c).pack(side="left", expand=True, fill="x", padx=(0, 6) if t != "QR-код" else 0)

    cv.bind("<Button-1>", toggle)

    # --- старт: проверяем состояние, при первом запуске сразу генерируем ---
    if tunnel_running():
        state["conn"] = True; paint("on"); say("Подключено", OK)
    else:
        paint("off")
        if read_conf():
            say("Конфиг готов. Нажмите кнопку для подключения")
        else:
            def first():
                regen_worker()
                root.after(0, lambda: paint("off"))
                say("Конфиг сгенерирован. Нажмите кнопку для подключения", OK)
            run_bg(first)

    root.mainloop()

if __name__ == "__main__":
    if "--cli" in sys.argv:
        print(generate())
    else:
        if IS_WIN and not is_admin():
            relaunch_as_admin()
        run_gui()
