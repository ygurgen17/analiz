package com.ygurgen.mlbbanaliz;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Bir maç boyunca canlı notlar ve rapor için seyreltilmiş kareler. */
public final class MatchLog {
    private static final int MAX_FRAMES = 8;

    private final List<String> notes = new ArrayList<>();
    private final List<byte[]> frames = new ArrayList<>();
    private int stride = 1, count;

    public synchronized void add(JSONObject r, byte[] jpeg) {
        notes.add("[" + r.optString("sure", "?") + "] durum: " + r.optString("durum")
                + " | güçlü: " + r.optString("guclu") + " | eksik: " + r.optString("eksik")
                + " | uyarı: " + r.optString("uyari"));
        // Kareler maç boyunca eşit dağılsın: dolunca yarıya indir, örnekleme aralığını ikiye katla
        if (count++ % stride == 0) {
            frames.add(jpeg);
            if (frames.size() > MAX_FRAMES) {
                for (int i = frames.size() - 1; i >= 0; i -= 2) frames.remove(i);
                stride *= 2;
            }
        }
    }

    public synchronized boolean isEmpty() { return notes.isEmpty(); }

    /** Canlı analize bağlam olarak son 3 not. */
    public synchronized String recent() {
        return String.join("\n", notes.subList(Math.max(0, notes.size() - 3), notes.size()));
    }

    public synchronized String all() { return String.join("\n", notes); }

    public synchronized List<byte[]> frames() { return new ArrayList<>(frames); }
}
