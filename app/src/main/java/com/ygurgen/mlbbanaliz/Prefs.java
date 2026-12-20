package com.ygurgen.mlbbanaliz;

import android.content.Context;
import android.content.SharedPreferences;

/** Uygulama ayarları. */
public final class Prefs {
    public static final String DEFAULT_MODEL = "gemini-flash-latest";

    private final SharedPreferences sp;

    public Prefs(Context c) {
        sp = c.getSharedPreferences("ayarlar", Context.MODE_PRIVATE);
    }

    public String apiKey() { return sp.getString("apiKey", "").trim(); }
    public void apiKey(String v) { sp.edit().putString("apiKey", v.trim()).apply(); }

    public String model() {
        String m = sp.getString("model", DEFAULT_MODEL).trim();
        return m.isEmpty() ? DEFAULT_MODEL : m;
    }
    public void model(String v) { sp.edit().putString("model", v.trim()).apply(); }

    /** Canlı analiz aralığı (saniye). */
    public int interval() { return sp.getInt("interval", 8); }
    public void interval(int v) { sp.edit().putInt("interval", v).apply(); }

    /** Oyun üstünde canlı panel. Kapalıysa uyarılar sadece bildirimde görünür. */
    public boolean overlay() { return sp.getBoolean("overlay", true); }
    public void overlay(boolean v) { sp.edit().putBoolean("overlay", v).apply(); }

    /** Oyuncunun kahramanı / rolü (isteğe bağlı, analizi keskinleştirir). */
    public String hero() { return sp.getString("hero", "").trim(); }
    public void hero(String v) { sp.edit().putString("hero", v.trim()).apply(); }
}
