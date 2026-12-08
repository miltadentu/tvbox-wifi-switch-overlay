package com.den.wifimenu;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.widget.*;

/** Полноэкранные настройки. Влево/вправо меняют значение, OK — следующее. */
public class SettingsActivity extends Activity {
    private TextView result;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Wifi.init(this);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 40);
        l.setPadding(pad, pad / 2, pad, pad / 2);
        l.addView(Ui.text(this, "WiFi Menu 0.5.1 — настройки", 24, Ui.ACCENT));
        l.addView(Ui.text(this, "◄ ► изменить значение. Изменения видны после повторного открытия меню.", 14, Ui.DIM));
        Button first = number(l, "Ширина", "width", 40, 25, 100, 5, " %");
        number(l, "Высота", "height", 90, 30, 100, 5, " %");
        number(l, "Непрозрачность", "alpha", 90, 30, 100, 5, " %");
        number(l, "Размер шрифта", "font", 16, 10, 30, 1, "");
        number(l, "Время сканирования", "scansec", 8, 8, 45, 1, " с");
        number(l, "Время замера скорости (каждое направление)", "speedsec", 8, 3, 30, 1, " с");
        toggle(l, "Глубокое сканирование (iw, находит больше сетей)", "deepscan", true);
        position(l);

        l.addView(Ui.text(this, "Журналы", 20, Ui.ACCENT));
        path(l, "Папка журнала подключений (connection_log.txt)", "connlogdir");
        path(l, "Папка отладочного журнала (wifimenu.log) и диагностики (diag.txt)", "dbglogdir");
        result = Ui.text(this, "Вызов меню:  am start -n com.den.wifimenu/.ShowActivity", 14, Ui.DIM);

        Button sync = Ui.button(this, "Скопировать журналы в эти папки сейчас", 18);
        Ui.click(sync, new Runnable() { @Override public void run() {
            work("Копирую…", new Runnable() { @Override public void run() { show(Wifi.syncLogs(SettingsActivity.this)); } });
        } });
        l.addView(sync);
        Button diag = Ui.button(this, "Сохранить диагностику (пароли скрыты)", 18);
        Ui.click(diag, new Runnable() { @Override public void run() {
            work("Собираю диагностику…", new Runnable() { @Override public void run() { show(Wifi.writeDiag(SettingsActivity.this)); } });
        } });
        l.addView(diag);
        Button check = Ui.button(this, "Проверить root", 18);
        Ui.click(check, new Runnable() { @Override public void run() {
            work("Проверяю…", new Runnable() { @Override public void run() {
                Wifi.Result r = Wifi.su("id; cmd wifi status | head -3", "root-check");
                show("код " + r.code + "\n" + r.out.trim());
            } });
        } });
        l.addView(check);
        Button open = Ui.button(this, "Открыть меню", 18);
        Ui.click(open, new Runnable() { @Override public void run() {
            stopService(new Intent(SettingsActivity.this, OverlayService.class));
            startActivity(new Intent(SettingsActivity.this, ShowActivity.class));
            finish();
        } });
        l.addView(open);
        l.addView(result);
        l.addView(Ui.text(this, "Подсказки по управлению меню", 20, Ui.ACCENT));
        l.addView(Ui.text(this, "OK на сети — подключиться.\nДолгое OK на сети — подробности о ней (текущие и исторические данные), кнопки «Новый пароль» и «Забыть сеть».\nШестерёнка — эти настройки, часы со стрелкой — история подключений.\nНазад — вернуться или закрыть меню.\nИстория подключений ведётся службой наблюдения: она стартует при загрузке бокса и записывает все переключения Wi-Fi, в том числе системные.", 14, Ui.DIM));
        ScrollView s = new ScrollView(this);
        s.setBackgroundColor(0xFF101C28);
        s.addView(l);
        setContentView(s);
        first.requestFocus();
    }

    private void work(String start, final Runnable job) {
        result.setText(start);
        new Thread(job).start();
    }

    private void show(final String text) {
        runOnUiThread(new Runnable() { @Override public void run() { result.setText(text); } });
    }

    private void path(LinearLayout l, String title, final String key) {
        l.addView(Ui.text(this, title, 14, Ui.DIM));
        EditText e = new EditText(this);
        e.setTextSize(16);
        e.setTextColor(Ui.TEXT);
        e.setSingleLine();
        e.setText(Wifi.dir(this, key));
        e.setBackground(Ui.focusBg(this));
        e.addTextChangedListener(new TextWatcher() {
            @Override public void afterTextChanged(Editable s) { Ui.prefs(SettingsActivity.this).edit().putString(key, s.toString().trim()).apply(); }
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
        });
        l.addView(e, new LinearLayout.LayoutParams(-1, -2));
    }

    private Button number(LinearLayout l, final String title, final String key, final int def, final int min, final int max, final int step, final String unit) {
        final Button b = Ui.button(this, "", 18);
        final Runnable draw = new Runnable() { @Override public void run() {
            b.setText(title + ":   ◄ " + Math.max(min, Math.min(max, Ui.prefs(SettingsActivity.this).getInt(key, def))) + unit + " ►");
        } };
        bind(b, new Step() { @Override public void by(int d) {
            int v = Math.max(min, Math.min(max, Ui.prefs(SettingsActivity.this).getInt(key, def))) + d * step;
            if (v > max) v = min;
            if (v < min) v = max;
            Ui.prefs(SettingsActivity.this).edit().putInt(key, v).apply();
            draw.run();
        } });
        draw.run();
        l.addView(b);
        return b;
    }

    private void toggle(LinearLayout l, final String title, final String key, final boolean def) {
        final Button b = Ui.button(this, "", 18);
        final Runnable draw = new Runnable() { @Override public void run() {
            b.setText(title + ":   ◄ " + (Ui.prefs(SettingsActivity.this).getBoolean(key, def) ? "вкл" : "выкл") + " ►");
        } };
        bind(b, new Step() { @Override public void by(int d) {
            Ui.prefs(SettingsActivity.this).edit().putBoolean(key, !Ui.prefs(SettingsActivity.this).getBoolean(key, def)).apply();
            draw.run();
        } });
        draw.run();
        l.addView(b);
    }

    private void position(LinearLayout l) {
        final Button b = Ui.button(this, "", 18);
        final Runnable draw = new Runnable() { @Override public void run() {
            b.setText("Положение:   ◄ " + Ui.POSITIONS[Ui.prefs(SettingsActivity.this).getInt("position", 0)] + " ►");
        } };
        bind(b, new Step() { @Override public void by(int d) {
            int n = Ui.POSITIONS.length;
            Ui.prefs(SettingsActivity.this).edit().putInt("position", (Ui.prefs(SettingsActivity.this).getInt("position", 0) + d + n) % n).apply();
            draw.run();
        } });
        draw.run();
        l.addView(b);
    }

    private interface Step { void by(int direction); }

    private void bind(Button b, final Step s) {
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { s.by(1); } });
        b.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int code, KeyEvent e) {
                if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
                if (e.getAction() == KeyEvent.ACTION_DOWN) s.by(code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                return true;
            }
        });
    }
}
