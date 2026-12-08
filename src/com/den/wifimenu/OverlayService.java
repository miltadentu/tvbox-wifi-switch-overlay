package com.den.wifimenu;

import android.app.Service;
import android.content.*;
import android.content.res.ColorStateList;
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
import java.util.concurrent.atomic.AtomicBoolean;

public class OverlayService extends Service {
    private static final int TYPE_APPLICATION_OVERLAY = 2038;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ExecutorService scanExec, connExec, bgExec;
    private WindowManager wm;
    private FrameLayout root;
    private LinearLayout main, list, prompt, historyBox, historyList, detailBox, detailList, inetBox, inetList;
    private TextView speedView;
    private Button speedBtn;
    private AtomicBoolean cancelTest = new AtomicBoolean();
    private volatile boolean testing;
    private volatile int inetGen;
    private boolean inetSpeedWanted;
    private TextView info, state;
    private Button rescan, forgetBtn;
    private ProgressBar bar;
    private float font;
    private volatile boolean scanning, connecting;
    private volatile List<Parse.Ev> sysEvents;
    private volatile boolean sysLoading;
    private volatile Wifi.Live lastLive;
    private volatile Map<String, String> lastSaved;
    private volatile List<Parse.Net> lastNets;
    private long scanStart, scanTotal;
    private boolean alive, firstFill = true, haveFull, forgetArmed;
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
        startService(new Intent(this, WatchService.class));
        alive = true;
        scanExec = Executors.newSingleThreadExecutor();
        connExec = Executors.newSingleThreadExecutor();
        bgExec = Executors.newSingleThreadExecutor();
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
        Button inet = Ui.button(this, "Узнать инет", font);
        ImageButton close = Ui.icon(this, R.drawable.ic_close);
        close.setColorFilter(0xFFFF3B30);
        int side = Ui.dp(this, 48);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(side, side);
        ip.setMargins(0, 0, Ui.dp(this, 6), 0);
        header.addView(gear, ip);
        header.addView(hist, new LinearLayout.LayoutParams(side, side));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, -2, 1);
        bp.setMargins(Ui.dp(this, 6), 0, 0, 0);
        header.addView(rescan, bp);
        header.addView(inet, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(side, side);
        cp.setMargins(Ui.dp(this, 6), 0, 0, 0);
        header.addView(close, cp);
        Ui.click(gear, new Runnable() { @Override public void run() { openSettings(); } });
        Ui.click(hist, new Runnable() { @Override public void run() { openHistory(); } });
        Ui.click(rescan, new Runnable() { @Override public void run() { refresh(); } });
        Ui.click(inet, new Runnable() { @Override public void run() { openInet(); } });
        Ui.click(close, new Runnable() { @Override public void run() { stopSelf(); } });

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0x33FFFFFF));
        bar.setVisibility(View.INVISIBLE);
        state = Ui.text(this, "", font, Ui.ACCENT);
        state.setVisibility(View.GONE);
        info = Ui.text(this, "", font - 2, Ui.DIM);
        list = column();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        main.addView(header);
        main.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 3)));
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

    private void setState(String t) {
        state.setText(t == null ? "" : t);
        state.setVisibility(t == null || t.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void openSettings() {
        Intent i = new Intent(this, SettingsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        stopSelf();
    }

    private void back() {
        if (prompt != null) closePrompt();
        else if (inetBox != null) closeInet();
        else if (historyBox != null) closeHistory();
        else if (detailBox != null) closeDetail();
        else stopSelf();
    }

    private void post(final Runnable r) {
        ui.post(new Runnable() { @Override public void run() { if (alive) r.run(); } });
    }

    private void progress(final int permille) {
        post(new Runnable() { @Override public void run() { bar.setProgress(permille); } });
    }

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!alive || !scanning) return;
            long el = SystemClock.elapsedRealtime() - scanStart;
            bar.setProgress((int) Math.min(1000, el * 1000 / scanTotal));
            ui.postDelayed(this, 100);
        }
    };

    /** Поиск сетей. Не мешает подключению: пока идёт подключение, поиск пропускается. */
    private void refresh() {
        if (scanning || connecting || !alive) return;
        scanning = true;
        scanTotal = Ui.prefs(this).getInt("scansec", 4) * 1000L;
        scanStart = SystemClock.elapsedRealtime();
        bar.setProgress(0);
        bar.setVisibility(View.VISIBLE);
        ui.post(ticker); // полоска идёт сразу, независимо от скорости su
        scanExec.execute(new Runnable() { @Override public void run() {
            if (!connecting) {
                // сначала запускаем поиск, и только потом читаем данные: сканирование идёт параллельно
                Wifi.startScan();
                if (deep()) Wifi.iwTrigger();
            }
            load();
            if (!connecting) {
                while (!connecting && SystemClock.elapsedRealtime() - scanStart < scanTotal) SystemClock.sleep(150);
                if (!connecting) load();
            }
            startHistoryLoad();
            post(new Runnable() { @Override public void run() {
                scanning = false;
                ui.removeCallbacks(ticker);
                bar.setVisibility(View.INVISIBLE);
            } });
        } });
    }

    private boolean deep() {
        return Ui.prefs(this).getBoolean("deepscan", true);
    }

    /** История из dumpsys тяжёлая, поэтому читается отдельно от поиска и один раз. */
    private void startHistoryLoad() {
        if (sysEvents != null || sysLoading) return;
        sysLoading = true;
        bgExec.execute(new Runnable() { @Override public void run() {
            sysEvents = Wifi.systemEvents();
            Wifi.Live l = lastLive;
            Map<String, String> s = lastSaved;
            List<Parse.Net> n = lastNets;
            if (l != null && s != null && n != null) publish(l, s, n);
        } });
    }

    /** Выполняется в фоновом потоке. */
    private void load() {
        final String status = Wifi.status();
        final Wifi.Live fast = Wifi.liveFast(status);
        // текущая сеть известна сразу, не дожидаясь результатов поиска
        post(new Runnable() { @Override public void run() { quick(fast); } });
        final Wifi.Live live = Wifi.liveFull(status);
        final Map<String, String> s = Wifi.saved();
        final List<Parse.Net> nets = Wifi.scanAll(deep());
        // резерв: если системное событие не пришло, фиксируем текущее подключение здесь
        if (live.ssid != null && !live.ssid.equals(History.lastSsid(this))) WifiStateReceiver.recordConnected(this, live.ssid, status);
        lastLive = live;
        lastSaved = s;
        lastNets = nets;
        publish(live, s, nets);
    }

    private void quick(Wifi.Live fast) {
        if (haveFull) return;
        current = fast.ssid;
        info.setText(Wifi.headerText(fast));
        if (list.getChildCount() == 0 && fast.ssid != null) {
            Parse.Net n = new Parse.Net();
            n.ssid = fast.ssid;
            n.rssi = fast.rssi;
            n.freq = fast.freq;
            n.security = "";
            n.visible = true;
            fill(Collections.singletonList(n), new ArrayList<Parse.Net>());
        }
    }

    private void publish(final Wifi.Live live, final Map<String, String> s, List<Parse.Net> nets) {
        Map<String, Long> last = History.lastConnected(this, sysEvents);
        Set<String> seen = new HashSet<>();
        Parse.Net cur = null;
        final List<Parse.Net> vis = new ArrayList<>();
        for (Parse.Net n : nets) {
            seen.add(n.ssid);
            Long t = last.get(n.ssid);
            n.last = t == null ? 0 : t;
            if (n.ssid.equals(live.ssid)) cur = n; else vis.add(n);
        }
        if (live.ssid != null) {
            if (cur == null) {
                cur = new Parse.Net();
                cur.ssid = live.ssid;
                cur.rssi = live.rssi;
                cur.freq = live.freq;
                cur.visible = true;
                cur.security = "";
                for (String key : s.keySet()) {
                    String[] k = key.split("\\|", 2);
                    if (k[1].equals(live.ssid) && (cur.security.isEmpty() || k[0].equals("wpa2"))) cur.security = k[0];
                }
            }
            cur.last = System.currentTimeMillis();
            vis.add(0, cur); // подключённая сеть всегда первая
            seen.add(live.ssid);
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
            current = live.ssid;
            haveFull = true;
            info.setText(Wifi.headerText(live));
            fill(vis, old);
        } });
    }

    private void addNet(final Parse.Net n, boolean old) {
        boolean cur = n.ssid.equals(current);
        String mark = cur ? "✓ " : saved.containsKey(n.security + "|" + n.ssid) ? "★ " : "    ";
        String detail;
        if (!old) {
            detail = n.rssi + " dBm · Ch. " + Parse.channel(n.freq);
            int w = n.width;
            if (w <= 0 && cur && lastLive != null && lastLive.width != null) {
                try { w = Integer.parseInt(lastLive.width); } catch (Exception ignored) { }
            }
            if (w > 0) detail += " · " + w + " МГц";
        } else {
            detail = n.last > 0 ? "подключались: " + new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US).format(new Date(n.last))
                    : "сохранена, время подключения неизвестно";
        }
        Button b = Ui.button(this, mark + n.ssid + "\n      " + detail, font);
        b.setTag(n.ssid);
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { select(n); } });
        b.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { openDetail(n); return true; } });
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
        if (prompt == null && historyBox == null && detailBox == null) {
            if (focused != null) {
                if (restore != null) restore.requestFocus();
                else if (list.getChildCount() > 0) list.getChildAt(0).requestFocus();
            } else if (takeFocus && list.getChildCount() > 0) {
                firstFill = false;
                list.getChildAt(0).requestFocus();
            }
        }
    }

    private static String label(String security) {
        switch (security) {
            case "open": return "открытая";
            case "owe": return "OWE";
            case "wpa3": return "WPA3";
            case "wpa2": return "WPA2";
            case "": return "";
            default: return "не поддерживается";
        }
    }

    private boolean isSaved(String ssid) {
        for (String key : saved.keySet()) if (key.endsWith("|" + ssid)) return true;
        return false;
    }

    private void select(Parse.Net n) {
        if (connecting) { setState("Идёт подключение, подожди…"); return; }
        if (n.security.equals("unsupported")) { setState("WEP и корпоративные сети не поддерживаются"); return; }
        if (n.ssid.equals(current)) { setState("Уже подключено к " + n.ssid); return; }
        String sec = n.security.isEmpty() ? "wpa2" : n.security;
        String pw = saved.get(sec + "|" + n.ssid);
        if (sec.startsWith("wpa") && (pw == null || pw.isEmpty())) askPassword(n);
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
            if (n.security.isEmpty()) n.security = "wpa2";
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

    // ---------- подробности о сети (долгое OK) ----------

    private void openDetail(final Parse.Net n) {
        if (detailBox != null || prompt != null || historyBox != null || inetBox != null) return;
        focusSsid = n.ssid;
        forgetArmed = false;
        detailBox = column();
        detailBox.addView(Ui.text(this, n.ssid, font + 2, Ui.ACCENT));
        LinearLayout row = new LinearLayout(this);
        Button back = Ui.button(this, "Назад", font);
        forgetBtn = Ui.button(this, "Забыть сеть", font);
        Ui.click(back, new Runnable() { @Override public void run() { closeDetail(); } });
        Ui.click(forgetBtn, new Runnable() { @Override public void run() { onForget(n); } });
        row.addView(back, new LinearLayout.LayoutParams(0, -2, 1));
        if (!n.security.equals("open") && !n.security.equals("owe") && !n.security.equals("unsupported")) {
            Button pw = Ui.button(this, "Новый пароль", font);
            Ui.click(pw, new Runnable() { @Override public void run() { closeDetail(); askPassword(n); } });
            row.addView(pw, new LinearLayout.LayoutParams(0, -2, 1));
        }
        row.addView(forgetBtn, new LinearLayout.LayoutParams(0, -2, 1));
        detailBox.addView(row);
        detailList = column();
        detailList.addView(Ui.text(this, "Загрузка…", font, Ui.DIM));
        ScrollView sv = new ScrollView(this);
        sv.addView(detailList);
        detailBox.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        main.setVisibility(View.GONE);
        root.addView(detailBox);
        back.requestFocus();
        scanExec.execute(new Runnable() { @Override public void run() {
            final List<String> rows = buildDetail(n);
            post(new Runnable() { @Override public void run() { fillDetail(rows); } });
        } });
    }

    private static void row(List<String> rows, String label, String value) {
        if (value != null && !value.isEmpty()) rows.add(label + ": " + value);
    }

    /** Фоновый поток. */
    private List<String> buildDetail(Parse.Net n) {
        List<String> rows = new ArrayList<>();
        SimpleDateFormat f = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.US);
        Wifi.Live l = Wifi.liveFull(Wifi.status());
        boolean cur = n.ssid.equals(l.ssid);
        if (cur) {
            rows.add("Состояние: подключено");
            row(rows, "BSSID точки", l.bssid);
            row(rows, "MAC устройства", l.mac);
            row(rows, "Сигнал", l.rssi != 0 ? l.rssi + " dBm" : null);
            row(rows, "Частота / канал", l.freq > 0 ? l.freq + " МГц · канал " + Parse.channel(l.freq) : null);
            row(rows, "Ширина канала", l.width != null ? l.width + " МГц" : null);
            row(rows, "Скорость (текущая / максимум)", l.txSpeed > 0 ? Wifi.speedText(l) : null);
            row(rows, "IP / маска", l.ip == null ? null : l.ip + (l.prefix != null ? "/" + l.prefix : ""));
            row(rows, "Шлюз", l.gw);
            row(rows, "DNS", l.dns);
        } else {
            rows.add("Состояние: " + (n.visible ? "доступна" : "вне зоны видимости"));
            if (n.visible) {
                row(rows, "Сигнал", n.rssi + " dBm");
                row(rows, "Частота / канал", n.freq + " МГц · канал " + Parse.channel(n.freq));
                if (n.width > 0) row(rows, "Ширина канала", n.width + " МГц");
            }
        }
        row(rows, "Защита", label(n.security));
        rows.add("Сохранена в системе: " + (isSaved(n.ssid) ? "да" : "нет"));
        if (sysEvents == null) sysEvents = Wifi.systemEvents();
        List<Parse.Ev> mine = new ArrayList<>();
        for (Parse.Ev e : History.merged(this, sysEvents)) if (e.ssid.equals(n.ssid)) mine.add(e);
        rows.add("— История —");
        if (mine.isEmpty()) {
            rows.add("Записей пока нет");
        } else {
            int connects = 0;
            Parse.Ev lastC = null, lastD = null;
            for (Parse.Ev e : mine) {
                if (e.connected) { connects++; if (lastC == null) lastC = e; }
                else if (lastD == null) lastD = e;
            }
            if (lastC != null) rows.add("Последнее подключение: " + f.format(new Date(lastC.t)));
            if (lastD != null) rows.add("Последнее отключение: " + f.format(new Date(lastD.t)));
            rows.add("Подключений в истории: " + connects);
            int shown = 0;
            for (Parse.Ev e : mine) {
                if (shown++ >= 12) break;
                String t = (e.connected ? "▲ " : "▼ ") + f.format(new Date(e.t));
                if (e.connected && e.freq > 0) t += " · канал " + Parse.channel(e.freq) + (e.speed > 0 ? " · " + e.speed + " Мбит/с" : "");
                rows.add(t);
            }
        }
        return rows;
    }

    private void fillDetail(List<String> rows) {
        if (detailList == null) return;
        detailList.removeAllViews();
        for (String r : rows) {
            int color = r.startsWith("▲") ? 0xFF81C784 : r.startsWith("▼") ? 0xFFE57373 : r.startsWith("—") ? Ui.ACCENT : Ui.TEXT;
            TextView tv = Ui.text(this, r, font - 1, color);
            tv.setFocusable(true);
            tv.setBackground(Ui.focusBg(this));
            detailList.addView(tv);
        }
    }

    private void closeDetail() {
        if (detailBox == null) return;
        root.removeView(detailBox);
        detailBox = null;
        detailList = null;
        main.setVisibility(View.VISIBLE);
        View v = focusSsid == null ? null : list.findViewWithTag(focusSsid);
        if (v != null) v.requestFocus(); else rescan.requestFocus();
    }

    private void onForget(final Parse.Net n) {
        if (connecting) return;
        if (!isSaved(n.ssid)) { forgetBtn.setText("Сеть не сохранена"); return; }
        if (!forgetArmed) {
            forgetArmed = true;
            forgetBtn.setText("Нажми ещё раз: забыть");
            return;
        }
        closeDetail();
        connecting = true;
        setState("Забываю сеть " + n.ssid + "…");
        connExec.execute(new Runnable() { @Override public void run() {
            final boolean ok = Wifi.forget(n.ssid);
            SystemClock.sleep(500);
            load();
            post(new Runnable() { @Override public void run() {
                connecting = false;
                setState(ok ? "Сеть забыта: " + n.ssid : "Не удалось забыть: " + n.ssid);
            } });
        } });
    }

    // ---------- интернет: IP, страна, скорость ----------

    private void openInet() {
        if (inetBox != null || prompt != null || detailBox != null || historyBox != null) return;
        inetBox = column();
        inetBox.addView(Ui.text(this, "Интернет", font + 2, Ui.ACCENT));
        LinearLayout row = new LinearLayout(this);
        Button back = Ui.button(this, "Вернуться", font);
        Button again = Ui.button(this, "Повторить", font);
        speedBtn = Ui.button(this, "Измерить скорость", font);
        Ui.click(back, new Runnable() { @Override public void run() { closeInet(); } });
        Ui.click(again, new Runnable() { @Override public void run() { inetLoad(inetSpeedWanted); } });
        Ui.click(speedBtn, new Runnable() { @Override public void run() { inetLoad(true); } });
        row.addView(back, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(again, new LinearLayout.LayoutParams(0, -2, 1));
        inetBox.addView(row);
        inetBox.addView(speedBtn);
        inetList = column();
        ScrollView sv = new ScrollView(this);
        sv.addView(inetList);
        inetBox.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        main.setVisibility(View.GONE);
        root.addView(inetBox);
        speedBtn.requestFocus();
        inetSpeedWanted = false;
        inetLoad(false);
    }

    private void inetLine(List<TextView> out, String t, int color) {
        TextView tv = Ui.text(this, t, font - 1, color);
        tv.setFocusable(true);
        tv.setBackground(Ui.focusBg(this));
        out.add(tv);
    }

    private void inetShow(final List<TextView> views) {
        if (inetList == null) return;
        inetList.removeAllViews();
        for (TextView v : views) inetList.addView(v);
    }

    /** Собирает данные о подключении, внешнем IP и (по запросу) замеряет скорость. */
    private void inetLoad(final boolean speed) {
        if (testing) return;
        final int gen = ++inetGen;
        inetSpeedWanted = speed;
        cancelTest = new AtomicBoolean();
        final AtomicBoolean cancel = cancelTest;
        testing = true;
        speedBtn.setEnabled(false);
        inetList.removeAllViews();
        inetList.addView(Ui.text(this, "Собираю данные…", font, Ui.DIM));
        final int secs = Ui.prefs(this).getInt("speedsec", 8);
        scanExec.execute(new Runnable() { @Override public void run() {
            final Wifi.Live l = Wifi.liveFull(Wifi.status());
            final Inet.Geo g = Inet.lookupGeo();
            final List<String> conn = new ArrayList<>();
            if (l.ssid == null) conn.add("Wi-Fi: не подключено");
            else {
                row(conn, "Сеть", l.ssid);
                row(conn, "Сигнал", l.rssi != 0 ? l.rssi + " dBm" : null);
                row(conn, "Канал / ширина", (l.freq > 0 ? "Ch. " + Parse.channel(l.freq) + " (" + l.freq + " МГц)" : "") + (l.width != null ? " · " + l.width + " МГц" : ""));
                row(conn, "Скорость соединения", l.txSpeed > 0 ? Wifi.speedText(l) : null);
                row(conn, "BSSID", l.bssid);
                row(conn, "MAC устройства", l.mac);
                row(conn, "IP / маска", l.ip == null ? null : l.ip + (l.prefix != null ? "/" + l.prefix : ""));
                row(conn, "Шлюз", l.gw);
                row(conn, "DNS", l.dns);
            }
            final List<String> net = new ArrayList<>();
            String flag = "";
            if (g == null) net.add("Внешний IP: не удалось определить (нет интернета?)");
            else {
                flag = g.flag();
                row(net, "Внешний IP", g.ip);
                String place = g.country == null ? "" : g.country;
                if (g.city != null && !g.city.isEmpty()) place += (place.isEmpty() ? "" : ", ") + g.city;
                else if (g.region != null && !g.region.isEmpty()) place += (place.isEmpty() ? "" : ", ") + g.region;
                row(net, "Где", (flag.isEmpty() ? "" : flag + " ") + place);
                row(net, "Провайдер", g.isp);
            }
            final List<TextView> views = new ArrayList<>();
            post(new Runnable() { @Override public void run() {
                if (gen != inetGen) return;
                List<TextView> v = new ArrayList<>();
                inetLine(v, "— Подключение —", Ui.ACCENT);
                for (String c : conn) inetLine(v, c, Ui.TEXT);
                inetLine(v, "— Внешняя сеть —", Ui.ACCENT);
                for (String c : net) inetLine(v, c, Ui.TEXT);
                if (speed) {
                    inetLine(v, "— Скорость (LibreSpeed) —", Ui.ACCENT);
                    speedView = Ui.text(OverlayService.this, "Подготовка…", font, Ui.TEXT);
                    speedView.setFocusable(true);
                    speedView.setBackground(Ui.focusBg(OverlayService.this));
                    v.add(speedView);
                } else speedView = null;
                inetShow(v);
                if (!speed) { testing = false; speedBtn.setEnabled(true); }
            } });
            if (!speed) return;
            final Inet.Result r = Inet.measure(new Inet.Listener() {
                @Override public void status(final String t) {
                    post(new Runnable() { @Override public void run() { if (gen == inetGen && speedView != null) speedView.setText(t); } });
                }
                @Override public void progress(final String phase, final double mbps) {
                    post(new Runnable() { @Override public void run() {
                        if (gen == inetGen && speedView != null) speedView.setText(phase + ": " + String.format(Locale.US, "%.1f", mbps) + " Мбит/с…");
                    } });
                }
            }, secs, cancel);
            Wifi.log("speedtest: server=" + r.server + " dl=" + r.dl + " ul=" + r.ul + " ping=" + r.ping + " err=" + r.error);
            post(new Runnable() { @Override public void run() {
                testing = false;
                if (speedBtn != null) speedBtn.setEnabled(true);
                if (gen != inetGen || speedView == null) return;
                if (r.cancelled) { speedView.setText("Замер прерван"); return; }
                if (r.error != null) { speedView.setText(r.error); return; }
                StringBuilder sb = new StringBuilder();
                sb.append("↓ Входящая: ").append(String.format(Locale.US, "%.1f", r.dl)).append(" Мбит/с\n");
                sb.append("↑ Исходящая: ").append(String.format(Locale.US, "%.1f", r.ul)).append(" Мбит/с");
                if (r.ping >= 0) sb.append("\nЗадержка: ").append(Math.round(r.ping)).append(" мс, дрожание ").append(Math.round(r.jitter)).append(" мс");
                sb.append("\nСервер: ").append(r.server);
                speedView.setText(sb.toString());
            } });
        } });
    }

    private void closeInet() {
        if (inetBox == null) return;
        inetGen++;
        cancelTest.set(true);
        root.removeView(inetBox);
        inetBox = null;
        inetList = null;
        speedView = null;
        speedBtn = null;
        main.setVisibility(View.VISIBLE);
        rescan.requestFocus();
    }

    // ---------- история ----------

    private void openHistory() {
        if (historyBox != null || prompt != null || detailBox != null || inetBox != null) return;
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
            historyList.addView(Ui.text(this, "Пока нет записей. История копится службой наблюдения.", font, Ui.DIM));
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
        setState("Подключение к " + n.ssid + "…");
        final Context app = getApplicationContext();
        // не прерывается при закрытии меню, чтобы успеть вернуть прежнюю сеть
        connExec.execute(new Runnable() { @Override public void run() {
            final String result = Wifi.connect(n, password);
            SystemClock.sleep(500);
            Wifi.syncLogs(app);
            load();
            post(new Runnable() { @Override public void run() {
                connecting = false;
                setState(result);
            } });
        } });
    }

    @Override
    public void onDestroy() {
        alive = false;
        cancelTest.set(true);
        if (scanExec != null) scanExec.shutdown();
        if (connExec != null) connExec.shutdown();
        if (bgExec != null) bgExec.shutdown();
        ui.removeCallbacks(ticker);
        if (root != null) wm.removeView(root);
        root = null;
        super.onDestroy();
    }
}
