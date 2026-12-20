package com.ygurgen.mlbbanaliz;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Gemini görüntü analizi: canlı ipucu ve maç sonu raporu. */
public final class GeminiClient {

    public static final class RateLimitException extends IOException {
        RateLimitException() { super("Kota doldu"); }
    }

    private static final String FOCUS =
            "Odak: 1) Savaş ve pozisyon: KDA, ölümler, HP, gereksiz risk, takım savaşına giriş/çıkış, "
          + "yalnız kalma. 2) Harita ve hedefler: minimapteki düşman konumları, Turtle/Lord zamanlaması, "
          + "kule durumu, rotasyon, vision. Ekrandaki 'MLBB Koç' panelini yok say.";

    private final String apiKey, model, hero;

    public GeminiClient(Prefs p) {
        apiKey = p.apiKey();
        model = p.model();
        hero = p.hero();
    }

    private String playerInfo() {
        return hero.isEmpty() ? "" : " Oyuncunun kahramanı/rolü: " + hero + ".";
    }

    /** Tek kare için anlık analiz. Dönen JSON: mac, sure, durum, guclu, eksik, uyari. */
    public JSONObject live(byte[] jpeg, String recent) throws Exception {
        String prompt = "Sen profesyonel bir Mobile Legends: Bang Bang koçusun. Bu, oyuncunun ekranından "
                + "canlı bir kare." + playerInfo() + " " + FOCUS
                + (recent.isEmpty() ? "" : " Önceki notların (tekrarlama, gidişatı takip et):\n" + recent)
                + "\nSadece JSON döndür: {\"mac\":bool (ekran aktif bir MLBB maçı mı),"
                + "\"sure\":\"oyun saati mm:ss veya boş\",\"durum\":\"en fazla 8 kelime\","
                + "\"guclu\":\"en fazla 10 kelime\",\"eksik\":\"en fazla 10 kelime\","
                + "\"uyari\":\"şu an yapılması gereken en önemli şey, en fazla 12 kelime\"}. Türkçe yaz.";
        JSONArray parts = new JSONArray().put(text(prompt)).put(image(jpeg));
        String out = generate(parts, true, 2048);
        int a = out.indexOf('{'), b = out.lastIndexOf('}');
        if (a < 0 || b < a) throw new IOException("Geçersiz yanıt");
        return new JSONObject(out.substring(a, b + 1));
    }

    /** Maç sonu raporu: canlı notlar + seçili kareler. */
    public String report(String log, List<byte[]> frames) throws Exception {
        String prompt = "Sen profesyonel bir Mobile Legends: Bang Bang koçusun." + playerInfo()
                + " Aşağıda bir maç boyunca alınmış canlı notlar ve maçtan kareler var. " + FOCUS
                + "\nTürkçe, net ve kısa bir maç raporu yaz. Başlıklar:\n"
                + "GENEL (2 cümle)\nPUANLAR: Savaş/Pozisyon x/10, Harita/Hedefler x/10\n"
                + "GÜÇLÜ YÖNLER (madde)\nEKSİKLER (madde)\nKRİTİK ANLAR (saatleriyle)\n"
                + "SONRAKİ MAÇ İÇİN 3 ÖNERİ\nMarkdown simgesi kullanma.\n\nCanlı notlar:\n" + log;
        JSONArray parts = new JSONArray().put(text(prompt));
        for (byte[] f : frames) parts.put(image(f));
        return generate(parts, false, 8192).trim();
    }

    /** API anahtarı ve model kontrolü. */
    public String test() throws Exception {
        return generate(new JSONArray().put(text("Sadece 'tamam' yaz.")), false, 256).trim();
    }

    private static JSONObject text(String t) throws Exception {
        return new JSONObject().put("text", t);
    }

    private static JSONObject image(byte[] jpeg) throws Exception {
        return new JSONObject().put("inline_data", new JSONObject()
                .put("mime_type", "image/jpeg")
                .put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP)));
    }

    private String generate(JSONArray parts, boolean json, int maxTokens) throws Exception {
        if (apiKey.isEmpty()) throw new IOException("API anahtarı girilmedi");
        JSONObject cfg = new JSONObject().put("temperature", 0.4).put("maxOutputTokens", maxTokens);
        if (json) cfg.put("responseMimeType", "application/json");
        JSONObject body = new JSONObject()
                .put("contents", new JSONArray().put(new JSONObject().put("role", "user").put("parts", parts)))
                .put("generationConfig", cfg);

        HttpURLConnection c = (HttpURLConnection) new URL(
                "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent")
                .openConnection();
        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(15000);
            c.setReadTimeout(json ? 45000 : 120000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("x-goog-api-key", apiKey);
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
            if (code == 429) throw new RateLimitException();
            String resp = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
            if (code >= 400) {
                JSONObject err = new JSONObject(resp).optJSONObject("error");
                throw new IOException("HTTP " + code + ": " + (err != null ? err.optString("message") : resp));
            }
            JSONArray rp = new JSONObject(resp).getJSONArray("candidates")
                    .getJSONObject(0).getJSONObject("content").getJSONArray("parts");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < rp.length(); i++) {
                JSONObject p = rp.getJSONObject(i);
                if (!p.optBoolean("thought")) sb.append(p.optString("text"));
            }
            return sb.toString();
        } finally {
            c.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "{}";
        try (InputStream is = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        }
    }
}
