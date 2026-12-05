package com.warpvpn.app;

import org.amnezia.awg.crypto.KeyPair;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** Регистрация Cloudflare WARP и сборка конфига AmneziaWG прямо на телефоне. */
public final class WarpGen {
    private static final String API = "https://api.cloudflareclient.com/v0i1909051800";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    public static final String[] DNS_NAMES = {
        "Cloudflare (1.1.1.1)", "Google (8.8.8.8)", "AdGuard (без рекламы)", "Quad9 (защита)"
    };
    public static final String[] DNS_VALUES = {
        "1.1.1.1, 1.0.0.1, 2606:4700:4700::1111, 2606:4700:4700::1001",
        "8.8.8.8, 8.8.4.4, 2001:4860:4860::8888, 2001:4860:4860::8844",
        "94.140.14.14, 94.140.15.15, 2a10:50c0::ad1:ff, 2a10:50c0::ad2:ff",
        "9.9.9.9, 149.112.112.112, 2620:fe::fe, 2620:fe::9"
    };
    public static final String[] ENDPOINTS = {
        "Случайный", "162.159.192.1:2408", "162.159.195.1:500", "188.114.97.66:3138",
        "188.114.98.224:4500", "162.159.192.5:894", "188.114.96.1:1701"
    };

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build();

    private static JSONObject call(String url, String method, JSONObject body, String token) throws Exception {
        Request.Builder b = new Request.Builder().url(url)
                .header("User-Agent", "okhttp/3.12.1")
                .method(method, RequestBody.create(body.toString(), JSON));
        if (token != null) b.header("Authorization", "Bearer " + token);
        try (Response r = HTTP.newCall(b.build()).execute()) {
            String s = r.body() != null ? r.body().string() : "";
            if (!r.isSuccessful()) throw new Exception("Cloudflare HTTP " + r.code());
            return new JSONObject(s);
        }
    }

    public static String generate(int dnsIdx, int epIdx, boolean amnezia) throws Exception {
        KeyPair kp = new KeyPair();
        String priv = kp.getPrivateKey().toBase64();
        String pub = kp.getPublicKey().toBase64();

        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.000'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        JSONObject reg = new JSONObject()
                .put("install_id", "").put("tos", f.format(new Date())).put("key", pub)
                .put("fcm_token", "").put("type", "ios").put("locale", "en_US");
        JSONObject res = call(API + "/reg", "POST", reg, null).getJSONObject("result");
        String id = res.getString("id");
        String token = res.getString("token");

        JSONObject upd = call(API + "/reg/" + id, "PATCH",
                new JSONObject().put("warp_enabled", true), token).getJSONObject("result");
        JSONObject cfg = upd.getJSONObject("config");
        String peerPub = cfg.getJSONArray("peers").getJSONObject(0).getString("public_key");
        JSONObject addr = cfg.getJSONObject("interface").getJSONObject("addresses");

        String ep = epIdx <= 0
                ? ENDPOINTS[1 + new Random().nextInt(ENDPOINTS.length - 1)]
                : ENDPOINTS[epIdx];

        StringBuilder sb = new StringBuilder();
        sb.append("[Interface]\n");
        sb.append("PrivateKey = ").append(priv).append("\n");
        if (amnezia) {
            sb.append("Jc = 4\nJmin = 40\nJmax = 70\nS1 = 0\nS2 = 0\nH1 = 1\nH2 = 2\nH3 = 3\nH4 = 4\n");
        }
        sb.append("Address = ").append(addr.getString("v4")).append("/32, ")
          .append(addr.getString("v6")).append("/128\n");
        sb.append("DNS = ").append(DNS_VALUES[Math.max(0, dnsIdx)]).append("\n");
        sb.append("MTU = 1280\n\n");
        sb.append("[Peer]\n");
        sb.append("PublicKey = ").append(peerPub).append("\n");
        sb.append("AllowedIPs = 0.0.0.0/0, ::/0\n");
        sb.append("Endpoint = ").append(ep).append("\n");
        sb.append("PersistentKeepalive = 25\n");
        return sb.toString();
    }
}
