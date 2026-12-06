package com.den.wifimenu;

import android.app.Service;
import android.content.*;
import android.graphics.PixelFormat;
import android.os.*;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

public class OverlayService extends Service {
    private static final int TYPE_APPLICATION_OVERLAY = 2038;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ExecutorService work;
    private WindowManager wm;
    private FrameLayout root;
    private LinearLayout main, list, prompt;
    private TextView info, state;
    private float font;
    private boolean busy, alive;
    private Map<String, String> saved = new HashMap<>();
    private String current, focusSsid;

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (root == null) show();
        else refresh();
        return START_NOT_STICKY;
    }

    private void show() {
        Wifi.init(this);
        alive = true;
        work = Executors.newSingleThreadExecutor();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        SharedPreferences p = Ui.prefs(this);
        font = p.getInt("font", 16);

        root = new FrameLayout(this) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent e) {
                int k = e.getKeyCode();
                if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                    if (e.getAction() == KeyEvent.ACTION_UP) back();
                    return true;
                }
                return super.dispatchKeyEvent(e);
            }
        };
        root.setBackground(Ui.box(this, 0xFF101C28, 0xFF2C465C));
        int pad = Ui.dp(this, 12);
        root.setPadding(pad, pad, pad, pad);

        main = column();
        state = Ui.text(this, "Загрузка…", font, Ui.ACCENT);
        info = Ui.text(this, "", font - 2, Ui.DIM);
        LinearLayout buttons = new LinearLayout(this);
        Button rescan = Ui.button(this, "Обновить", font);
        Button close = Ui.button(this, "Закрыть", font);
        rescan.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { refresh(); }});
        close.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { stopSelf(); }});
        buttons.addView(rescan, new LinearLayout.LayoutParams(0, -2, 1));
        buttons.addView(close, new LinearLayout.LayoutParams(0, -2, 1));
        list = column();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        main.addView(info);
        main.addView(state);
        main.addView(buttons);
        main.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(main);

        DisplayMetrics m = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(m);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                m.widthPixels * p.getInt("width", 40) / 100,
                m.heightPixels * p.getInt("height", 90) / 100,
                TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        lp.gravity = Ui.GRAVITY[p.getInt("position", 0)];
        lp.alpha = p.getInt("alpha", 90) / 100f;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        try {
            wm.addView(root, lp);
            Wifi.log("overlay shown " + lp.width + "x" + lp.height);
        } catch (Exception e) {
            Wifi.log("addView: " + e);
            root = null;
            stopSelf();
            return;
        }
        rescan.requestFocus();
        refresh();
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private void back() {
        if (prompt != null) closePrompt();
        else stopSelf();
    }

    private void post(Runnable r) {
        ui.post(new Runnable() { @Override public void run() { if (alive) r.run(); }});
    }

    private void refresh() {
        if (busy || !alive) return;
        busy = true;
        state.setText("Поиск сетей…");
        work.execute(new Runnable() { @Override public void run() {
            load();
            Wifi.startScan();
            SystemClock.sleep(4000);
            load();
            post(new Runnable() { @Override public void run() {
                busy = false;
                state.setText("OK — подключить, долгое OK — новый пароль");
            }});
        }});
    }

    /** Выполняется в фоновом потоке. */
    private void load() {
        String status = Wifi.status();
        String text = Wifi.info(status);
        Map<String, String> s = Wifi.saved();
        List<Parse.Net> nets = Wifi.scanResults();
        Set<String> seen = new HashSet<>();
        for (Parse.Net n : nets) seen.add(n.ssid);
        for (String key : s.keySet()) {
            String[] k = key.split("\\|", 2);
            if (seen.add(k[1])) {
                Parse.Net n = new Parse.Net();
                n.ssid = k[1];
                n.security = s.containsKey("wpa2|" + k[1]) ? "wpa2" : k[0];
                nets.add(n);
            }
        }
        post(new Runnable() { @Override public void run() {
            saved = s;
            current = Parse.connectedSsid(status);
            info.setText(text);
            fill(nets);
        }});
    }

    private void fill(List<Parse.Net> nets) {
        View focused = list.getFocusedChild();
        if (focused != null) focusSsid = (String) focused.getTag();
        list.removeAllViews();
        Button restore = null;
        for (Parse.Net n : nets) {
            String mark = n.ssid.equals(current) ? "● " : saved.containsKey(n.security + "|" + n.ssid) ? "★ " : "    ";
            String detail = n.visible ? n.rssi + " dBm · " + (n.freq > 4000 ? "5 ГГц" : "2.4 ГГц") + " · " + label(n.security) : "сохранена, сейчас не видна";
            Button b = Ui.button(this, mark + n.ssid + "\n      " + detail, font);
            b.setTag(n.ssid);
            b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { select(n, false); }});
            b.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { select(n, true); return true; }});
            list.addView(b);
            if (n.ssid.equals(focusSsid)) restore = b;
        }
        if (prompt == null && focused != null) {
            if (restore != null) restore.requestFocus();
            else if (list.getChildCount() > 0) list.getChildAt(0).requestFocus();
        }
    }

    private static String label(String security) {
        switch (security) {
            case "open": return "открытая";
            case "owe": return "OWE";
            case "wpa3": return "WPA3";
            case "wpa2": return "WPA2";
            default: return "не поддерживается";
        }
    }

    private void select(Parse.Net n, boolean newPassword) {
        if (busy) { state.setText("Подожди, идёт операция…"); return; }
        if (n.security.equals("unsupported")) { state.setText("WEP и корпоративные сети не поддерживаются"); return; }
        if (n.ssid.equals(current) && !newPassword) { state.setText("Уже подключено к " + n.ssid); return; }
        String pw = saved.get(n.security + "|" + n.ssid);
        if (n.security.startsWith("wpa") && (newPassword || pw == null || pw.isEmpty())) askPassword(n);
        else connect(n, pw);
    }

    private void askPassword(Parse.Net n) {
        focusSsid = n.ssid;
        prompt = column();
        prompt.addView(Ui.text(this, "Пароль для " + n.ssid, font + 2, Ui.TEXT));
        EditText e = new EditText(this);
        e.setTextSize(font);
        e.setTextColor(Ui.TEXT);
        e.setSingleLine();
        e.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        int visible = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
        e.setInputType(visible);
        e.setBackground(Ui.box(this, 0x33FFFFFF, Ui.ACCENT));
        TextView hint = Ui.text(this, "Минимум 8 символов", font - 2, Ui.DIM);
        Button ok = Ui.button(this, "Подключить", font);
        Button cancel = Ui.button(this, "Отмена", font);
        ok.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            String pw = e.getText().toString();
            if (pw.length() < 8) { hint.setText("Слишком короткий пароль: нужно от 8 символов"); return; }
            closePrompt();
            connect(n, pw);
        }});
        cancel.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { closePrompt(); }});
        prompt.addView(e);
        prompt.addView(hint);
        prompt.addView(ok);
        prompt.addView(cancel);
        main.setVisibility(View.GONE);
        root.addView(prompt);
        e.requestFocus();
    }

    private void closePrompt() {
        root.removeView(prompt);
        prompt = null;
        main.setVisibility(View.VISIBLE);
        View v = list.findViewWithTag(focusSsid);
        if (v != null) v.requestFocus();
    }

    private void connect(Parse.Net n, String password) {
        busy = true;
        state.setText("Подключение к " + n.ssid + "…");
        // не прерывается при закрытии меню, чтобы успеть вернуть прежнюю сеть
        work.execute(new Runnable() { @Override public void run() {
            String result = Wifi.connect(n, password);
            SystemClock.sleep(1000);
            load();
            post(new Runnable() { @Override public void run() {
                busy = false;
                state.setText(result);
            }});
        }});
    }

    @Override
    public void onDestroy() {
        alive = false;
        if (work != null) work.shutdown();
        if (root != null) wm.removeView(root);
        root = null;
        super.onDestroy();
    }
}
