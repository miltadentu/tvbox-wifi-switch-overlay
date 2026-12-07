package com.den.wifimenu;

import java.util.*;
import java.util.regex.*;

/** Разбор вывода системных команд. Без зависимостей от Android, проверяется на компьютере. */
public final class Parse {
    public static final class Net {
        public String ssid, security;
        public int rssi, freq;
        public boolean visible;
        public long last; // время последнего подключения, 0 если неизвестно
        public int width;  // ширина канала точки, МГц (0 - неизвестно)
    }

    /** Событие подключения/отключения. */
    public static final class Ev {
        public long t;
        public boolean connected;
        public String ssid;
        public int freq, speed;
    }

    // startTime=8-13 10:41:42.316, SSID="Gaspar", BSSID=a4:7c:..., durationMillis=1909, ... connectionResult=1, ... mChannelInfo=2462
    private static final Pattern SYS = Pattern.compile(
            "startTime=(\\d{1,2})-(\\d{1,2}) (\\d{1,2}):(\\d{1,2}):(\\d{1,2})\\.(\\d+), SSID=\"([^\"]*)\", BSSID=[^,]+, durationMillis=(\\d+),.*?connectionResult=(\\d+),.*?mChannelInfo=(\\d+)");

    /** Успешные подключения из "dumpsys wifi" (история системы с момента загрузки). */
    public static List<Ev> sysEvents(String out, long now) {
        List<Ev> list = new ArrayList<>();
        Matcher m = SYS.matcher(out);
        while (m.find()) {
            if (!m.group(9).equals("1")) continue;
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(now);
            c.set(c.get(Calendar.YEAR), Integer.parseInt(m.group(1)) - 1, Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)));
            c.set(Calendar.MILLISECOND, 0);
            if (c.getTimeInMillis() > now + 86400000L) c.add(Calendar.YEAR, -1);
            Ev e = new Ev();
            e.t = c.getTimeInMillis();
            e.connected = true;
            e.ssid = m.group(7);
            e.freq = Integer.parseInt(m.group(10));
            list.add(e);
        }
        return list;
    }

    public static int channel(int f) {
        if (f == 2484) return 14;
        if (f >= 2412 && f <= 2472) return (f - 2407) / 5;
        if (f >= 5000 && f <= 5900) return (f - 5000) / 5;
        return 0;
    }

    private static final Pattern SECRET = Pattern.compile(
            "(<string name=\"(?!ConfigKey)[^\"]*(?:Key|Password|Psk|Pin)[^\"]*\">)(.*?)(</string>)",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /** Скрывает пароли в содержимом WifiConfigStore.xml. */
    public static String redact(String xml) {
        return SECRET.matcher(xml).replaceAll("$1***$3");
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

    /** Ширина канала (МГц) из "iw dev wlan0 link", если драйвер её сообщает ("... MCS 7 40MHz ..."); иначе null. */
    public static String widthFromLink(String link) {
        Matcher m = Pattern.compile("tx bitrate:[^\\n]*?(\\d+)MHz").matcher(link);
        return m.find() ? m.group(1) : null;
    }

    /** Ширина канала точки доступа из кэша "iw dev wlan0 scan dump" (как в исходном проекте). */
    public static String widthFromScan(String dump, String bssid) {
        if (bssid == null) return null;
        for (String block : dump.split("(?m)^BSS ")) {
            if (!block.toLowerCase().startsWith(bssid.toLowerCase())) continue;
            String vht = first(block, "channel width:\\s*(\\d+)\\s*\\(");
            if ("1".equals(vht)) return "80";
            if ("2".equals(vht) || "3".equals(vht)) return "160";
            String off = first(block, "secondary channel offset:\\s*(.*)");
            if (off != null && !off.trim().startsWith("no")) return "40";
            return block.contains("HT operation") || block.contains("VHT operation") ? "20" : null;
        }
        return null;
    }

    private static String ofBlock(String block, String regex) {
        return first(block, regex);
    }

    /** Сети из кэша драйвера "iw dev wlan0 scan dump" (не старше maxAgeMs); лучшая точка на имя. */
    public static List<Net> iwScan(String out, long maxAgeMs) {
        Map<String, Net> best = new HashMap<>();
        for (String block : out.split("(?m)^BSS ")) {
            if (!block.matches("(?s)^[0-9a-fA-F:]{17}.*")) continue;
            String ssid = ofBlock(block, "(?m)^\\s*SSID:[ \\t]*(.*?)\\s*$");
            if (ssid == null || ssid.isEmpty() || ssid.startsWith("\\x00")) continue;
            String seen = ofBlock(block, "last seen:\\s*(\\d+)\\s*ms");
            if (seen != null && Long.parseLong(seen) > maxAgeMs) continue;
            String freq = ofBlock(block, "(?m)^\\s*freq:\\s*(\\d+)");
            String sig = ofBlock(block, "signal:\\s*(-?\\d+)");
            if (freq == null || sig == null) continue;
            Net n = new Net();
            n.ssid = ssid;
            n.freq = Integer.parseInt(freq);
            n.rssi = Integer.parseInt(sig);
            n.visible = true;
            boolean rsn = block.contains("RSN:"), wpa = block.contains("WPA:");
            if (block.contains("802.1X") || block.contains("802.1x")) n.security = "unsupported";
            else if (rsn || wpa) n.security = block.contains("PSK") || !block.contains("SAE") ? "wpa2" : "wpa3";
            else n.security = block.matches("(?s).*capability:[^\\n]*\\bPrivacy\\b.*") ? "unsupported" : "open";
            String w = widthFromScan("BSS " + block, block.substring(0, 17));
            n.width = w == null ? 0 : Integer.parseInt(w);
            Net old = best.get(ssid);
            if (old == null || n.rssi > old.rssi) best.put(ssid, n);
        }
        return new ArrayList<>(best.values());
    }
}
