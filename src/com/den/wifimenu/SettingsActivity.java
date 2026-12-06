package com.den.wifimenu;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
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
        l.addView(Ui.text(this, "WiFi Menu 0.1 — настройки меню", 24, Ui.ACCENT));
        l.addView(Ui.text(this, "◄ ► изменить значение. Изменения видны после повторного открытия меню.", 14, Ui.DIM));
        Button first = number(l, "Ширина", "width", 40, 25, 100, 5, " %");
        number(l, "Высота", "height", 90, 30, 100, 5, " %");
        number(l, "Непрозрачность", "alpha", 90, 30, 100, 5, " %");
        number(l, "Размер шрифта", "font", 16, 10, 30, 1, "");
        position(l);
        Button show = Ui.button(this, "Показать меню", 18);
        show.setOnClickListener(v -> {
            stopService(new Intent(this, OverlayService.class));
            v.postDelayed(() -> startActivity(new Intent(this, ShowActivity.class)), 300);
        });
        l.addView(show);
        Button check = Ui.button(this, "Проверить root", 18);
        TextView result = Ui.text(this, "Команда вызова:  am start -n com.den.wifimenu/.ShowActivity", 14, Ui.DIM);
        check.setOnClickListener(v -> new Thread(() -> {
            Wifi.Result r = Wifi.su("id; cmd wifi status | head -3", "root-check");
            String s = "код " + r.code + "\n" + r.out.trim();
            Wifi.log("root-check " + s);
            runOnUiThread(() -> result.setText(s));
        }).start());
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
        Runnable draw = () -> b.setText(title + ":   ◄ " + Ui.prefs(this).getInt(key, def) + unit + " ►");
        bind(b, d -> {
            int v = Ui.prefs(this).getInt(key, def) + d * step;
            if (v > max) v = min;
            if (v < min) v = max;
            Ui.prefs(this).edit().putInt(key, v).apply();
            draw.run();
        });
        draw.run();
        l.addView(b);
        return b;
    }

    private void position(LinearLayout l) {
        Button b = Ui.button(this, "", 18);
        Runnable draw = () -> b.setText("Положение:   ◄ " + Ui.POSITIONS[Ui.prefs(this).getInt("position", 0)] + " ►");
        bind(b, d -> {
            int n = Ui.POSITIONS.length;
            Ui.prefs(this).edit().putInt("position", (Ui.prefs(this).getInt("position", 0) + d + n) % n).apply();
            draw.run();
        });
        draw.run();
        l.addView(b);
    }

    private interface Step { void by(int direction); }

    private void bind(Button b, Step s) {
        b.setOnClickListener(v -> s.by(1));
        b.setOnKeyListener((v, code, e) -> {
            if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN) s.by(code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
            return true;
        });
    }
}
