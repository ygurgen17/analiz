package com.ygurgen.mlbbanaliz;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Oyunun üstünde duran, sürüklenebilir ve küçültülebilir canlı koç paneli. */
public final class OverlayPanel {
    private final WindowManager wm;
    private final WindowManager.LayoutParams lp;
    private final LinearLayout root, body;
    private final TextView status, tip, good, bad;
    private final float dp;

    @SuppressLint("ClickableViewAccessibility")
    public OverlayPanel(Context c, Runnable onStop) {
        wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        dp = c.getResources().getDisplayMetrics().density;

        root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = px(8);
        root.setPadding(pad, pad / 2, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xCC0A0F1C);
        bg.setCornerRadius(px(10));
        bg.setStroke(px(1), 0x66F2C14E);
        root.setBackground(bg);

        LinearLayout header = new LinearLayout(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label(c, "MLBB Koç", 0xFFF2C14E, 12);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        TextView min = label(c, "  –  ", Color.WHITE, 16);
        TextView stop = label(c, "  ■  ", 0xFFFF6B6B, 14);
        header.addView(title);
        header.addView(min);
        header.addView(stop);
        root.addView(header);

        body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        status = label(c, "Maç bekleniyor…", 0xFFB0B8C8, 11);
        tip = label(c, "", 0xFFFFD166, 13);
        good = label(c, "", 0xFF6EE7A8, 12);
        bad = label(c, "", 0xFFFF8A8A, 12);
        body.addView(status);
        body.addView(tip);
        body.addView(good);
        body.addView(bad);
        root.addView(body);

        min.setOnClickListener(v -> body.setVisibility(body.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        stop.setOnClickListener(v -> onStop.run());

        lp = new WindowManager.LayoutParams(px(250), -2,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = px(70);
        lp.y = px(8);

        // Başlıktan sürükleme
        header.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy;
            int ox, oy;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = e.getRawX(); sy = e.getRawY(); ox = lp.x; oy = lp.y;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        lp.x = ox + (int) (e.getRawX() - sx);
                        lp.y = oy + (int) (e.getRawY() - sy);
                        wm.updateViewLayout(root, lp);
                        return true;
                }
                return false;
            }
        });
        wm.addView(root, lp);
    }

    public void show(String st, String t, String g, String b) {
        status.setText(st);
        set(tip, t, "⚠ ");
        set(good, g, "✔ ");
        set(bad, b, "✖ ");
    }

    public void remove() {
        if (root.isAttachedToWindow()) wm.removeView(root);
    }

    private static void set(TextView v, String s, String icon) {
        v.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
        v.setText(icon + s);
    }

    private TextView label(Context c, String s, int color, int sp) {
        TextView v = new TextView(c);
        v.setText(s);
        v.setTextColor(color);
        v.setTextSize(sp);
        v.setPadding(0, px(2), 0, 0);
        return v;
    }

    private int px(int v) { return Math.round(v * dp); }
}
