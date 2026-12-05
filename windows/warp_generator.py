# -*- coding: utf-8 -*-
"""WARP VPN 2.0 для Windows: Cloudflare WARP + AmneziaWG, выбор серверов и DNS-VPN прямо в приложении."""
import base64, datetime, json, os, random, socket, ssl, subprocess, sys, tempfile, threading, time
import http.client, urllib.request

IS_WIN = os.name == "nt"
NOWIN = 0x08000000 if IS_WIN else 0
TUNNEL = "warp"

# ---------------- X25519 ----------------
_P = 2 ** 255 - 19
def _x25519(k, u):
    k = bytearray(k); k[0] &= 248; k[31] &= 127; k[31] |= 64
    k = int.from_bytes(k, "little"); x1 = int.from_bytes(u, "little") & ((1 << 255) - 1)
    x2, z2, x3, z3, sw = 1, 0, x1, 1, 0
    for t in reversed(range(255)):
        kt = (k >> t) & 1; sw ^= kt
        if sw: x2, x3, z2, z3 = x3, x2, z3, z2
        sw = kt
        a = (x2 + z2) % _P; aa = a * a % _P; b = (x2 - z2) % _P; bb = b * b % _P; e = (aa - bb) % _P
        c = (x3 + z3) % _P; d = (x3 - z3) % _P; da = d * a % _P; cb = c * b % _P
        x3 = (da + cb) ** 2 % _P; z3 = x1 * (da - cb) ** 2 % _P
        x2 = aa * bb % _P; z2 = e * (aa + 121665 * e) % _P
    if sw: x2, z2 = x3, z3
    return (x2 * pow(z2, _P - 2, _P) % _P).to_bytes(32, "little")

def gen_keys():
    priv = os.urandom(32)
    return base64.b64encode(priv).decode(), base64.b64encode(_x25519(priv, (9).to_bytes(32, "little"))).decode()

# ---------------- Данные ----------------
SERVERS = [
    ("Авто", "лучший пинг", "auto"),
    ("Cloudflare A", "162.159.192.1", "162.159.192.1"),
    ("Cloudflare B", "162.159.192.5", "162.159.192.5"),
    ("Cloudflare C", "162.159.193.1", "162.159.193.1"),
    ("Cloudflare D", "162.159.195.1", "162.159.195.1"),
    ("Cloudflare E", "188.114.96.1", "188.114.96.1"),
    ("Cloudflare F", "188.114.97.66", "188.114.97.66"),
    ("Cloudflare G", "188.114.98.224", "188.114.98.224"),
    ("Cloudflare H", "188.114.99.1", "188.114.99.1"),
]
PORTS = ["2408", "500", "1701", "4500", "894", "3138", "8854"]

DNS_LIST = [
    ("geo", "Xbox DNS", "xbox-dns.ru · ChatGPT, игры, Xbox Live", ["111.88.96.50", "111.88.96.51"]),
    ("geo", "Comss DNS", "dns.comss.one · геоблоки + без рекламы", ["212.109.195.93", "83.220.169.155"]),
    ("geo", "GeoHide RU", "geohide.ru · Notion, Canva, Grok и др.", ["37.230.192.51", "159.194.200.33"]),
    ("geo", "GeoHide EU", "eu.geohide.ru · прокси в Европе", ["5.175.161.3", "5.175.161.40"]),
    ("geo", "Malw.link", "dns.malw.link · разблокировка + антимусор", ["179.254.166.171", "164.5.224.81"]),
    ("std", "Cloudflare", "1.1.1.1 · самый быстрый", ["1.1.1.1", "1.0.0.1"]),
    ("std", "Google", "8.8.8.8 · стабильный", ["8.8.8.8", "8.8.4.4"]),
    ("std", "AdGuard", "без рекламы и трекеров", ["94.140.14.14", "94.140.15.15"]),
    ("std", "Quad9", "защита от вредоносных сайтов", ["9.9.9.9", "149.112.112.112"]),
]

RESERVE = [{"k": "ajyfeTeRkW6CcrGVUX1VXfTJT9boIqhep4mUPKOwj1o=", "v4": "172.16.0.2", "v6": "2606:4700:110:81fd:4ace:70de:27b3:c714", "p": "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="}, {"k": "i47VsbuAdeGrmJqTQLyzutYhJ/syQCJNMfTKd1UKDDU=", "v4": "172.16.0.2", "v6": "2606:4700:110:8806:973c:6eb1:953:ca6d", "p": "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="}, {"k": "JGd7G250dgoI1Ttw5oONfILV6GQUmOo4S2I9fmnKZVQ=", "v4": "172.16.0.2", "v6": "2606:4700:110:86d5:4b34:50c9:6883:7660", "p": "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="}, {"k": "butNgIajEK0tsNHTqIf8myxTW3KqTclwuSlI/vtEC58=", "v4": "172.16.0.2", "v6": "2606:4700:110:8e5c:4912:4bfa:5de7:4ea2", "p": "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="}]  # резервные WARP-аккаунты

# ---------------- Хранилище ----------------
def app_dir():
    base = os.environ.get("APPDATA") if IS_WIN else os.path.expanduser("~")
    p = os.path.join(base or ".", "WarpVPN"); os.makedirs(p, exist_ok=True); return p

CONF = os.path.join(app_dir(), TUNNEL + ".conf")
SETTINGS = os.path.join(app_dir(), "settings.json")
DEFAULTS = {"server": "auto", "port": "2408", "dns": "Xbox DNS", "custom_dns": "", "mode": "full",
            "awg": True, "mtu": "1280", "account": None}

def load_settings():
    d = dict(DEFAULTS)
    try:
        with open(SETTINGS, encoding="utf-8") as f: d.update(json.load(f))
    except Exception: pass
    return d

def save_settings(d):
    with open(SETTINGS, "w", encoding="utf-8") as f: json.dump(d, f, ensure_ascii=False)

# ---------------- Регистрация WARP ----------------
API_HOST, API_PATH = "api.cloudflareclient.com", "/v0i1909051800"
API_IPS = ["162.159.143.174", "172.66.3.170"]

class RateLimited(Exception): pass

def _https(method, path, body, token=None, ip=None, timeout=12):
    ctx = ssl.create_default_context()
    if ip:
        class Conn(http.client.HTTPSConnection):
            def connect(self):
                s = socket.create_connection((ip, 443), self.timeout)
                self.sock = ctx.wrap_socket(s, server_hostname=API_HOST)
        conn = Conn(API_HOST, 443, timeout=timeout, context=ctx)
    else:
        conn = http.client.HTTPSConnection(API_HOST, 443, timeout=timeout, context=ctx)
    h = {"User-Agent": "okhttp/3.12.1", "Content-Type": "application/json"}
    if token: h["Authorization"] = "Bearer " + token
    try:
        conn.request(method, API_PATH + path, body=json.dumps(body), headers=h)
        r = conn.getresponse(); data = r.read()
    finally:
        conn.close()
    if r.status == 429: raise RateLimited()
    if r.status >= 400: raise RuntimeError("Cloudflare HTTP %d" % r.status)
    return json.loads(data.decode())

def _doh_ips():
    out = []
    for url in ("https://1.1.1.1/dns-query?name=%s&type=A" % API_HOST,
                "https://8.8.8.8/resolve?name=%s&type=A" % API_HOST):
        try:
            req = urllib.request.Request(url, headers={"accept": "application/dns-json"})
            with urllib.request.urlopen(req, timeout=6) as r:
                out += [a["data"] for a in json.loads(r.read().decode()).get("Answer", []) if a.get("type") == 1]
        except Exception: pass
    return out

def api(method, path, body, token=None):
    first = None
    routes = [None] + API_IPS
    tried_doh = False
    i = 0
    while i < len(routes):
        try:
            return _https(method, path, body, token, routes[i])
        except RateLimited:
            raise RuntimeError("Cloudflare временно ограничил регистрацию (429). Подождите 5-10 минут")
        except Exception as e:
            first = first or e
        i += 1
        if i == len(routes) and not tried_doh:
            tried_doh = True
            routes += [x for x in _doh_ips() if x not in routes]
    raise RuntimeError("Нет доступа к Cloudflare API (" + str(first)[:90] + ")")

def register():
    priv, pub = gen_keys()
    tos = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z")
    res = api("POST", "/reg", {"install_id": "", "tos": tos, "key": pub, "fcm_token": "",
                                "type": "ios", "locale": "en_US"})["result"]
    upd = api("PATCH", "/reg/" + res["id"], {"warp_enabled": True}, res["token"])["result"]
    c = upd["config"]
    return {"k": priv, "v4": c["interface"]["addresses"]["v4"], "v6": c["interface"]["addresses"]["v6"],
            "p": c["peers"][0]["public_key"]}

def parse_conf(text):
    acc = {}
    for line in text.splitlines():
        if "=" not in line: continue
        k, v = [x.strip() for x in line.split("=", 1)]
        kl = k.lower()
        if kl == "privatekey": acc["k"] = v
        elif kl == "publickey": acc["p"] = v
        elif kl == "address":
            for a in v.split(","):
                a = a.strip().split("/")[0]
                acc["v6" if ":" in a else "v4"] = a
    if not all(x in acc for x in ("k", "p", "v4")): raise ValueError("В файле нет ключей WireGuard")
    acc.setdefault("v6", "")
    return acc

# ---------------- Пинг ----------------
def ping(ip, timeout=2.0):
    t = time.perf_counter()
    try:
        s = socket.create_connection((ip, 443), timeout); s.close()
        return int((time.perf_counter() - t) * 1000)
    except Exception:
        return None

def dns_ips(st):
    if st["dns"] == "custom":
        return [x.strip() for x in st.get("custom_dns", "").replace(";", ",").split(",") if x.strip()] or ["1.1.1.1"]
    for g, n, d, ips in DNS_LIST:
        if n == st["dns"]: return ips
    return ["1.1.1.1", "1.0.0.1"]

def build_conf(st, server_ip):
    a = st["account"]; ips = dns_ips(st)
    lines = ["[Interface]", "PrivateKey = " + a["k"]]
    if st.get("awg", True):
        lines += ["Jc = 4", "Jmin = 40", "Jmax = 70", "S1 = 0", "S2 = 0", "H1 = 1", "H2 = 2", "H3 = 3", "H4 = 4"]
    addr = a["v4"] + "/32" + (", " + a["v6"] + "/128" if a.get("v6") else "")
    allowed = "0.0.0.0/0, ::/0" if st["mode"] == "full" else ", ".join(ip + "/32" for ip in ips)
    lines += ["Address = " + addr, "DNS = " + ", ".join(ips), "MTU = " + str(st.get("mtu", "1280")), "",
              "[Peer]", "PublicKey = " + a["p"], "AllowedIPs = " + allowed,
              "Endpoint = %s:%s" % (server_ip, st.get("port", "2408")), "PersistentKeepalive = 25", ""]
    return "\n".join(lines)

# ---------------- Туннель (AmneziaWG) ----------------
def is_admin():
    if not IS_WIN: return True
    try:
        import ctypes; return bool(ctypes.windll.shell32.IsUserAnAdmin())
    except Exception: return False

def relaunch_as_admin():
    import ctypes
    args = "" if getattr(sys, "frozen", False) else '"%s"' % os.path.abspath(__file__)
    ctypes.windll.shell32.ShellExecuteW(None, "runas", sys.executable, args, None, 1)
    sys.exit(0)

def find_awg():
    for env in ("ProgramFiles", "ProgramW6432", "ProgramFiles(x86)"):
        b = os.environ.get(env)
        if b and os.path.exists(os.path.join(b, "AmneziaWG", "amneziawg.exe")):
            return os.path.join(b, "AmneziaWG", "amneziawg.exe")
    return None

def install_awg(log):
    arch = (os.environ.get("PROCESSOR_ARCHITEW6432") or os.environ.get("PROCESSOR_ARCHITECTURE", "AMD64")).upper()
    key = {"AMD64": "amd64", "ARM64": "arm64", "X86": "x86"}.get(arch, "amd64")
    log("Скачиваю движок AmneziaWG...")
    req = urllib.request.Request("https://api.github.com/repos/amnezia-vpn/amneziawg-windows-client/releases/latest",
                                 headers={"User-Agent": "WarpVPN"})
    with urllib.request.urlopen(req, timeout=30) as r: rel = json.loads(r.read().decode())
    url = next(a["browser_download_url"] for a in rel["assets"] if a["name"].endswith(".msi") and key in a["name"])
    msi = os.path.join(tempfile.gettempdir(), "amneziawg.msi")
    urllib.request.urlretrieve(url, msi)
    log("Устанавливаю движок...")
    subprocess.run(["msiexec", "/i", msi, "/qn", "/norestart"], check=True, creationflags=NOWIN)
    p = find_awg()
    if not p: raise RuntimeError("Не удалось установить AmneziaWG")
    return p

def tunnel_running():
    if not IS_WIN: return False
    try:
        out = subprocess.run(["sc", "query", "state=", "all"], capture_output=True, text=True, creationflags=NOWIN).stdout
        return any(("Tunnel$" + TUNNEL) in b.splitlines()[0] and "RUNNING" in b for b in out.split("SERVICE_NAME:") if b.strip())
    except Exception: return False

def tunnel_up(log):
    if not IS_WIN: raise RuntimeError("Подключение работает только в Windows")
    awg = find_awg() or install_awg(log)
    if tunnel_running():
        subprocess.run([awg, "/uninstalltunnelservice", TUNNEL], creationflags=NOWIN); time.sleep(1)
    r = subprocess.run([awg, "/installtunnelservice", CONF], capture_output=True, text=True, creationflags=NOWIN)
    if r.returncode != 0: raise RuntimeError((r.stderr or r.stdout or "ошибка запуска туннеля").strip())

def tunnel_down():
    awg = find_awg()
    if awg: subprocess.run([awg, "/uninstalltunnelservice", TUNNEL], creationflags=NOWIN)

# ---------------- Интерфейс ----------------
BG, BG2, CARD, CARD2, LINE = "#0b0e14", "#11151d", "#161b24", "#1d2430", "#2a3341"
FG, MUTED, ACC, ACC2 = "#eef2f7", "#8a94a6", "#f6821f", "#ffa34d"
OK, ERR, WAIT = "#2ecc71", "#ff5c5c", "#f5c542"

def mix(c1, c2, t):
    a = [int(c1[i:i + 2], 16) for i in (1, 3, 5)]; b = [int(c2[i:i + 2], 16) for i in (1, 3, 5)]
    return "#%02x%02x%02x" % tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))

def run_gui():
    import tkinter as tk
    from tkinter import filedialog, messagebox
    if IS_WIN:
        try:
            import ctypes; ctypes.windll.shcore.SetProcessDpiAwareness(1)
        except Exception: pass

    root = tk.Tk()
    root.title("WARP VPN"); root.configure(bg=BG)
    sc = max(1.0, root.winfo_fpixels("1i") / 96.0)
    S = lambda v: int(v * sc)
    W, H = S(440), S(780)
    root.geometry("%dx%d" % (W, H)); root.resizable(False, False)
    FONT = "Segoe UI" if IS_WIN else "DejaVu Sans"
    F = lambda size, w="normal": (FONT, size, w)

    st = load_settings()
    ui = {"conn": False, "busy": False, "since": None, "pings": {}, "server_ip": None}

    # ---- шапка ----
    head = tk.Frame(root, bg=BG); head.pack(fill="x", pady=(S(18), S(6)))
    t = tk.Frame(head, bg=BG); t.pack()
    tk.Label(t, text="WARP", font=F(22, "bold"), fg=ACC, bg=BG).pack(side="left")
    tk.Label(t, text=" VPN", font=F(22), fg=FG, bg=BG).pack(side="left")

    # ---- вкладки ----
    tabs = tk.Frame(root, bg=BG2, highlightthickness=0); tabs.pack(fill="x", padx=S(18), pady=(S(4), S(10)))
    pages, tab_btns = {}, {}
    body = tk.Frame(root, bg=BG); body.pack(fill="both", expand=True)

    def show(name):
        for n, p in pages.items(): p.pack_forget()
        pages[name].pack(fill="both", expand=True)
        for n, b in tab_btns.items():
            b.config(bg=ACC if n == name else BG2, fg="#111111" if n == name else MUTED)
        if name == "Серверы": refresh_servers()
        if name == "DNS": refresh_dns()

    for name in ("Главная", "Серверы", "DNS", "Ещё"):
        b = tk.Label(tabs, text=name, font=F(10, "bold"), bg=BG2, fg=MUTED, padx=S(6), pady=S(8), cursor="hand2")
        b.pack(side="left", expand=True, fill="x", padx=S(3), pady=S(3))
        b.bind("<Button-1>", lambda e, n=name: show(n))
        tab_btns[name] = b
        pages[name] = tk.Frame(body, bg=BG)

    def card(parent, **kw):
        return tk.Frame(parent, bg=CARD, highlightbackground=LINE, highlightthickness=1, **kw)

    def flat_btn(parent, text, cmd, main=False):
        a, h = (ACC, ACC2) if main else (CARD2, LINE)
        b = tk.Label(parent, text=text, font=F(10, "bold"), bg=a, fg="#111111" if main else FG,
                     pady=S(10), cursor="hand2")
        b.bind("<Button-1>", lambda e: cmd())
        b.bind("<Enter>", lambda e: b.config(bg=h)); b.bind("<Leave>", lambda e: b.config(bg=a))
        return b

    # ================= ГЛАВНАЯ =================
    home = pages["Главная"]
    SZ = S(250)
    cv = tk.Canvas(home, width=SZ, height=SZ, bg=BG, highlightthickness=0, cursor="hand2")
    cv.pack(pady=(S(6), S(4)))
    c = SZ / 2

    def draw(kind):
        col = {"off": ACC, "busy": WAIT, "on": OK, "err": ERR}[kind]
        cv.delete("all")
        for i in range(10, 0, -1):  # мягкое свечение
            r = S(88) + i * S(3.2)
            cv.create_oval(c - r, c - r, c + r, c + r, fill=mix(BG, col, 0.035 * (11 - i)), outline="")
        r = S(92); cv.create_oval(c - r, c - r, c + r, c + r, fill=CARD, outline=col, width=S(4))
        r = S(80); cv.create_oval(c - r, c - r, c + r, c + r, fill=mix(CARD, col, 0.08), outline="")
        ir = S(30); cy = c - S(10)
        cv.create_arc(c - ir, cy - ir, c + ir, cy + ir, start=120, extent=300, style="arc", outline=col, width=S(7))
        cv.create_line(c, cy - ir - S(6), c, cy - S(4), fill=col, width=S(7), capstyle="round")
        label = {"off": "ПОДКЛЮЧИТЬ", "busy": "ПОДОЖДИТЕ", "on": "ОТКЛЮЧИТЬ", "err": "ПОВТОРИТЬ"}[kind]
        cv.create_text(c, c + S(48), text=label, font=F(10, "bold"), fill=col)
    cv.bind("<Button-1>", lambda e: toggle())

    status = tk.Label(home, text="", font=F(11, "bold"), fg=MUTED, bg=BG, wraplength=S(380), justify="center")
    status.pack(pady=(S(2), 0))
    timer = tk.Label(home, text="", font=F(10), fg=MUTED, bg=BG); timer.pack()

    # режим
    seg = tk.Frame(home, bg=BG2); seg.pack(fill="x", padx=S(18), pady=(S(12), S(8)))
    mode_btns = {}
    def set_mode(m):
        st["mode"] = m; save_settings(st); paint_mode(); apply_change()
    def paint_mode():
        for m, b in mode_btns.items():
            b.config(bg=ACC if st["mode"] == m else BG2, fg="#111111" if st["mode"] == m else MUTED)
    for m, txt in (("full", "Полный VPN"), ("dns", "DNS-VPN")):
        b = tk.Label(seg, text=txt, font=F(10, "bold"), pady=S(8), cursor="hand2")
        b.pack(side="left", expand=True, fill="x", padx=S(3), pady=S(3))
        b.bind("<Button-1>", lambda e, m=m: set_mode(m)); mode_btns[m] = b
    mode_hint = tk.Label(home, text="", font=F(9), fg=MUTED, bg=BG, wraplength=S(390), justify="center")
    mode_hint.pack(padx=S(18))

    def info_row(title, go):
        f = card(home); f.pack(fill="x", padx=S(18), pady=(S(8), 0))
        f.config(cursor="hand2")
        l1 = tk.Label(f, text=title, font=F(9), fg=MUTED, bg=CARD); l1.pack(anchor="w", padx=S(14), pady=(S(8), 0))
        l2 = tk.Label(f, text="", font=F(11, "bold"), fg=FG, bg=CARD); l2.pack(anchor="w", padx=S(14), pady=(0, S(8)))
        arrow = tk.Label(f, text="›", font=F(18), fg=MUTED, bg=CARD); arrow.place(relx=1.0, rely=0.5, x=-S(18), anchor="e")
        for w in (f, l1, l2, arrow): w.bind("<Button-1>", lambda e: show(go))
        return l2
    srv_val = info_row("СЕРВЕР", "Серверы")
    dns_val = info_row("DNS", "DNS")

    def refresh_home():
        paint_mode()
        mode_hint.config(text="Весь трафик идет через Cloudflare WARP" if st["mode"] == "full"
                         else "Через туннель идут только DNS-запросы: остальной трафик напрямую, на полной скорости")
        name = next((n for n, d, ip in SERVERS if ip == st["server"]), "Авто")
        ipv = ui["server_ip"] if st["server"] == "auto" and ui["server_ip"] else (st["server"] if st["server"] != "auto" else "")
        p = ui["pings"].get(ipv)
        srv_val.config(text="%s %s  ·  порт %s%s" % (name, ("(" + ipv + ")") if ipv else "", st["port"],
                                                   ("  ·  %d мс" % p) if p else ""))
        dns_val.config(text=("Свой: " + st.get("custom_dns", "")) if st["dns"] == "custom" else st["dns"])

    def say(text, color=MUTED):
        root.after(0, lambda: status.config(text=text, fg=color))

    def tick():
        if ui["conn"] and ui["since"]:
            s = int(time.time() - ui["since"]); timer.config(text="%02d:%02d:%02d" % (s // 3600, s // 60 % 60, s % 60))
        else:
            timer.config(text="")
        root.after(1000, tick)

    # ================= СЕРВЕРЫ =================
    sp = pages["Серверы"]
    top = tk.Frame(sp, bg=BG); top.pack(fill="x", padx=S(18))
    tk.Label(top, text="Серверы WARP", font=F(13, "bold"), fg=FG, bg=BG).pack(side="left")
    pb = flat_btn(top, "  Проверить пинг  ", lambda: ping_all()); pb.pack(side="right")
    srv_box = tk.Frame(sp, bg=BG); srv_box.pack(fill="both", expand=True, padx=S(18), pady=S(10))
    srv_rows = {}
    for name, desc, ip in SERVERS:
        f = card(srv_box); f.pack(fill="x", pady=S(3)); f.config(cursor="hand2")
        dot = tk.Label(f, text="●", font=F(12), bg=CARD, fg=LINE); dot.pack(side="left", padx=(S(12), S(8)), pady=S(9))
        txt = tk.Frame(f, bg=CARD); txt.pack(side="left")
        a = tk.Label(txt, text=name, font=F(10, "bold"), fg=FG, bg=CARD); a.pack(anchor="w")
        b = tk.Label(txt, text=desc, font=F(9), fg=MUTED, bg=CARD); b.pack(anchor="w")
        pl = tk.Label(f, text="", font=F(10, "bold"), bg=CARD, fg=MUTED); pl.pack(side="right", padx=S(14))
        for w in (f, dot, txt, a, b, pl): w.bind("<Button-1>", lambda e, ip=ip: pick_server(ip))
        srv_rows[ip] = (f, dot, pl)
    tk.Label(sp, text="Порт", font=F(10, "bold"), fg=MUTED, bg=BG).pack(anchor="w", padx=S(18))
    port_box = tk.Frame(sp, bg=BG); port_box.pack(fill="x", padx=S(18), pady=(S(4), S(12)))
    port_btns = {}
    for p in PORTS:
        b = tk.Label(port_box, text=p, font=F(9, "bold"), pady=S(6), cursor="hand2")
        b.pack(side="left", expand=True, fill="x", padx=S(2))
        b.bind("<Button-1>", lambda e, p=p: (st.update(port=p), save_settings(st), refresh_servers(), apply_change()))
        port_btns[p] = b

    def refresh_servers():
        for ip, (f, dot, pl) in srv_rows.items():
            sel = st["server"] == ip
            f.config(highlightbackground=ACC if sel else LINE)
            dot.config(fg=ACC if sel else LINE)
            if ip == "auto":
                best = ui["server_ip"]; pl.config(text=("→ " + best) if best else "", fg=MUTED)
            else:
                p = ui["pings"].get(ip)
                pl.config(text="—" if p is None and ip in ui["pings"] else ("%d мс" % p if p else ""),
                          fg=OK if p and p < 80 else (WAIT if p and p < 200 else (ERR if ip in ui["pings"] else MUTED)))
        for p, b in port_btns.items():
            b.config(bg=ACC if st["port"] == p else CARD2, fg="#111111" if st["port"] == p else FG)
        refresh_home()

    def pick_server(ip):
        st["server"] = ip; save_settings(st); refresh_servers(); apply_change()

    def ping_all(after=None):
        def job():
            res = {}
            ths = [threading.Thread(target=lambda ip=ip: res.__setitem__(ip, ping(ip)), daemon=True)
                   for n, d, ip in SERVERS if ip != "auto"]
            [t.start() for t in ths]; [t.join() for t in ths]
            ui["pings"] = res
            ok = {k: v for k, v in res.items() if v}
            ui["server_ip"] = min(ok, key=ok.get) if ok else SERVERS[1][2]
            root.after(0, refresh_servers)
            if after: after()
        threading.Thread(target=job, daemon=True).start()

    # ================= DNS =================
    dp = pages["DNS"]
    dcan = tk.Canvas(dp, bg=BG, highlightthickness=0); dcan.pack(fill="both", expand=True, padx=S(18))
    dinner = tk.Frame(dcan, bg=BG); dwin = dcan.create_window(0, 0, window=dinner, anchor="nw")
    dinner.bind("<Configure>", lambda e: dcan.configure(scrollregion=dcan.bbox("all")))
    dcan.bind("<Configure>", lambda e: dcan.itemconfig(dwin, width=e.width))
    def wheel(e):
        if pages["DNS"].winfo_ismapped(): dcan.yview_scroll(int(-e.delta / 120), "units")
    root.bind_all("<MouseWheel>", wheel)
    dns_rows = {}
    def dns_section(title, sub):
        tk.Label(dinner, text=title, font=F(12, "bold"), fg=FG, bg=BG).pack(anchor="w", pady=(S(6), 0))
        tk.Label(dinner, text=sub, font=F(9), fg=MUTED, bg=BG, wraplength=S(390), justify="left").pack(anchor="w", pady=(0, S(4)))
    def dns_row(key, name, desc, ips):
        f = card(dinner); f.pack(fill="x", pady=S(3)); f.config(cursor="hand2")
        dot = tk.Label(f, text="●", font=F(12), bg=CARD, fg=LINE); dot.pack(side="left", padx=(S(12), S(8)), pady=S(8))
        txt = tk.Frame(f, bg=CARD); txt.pack(side="left", fill="x", expand=True)
        a = tk.Label(txt, text=name, font=F(10, "bold"), fg=FG, bg=CARD); a.pack(anchor="w")
        b = tk.Label(txt, text=desc, font=F(9), fg=MUTED, bg=CARD); b.pack(anchor="w")
        c2 = tk.Label(txt, text=", ".join(ips), font=F(8), fg=mix(MUTED, BG, 0.3), bg=CARD); c2.pack(anchor="w", pady=(0, S(2)))
        for w in (f, dot, txt, a, b, c2): w.bind("<Button-1>", lambda e, k=key: pick_dns(k))
        dns_rows[key] = (f, dot)
    dns_section("DNS-VPN · обход геоблоков", "Открывают ChatGPT, Spotify, Notion, игровые сервисы. Лучше всего в режиме DNS-VPN")
    for g, n, d, ips in DNS_LIST:
        if g == "geo": dns_row(n, n, d, ips)
    dns_section("Обычные DNS", "Скорость, приватность, блокировка рекламы")
    for g, n, d, ips in DNS_LIST:
        if g == "std": dns_row(n, n, d, ips)
    dns_section("Свой DNS", "IP-адреса через запятую")
    cf = tk.Frame(dinner, bg=BG); cf.pack(fill="x", pady=(0, S(16)))
    cust = tk.Entry(cf, font=F(10), bg=CARD, fg=FG, insertbackground=FG, relief="flat",
                    highlightbackground=LINE, highlightthickness=1)
    cust.insert(0, st.get("custom_dns", "")); cust.pack(side="left", fill="x", expand=True, ipady=S(7))
    def use_custom():
        v = cust.get().strip()
        if not v: return
        st["custom_dns"] = v; pick_dns("custom")
    flat_btn(cf, "  Применить  ", use_custom, True).pack(side="left", padx=(S(6), 0))

    def refresh_dns():
        for k, (f, dot) in dns_rows.items():
            sel = st["dns"] == k
            f.config(highlightbackground=ACC if sel else LINE); dot.config(fg=ACC if sel else LINE)
        cust.config(highlightbackground=ACC if st["dns"] == "custom" else LINE)
        refresh_home()

    def pick_dns(k):
        st["dns"] = k; save_settings(st); refresh_dns(); apply_change()

    # ================= ЕЩЁ =================
    mp = pages["Ещё"]
    def opt_row(parent, title, values, key, labels=None):
        tk.Label(parent, text=title, font=F(10, "bold"), fg=MUTED, bg=BG).pack(anchor="w", padx=S(18), pady=(S(8), S(2)))
        fr = tk.Frame(parent, bg=BG2); fr.pack(fill="x", padx=S(18))
        bs = {}
        def paint():
            for v, b in bs.items():
                on = st[key] == v
                b.config(bg=ACC if on else BG2, fg="#111111" if on else MUTED)
        for i, v in enumerate(values):
            b = tk.Label(fr, text=(labels or values)[i], font=F(10, "bold"), pady=S(7), cursor="hand2")
            b.pack(side="left", expand=True, fill="x", padx=S(3), pady=S(3))
            b.bind("<Button-1>", lambda e, v=v: (st.update({key: v}), save_settings(st), paint(), apply_change()))
            bs[v] = b
        paint()
    opt_row(mp, "Протокол", [True, False], "awg", ["AmneziaWG (обход DPI)", "WireGuard"])
    opt_row(mp, "MTU", ["1280", "1360", "1420"], "mtu")

    acc_lbl = tk.Label(mp, text="", font=F(9), fg=MUTED, bg=BG, wraplength=S(390), justify="left")
    acc_lbl.pack(anchor="w", padx=S(18), pady=(S(14), S(6)))
    def refresh_acc():
        a = st.get("account")
        acc_lbl.config(text=("WARP-аккаунт: " + a["v4"] + "  ·  ключ " + a["p"][:10] + "...") if a else "WARP-аккаунт еще не создан")

    def new_account():
        def job():
            make_account(force=True)
            root.after(0, refresh_acc)
            if ui["conn"]: reconnect()
            else: root.after(0, lambda: draw("off")); say("Новый WARP-аккаунт создан", OK)
        run_bg(job)

    def import_conf():
        p = filedialog.askopenfilename(filetypes=[("WireGuard / AmneziaWG", "*.conf"), ("Все файлы", "*.*")])
        if not p: return
        try:
            with open(p, encoding="utf-8") as f: st["account"] = parse_conf(f.read())
            save_settings(st); refresh_acc(); say("Аккаунт импортирован из файла", OK); apply_change()
        except Exception as e:
            messagebox.showerror("WARP VPN", str(e))

    def export_conf():
        if not st.get("account"): return messagebox.showinfo("WARP VPN", "Аккаунт еще не создан")
        p = filedialog.asksaveasfilename(defaultextension=".conf", initialfile="warp.conf", filetypes=[("Config", "*.conf")])
        if p:
            with open(p, "w", encoding="utf-8") as f: f.write(build_conf(st, current_ip()))
            say("Сохранено: " + p, OK)

    def show_qr():
        if not st.get("account"): return messagebox.showinfo("WARP VPN", "Аккаунт еще не создан")
        try:
            import qrcode; from PIL import ImageTk
        except ImportError:
            return messagebox.showerror("WARP VPN", "Нет модуля qrcode")
        w = tk.Toplevel(root); w.title("QR для телефона"); w.configure(bg=BG)
        ph = ImageTk.PhotoImage(qrcode.make(build_conf(st, current_ip())).resize((S(360), S(360))))
        l = tk.Label(w, image=ph, bg=BG); l.image = ph; l.pack(padx=S(20), pady=S(20))
        tk.Label(w, text="Отсканируйте в AmneziaWG на телефоне", fg=MUTED, bg=BG, font=F(10)).pack(pady=(0, S(16)))

    for txt, cmd, main in (("Новый WARP-аккаунт", new_account, True), ("Импорт .conf (если регистрация не работает)", import_conf, False),
                           ("Сохранить .conf", export_conf, False), ("QR-код для телефона", show_qr, False)):
        flat_btn(mp, txt, cmd, main).pack(fill="x", padx=S(18), pady=S(4))
    tk.Label(mp, text="Настройки и конфиг: " + app_dir(), font=F(8), fg=mix(MUTED, BG, 0.3), bg=BG,
             wraplength=S(390), justify="left").pack(anchor="w", padx=S(18), pady=(S(10), 0))

    # ================= логика =================
    def current_ip():
        if st["server"] != "auto": return st["server"]
        return ui["server_ip"] or SERVERS[1][2]

    def make_account(force=False):
        if st.get("account") and not force: return
        say("Регистрация в Cloudflare WARP...", WAIT)
        try:
            st["account"] = register()
        except Exception as e:
            if RESERVE and not st.get("account"):
                st["account"] = random.choice(RESERVE)
                say("Сервер регистрации недоступен, взял резервный аккаунт", WAIT)
            else:
                raise
        save_settings(st)

    def run_bg(fn):
        if ui["busy"]: return
        ui["busy"] = True; draw("busy")
        def wrap():
            try: fn()
            except BaseException as e:
                msg = str(e) or e.__class__.__name__
                ui["conn"] = False
                root.after(0, lambda: draw("err")); say("Ошибка: " + msg, ERR)
            finally:
                ui["busy"] = False
        threading.Thread(target=wrap, daemon=True).start()

    def do_up():
        make_account()
        if st["server"] == "auto" and not ui["server_ip"]:
            say("Выбираю лучший сервер...", WAIT)
            res = {ip: ping(ip) for n, d, ip in SERVERS if ip != "auto"}
            ui["pings"] = res; ok = {k: v for k, v in res.items() if v}
            ui["server_ip"] = min(ok, key=ok.get) if ok else SERVERS[1][2]
        with open(CONF, "w", encoding="utf-8") as f: f.write(build_conf(st, current_ip()))
        tunnel_up(lambda t: say(t, WAIT))
        ui["conn"] = True; ui["since"] = time.time()
        root.after(0, lambda: (draw("on"), refresh_home()))
        say("Подключено · " + ("полный VPN" if st["mode"] == "full" else "DNS-VPN"), OK)

    def reconnect():
        say("Применяю настройки...", WAIT); do_up()

    def toggle():
        if ui["busy"]: return
        if ui["conn"]:
            def down():
                tunnel_down(); ui["conn"] = False; ui["since"] = None
                root.after(0, lambda: draw("off")); say("Отключено")
            run_bg(down)
        else:
            run_bg(do_up)

    pending = {"id": None}
    def apply_change():
        refresh_home()
        if not ui["conn"]: return
        if pending["id"]: root.after_cancel(pending["id"])
        pending["id"] = root.after(700, lambda: run_bg(reconnect))

    # ---- старт ----
    show("Главная"); refresh_acc()
    if tunnel_running():
        ui["conn"] = True; ui["since"] = time.time(); draw("on"); say("Подключено", OK)
    else:
        draw("off")
        if st.get("account"): say("Готово к подключению")
        else:
            def first():
                make_account(); root.after(0, lambda: (draw("off"), refresh_acc()))
                say("WARP-аккаунт создан. Нажмите кнопку", OK)
            run_bg(first)
    ping_all()
    tick()
    root.mainloop()

if __name__ == "__main__":
    if "--cli" in sys.argv:
        s = dict(DEFAULTS); s["account"] = register(); print(build_conf(s, "162.159.192.1"))
    else:
        if IS_WIN and not is_admin(): relaunch_as_admin()
        run_gui()
