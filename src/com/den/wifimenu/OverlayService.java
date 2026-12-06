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
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

public class OverlayService extends Service {
    private static final int TYPE_APPLICATION_OVERLAY = 2038;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ExecutorService scanExec, connExec;
    private WindowManager wm;
    private FrameLayout root;
    private LinearLayout main, list, prompt, historyBox, historyList;
    private TextView info, state;
    private Button rescan;
    private float font;
    private volatile boolean scanning, connecting;
    private volatile List<Parse.Ev> sysEvents;
    private boolean alive, firstFill = true;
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
        scanExec = Executors.newSingleThreadExecutor();
        connExec = Executors.newSingleThreadExecutor();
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
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton gear = Ui.icon(this, R.drawable.ic_settings);
        ImageButton hist = Ui.icon(this, R.drawable.ic_history);
        rescan = Ui.button(this, "Обновить", font);
        Button close = Ui.button(this, "Закрыть", font);
        int side = Ui.dp(this, 48);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(side, side);
        ip.setMargins(0, 0, Ui.dp(this, 6), 0);
        header.addView(gear, ip);
        header.addView(hist, new LinearLayout.LayoutParams(side, side));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, -2, 1);
        bp.setMargins(Ui.dp(this, 6), 0, 0, 0);
        header.addView(rescan, bp);
        header.addView(close, new LinearLayout.LayoutParams(0, -2, 1));
        Ui.click(gear, new Runnable() { @Override public void run() { openSettings(); } });
        Ui.click(hist, new Runnable() { @Override public void run() { openHistory(); } });
        Ui.click(rescan, new Runnable() { @Override public void run() { refresh(); } });
        Ui.click(close, new Runnable() { @Override public void run() { stopSelf(); } });

        state = Ui.text(this, "Загрузка…", font, Ui.ACCENT);
        info = Ui.text(this, "", font - 2, Ui.DIM);
        list = column();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        main.addView(header);
        main.addView(info);
        main.addView(state);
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

    private void openSettings() {
        Intent i = new Intent(this, SettingsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        stopSelf();
    }

    private void back() {
        if (prompt != null) closePrompt();
        else if (historyBox != null) closeHistory();
        else stopSelf();
    }

    private void post(final Runnable r) {
        ui.post(new Runnable() { @Override public void run() { if (alive) r.run(); } });
    }

    /** Поиск сетей. Не мешает подключению: пока идёт подключение, поиск пропускается. */
    private void refresh() {
        if (scanning || connecting || !alive) return;
        scanning = true;
        state.setText("Поиск сетей…");
        scanExec.execute(new Runnable() { @Override public void run() {
            load();
            if (!connecting) {
                Wifi.startScan();
                for (int i = 0; i < 8 && !connecting; i++) SystemClock.sleep(500);
                if (!connecting) load();
            }
            post(new Runnable() { @Override public void run() {
                scanning = false;
                if (!connecting) state.setText("OK — подключить, долгое OK — новый пароль");
            } });
        } });
    }

    /** Выполняется в фоновом потоке. */
    private void load() {
        final String status = Wifi.status();
        final String text = Wifi.info(status);
        final Map<String, String> s = Wifi.saved();
        final List<Parse.Net> nets = Wifi.scanResults();
        if (sysEvents == null) sysEvents = Wifi.systemEvents();
        // резерв: если приёмник системных событий не сработал, фиксируем текущее подключение здесь
        String now = Parse.connectedSsid(status);
        if (now != null && !now.equals(History.lastSsid(this))) {
            History.setLastSsid(this, now);
            String f = Parse.first(status, "Frequency: (\\d+)"), sp = Parse.first(status, "Link speed: (\\d+)");
            History.add(this, true, now, f == null ? 0 : Integer.parseInt(f), sp == null ? 0 : Integer.parseInt(sp));
        }
        Map<String, Long> last = History.lastConnected(this, sysEvents);
        Set<String> seen = new HashSet<>();
        for (Parse.Net n : nets) {
            seen.add(n.ssid);
            Long t = last.get(n.ssid);
            n.last = t == null ? 0 : t;
        }
        final List<Parse.Net> old = new ArrayList<>();
        for (String key : s.keySet()) {
            String[] k = key.split("\\|", 2);
            if (seen.add(k[1])) {
                Parse.Net n = new Parse.Net();
                n.ssid = k[1];
                n.security = s.containsKey("wpa2|" + k[1]) ? "wpa2" : k[0];
                Long t = last.get(n.ssid);
                n.last = t == null ? 0 : t;
                old.add(n);
            }
        }
        Collections.sort(old, new Comparator<Parse.Net>() {
            @Override public int compare(Parse.Net a, Parse.Net b) {
                if (a.last != b.last) return a.last < b.last ? 1 : -1;
                return a.ssid.compareToIgnoreCase(b.ssid);
            }
        });
        post(new Runnable() { @Override public void run() {
            saved = s;
            current = Parse.connectedSsid(status);
            info.setText(text);
            fill(nets, old);
        } });
    }

    private void addNet(final Parse.Net n, boolean old) {
        String mark = n.ssid.equals(current) ? "● " : saved.containsKey(n.security + "|" + n.ssid) ? "★ " : "    ";
        String detail;
        if (!old) {
            detail = n.rssi + " dBm · " + (n.freq > 4000 ? "5 ГГц" : "2.4 ГГц") + " · " + label(n.security);
        } else {
            detail = n.last > 0 ? "подключались: " + new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US).format(new Date(n.last))
                    : "сохранена, время подключения неизвестно";
        }
        Button b = Ui.button(this, mark + n.ssid + "\n      " + detail, font);
        b.setTag(n.ssid);
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { select(n, false); } });
        b.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { select(n, true); return true; } });
        list.addView(b);
    }

    private void fill(List<Parse.Net> nets, List<Parse.Net> old) {
        View focused = list.getFocusedChild();
        if (focused != null) focusSsid = (String) focused.getTag();
        boolean takeFocus = firstFill && root.findFocus() == rescan;
        list.removeAllViews();
        for (Parse.Net n : nets) addNet(n, false);
        if (!old.isEmpty()) {
            TextView h = Ui.text(this, "Сохранённые сети вне зоны видимости (последние подключения сверху)", font - 3, Ui.ACCENT);
            h.setPadding(Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 4));
            list.addView(h);
            for (Parse.Net n : old) addNet(n, true);
        }
        View restore = focusSsid == null ? null : list.findViewWithTag(focusSsid);
        if (prompt == null && historyBox == null) {
            if (focused != null) {
                if (restore != null) restore.requestFocus();
                else if (list.getChildCount() > 0) list.getChildAt(0).requestFocus();
            } else if (takeFocus && list.getChildCount() > 0) {
                firstFill = false;
                View cur = list.findViewWithTag(current);
                (cur != null ? cur : list.getChildAt(0)).requestFocus();
            }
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
        if (connecting) { state.setText("Идёт подключение, подожди…"); return; }
        if (n.security.equals("unsupported")) { state.setText("WEP и корпоративные сети не поддерживаются"); return; }
        if (n.ssid.equals(current) && !newPassword) { state.setText("Уже подключено к " + n.ssid); return; }
        String pw = saved.get(n.security + "|" + n.ssid);
        if (n.security.startsWith("wpa") && (newPassword || pw == null || pw.isEmpty())) askPassword(n);
        else connect(n, pw);
    }

    private void askPassword(final Parse.Net n) {
        focusSsid = n.ssid;
        prompt = column();
        prompt.addView(Ui.text(this, "Пароль для " + n.ssid, font + 2, Ui.TEXT));
        final EditText e = new EditText(this);
        e.setTextSize(font);
        e.setTextColor(Ui.TEXT);
        e.setSingleLine();
        e.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        e.setBackground(Ui.box(this, 0x33FFFFFF, Ui.ACCENT));
        final TextView hint = Ui.text(this, "Минимум 8 символов", font - 2, Ui.DIM);
        Button ok = Ui.button(this, "Подключить", font);
        Button cancel = Ui.button(this, "Отмена", font);
        Ui.click(ok, new Runnable() { @Override public void run() {
            String pw = e.getText().toString();
            if (pw.length() < 8) { hint.setText("Слишком короткий пароль: нужно от 8 символов"); return; }
            closePrompt();
            connect(n, pw);
        } });
        Ui.click(cancel, new Runnable() { @Override public void run() { closePrompt(); } });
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

    private void openHistory() {
        if (historyBox != null || prompt != null) return;
        historyBox = column();
        historyBox.addView(Ui.text(this, "История подключений", font + 2, Ui.ACCENT));
        Button back = Ui.button(this, "Назад", font);
        Ui.click(back, new Runnable() { @Override public void run() { closeHistory(); } });
        historyBox.addView(back);
        historyList = column();
        ScrollView sv = new ScrollView(this);
        sv.addView(historyList);
        historyBox.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        historyList.addView(Ui.text(this, "Загрузка…", font, Ui.DIM));
        main.setVisibility(View.GONE);
        root.addView(historyBox);
        back.requestFocus();
        scanExec.execute(new Runnable() { @Override public void run() {
            if (sysEvents == null) sysEvents = Wifi.systemEvents();
            final List<Parse.Ev> evs = History.merged(OverlayService.this, sysEvents);
            post(new Runnable() { @Override public void run() { fillHistory(evs); } });
        } });
    }

    private void fillHistory(List<Parse.Ev> evs) {
        if (historyList == null) return;
        historyList.removeAllViews();
        if (evs.isEmpty()) {
            historyList.addView(Ui.text(this, "Пока нет записей. История копится с момента первого запуска.", font, Ui.DIM));
            return;
        }
        SimpleDateFormat f = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.US);
        int shown = 0;
        for (Parse.Ev e : evs) {
            if (shown++ >= 300) break;
            String t = (e.connected ? "▲ " : "▼ ") + f.format(new Date(e.t)) + "  " + e.ssid;
            if (e.connected && e.freq > 0) t += "\n    канал " + Parse.channel(e.freq) + " · " + e.freq + " МГц" + (e.speed > 0 ? " · " + e.speed + " Мбит/с" : "");
            TextView tv = Ui.text(this, t, font - 2, e.connected ? 0xFF81C784 : 0xFFE57373);
            tv.setFocusable(true);
            tv.setBackground(Ui.focusBg(this));
            historyList.addView(tv);
        }
    }

    private void closeHistory() {
        if (historyBox == null) return;
        root.removeView(historyBox);
        historyBox = null;
        historyList = null;
        main.setVisibility(View.VISIBLE);
        rescan.requestFocus();
    }

    private void connect(final Parse.Net n, final String password) {
        connecting = true;
        state.setText("Подключение к " + n.ssid + "…");
        final Context app = getApplicationContext();
        // не прерывается при закрытии меню, чтобы успеть вернуть прежнюю сеть
        connExec.execute(new Runnable() { @Override public void run() {
            final String result = Wifi.connect(n, password);
            SystemClock.sleep(500);
            Wifi.syncLogs(app);
            load();
            post(new Runnable() { @Override public void run() {
                connecting = false;
                state.setText(result);
            } });
        } });
    }

    @Override
    public void onDestroy() {
        alive = false;
        if (scanExec != null) scanExec.shutdown();
        if (connExec != null) connExec.shutdown();
        if (root != null) wm.removeView(root);
        root = null;
        super.onDestroy();
    }
}
