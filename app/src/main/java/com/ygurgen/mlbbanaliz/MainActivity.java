package com.ygurgen.mlbbanaliz;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.util.Linkify;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

public final class MainActivity extends Activity {
    private static final int REQ_CAPTURE = 1;

    private Prefs prefs;
    private EditText keyField, modelField, heroField;
    private Switch overlaySwitch;
    private Button startButton;
    private TextView reportView, intervalLabel;
    private int interval;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        interval = prefs.interval();

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = px(16);
        col.setPadding(pad, pad, pad, pad);

        TextView title = text("MLBB Koç", 24, 0xFFF2C14E);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(title);
        col.addView(text("Maçı izler, oyun üstünde anlık ipucu verir, maç bitince rapor çıkarır.", 13, 0xFFB0B8C8));

        keyField = field(col, "Gemini API anahtarı", prefs.apiKey(), true);
        TextView link = text("Ücretsiz anahtar: https://aistudio.google.com/apikey", 12, 0xFF8AB4F8);
        Linkify.addLinks(link, Linkify.WEB_URLS);
        col.addView(link);
        modelField = field(col, "Model (varsayılan " + Prefs.DEFAULT_MODEL + ")", prefs.model(), false);
        heroField = field(col, "Kahraman / rol (isteğe bağlı, örn. Ling - Jungle)", prefs.hero(), false);

        intervalLabel = text("", 14, Color.WHITE);
        col.addView(intervalLabel);
        SeekBar seek = new SeekBar(this);
        seek.setMax(25); // 5–30 sn
        seek.setProgress(interval - 5);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) { interval = p + 5; updateIntervalLabel(); }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        col.addView(seek);
        updateIntervalLabel();

        overlaySwitch = new Switch(this);
        overlaySwitch.setText("Canlı panel (oyunun üstünde)");
        overlaySwitch.setTextColor(Color.WHITE);
        overlaySwitch.setChecked(prefs.overlay());
        col.addView(overlaySwitch);
        col.addView(text("Kapalıysa uyarılar bildirimde görünür.", 12, 0xFFB0B8C8));

        startButton = button(col, "", v -> toggle());
        button(col, "Bağlantıyı test et", v -> test());

        TextView rh = text("Son maç raporu", 18, 0xFFF2C14E);
        rh.setPadding(0, px(16), 0, 0);
        col.addView(rh);
        reportView = text("", 14, Color.WHITE);
        reportView.setTextIsSelectable(true);
        col.addView(reportView);
        button(col, "Raporu paylaş", v -> share());
        button(col, "Geçmiş raporlar", v -> history());

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF0A0F1C);
        sv.addView(col);
        setContentView(sv);
    }

    @Override protected void onResume() {
        super.onResume();
        CaptureService.onChange = () -> runOnUiThread(this::refresh);
        refresh();
    }

    @Override protected void onPause() {
        super.onPause();
        CaptureService.onChange = null;
    }

    private void refresh() {
        startButton.setText(CaptureService.running ? "Maçı bitir ve rapor al" : "Başlat");
        File[] files = reports();
        reportView.setText(files.length == 0 ? "Henüz rapor yok." : read(files[0]));
    }

    private void save() {
        prefs.apiKey(keyField.getText().toString());
        prefs.model(modelField.getText().toString());
        prefs.hero(heroField.getText().toString());
        prefs.interval(interval);
        prefs.overlay(overlaySwitch.isChecked());
    }

    private void toggle() {
        if (CaptureService.running) {
            startService(new Intent(this, CaptureService.class).setAction(CaptureService.ACTION_STOP));
            return;
        }
        save();
        if (prefs.apiKey().isEmpty()) {
            toast("Önce Gemini API anahtarını gir.");
            return;
        }
        if (prefs.overlay() && !Settings.canDrawOverlays(this)) {
            toast("'Diğer uygulamaların üzerinde göster' iznini verip tekrar Başlat'a bas.");
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_CAPTURE) return;
        if (res != RESULT_OK || data == null) {
            toast("Ekran kaydı izni verilmedi.");
            return;
        }
        startForegroundService(new Intent(this, CaptureService.class)
                .putExtra(CaptureService.EXTRA_CODE, res)
                .putExtra(CaptureService.EXTRA_DATA, data));
        Intent game = getPackageManager().getLaunchIntentForPackage("com.mobile.legends");
        if (game != null) startActivity(game);
    }

    private void test() {
        save();
        toast("Test ediliyor…");
        new Thread(() -> {
            String msg;
            try {
                msg = "Bağlantı tamam: " + new GeminiClient(prefs).test();
            } catch (Exception e) {
                msg = "Hata: " + e.getMessage();
            }
            String m = msg;
            runOnUiThread(() -> toast(m));
        }).start();
    }

    private void share() {
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, reportView.getText().toString()), "Raporu paylaş"));
    }

    private void history() {
        File[] files = reports();
        if (files.length == 0) {
            toast("Henüz rapor yok.");
            return;
        }
        String[] names = new String[files.length];
        for (int i = 0; i < files.length; i++) names[i] = files[i].getName().replace(".txt", "");
        new AlertDialog.Builder(this)
                .setTitle("Geçmiş raporlar")
                .setItems(names, (d, i) -> reportView.setText(read(files[i])))
                .show();
    }

    /** En yeni rapor başta. */
    private File[] reports() {
        File[] f = CaptureService.reportsDir(this).listFiles();
        if (f == null) return new File[0];
        Arrays.sort(f, (a, b) -> b.getName().compareTo(a.getName()));
        return f;
    }

    private static String read(File f) {
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "Rapor okunamadı.";
        }
    }

    private void updateIntervalLabel() {
        intervalLabel.setText("Analiz aralığı: " + interval + " sn");
    }

    // ---- Arayüz yardımcıları ----

    private EditText field(LinearLayout col, String hint, String value, boolean secret) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(0xFF6B7280);
        if (secret) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        col.addView(e);
        return e;
    }

    private Button button(LinearLayout col, String label, android.view.View.OnClickListener l) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setOnClickListener(l);
        col.addView(btn);
        return btn;
    }

    private TextView text(String s, int sp, int color) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setPadding(0, px(6), 0, px(2));
        return v;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private int px(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
