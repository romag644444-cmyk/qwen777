package com.warpvpn.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.VpnService;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.amnezia.awg.backend.GoBackend;
import org.amnezia.awg.backend.NoopTunnelActionHandler;
import org.amnezia.awg.backend.Tunnel;
import org.amnezia.awg.config.Config;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int BG = 0xFF0D1117, CARD = 0xFF161B22, FG = 0xFFE6EDF3, MUTED = 0xFF8B949E,
            LINE = 0xFF30363D, ACC = 0xFFF38020, OK = 0xFF3FB950, ERR = 0xFFF85149, WAIT = 0xFFD29922;
    private static final int REQ_VPN = 42;

    private static GoBackend backend;
    private static final WarpTunnel tunnel = new WarpTunnel();
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private SharedPreferences prefs;
    private TextView circle, status;
    private Spinner dnsSpin, epSpin;
    private CheckBox awgBox;
    private boolean busy;

    static final class WarpTunnel implements Tunnel {
        volatile State state = State.DOWN;
        @Override public String getName() { return "warp"; }
        @Override public void onStateChange(State s) { state = s; }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        prefs = getSharedPreferences("warp", MODE_PRIVATE);
        if (backend == null) backend = new GoBackend(getApplicationContext(), new NoopTunnelActionHandler());

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(22), dp(36), dp(22), dp(28));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText(android.text.Html.fromHtml("<font color='#F38020'><b>WARP</b></font> VPN", 0));
        title.setTextColor(FG); title.setTextSize(30); title.setGravity(Gravity.CENTER);
        root.addView(title);
        TextView sub = text("Cloudflare WARP + AmneziaWG", 13, MUTED);
        sub.setGravity(Gravity.CENTER);
        root.addView(sub);

        circle = new TextView(this);
        circle.setGravity(Gravity.CENTER);
        circle.setTextSize(16);
        circle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(220), dp(220));
        cp.topMargin = dp(34); cp.bottomMargin = dp(14);
        root.addView(circle, cp);
        circle.setOnClickListener(v -> toggle());

        status = text("", 14, MUTED);
        status.setGravity(Gravity.CENTER);
        root.addView(status, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(10), dp(16), dp(10));
        card.setBackground(rounded(CARD, LINE, 14));
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-1, -2);
        kp.topMargin = dp(22);
        root.addView(card, kp);

        card.addView(text("DNS", 13, MUTED));
        dnsSpin = spinner(WarpGen.DNS_NAMES, prefs.getInt("dns", 0));
        card.addView(dnsSpin);
        card.addView(text("Endpoint", 13, MUTED));
        epSpin = spinner(WarpGen.ENDPOINTS, prefs.getInt("ep", 0));
        card.addView(epSpin);
        awgBox = new CheckBox(this);
        awgBox.setText("Обфускация AmneziaWG (обход DPI)");
        awgBox.setTextColor(FG);
        awgBox.setButtonTintList(android.content.res.ColorStateList.valueOf(ACC));
        awgBox.setChecked(prefs.getBoolean("awg", true));
        card.addView(awgBox);

        TextView regen = button("НОВЫЙ WARP-КОНФИГ", ACC, BG);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, dp(52));
        rp.topMargin = dp(16);
        root.addView(regen, rp);
        regen.setOnClickListener(v -> regenerate());

        TextView copy = button("СКОПИРОВАТЬ КОНФИГ", 0xFF21262D, FG);
        LinearLayout.LayoutParams cpp = new LinearLayout.LayoutParams(-1, dp(48));
        cpp.topMargin = dp(10);
        root.addView(copy, cpp);
        copy.setOnClickListener(v -> {
            String c = prefs.getString("conf", "");
            if (c.isEmpty()) { toast("Конфиг еще не создан"); return; }
            ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE))
                    .setPrimaryClip(ClipData.newPlainText("warp.conf", c));
            toast("Скопировано");
        });

        setContentView(scroll);

        boolean up = backend.getRunningTunnelNames().contains("warp");
        paint(up ? "on" : "off");
        if (up) say("Подключено", OK);
        else if (prefs.getString("conf", "").isEmpty()) firstGenerate();
        else say("Конфиг готов. Нажмите кнопку", MUTED);
    }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        t.setPadding(0, dp(6), 0, dp(2));
        return t;
    }

    private GradientDrawable rounded(int fill, int stroke, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(dp(r));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private TextView button(String s, int bgc, int fg) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextColor(fg); t.setTextSize(15); t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(bgc, 0, 12));
        return t;
    }

    private Spinner spinner(String[] items, int sel) {
        Spinner s = new Spinner(this, Spinner.MODE_DROPDOWN);
        ArrayAdapter<String> a = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            @Override public View getView(int p, View c, ViewGroup g) {
                TextView t = (TextView) super.getView(p, c, g); t.setTextColor(FG); return t;
            }
            @Override public View getDropDownView(int p, View c, ViewGroup g) {
                TextView t = (TextView) super.getDropDownView(p, c, g);
                t.setTextColor(FG); t.setBackgroundColor(CARD); t.setPadding(dp(14), dp(12), dp(14), dp(12));
                return t;
            }
        };
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(a);
        s.setPopupBackgroundDrawable(rounded(CARD, LINE, 10));
        s.setSelection(Math.min(sel, items.length - 1));
        return s;
    }

    private void paint(String kind) {
        int col; String label;
        switch (kind) {
            case "busy": col = WAIT; label = "ПОДОЖДИТЕ"; break;
            case "on": col = OK; label = "ОТКЛЮЧИТЬ"; break;
            case "err": col = ERR; label = "ПОВТОРИТЬ"; break;
            default: col = ACC; label = "ПОДКЛЮЧИТЬ";
        }
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(CARD);
        g.setStroke(dp(6), col);
        circle.setBackground(g);
        circle.setTextColor(col);
        circle.setText("\u23FB\n\n" + label);
    }

    private void say(String s, int color) { ui.post(() -> { status.setText(s); status.setTextColor(color); }); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void savePrefs() {
        prefs.edit().putInt("dns", dnsSpin.getSelectedItemPosition())
                .putInt("ep", epSpin.getSelectedItemPosition())
                .putBoolean("awg", awgBox.isChecked()).apply();
    }

    private String makeConf() throws Exception {
        say("Генерирую WARP-конфиг...", WAIT);
        String c = WarpGen.generate(dnsSpin.getSelectedItemPosition(),
                epSpin.getSelectedItemPosition(), awgBox.isChecked());
        prefs.edit().putString("conf", c).apply();
        return c;
    }

    private interface Job { void run() throws Exception; }

    private void runBg(Job j) {
        if (busy) return;
        busy = true;
        savePrefs();
        paint("busy");
        bg.execute(() -> {
            try { j.run(); }
            catch (Exception e) {
                String m = e.getMessage() != null ? e.getMessage() : e.toString();
                ui.post(() -> paint("err"));
                say("Ошибка: " + m, ERR);
            } finally { busy = false; }
        });
    }

    private void firstGenerate() {
        runBg(() -> {
            makeConf();
            ui.post(() -> paint("off"));
            say("Конфиг создан. Нажмите кнопку для подключения", OK);
        });
    }

    private void regenerate() {
        runBg(() -> {
            boolean was = tunnel.state == Tunnel.State.UP;
            String c = makeConf();
            if (was) { up(c); return; }
            ui.post(() -> paint("off"));
            say("Новый конфиг готов", OK);
        });
    }

    private void toggle() {
        if (busy) return;
        if (tunnel.state == Tunnel.State.UP || backend.getRunningTunnelNames().contains("warp")) {
            runBg(() -> {
                backend.setState(tunnel, Tunnel.State.DOWN, null);
                ui.post(() -> paint("off"));
                say("Отключено", MUTED);
            });
            return;
        }
        Intent perm = VpnService.prepare(this);
        if (perm != null) startActivityForResult(perm, REQ_VPN);
        else connect();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_VPN) {
            if (res == RESULT_OK) connect();
            else say("Разрешение на VPN не выдано", ERR);
        }
    }

    private void connect() {
        runBg(() -> {
            String c = prefs.getString("conf", "");
            if (c.isEmpty()) c = makeConf();
            up(c);
        });
    }

    private void up(String conf) throws Exception {
        say("Подключаюсь...", WAIT);
        Config cfg = Config.parse(new ByteArrayInputStream(conf.getBytes(StandardCharsets.UTF_8)));
        backend.setState(tunnel, Tunnel.State.UP, cfg);
        ui.post(() -> paint("on"));
        say("Подключено. Трафик идет через Cloudflare WARP", OK);
    }
}
