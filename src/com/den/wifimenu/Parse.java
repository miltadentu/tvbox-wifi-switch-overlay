package com.den.wifimenu;

import java.util.*;
import java.util.regex.*;

/** Разбор вывода системных команд. Без зависимостей от Android, проверяется на компьютере. */
public final class Parse {
    public static final class Net {
        public String ssid, security;
        public int rssi, freq;
        public boolean visible;
    }

    private static final Pattern SCAN = Pattern.compile(
            "^\\s*(?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}\\s+(\\d+)\\s+(-?\\d+)(?:\\([^)]*\\))?\\s+\\S+\\s+(.*?)\\s*((?:\\[[^\\] ]*\\])+)\\s*$");

    /** Лучшая точка на каждое имя сети, по убыванию сигнала. */
    public static List<Net> scan(String out) {
        Map<String, Net> best = new HashMap<>();
        for (String line : out.split("\n")) {
            Matcher m = SCAN.matcher(line);
            if (!m.matches() || m.group(3).isEmpty()) continue;
            Net n = new Net();
            n.freq = Integer.parseInt(m.group(1));
            n.rssi = Integer.parseInt(m.group(2));
            n.ssid = m.group(3);
            n.security = security(m.group(4));
            n.visible = true;
            Net old = best.get(n.ssid);
            if (old == null || n.rssi > old.rssi) best.put(n.ssid, n);
        }
        List<Net> list = new ArrayList<>(best.values());
        Collections.sort(list, new Comparator<Net>() { @Override public int compare(Net a, Net b) { return b.rssi - a.rssi; } });
        return list;
    }

    static String security(String flags) {
        if (flags.contains("EAP") || flags.contains("WEP")) return "unsupported";
        if (flags.contains("PSK")) return "wpa2";
        if (flags.contains("SAE")) return "wpa3";
        if (flags.contains("OWE")) return "owe";
        return "open";
    }

    public static String first(String text, String regex) {
        Matcher m = Pattern.compile(regex, Pattern.MULTILINE).matcher(text);
        return m.find() ? m.group(1) : null;
    }

    public static String connectedSsid(String status) {
        return first(status, "^Wifi is connected to \"(.*)\"\\s*$");
    }

    /** Безопасная подстановка строки в sh. */
    public static String quote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    public static String unquote(String s) {
        if (s != null && s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) return s.substring(1, s.length() - 1);
        return null;
    }
}
