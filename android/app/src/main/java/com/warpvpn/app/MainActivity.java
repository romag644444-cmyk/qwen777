package com.warpvpn.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.VpnService;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.amnezia.awg.backend.GoBackend;
import org.amnezia.awg.backend.NoopTunnelActionHandler;
import org.amnezia.awg.backend.Tunnel;
import org.amnezia.awg.config.Config;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    static final int BG = 0xFF0B0E14, BG2 = 0xFF11151D, CARD = 0xFF161B24, CARD2 = 0xFF1D2430, LINE = 0xFF2A3341,
            FG = 0xFFEEF2F7, MUTED = 0xFF8A94A6, ACC = 0xFFF6821F, OK = 0xFF2ECC71, ERR = 0xFFFF5C5C, WAIT = 0xFFF5C542;
    static final int REQ_VPN = 42;
    static final String[] TABS = {"Главная", "Серверы", "DNS", "Ещё"};

    static GoBackend backend;
    static final WarpTunnel tunnel = new WarpTunnel();
    final ExecutorService bg = Executors.newSingleThreadExecutor();
    final ExecutorService pool = Executors.newFixedThreadPool(8);
    final Handler ui = new Handler(Looper.getMainLooper());

    SharedPreferences prefs;
    PowerButton power;
    TextView status, timer, srvVal, dnsVal, modeHint, accLbl;
    final View[] pages = new View[4];
    final TextView[] tabViews = new TextView[4];
    final Map<String, View[]> srvRows = new HashMap<>();
    final Map<String, View[]> dnsRows = new HashMap<>();
    final Map<String, TextView> portChips = new HashMap<>();
    final Map<String, TextView> modeBtns = new HashMap<>();
    final Map<String, TextView> awgBtns = new HashMap<>();
    final Map<String, TextView> mtuBtns = new HashMap<>();
    final Map<String, Integer> pings = new HashMap<>();
    EditText customDns;
    volatile boolean busy, connected;
    volatile long busySince;
    String bestIp;
    Runnable pendingApply;

    static final class WarpTunnel implements Tunnel {
        volatile State state = State.DOWN;
        @Override public String getName() { return "warp"; }
        @Override public void onStateChange(State s) { state = s; }
    }

    int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    // ---------------- кнопка питания ----------------
    final class PowerButton extends View {
        int color = ACC; String label = "ПОДКЛЮЧИТЬ"; boolean spin; float angle;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        PowerButton(Context c) { super(c); }
        void set(int col, String l, boolean s) { color = col; label = l; spin = s; invalidate(); }
        int alpha(int c, int a) { return (c & 0x00FFFFFF) | (a << 24); }
        @Override protected void onDraw(Canvas cv) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new RadialGradient(cx, cy, r, new int[]{alpha(color, 110), alpha(color, 0)},
                    new float[]{0.62f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, r, p);
            p.setShader(null);
            p.setColor(CARD); cv.drawCircle(cx, cy, r * 0.72f, p);
            p.setColor(alpha(color, 22)); cv.drawCircle(cx, cy, r * 0.64f, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(5));
            if (spin) {
                p.setColor(alpha(color, 60)); cv.drawCircle(cx, cy, r * 0.72f, p);
                p.setColor(color); p.setStrokeCap(Paint.Cap.ROUND);
                RectF o = new RectF(cx - r * 0.72f, cy - r * 0.72f, cx + r * 0.72f, cy + r * 0.72f);
                cv.drawArc(o, angle, 90, false, p);
                angle = (angle + 6) % 360; postInvalidateOnAnimation();
            } else {
                p.setColor(color); cv.drawCircle(cx, cy, r * 0.72f, p);
            }
            float ir = r * 0.2f, icy = cy - r * 0.08f;
            p.setStrokeWidth(dp(7)); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(color);
            cv.drawArc(new RectF(cx - ir, icy - ir, cx + ir, icy + ir), 300, 300, false, p);
            cv.drawLine(cx, icy - ir - dp(5), cx, icy - dp(3), p);
            p.setStyle(Paint.Style.FILL); p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(dp(13)); p.setTypeface(Typeface.DEFAULT_BOLD);
            cv.drawText(label, cx, cy + r * 0.38f, p);
        }
    }

    // ---------------- helpers ----------------
    GradientDrawable box(int fill, int stroke, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(dp(1.2f), stroke);
        return g;
    }
    TextView tv(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    LinearLayout.LayoutParams lp(int w, int h, int top) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(w, h);
        l.topMargin = dp(top); return l;
    }
    TextView pill(String s, boolean main) {
        TextView t = tv(s, 14, main ? 0xFF111111 : FG, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(box(main ? ACC : CARD2, 0, 14));
        t.setPadding(dp(12), dp(14), dp(12), dp(14));
        return t;
    }
    LinearLayout segment(String[] keys, String[] labels, Map<String, TextView> store, Runnable after, String prefKey) {
        LinearLayout seg = new LinearLayout(this);
        seg.setBackground(box(BG2, 0, 14)); seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        for (int i = 0; i < keys.length; i++) {
            final String k = keys[i];
            TextView t = tv(labels[i], 13, MUTED, true);
            t.setGravity(Gravity.CENTER); t.setPadding(dp(4), dp(11), dp(4), dp(11));
            t.setOnClickListener(v -> { prefs.edit().putString(prefKey, k).apply(); paintSeg(store, prefKey); after.run(); });
            seg.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            store.put(k, t);
        }
        return seg;
    }
    void paintSeg(Map<String, TextView> store, String prefKey) {
        String cur = prefs.getString(prefKey, "");
        for (Map.Entry<String, TextView> e : store.entrySet()) {
            boolean on = e.getKey().equals(cur);
            e.getValue().setBackground(box(on ? ACC : BG2, 0, 11));
            e.getValue().setTextColor(on ? 0xFF111111 : MUTED);
        }
    }
    LinearLayout page() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(18), dp(4), dp(18), dp(24));
        return l;
    }
    ScrollView wrap(LinearLayout l) {
        ScrollView s = new ScrollView(this); s.setFillViewport(true); s.addView(l); return s;
    }
    View[] row(LinearLayout parent, String title, String sub, String extra, Runnable click) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(14), dp(12), dp(14), dp(12));
        r.setBackground(box(CARD, LINE, 14));
        TextView dot = tv("●", 14, LINE, false);
        r.addView(dot);
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), 0, dp(8), 0);
        col.addView(tv(title, 15, FG, true));
        col.addView(tv(sub, 12, MUTED, false));
        if (extra != null) col.addView(tv(extra, 11, 0xFF5D6676, false));
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        TextView right = tv("", 13, MUTED, true);
        r.addView(right);
        r.setOnClickListener(v -> click.run());
        parent.addView(r, lp(-1, -2, 8));
        return new View[]{r, dot, right};
    }
    void say(String s, int color) { ui.post(() -> { status.setText(s); status.setTextColor(color); }); }
    void toast(String s) { ui.post(() -> Toast.makeText(this, s, Toast.LENGTH_SHORT).show()); }

    // ---------------- UI ----------------
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG2);
        prefs = getSharedPreferences("warp2", MODE_PRIVATE);
        if (!prefs.contains("server")) prefs.edit().putString("server", "auto").putString("port", "2408")
                .putString("dns", "Xbox DNS").putString("mode", "full").putString("awg", "on")
                .putString("mtu", "1280").apply();
        try {
            if (backend == null) backend = new GoBackend(getApplicationContext(), new NoopTunnelActionHandler());
        } catch (Throwable e) {
            Toast.makeText(this, "Ошибка движка: " + e, Toast.LENGTH_LONG).show();
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(BG);

        TextView title = new TextView(this);
        title.setText(android.text.Html.fromHtml("<font color='#F6821F'><b>WARP</b></font> VPN", 0));
        title.setTextColor(FG); title.setTextSize(26); title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(28), 0, dp(6));
        root.addView(title);

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        // ---- Главная ----
        LinearLayout home = page(); home.setGravity(Gravity.CENTER_HORIZONTAL);
        power = new PowerButton(this);
        home.addView(power, lp(dp(250), dp(250), 4));
        power.setOnClickListener(v -> toggle());
        status = tv("", 15, MUTED, true); status.setGravity(Gravity.CENTER);
        home.addView(status, lp(-1, -2, 2));
        timer = tv("", 13, MUTED, false); timer.setGravity(Gravity.CENTER);
        home.addView(timer, lp(-1, -2, 2));
        home.addView(segment(new String[]{"full", "dns"}, new String[]{"Полный VPN", "DNS-VPN"}, modeBtns,
                () -> { refreshHome(); applyChange(); }, "mode"), lp(-1, -2, 16));
        modeHint = tv("", 12, MUTED, false); modeHint.setGravity(Gravity.CENTER);
        home.addView(modeHint, lp(-1, -2, 8));
        srvVal = infoCard(home, "СЕРВЕР", 1);
        dnsVal = infoCard(home, "DNS", 2);
        pages[0] = wrap(home);

        // ---- Серверы ----
        LinearLayout sp = page();
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(tv("Серверы WARP", 20, FG, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView pb = pill("Пинг", false); pb.setPadding(dp(18), dp(10), dp(18), dp(10));
        pb.setOnClickListener(v -> pingAll(null));
        top.addView(pb);
        sp.addView(top);
        for (String[] s : WarpGen.SERVERS) {
            final String ip = s[2];
            srvRows.put(ip, row(sp, s[0], s[1], null, () -> {
                prefs.edit().putString("server", ip).apply(); refreshServers(); applyChange();
            }));
        }
        sp.addView(tv("Порт", 14, MUTED, true), lp(-1, -2, 18));
        HorizontalScrollView hs = new HorizontalScrollView(this); hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        for (String port : WarpGen.PORTS) {
            final String pt = port;
            TextView c = tv(port, 13, FG, true); c.setPadding(dp(16), dp(9), dp(16), dp(9));
            c.setOnClickListener(v -> { prefs.edit().putString("port", pt).apply(); refreshServers(); applyChange(); });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2); l.rightMargin = dp(8);
            chips.addView(c, l); portChips.put(port, c);
        }
        hs.addView(chips); sp.addView(hs, lp(-1, -2, 8));
        pages[1] = wrap(sp);

        // ---- DNS ----
        LinearLayout dp_ = page();
        dp_.addView(tv("DNS-VPN · обход геоблоков", 18, FG, true));
        dp_.addView(tv("ChatGPT, Spotify, Notion, игровые сервисы. Лучше всего в режиме DNS-VPN", 12, MUTED, false));
        for (String[] d : WarpGen.DNS) if (d[0].equals("geo")) addDns(dp_, d);
        dp_.addView(tv("Обычные DNS", 18, FG, true), lp(-1, -2, 20));
        dp_.addView(tv("Скорость, приватность, без рекламы", 12, MUTED, false));
        for (String[] d : WarpGen.DNS) if (d[0].equals("std")) addDns(dp_, d);
        dp_.addView(tv("Свой DNS", 18, FG, true), lp(-1, -2, 20));
        customDns = new EditText(this);
        customDns.setHint("например 1.1.1.1, 8.8.8.8"); customDns.setHintTextColor(0xFF5D6676);
        customDns.setTextColor(FG); customDns.setSingleLine(true);
        customDns.setInputType(InputType.TYPE_CLASS_TEXT);
        customDns.setBackground(box(CARD, LINE, 14)); customDns.setPadding(dp(14), dp(12), dp(14), dp(12));
        customDns.setText(prefs.getString("custom_dns", ""));
        dp_.addView(customDns, lp(-1, -2, 8));
        TextView applyBtn = pill("Применить свой DNS", true);
        applyBtn.setOnClickListener(v -> {
            String val = customDns.getText().toString().trim();
            if (val.isEmpty()) { toast("Введите IP-адреса"); return; }
            prefs.edit().putString("custom_dns", val).putString("dns", "custom").apply();
            refreshDns(); applyChange();
        });
        dp_.addView(applyBtn, lp(-1, -2, 8));
        pages[2] = wrap(dp_);

        // ---- Ещё ----
        LinearLayout mp = page();
        mp.addView(tv("Протокол", 14, MUTED, true), lp(-1, -2, 4));
        mp.addView(segment(new String[]{"on", "off"}, new String[]{"AmneziaWG (обход DPI)", "WireGuard"}, awgBtns,
                this::applyChange, "awg"), lp(-1, -2, 6));
        mp.addView(tv("MTU", 14, MUTED, true), lp(-1, -2, 14));
        mp.addView(segment(new String[]{"1280", "1360", "1420"}, new String[]{"1280", "1360", "1420"}, mtuBtns,
                this::applyChange, "mtu"), lp(-1, -2, 6));
        accLbl = tv("", 12, MUTED, false);
        mp.addView(accLbl, lp(-1, -2, 18));
        TextView nb = pill("Новый WARP-аккаунт", true);
        nb.setOnClickListener(v -> newAccount()); mp.addView(nb, lp(-1, -2, 10));
        TextView ib = pill("Вставить конфиг из буфера", false);
        ib.setOnClickListener(v -> importClipboard()); mp.addView(ib, lp(-1, -2, 8));
        TextView cb = pill("Скопировать конфиг", false);
        cb.setOnClickListener(v -> copyConf()); mp.addView(cb, lp(-1, -2, 8));
        mp.addView(tv("Если регистрация в WARP не проходит у вашего провайдера, скопируйте конфиг " +
                "из приложения на ПК и вставьте его сюда.", 12, 0xFF5D6676, false), lp(-1, -2, 14));
        pages[3] = wrap(mp);

        for (View v : pages) content.addView(v, new FrameLayout.LayoutParams(-1, -1));

        // ---- нижняя навигация ----
        LinearLayout nav = new LinearLayout(this);
        nav.setBackgroundColor(BG2); nav.setPadding(dp(8), dp(8), dp(8), dp(12));
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView t = tv(TABS[i], 13, MUTED, true); t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(10), 0, dp(10));
            t.setOnClickListener(v -> showTab(idx));
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1);
            l.leftMargin = dp(3); l.rightMargin = dp(3);
            nav.addView(t, l); tabViews[i] = t;
        }
        root.addView(nav);
        setContentView(root);

        paintSeg(modeBtns, "mode"); paintSeg(awgBtns, "awg"); paintSeg(mtuBtns, "mtu");
        showTab(0); refreshAcc();

        boolean up = false;
        try { up = backend != null && backend.getRunningTunnelNames().contains("warp"); } catch (Throwable ignored) {}
        connected = up;
        if (up) { paint("on"); say("Подключено", OK); }
        else {
            paint("off");
            if (prefs.getString("account", "").isEmpty()) {
                runBg(() -> { ensureAccount(); ui.post(this::refreshAcc); paint("off"); say("WARP-аккаунт создан. Нажмите кнопку", OK); });
            } else say("Готово к подключению", MUTED);
        }
        pingAll(null);
        ui.post(tick);
    }

    TextView infoCard(LinearLayout parent, String title, int tab) {
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(box(CARD, LINE, 14)); c.setPadding(dp(16), dp(12), dp(16), dp(12));
        c.addView(tv(title, 11, MUTED, true));
        TextView v = tv("", 15, FG, true); c.addView(v);
        c.setOnClickListener(x -> showTab(tab));
        parent.addView(c, lp(-1, -2, 10));
        return v;
    }

    void addDns(LinearLayout parent, String[] d) {
        final String name = d[1];
        dnsRows.put(name, row(parent, name, d[2], d[3], () -> {
            prefs.edit().putString("dns", name).apply(); refreshDns(); applyChange();
        }));
    }

    void showTab(int i) {
        for (int k = 0; k < 4; k++) {
            pages[k].setVisibility(k == i ? View.VISIBLE : View.GONE);
            tabViews[k].setBackground(k == i ? box(ACC, 0, 12) : null);
            tabViews[k].setTextColor(k == i ? 0xFF111111 : MUTED);
        }
        if (i == 1) refreshServers();
        if (i == 2) refreshDns();
        if (i == 0) refreshHome();
    }

    void paint(String kind) {
        ui.post(() -> {
            switch (kind) {
                case "busy": power.set(WAIT, "ПОДОЖДИТЕ", true); break;
                case "on": power.set(OK, "ОТКЛЮЧИТЬ", false); break;
                case "err": power.set(ERR, "ПОВТОРИТЬ", false); break;
                default: power.set(ACC, "ПОДКЛЮЧИТЬ", false);
            }
        });
    }

    String currentIp() {
        String s = prefs.getString("server", "auto");
        if (!s.equals("auto")) return s;
        return bestIp != null ? bestIp : WarpGen.SERVERS[1][2];
    }

    void refreshHome() {
        boolean full = prefs.getString("mode", "full").equals("full");
        modeHint.setText(full ? "Весь трафик идет через Cloudflare WARP"
                : "Через туннель идут только DNS-запросы, остальной трафик напрямую на полной скорости");
        String s = prefs.getString("server", "auto"), name = "Авто";
        for (String[] r : WarpGen.SERVERS) if (r[2].equals(s)) name = r[0];
        String ip = currentIp();
        Integer p = pings.get(ip);
        srvVal.setText(name + " · " + ip + ":" + prefs.getString("port", "2408") + (p != null && p > 0 ? "  ·  " + p + " мс" : ""));
        String dns = prefs.getString("dns", "Xbox DNS");
        dnsVal.setText(dns.equals("custom") ? "Свой: " + prefs.getString("custom_dns", "") : dns);
    }

    void refreshServers() {
        String sel = prefs.getString("server", "auto");
        for (Map.Entry<String, View[]> e : srvRows.entrySet()) {
            boolean on = e.getKey().equals(sel);
            e.getValue()[0].setBackground(box(on ? CARD2 : CARD, on ? ACC : LINE, 14));
            ((TextView) e.getValue()[1]).setTextColor(on ? ACC : LINE);
            TextView r = (TextView) e.getValue()[2];
            if (e.getKey().equals("auto")) { r.setText(bestIp != null ? "→ " + bestIp : ""); r.setTextColor(MUTED); continue; }
            Integer p = pings.get(e.getKey());
            if (p == null) { r.setText(""); }
            else if (p < 0) { r.setText("нет"); r.setTextColor(ERR); }
            else { r.setText(p + " мс"); r.setTextColor(p < 80 ? OK : (p < 200 ? WAIT : ERR)); }
        }
        String port = prefs.getString("port", "2408");
        for (Map.Entry<String, TextView> e : portChips.entrySet()) {
            boolean on = e.getKey().equals(port);
            e.getValue().setBackground(box(on ? ACC : CARD2, 0, 20));
            e.getValue().setTextColor(on ? 0xFF111111 : FG);
        }
        refreshHome();
    }

    void refreshDns() {
        String sel = prefs.getString("dns", "Xbox DNS");
        for (Map.Entry<String, View[]> e : dnsRows.entrySet()) {
            boolean on = e.getKey().equals(sel);
            e.getValue()[0].setBackground(box(on ? CARD2 : CARD, on ? ACC : LINE, 14));
            ((TextView) e.getValue()[1]).setTextColor(on ? ACC : LINE);
        }
        customDns.setBackground(box(CARD, sel.equals("custom") ? ACC : LINE, 14));
        refreshHome();
    }

    void refreshAcc() {
        try {
            String a = prefs.getString("account", "");
            if (a.isEmpty()) { accLbl.setText("WARP-аккаунт еще не создан"); return; }
            JSONObject o = new JSONObject(a);
            accLbl.setText("WARP-аккаунт: " + o.getString("v4") + " · ключ " + o.getString("p").substring(0, 10) + "...");
        } catch (Throwable e) { accLbl.setText(""); }
    }

    void pingAll(Runnable after) {
        pool.execute(() -> {
            final Map<String, Integer> res = new HashMap<>();
            Thread[] ts = new Thread[WarpGen.SERVERS.length];
            for (int i = 1; i < WarpGen.SERVERS.length; i++) {
                final String ip = WarpGen.SERVERS[i][2];
                ts[i] = new Thread(() -> { int v = WarpGen.ping(ip); synchronized (res) { res.put(ip, v); } });
                ts[i].start();
            }
            for (int i = 1; i < ts.length; i++) try { ts[i].join(3000); } catch (InterruptedException ignored) {}
            String best = null; int bv = Integer.MAX_VALUE;
            synchronized (res) {
                for (Map.Entry<String, Integer> e : res.entrySet())
                    if (e.getValue() > 0 && e.getValue() < bv) { bv = e.getValue(); best = e.getKey(); }
            }
            final String fb = best;
            ui.post(() -> { synchronized (res) { pings.clear(); pings.putAll(res); } bestIp = fb; refreshServers(); });
            if (after != null) after.run();
        });
    }

    final Runnable tick = new Runnable() {
        @Override public void run() {
            if (busy) {
                timer.setText(((System.currentTimeMillis() - busySince) / 1000) + " с");
            } else if (connected) {
                long s = (System.currentTimeMillis() - prefs.getLong("since", System.currentTimeMillis())) / 1000;
                timer.setText(String.format(java.util.Locale.US, "%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60));
            } else timer.setText("");
            ui.postDelayed(this, 1000);
        }
    };

    // ---------------- логика ----------------
    interface Job { void run() throws Exception; }

    void runBg(Job j) {
        if (busy) return;
        busy = true; busySince = System.currentTimeMillis();
        paint("busy");
        bg.execute(() -> {
            try { j.run(); }
            catch (Throwable e) {
                String m = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                paint("err"); say("Ошибка: " + m, ERR);
            } finally { busy = false; }
        });
    }

    JSONObject ensureAccount() throws Exception {
        String a = prefs.getString("account", "");
        if (!a.isEmpty()) return new JSONObject(a);
        return newAccountNow();
    }

    JSONObject newAccountNow() throws Exception {
        say("Регистрация в Cloudflare WARP...", WAIT);
        JSONObject acc;
        try {
            acc = WarpGen.register();
        } catch (Throwable e) {
            if (WarpGen.RESERVE.length > 0 && prefs.getString("account", "").isEmpty()) {
                acc = WarpGen.reserve(new Random().nextInt(WarpGen.RESERVE.length));
                say("Регистрация недоступна, взял резервный аккаунт", WAIT);
            } else if (e instanceof Exception) throw (Exception) e;
            else throw new Exception(e.toString());
        }
        prefs.edit().putString("account", acc.toString()).apply();
        return acc;
    }

    String conf() throws Exception {
        JSONObject a = ensureAccount();
        return WarpGen.buildConf(a, currentIp(), prefs.getString("port", "2408"),
                WarpGen.dnsIps(prefs.getString("dns", "Xbox DNS"), prefs.getString("custom_dns", "")),
                prefs.getString("mode", "full").equals("full"), prefs.getString("awg", "on").equals("on"),
                prefs.getString("mtu", "1280"));
    }

    void up() throws Exception {
        if (backend == null) throw new Exception("VPN-движок не загрузился");
        if (prefs.getString("server", "auto").equals("auto") && bestIp == null) {
            say("Выбираю лучший сервер...", WAIT);
            String best = null; int bv = Integer.MAX_VALUE;
            for (int i = 1; i < WarpGen.SERVERS.length; i++) {
                int v = WarpGen.ping(WarpGen.SERVERS[i][2]);
                pings.put(WarpGen.SERVERS[i][2], v);
                if (v > 0 && v < bv) { bv = v; best = WarpGen.SERVERS[i][2]; }
            }
            bestIp = best;
        }
        String c = conf();
        say("Подключаюсь...", WAIT);
        Config cfg = Config.parse(new ByteArrayInputStream(c.getBytes(StandardCharsets.UTF_8)));
        backend.setState(tunnel, Tunnel.State.UP, cfg);
        connected = true;
        prefs.edit().putLong("since", System.currentTimeMillis()).apply();
        paint("on"); ui.post(this::refreshHome);
        say("Подключено · " + (prefs.getString("mode", "full").equals("full") ? "полный VPN" : "DNS-VPN"), OK);
    }

    void toggle() {
        if (busy) return;
        if (connected) {
            runBg(() -> {
                backend.setState(tunnel, Tunnel.State.DOWN, null);
                connected = false; paint("off"); say("Отключено", MUTED);
            });
            return;
        }
        Intent perm = VpnService.prepare(this);
        if (perm != null) startActivityForResult(perm, REQ_VPN);
        else runBg(this::up);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_VPN) {
            if (res == RESULT_OK) runBg(this::up);
            else say("Разрешение на VPN не выдано", ERR);
        }
    }

    void applyChange() {
        refreshHome();
        if (!connected) return;
        if (pendingApply != null) ui.removeCallbacks(pendingApply);
        pendingApply = () -> runBg(() -> { say("Применяю настройки...", WAIT); up(); });
        ui.postDelayed(pendingApply, 700);
    }

    void newAccount() {
        runBg(() -> {
            newAccountNow(); ui.post(this::refreshAcc);
            if (connected) up(); else { paint("off"); say("Новый WARP-аккаунт создан", OK); }
        });
    }

    void importClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData cd = cm.getPrimaryClip();
            if (cd == null || cd.getItemCount() == 0) { toast("Буфер обмена пуст"); return; }
            CharSequence t = cd.getItemAt(0).coerceToText(this);
            JSONObject acc = WarpGen.parseConf(t.toString());
            prefs.edit().putString("account", acc.toString()).apply();
            refreshAcc(); toast("Конфиг импортирован"); paint(connected ? "on" : "off");
            say("Аккаунт импортирован", OK); applyChange();
        } catch (Throwable e) { toast(e.getMessage() != null ? e.getMessage() : e.toString()); }
    }

    void copyConf() {
        if (prefs.getString("account", "").isEmpty()) { toast("Аккаунт еще не создан"); return; }
        try {
            ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE))
                    .setPrimaryClip(ClipData.newPlainText("warp.conf", conf()));
            toast("Конфиг скопирован");
        } catch (Throwable e) { toast(e.toString()); }
    }
}
