package com.den.wifimenu;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.*;

/** Полноэкранные настройки. Влево/вправо меняют значение, OK — следующее. */
public class SettingsActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Wifi.init(this);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 40);
        l.setPadding(pad, pad / 2, pad, pad / 2);
        l.addView(Ui.text(this, "WiFi Menu 0.2 — настройки меню", 24, Ui.ACCENT));
        l.addView(Ui.text(this, "◄ ► изменить значение. Изменения видны после повторного открытия меню.", 14, Ui.DIM));
        Button first = number(l, "Ширина", "width", 40, 25, 100, 5, " %");
        number(l, "Высота", "height", 90, 30, 100, 5, " %");
        number(l, "Непрозрачность", "alpha", 90, 30, 100, 5, " %");
        number(l, "Размер шрифта", "font", 16, 10, 30, 1, "");
        position(l);
        Button show = Ui.button(this, "Показать меню", 18);
        show.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            stopService(new Intent(SettingsActivity.this, OverlayService.class));
            v.postDelayed(new Runnable() { @Override public void run() { startActivity(new Intent(SettingsActivity.this, ShowActivity.class)); }}, 300);
        }});
        l.addView(show);
        Button check = Ui.button(this, "Проверить root", 18);
        TextView result = Ui.text(this, "Команда вызова:  am start -n com.den.wifimenu/.ShowActivity", 14, Ui.DIM);
        check.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { new Thread(new Runnable() { @Override public void run() {
            Wifi.Result r = Wifi.su("id; cmd wifi status | head -3", "root-check");
            String s = "код " + r.code + "\n" + r.out.trim();
            Wifi.log("root-check " + s);
            runOnUiThread(new Runnable() { @Override public void run() { result.setText(s); }});
        }}).start(); }});
        l.addView(check);
        l.addView(result);
        ScrollView s = new ScrollView(this);
        s.setBackgroundColor(0xFF101C28);
        s.addView(l);
        setContentView(s);
        first.requestFocus();
    }

    private Button number(LinearLayout l, String title, String key, int def, int min, int max, int step, String unit) {
        Button b = Ui.button(this, "", 18);
        Runnable draw = new Runnable() { @Override public void run() { b.setText(title + ":   ◄ " + Ui.prefs(SettingsActivity.this).getInt(key, def) + unit + " ►"); }};
        bind(b, new Step() { @Override public void by(int d) {
            int v = Ui.prefs(SettingsActivity.this).getInt(key, def) + d * step;
            if (v > max) v = min;
            if (v < min) v = max;
            Ui.prefs(SettingsActivity.this).edit().putInt(key, v).apply();
            draw.run();
        }});
        draw.run();
        l.addView(b);
        return b;
    }

    private void position(LinearLayout l) {
        Button b = Ui.button(this, "", 18);
        Runnable draw = new Runnable() { @Override public void run() { b.setText("Положение:   ◄ " + Ui.POSITIONS[Ui.prefs(SettingsActivity.this).getInt("position", 0)] + " ►"); }};
        bind(b, new Step() { @Override public void by(int d) {
            int n = Ui.POSITIONS.length;
            Ui.prefs(SettingsActivity.this).edit().putInt("position", (Ui.prefs(SettingsActivity.this).getInt("position", 0) + d + n) % n).apply();
            draw.run();
        }});
        draw.run();
        l.addView(b);
    }

    private interface Step { void by(int direction); }

    private void bind(Button b, Step s) {
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { s.by(1); }});
        b.setOnKeyListener(new View.OnKeyListener() { @Override public boolean onKey(View v, int code, KeyEvent e) {
            if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN) s.by(code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
            return true;
        }});
    }
}
