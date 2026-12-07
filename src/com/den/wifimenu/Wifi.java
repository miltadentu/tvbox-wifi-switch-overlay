package com.den.wifimenu;

import android.content.Context;
import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Все действия с Wi-Fi через "su 0 sh -c <команда>". */
final class Wifi {
    static final String STORE = "/data/misc/apexdata/com.android.wifi/WifiConfigStore.xml";
    static final String DEFAULT_DIR = "/storage/emulated/0/Documents";
    private static File logFile;

    static void init(Context c) {
        File dir = c.getExternalFilesDir(null);
        if (dir != null) logFile = new File(dir, "wifimenu.log");
    }

    /** key: "connlogdir" (журнал подключений) или "dbglogdir" (отладочный журнал и диагностика). */
    static String dir(Context c, String key) {
        String d = Ui.prefs(c).getString(key, DEFAULT_DIR);
        return d == null || d.trim().isEmpty() ? DEFAULT_DIR : d.trim();
    }

    /** Копирует журналы в папки из настроек (прямая запись туда из приложения невозможна, поэтому через root). */
    static String syncLogs(Context c) {
        String cd = dir(c, "connlogdir"), dd = dir(c, "dbglogdir");
        StringBuilder cmd = new StringBuilder("mkdir -p " + Parse.quote(cd) + " " + Parse.quote(dd));
        File conn = new File(c.getFilesDir(), "connection_log.txt");
        File diag = new File(c.getFilesDir(), "diag.txt");
        if (conn.exists()) cmd.append("; cp ").append(Parse.quote(conn.getPath())).append(' ').append(Parse.quote(cd + "/connection_log.txt"))
                .append("; chmod 666 ").append(Parse.quote(cd + "/connection_log.txt"));
        if (logFile != null && logFile.exists()) cmd.append("; cp ").append(Parse.quote(logFile.getPath())).append(' ').append(Parse.quote(dd + "/wifimenu.log"))
                .append("; chmod 666 ").append(Parse.quote(dd + "/wifimenu.log"));
        if (diag.exists()) cmd.append("; cp ").append(Parse.quote(diag.getPath())).append(' ').append(Parse.quote(dd + "/diag.txt"))
                .append("; chmod 666 ").append(Parse.quote(dd + "/diag.txt"));
        Result r = su(cmd.toString(), "sync");
        return r.code == 0 ? "Журналы скопированы:\n" + cd + "\n" + dd : "Не удалось скопировать журналы (код " + r.code + "): " + r.out.trim();
    }

    /** Системные успешные подключения (dumpsys wifi). */
    static List<Parse.Ev> systemEvents() {
        List<Parse.Ev> l = Parse.sysEvents(su("dumpsys wifi", "dumpsys").out, System.currentTimeMillis());
        log("dumpsys wifi: событий подключения " + l.size());
        return l;
    }

    /** Сводка для диагностики: пароли скрыты. Сохраняется в diag.txt в папке отладочного журнала. */
    static String writeDiag(Context c) {
        StringBuilder sb = new StringBuilder("WifiMenu diag " + new Date() + "\n");
        sb.append("== cmd wifi list-networks\n").append(su("cmd wifi list-networks", "diag").out);
        sb.append("== WifiConfigStore.xml (пароли скрыты)\n").append(Parse.redact(su("cat " + STORE, "diag").out));
        String d = su("dumpsys wifi", "diag").out;
        sb.append("\n== dumpsys wifi: строки со startTime= (первые 40)\n");
        int n = 0;
        for (String line : d.split("\n")) if (line.contains("startTime=") && n++ < 40) sb.append(line).append('\n');
        sb.append("== iw dev wlan0 link\n").append(su("iw dev wlan0 link", "diag").out);
        String dump = su("iw dev wlan0 scan dump", "diag").out;
        String bssid = Parse.first(su("cmd wifi status", "diag").out, "BSSID: ([0-9a-fA-F:]{17})");
        sb.append("== iw scan dump: блок текущей точки\n");
        if (bssid != null) for (String blk : dump.split("(?m)^BSS ")) if (blk.toLowerCase().startsWith(bssid.toLowerCase())) sb.append("BSS ").append(blk);
        sb.append("== ширина: link=").append(Parse.widthFromLink(su("iw dev wlan0 link", "diag").out)).append(" scan=").append(Parse.widthFromScan(dump, bssid)).append('\n');
        sb.append("== разобрано системных событий: ").append(Parse.sysEvents(d, System.currentTimeMillis()).size()).append('\n');
        sb.append("== собственная история: ").append(History.read(c).size()).append(" событий\n");
        try (FileWriter w = new FileWriter(new File(c.getFilesDir(), "diag.txt"), false)) {
            w.write(sb.toString());
        } catch (IOException e) {
            return "Ошибка записи: " + e;
        }
        return syncLogs(c);
    }

    static synchronized void log(String s) {
        if (logFile == null) return;
        try (FileWriter w = new FileWriter(logFile, logFile.length() < 200000)) {
            w.write(new SimpleDateFormat("MM-dd HH:mm:ss ", Locale.US).format(new Date()) + s + "\n");
        } catch (IOException ignored) { }
    }

    static final class Result {
        int code = -1;
        String out = "";
    }

    /** label попадает в журнал вместо самой команды, чтобы туда не утекли пароли. */
    static Result su(String command, String label) {
        Result r = new Result();
        try {
            final Process p = new ProcessBuilder("/system/xbin/su", "0", "sh", "-c", command).redirectErrorStream(true).start();
            p.getOutputStream().close();
            final ByteArrayOutputStream buf = new ByteArrayOutputStream();
            Thread reader = new Thread(new Runnable() { @Override public void run() {
                try {
                    byte[] b = new byte[4096];
                    int n;
                    while ((n = p.getInputStream().read(b)) > 0) buf.write(b, 0, n);
                } catch (IOException ignored) { }
            }});
            reader.start();
            boolean done = p.waitFor(12, TimeUnit.SECONDS);
            if (!done) p.destroyForcibly();
            reader.join(1000);
            r.code = done ? p.exitValue() : -1;
            r.out = buf.toString("UTF-8");
        } catch (Exception e) {
            r.out = String.valueOf(e);
        }
        if (r.code != 0) log(label + " code=" + r.code + " " + (label.startsWith("connect") ? "" : r.out.trim()));
        return r;
    }

    /** Активное сканирование драйвером (iw); не ждёт завершения, "busy" - нормально. */
    static void iwTrigger() {
        su("iw dev wlan0 scan trigger", "iw-trigger");
    }

    /**
     * Сети из системы и (если deep) из кэша драйвера: драйверный список часто полнее.
     * Для одинаковых имён берём запись системы, но с лучшим сигналом и шириной из iw.
     */
    static List<Parse.Net> scanAll(boolean deep) {
        List<Parse.Net> sys = scanResults();
        if (!deep) return sys;
        List<Parse.Net> iw = Parse.iwScan(su("iw dev wlan0 scan dump", "iw-dump").out, 30000);
        Map<String, Parse.Net> map = new LinkedHashMap<>();
        for (Parse.Net n : sys) map.put(n.ssid, n);
        int added = 0;
        for (Parse.Net n : iw) {
            Parse.Net o = map.get(n.ssid);
            if (o == null) { map.put(n.ssid, n); added++; }
            else {
                if (n.rssi > o.rssi) { o.rssi = n.rssi; o.freq = n.freq; }
                if (o.width == 0) o.width = n.width;
            }
        }
        log("scan: система=" + sys.size() + " iw=" + iw.size() + " добавлено из iw=" + added);
        List<Parse.Net> all = new ArrayList<>(map.values());
        Collections.sort(all, new Comparator<Parse.Net>() {
            @Override public int compare(Parse.Net a, Parse.Net b) { return b.rssi - a.rssi; }
        });
        return all;
    }

    static String status() {
        return su("cmd wifi status", "status").out;
    }

    static List<Parse.Net> scanResults() {
        return Parse.scan(su("cmd wifi list-scan-results", "scan-results").out);
    }

    static void startScan() {
        su("cmd wifi start-scan", "start-scan");
    }

    /** Сведения о текущем подключении. */
    static final class Live {
        String ssid, bssid, mac, width, ip, prefix, gw, dns;
        int rssi, freq, speed, txSpeed, rxSpeed, maxSpeed;
        boolean full;
    }

    private static int num(String s) {
        try { return s == null ? 0 : Integer.parseInt(s); } catch (NumberFormatException e) { return 0; }
    }

    /** Только из вывода "cmd wifi status" (без вызова su). */
    static Live liveFast(String status) {
        Live l = new Live();
        l.ssid = Parse.connectedSsid(status);
        l.bssid = Parse.first(status, "BSSID: ([0-9a-fA-F:]{17})");
        l.mac = Parse.first(status, "MAC: ([0-9a-fA-F:]{17})");
        l.rssi = num(Parse.first(status, "RSSI: (-?\\d+)"));
        l.freq = num(Parse.first(status, "Frequency: (\\d+)"));
        l.speed = num(Parse.first(status, "Link speed: (\\d+)"));
        l.txSpeed = num(Parse.first(status, "(?<!Supported )Tx Link speed: (\\d+)"));
        l.rxSpeed = num(Parse.first(status, "(?<!Supported )Rx Link speed: (\\d+)")); // -1 = неизвестно
        l.maxSpeed = num(Parse.first(status, "Max Supported Tx Link speed: (\\d+)"));
        if (l.txSpeed <= 0) l.txSpeed = l.speed;
        return l;
    }

    /** Дополняет IP, шлюз, DNS и ширину канала одним вызовом su. */
    static Live liveFull(String status) {
        Live l = liveFast(status);
        if (l.ssid == null) return l;
        String out = su("ip -4 addr show wlan0; echo '#--'; ip route show table all; echo '#--'; getprop net.dns1; getprop net.dns2; echo '#--'; iw dev wlan0 link", "live").out;
        String[] part = out.split("#--\\n?", -1);
        if (part.length >= 4) {
            String ip = Parse.first(part[0], "inet (\\S+)");
            if (ip != null) {
                l.ip = ip.split("/")[0];
                l.prefix = ip.contains("/") ? ip.split("/")[1] : null;
            }
            l.gw = Parse.first(part[1], "^default via (\\S+) dev wlan0");
            String dns = part[2].trim().replace("\n", ", ");
            l.dns = dns.isEmpty() ? null : dns;
            String w = Parse.widthFromLink(part[3]);
            if (w == null) w = widthFromScanCached(l);
            l.width = w;
        }
        l.full = true;
        return l;
    }

    private static String widthKey, widthVal;
    private static long widthAt;

    /** Ширина канала точки из кэша сканирования; результат помним 5 минут, чтобы не вызывать su лишний раз. */
    private static synchronized String widthFromScanCached(Live l) {
        String key = l.bssid + "|" + l.freq;
        if (key.equals(widthKey) && System.currentTimeMillis() - widthAt < 300000) return widthVal;
        String w = Parse.widthFromScan(su("iw dev wlan0 scan dump", "live-scan").out, l.bssid);
        if (w != null) { widthKey = key; widthVal = w; widthAt = System.currentTimeMillis(); }
        return w;
    }

    /** "Скорость": текущая / максимум для этой пары устройств. Это скорость радиоканала (PHY), а не реальный трафик. */
    static String speedText(Live l) {
        if (l.txSpeed <= 0) return "—";
        String cur = l.rxSpeed > 0 ? "↓" + l.rxSpeed + " ↑" + l.txSpeed : String.valueOf(l.txSpeed);
        return cur + (l.maxSpeed > 0 ? " / " + l.maxSpeed : "") + " Мбит/с";
    }

    /** Компактная шапка меню. */
    static String headerText(Live l) {
        if (l.ssid == null) return "Не подключено";
        return "Сеть: " + l.ssid + " - " + (l.rssi != 0 ? l.rssi + " dBm" : "—") + " - Ch. " + (l.freq > 0 ? String.valueOf(Parse.channel(l.freq)) : "—")
                + "\nСкорость: " + speedText(l) + "   Ширина: " + (l.width != null ? l.width + " МГц" : (l.full ? "—" : "…"))
                + "\nIP - " + (l.full ? dash(l.ip) + " - " + dash(l.gw) : "…")
                + "\nDNS - " + (l.full ? dash(l.dns) : "…");
    }

    /** Забыть все записи сети с таким именем. */
    static boolean forget(String ssid) {
        String out = su("cmd wifi list-networks", "list").out;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^(\\d+)\\s+" + java.util.regex.Pattern.quote(ssid) + "\\s+\\S+\\s*$").matcher(out);
        boolean any = false, ok = true;
        while (m.find()) {
            any = true;
            ok &= su("cmd wifi forget-network " + m.group(1), "forget").code == 0;
        }
        log("forget " + ssid + " found=" + any + " ok=" + ok);
        return any && ok;
    }

    private static String dash(String s) {
        return s == null ? "—" : s;
    }

    /** Сохранённые в системе сети: имя -> пароль ("" если пароля нет или он недоступен). Ключ: безопасность|имя. */
    static Map<String, String> saved() {
        Map<String, String> map = new LinkedHashMap<>();
        Result r = su("cat " + STORE, "read-store");
        if (r.code != 0) return map;
        try {
            XmlPullParser x = Xml.newPullParser();
            x.setInput(new StringReader(r.out));
            String ssid = null, psk = null, key = null;
            for (int e = x.next(); e != XmlPullParser.END_DOCUMENT; e = x.next()) {
                if (e == XmlPullParser.START_TAG) {
                    String name = x.getAttributeValue(null, "name");
                    if ("string".equals(x.getName()) && name != null) {
                        if (name.equals("SSID")) ssid = Parse.unquote(x.nextText());
                        else if (name.equals("PreSharedKey")) psk = Parse.unquote(x.nextText());
                        else if (name.equals("ConfigKey")) key = x.nextText();
                    }
                } else if (e == XmlPullParser.END_TAG && "WifiConfiguration".equals(x.getName())) {
                    if (ssid != null && key != null) {
                        String sec = key.endsWith("SAE") ? "wpa3" : key.endsWith("PSK") ? "wpa2" : key.endsWith("OWE") ? "owe" : key.endsWith("NONE") ? "open" : "unsupported";
                        map.put(sec + "|" + ssid, psk == null ? "" : psk);
                    }
                    ssid = psk = key = null;
                }
            }
        } catch (Exception e) {
            log("store parse: " + e.getClass().getSimpleName());
        }
        return map;
    }

    private static void send(Parse.Net n, String password) {
        String cmd = "cmd wifi connect-network " + Parse.quote(n.ssid) + " " + n.security;
        if (n.security.startsWith("wpa")) cmd += " " + Parse.quote(password);
        su(cmd, "connect " + n.ssid);
    }

    private static boolean waitFor(String ssid, int secs) throws InterruptedException {
        Thread.sleep(1500);
        for (int i = 0; i < secs; i++) {
            if (ssid.equals(Parse.connectedSsid(status()))
                    && su("ip -4 addr show wlan0", "ip").out.contains("inet ")) return true;
            Thread.sleep(1000);
        }
        return false;
    }

    /** Подключается; при неудаче возвращает прежнюю сеть. Возвращает сообщение для экрана. */
    static String connect(Parse.Net n, String password) {
        try {
            Map<String, String> before = saved();
            String previous = Parse.connectedSsid(status());
            boolean known = before.containsKey(n.security + "|" + n.ssid);
            for (int attempt = 1; attempt <= 2; attempt++) {
                log("connect attempt " + attempt + " " + n.ssid + " " + n.security + " known=" + known);
                send(n, password);
                if (waitFor(n.ssid, attempt == 1 ? 14 : 20)) {
                    log("connect ok " + n.ssid + " attempt " + attempt);
                    return "Подключено: " + n.ssid;
                }
                String st = status().replace('\n', ' ');
                log("connect attempt " + attempt + " failed; status: " + st.substring(0, Math.min(160, st.length())));
            }
            log("connect FAILED " + n.ssid);
            if (!known) {
                // не оставляем в системе новую сеть с неверным паролем
                String id = Parse.first(su("cmd wifi list-networks", "list").out,
                        "^(\\d+)\\s+" + java.util.regex.Pattern.quote(n.ssid) + "\\s+" + n.security);
                if (id != null) su("cmd wifi forget-network " + id, "forget");
            }
            if (previous != null && !previous.equals(n.ssid)) {
                for (Map.Entry<String, String> en : before.entrySet()) {
                    String[] k = en.getKey().split("\\|", 2);
                    if (!k[1].equals(previous) || k[0].equals("unsupported")) continue;
                    if (k[0].startsWith("wpa") && en.getValue().isEmpty()) continue;
                    if (k[0].equals("open") && before.containsKey("wpa2|" + previous)) continue;
                    Parse.Net back = new Parse.Net();
                    back.ssid = previous;
                    back.security = k[0];
                    send(back, en.getValue());
                    return "Не удалось подключиться к " + n.ssid + ". Возвращаю " + previous;
                }
            }
            return "Не удалось подключиться к " + n.ssid;
        } catch (InterruptedException e) {
            return "Прервано";
        }
    }
}
