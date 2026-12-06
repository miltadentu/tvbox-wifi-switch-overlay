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
    private static File logFile;

    static void init(Context c) {
        File dir = c.getExternalFilesDir(null);
        if (dir != null) logFile = new File(dir, "wifimenu.log");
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

    static String status() {
        return su("cmd wifi status", "status").out;
    }

    static List<Parse.Net> scanResults() {
        return Parse.scan(su("cmd wifi list-scan-results", "scan-results").out);
    }

    static void startScan() {
        su("cmd wifi start-scan", "start-scan");
    }

    static String info(String status) {
        String ssid = Parse.connectedSsid(status);
        if (ssid == null) return "Не подключено";
        String ip = Parse.first(su("ip -4 addr show wlan0", "ip").out, "inet (\\S+)");
        String gw = Parse.first(su("ip route show table all", "route").out, "^default via (\\S+) dev wlan0");
        String dns = su("getprop net.dns1; getprop net.dns2", "dns").out.trim().replace("\n", ", ");
        return "Сеть: " + ssid
                + "\nСигнал: " + dash(Parse.first(status, "RSSI: (-?\\d+)")) + " dBm,  частота: " + dash(Parse.first(status, "Frequency: (\\d+)")) + " МГц"
                + "\nСкорость: " + dash(Parse.first(status, "Link speed: (\\d+)")) + " Мбит/с"
                + "\nIP: " + dash(ip) + "\nШлюз: " + dash(gw) + "\nDNS: " + dash(dns.isEmpty() ? null : dns);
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

    private static boolean waitFor(String ssid) throws InterruptedException {
        Thread.sleep(2000);
        for (int i = 0; i < 20; i++) {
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
            log("connect start " + n.ssid + " " + n.security);
            send(n, password);
            if (waitFor(n.ssid)) {
                log("connect ok " + n.ssid);
                return "Подключено: " + n.ssid;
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
