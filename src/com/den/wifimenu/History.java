package com.den.wifimenu;

import android.content.Context;
import java.io.*;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.*;

/** История подключений: свой журнал (от приёмника системных событий) плюс события из "dumpsys wifi". */
final class History {
    private static File file(Context c) {
        return new File(c.getFilesDir(), "history.txt");
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (UnsupportedEncodingException e) { return ""; }
    }

    private static String dec(String s) {
        try { return URLDecoder.decode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    static synchronized List<Parse.Ev> read(Context c) {
        List<Parse.Ev> list = new ArrayList<>();
        File f = file(c);
        if (!f.exists()) return list;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\\|");
                if (p.length < 5) continue;
                Parse.Ev e = new Parse.Ev();
                e.t = Long.parseLong(p[0]);
                e.connected = p[1].equals("C");
                e.ssid = dec(p[2]);
                e.freq = Integer.parseInt(p[3]);
                e.speed = Integer.parseInt(p[4]);
                list.add(e);
            }
        } catch (Exception ignored) { }
        return list;
    }

    /** false, если такое же событие уже последнее (система шлёт отключения по нескольку раз). */
    static synchronized boolean add(Context c, boolean connected, String ssid, int freq, int speed) {
        List<Parse.Ev> all = read(c);
        if (!all.isEmpty()) {
            Parse.Ev last = all.get(all.size() - 1);
            if (last.connected == connected && last.ssid.equals(ssid)) return false;
        }
        long now = System.currentTimeMillis();
        try (FileWriter w = new FileWriter(file(c), true)) {
            w.write(now + "|" + (connected ? "C" : "D") + "|" + enc(ssid) + "|" + freq + "|" + speed + "\n");
        } catch (IOException e) {
            return false;
        }
        if (all.size() > 600) {
            try (FileWriter w = new FileWriter(file(c), false)) {
                for (Parse.Ev e : all.subList(all.size() - 400, all.size()))
                    w.write(e.t + "|" + (e.connected ? "C" : "D") + "|" + enc(e.ssid) + "|" + e.freq + "|" + e.speed + "\n");
            } catch (IOException ignored) { }
        }
        // читаемый журнал: YYYY.MM.DD HH:mm:ss - SSID - ...
        try (FileWriter w = new FileWriter(new File(c.getFilesDir(), "connection_log.txt"), true)) {
            String time = new SimpleDateFormat("yyyy.MM.dd HH:mm:ss", Locale.US).format(new Date(now));
            w.write(time + " - " + ssid + " - " + (connected
                    ? (freq > 0 ? freq + " МГц, канал " + Parse.channel(freq) : "") + (speed > 0 ? ", " + speed + " Мбит/с" : "")
                    : "отключено") + "\n");
        } catch (IOException ignored) { }
        return true;
    }

    static String lastSsid(Context c) {
        return Ui.prefs(c).getString("hist_last_ssid", null);
    }

    static void setLastSsid(Context c, String ssid) {
        Ui.prefs(c).edit().putString("hist_last_ssid", ssid).apply();
    }

    /** Свои события плюс системные (системные добавляются, если рядом нет своего такого же). */
    static List<Parse.Ev> merged(Context c, List<Parse.Ev> sys) {
        List<Parse.Ev> all = read(c);
        if (sys != null) {
            for (Parse.Ev s : sys) {
                boolean dup = false;
                for (Parse.Ev o : all) {
                    if (o.connected && o.ssid.equals(s.ssid) && Math.abs(o.t - s.t) < 10000) { dup = true; break; }
                }
                if (!dup) all.add(s);
            }
        }
        Collections.sort(all, new Comparator<Parse.Ev>() {
            @Override public int compare(Parse.Ev a, Parse.Ev b) { return a.t < b.t ? 1 : a.t > b.t ? -1 : 0; }
        });
        return all;
    }

    /** Время последнего подключения по имени сети. */
    static Map<String, Long> lastConnected(Context c, List<Parse.Ev> sys) {
        Map<String, Long> m = new HashMap<>();
        for (Parse.Ev e : merged(c, sys)) {
            if (e.connected && !m.containsKey(e.ssid)) m.put(e.ssid, e.t);
        }
        return m;
    }
}
