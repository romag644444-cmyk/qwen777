package com.warpvpn.app;

import org.amnezia.awg.crypto.KeyPair;
import org.json.JSONArray;
import org.json.JSONObject;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** Регистрация Cloudflare WARP, сборка конфига, пинг серверов. */
public final class WarpGen {
    static final String HOST = "api.cloudflareclient.com", PATH = "/v0i1909051800";
    static final String[] API_IPS = {"162.159.143.174", "172.66.3.170"};
    static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    /** {название, подпись, ip} */
    public static final String[][] SERVERS = {
        {"Авто", "лучший пинг", "auto"},
        {"Cloudflare A", "162.159.192.1", "162.159.192.1"},
        {"Cloudflare B", "162.159.192.5", "162.159.192.5"},
        {"Cloudflare C", "162.159.193.1", "162.159.193.1"},
        {"Cloudflare D", "162.159.195.1", "162.159.195.1"},
        {"Cloudflare E", "188.114.96.1", "188.114.96.1"},
        {"Cloudflare F", "188.114.97.66", "188.114.97.66"},
        {"Cloudflare G", "188.114.98.224", "188.114.98.224"},
        {"Cloudflare H", "188.114.99.1", "188.114.99.1"},
    };
    public static final String[] PORTS = {"2408", "500", "1701", "4500", "894", "3138", "8854"};

    /** {группа, название, описание, ip через запятую} */
    public static final String[][] DNS = {
        {"geo", "Xbox DNS", "xbox-dns.ru · ChatGPT, игры, Xbox Live", "111.88.96.50, 111.88.96.51"},
        {"geo", "Comss DNS", "dns.comss.one · геоблоки + без рекламы", "212.109.195.93, 83.220.169.155"},
        {"geo", "GeoHide RU", "geohide.ru · Notion, Canva, Grok и др.", "37.230.192.51, 159.194.200.33"},
        {"geo", "GeoHide EU", "eu.geohide.ru · прокси в Европе", "5.175.161.3, 5.175.161.40"},
        {"geo", "Malw.link", "dns.malw.link · разблокировка + антимусор", "179.254.166.171, 164.5.224.81"},
        {"std", "Cloudflare", "1.1.1.1 · самый быстрый", "1.1.1.1, 1.0.0.1"},
        {"std", "Google", "8.8.8.8 · стабильный", "8.8.8.8, 8.8.4.4"},
        {"std", "AdGuard", "без рекламы и трекеров", "94.140.14.14, 94.140.15.15"},
        {"std", "Quad9", "защита от вредоносных сайтов", "9.9.9.9, 149.112.112.112"},
    };

    /** Резервные аккаунты {k, v4, v6, p} на случай, если регистрация заблокирована. */
    public static final String[][] RESERVE = {
        {"ajyfeTeRkW6CcrGVUX1VXfTJT9boIqhep4mUPKOwj1o=", "172.16.0.2", "2606:4700:110:81fd:4ace:70de:27b3:c714", "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="},
        {"i47VsbuAdeGrmJqTQLyzutYhJ/syQCJNMfTKd1UKDDU=", "172.16.0.2", "2606:4700:110:8806:973c:6eb1:953:ca6d", "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="},
        {"JGd7G250dgoI1Ttw5oONfILV6GQUmOo4S2I9fmnKZVQ=", "172.16.0.2", "2606:4700:110:86d5:4b34:50c9:6883:7660", "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="},
        {"butNgIajEK0tsNHTqIf8myxTW3KqTclwuSlI/vtEC58=", "172.16.0.2", "2606:4700:110:8e5c:4912:4bfa:5de7:4ea2", "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="}
    };

    static final class RateLimited extends Exception {}

    private static OkHttpClient client(List<InetAddress> fixed) {
        OkHttpClient.Builder b = new OkHttpClient.Builder()
                .connectTimeout(7, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS).callTimeout(14, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false);
        if (fixed != null) b.dns(host -> fixed);
        return b.build();
    }

    private static List<InetAddress> ips(List<String> list) {
        List<InetAddress> out = new ArrayList<>();
        for (String s : list) {
            try { out.add(InetAddress.getByName(s)); } catch (Exception ignored) {}
        }
        return out;
    }

    private static JSONObject once(OkHttpClient c, String method, String path, JSONObject body, String token) throws Exception {
        Request.Builder b = new Request.Builder().url("https://" + HOST + PATH + path)
                .header("User-Agent", "okhttp/3.12.1")
                .method(method, RequestBody.create(JSON, body.toString()));
        if (token != null) b.header("Authorization", "Bearer " + token);
        try (Response r = c.newCall(b.build()).execute()) {
            if (r.code() == 429) throw new RateLimited();
            String s = r.body() != null ? r.body().string() : "";
            if (!r.isSuccessful()) throw new Exception("Cloudflare HTTP " + r.code());
            return new JSONObject(s);
        }
    }

    private static List<String> dohIps() {
        List<String> out = new ArrayList<>();
        String[] urls = {"https://1.1.1.1/dns-query?name=" + HOST + "&type=A",
                         "https://8.8.8.8/resolve?name=" + HOST + "&type=A"};
        for (String u : urls) {
            try (Response r = client(null).newCall(new Request.Builder().url(u)
                    .header("accept", "application/dns-json").build()).execute()) {
                JSONArray a = new JSONObject(r.body().string()).optJSONArray("Answer");
                if (a == null) continue;
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    if (o.optInt("type") == 1 && !out.contains(o.getString("data"))) out.add(o.getString("data"));
                }
            } catch (Throwable ignored) {}
        }
        return out;
    }

    static JSONObject api(String method, String path, JSONObject body, String token) throws Exception {
        List<List<InetAddress>> routes = new ArrayList<>();
        routes.add(null);
        List<String> fixed = new ArrayList<>();
        for (String s : API_IPS) fixed.add(s);
        routes.add(ips(fixed));
        Throwable first = null;
        boolean doh = false;
        for (int i = 0; i < routes.size(); i++) {
            try {
                return once(client(routes.get(i)), method, path, body, token);
            } catch (RateLimited e) {
                throw new Exception("Cloudflare временно ограничил регистрацию (429). Подождите 5-10 минут");
            } catch (Throwable e) {
                if (first == null) first = e;
            }
            if (i == routes.size() - 1 && !doh) {
                doh = true;
                List<String> d = dohIps();
                d.removeAll(fixed);
                if (!d.isEmpty()) routes.add(ips(d));
            }
        }
        String m = first == null ? "" : (first.getMessage() != null ? first.getMessage() : first.getClass().getSimpleName());
        throw new Exception("Нет доступа к Cloudflare API (" + m + ")");
    }

    public static JSONObject register() throws Exception {
        KeyPair kp = new KeyPair();
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.000'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        JSONObject reg = new JSONObject().put("install_id", "").put("tos", f.format(new Date()))
                .put("key", kp.getPublicKey().toBase64()).put("fcm_token", "")
                .put("type", "ios").put("locale", "en_US");
        JSONObject res = api("POST", "/reg", reg, null).getJSONObject("result");
        JSONObject upd = api("PATCH", "/reg/" + res.getString("id"),
                new JSONObject().put("warp_enabled", true), res.getString("token")).getJSONObject("result");
        JSONObject cfg = upd.getJSONObject("config");
        JSONObject addr = cfg.getJSONObject("interface").getJSONObject("addresses");
        return new JSONObject().put("k", kp.getPrivateKey().toBase64())
                .put("v4", addr.getString("v4")).put("v6", addr.optString("v6", ""))
                .put("p", cfg.getJSONArray("peers").getJSONObject(0).getString("public_key"));
    }

    public static JSONObject reserve(int i) throws Exception {
        String[] r = RESERVE[i % RESERVE.length];
        return new JSONObject().put("k", r[0]).put("v4", r[1]).put("v6", r[2]).put("p", r[3]);
    }

    public static JSONObject parseConf(String text) throws Exception {
        JSONObject a = new JSONObject();
        for (String line : text.split("\n")) {
            int eq = line.indexOf('=');
            if (eq < 0) continue;
            String k = line.substring(0, eq).trim().toLowerCase(Locale.US);
            String v = line.substring(eq + 1).trim();
            if (k.equals("privatekey")) a.put("k", v);
            else if (k.equals("publickey")) a.put("p", v);
            else if (k.equals("address")) {
                for (String part : v.split(",")) {
                    String ip = part.trim().split("/")[0];
                    a.put(ip.contains(":") ? "v6" : "v4", ip);
                }
            }
        }
        if (!a.has("k") || !a.has("p") || !a.has("v4")) throw new Exception("В тексте нет ключей WireGuard");
        if (!a.has("v6")) a.put("v6", "");
        return a;
    }

    public static String dnsIps(String name, String custom) {
        if ("custom".equals(name)) return custom == null || custom.trim().isEmpty() ? "1.1.1.1" : custom.trim();
        for (String[] d : DNS) if (d[1].equals(name)) return d[3];
        return "1.1.1.1, 1.0.0.1";
    }

    public static String buildConf(JSONObject a, String serverIp, String port, String dns,
                                   boolean full, boolean awg, String mtu) throws Exception {
        StringBuilder sb = new StringBuilder("[Interface]\n");
        sb.append("PrivateKey = ").append(a.getString("k")).append('\n');
        if (awg) sb.append("Jc = 4\nJmin = 40\nJmax = 70\nS1 = 0\nS2 = 0\nH1 = 1\nH2 = 2\nH3 = 3\nH4 = 4\n");
        sb.append("Address = ").append(a.getString("v4")).append("/32");
        String v6 = a.optString("v6", "");
        if (!v6.isEmpty()) sb.append(", ").append(v6).append("/128");
        sb.append('\n').append("DNS = ").append(dns).append('\n').append("MTU = ").append(mtu).append("\n\n");
        StringBuilder allowed = new StringBuilder();
        if (full) allowed.append("0.0.0.0/0, ::/0");
        else for (String ip : dns.split(",")) {
            String t = ip.trim();
            if (t.isEmpty()) continue;
            if (allowed.length() > 0) allowed.append(", ");
            allowed.append(t).append(t.contains(":") ? "/128" : "/32");
        }
        sb.append("[Peer]\nPublicKey = ").append(a.getString("p")).append('\n');
        sb.append("AllowedIPs = ").append(allowed).append('\n');
        sb.append("Endpoint = ").append(serverIp).append(':').append(port).append('\n');
        sb.append("PersistentKeepalive = 25\n");
        return sb.toString();
    }

    /** TCP-пинг до IP Cloudflare, мс или -1. */
    public static int ping(String ip) {
        long t = System.nanoTime();
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, 443), 2000);
            return (int) ((System.nanoTime() - t) / 1_000_000);
        } catch (Throwable e) {
            return -1;
        }
    }
}
