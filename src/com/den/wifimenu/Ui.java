package com.den.wifimenu;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.*;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

final class Ui {
    static final int TEXT = 0xFFF2F6FA, DIM = 0xFF9FB3C4, ACCENT = 0xFF6FE0C0;

    static final String[] POSITIONS = {"справа", "слева", "по центру", "справа сверху", "справа снизу", "слева сверху", "слева снизу", "сверху", "снизу"};
    static final int[] GRAVITY = {Gravity.RIGHT | Gravity.CENTER_VERTICAL, Gravity.LEFT | Gravity.CENTER_VERTICAL, Gravity.CENTER,
            Gravity.RIGHT | Gravity.TOP, Gravity.RIGHT | Gravity.BOTTOM, Gravity.LEFT | Gravity.TOP, Gravity.LEFT | Gravity.BOTTOM,
            Gravity.CENTER_HORIZONTAL | Gravity.TOP, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM};

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable box(Context c, int color, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, 8));
        if (stroke != Color.TRANSPARENT) d.setStroke(dp(c, 3), stroke);
        return d;
    }

    static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setPadding(dp(c, 8), dp(c, 4), dp(c, 8), dp(c, 4));
        return t;
    }

    static Button button(Context c, String s, float sp) {
        Button b = new Button(c);
        b.setText(s);
        b.setTextSize(sp);
        b.setTextColor(TEXT);
        b.setAllCaps(false);
        b.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        b.setStateListAnimator(null);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, box(c, 0xFF1F5C73, ACCENT));
        bg.addState(new int[]{}, box(c, 0x22FFFFFF, Color.TRANSPARENT));
        b.setBackground(bg);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, dp(c, 3), 0, dp(c, 3));
        b.setLayoutParams(p);
        return b;
    }

    static void click(View v, final Runnable r) {
        v.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) { r.run(); } });
    }

    /** Кнопка-значок с рамкой фокуса для пульта. */
    static ImageButton icon(Context c, int res) {
        ImageButton b = new ImageButton(c);
        b.setImageResource(res);
        b.setColorFilter(TEXT);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setPadding(dp(c, 8), dp(c, 8), dp(c, 8), dp(c, 8));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, box(c, 0xFF1F5C73, ACCENT));
        bg.addState(new int[]{}, box(c, 0x22FFFFFF, Color.TRANSPARENT));
        b.setBackground(bg);
        return b;
    }

    static StateListDrawable focusBg(Context c) {
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, box(c, 0xFF1F5C73, ACCENT));
        bg.addState(new int[]{}, box(c, 0x00000000, Color.TRANSPARENT));
        return bg;
    }
}
