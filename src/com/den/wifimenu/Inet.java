package com.den.wifimenu;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Сведения об интернете (внешний IP, страна) и замер скорости по протоколу LibreSpeed (librespeed.org). Без Android-классов. */
final class Inet {
    static String serverListUrl = "https://librespeed.org/backend-servers/servers.php";
    static String[] geoUrls = {
            "https://ipwho.is/?lang=ru",
            "https://ipinfo.io/json",
            "http://ip-api.com/json/?lang=ru&fields=status,country,countryCode,regionName,city,isp,query"};
    private static final String UA = "Mozilla/5.0 (Linux; Android 11) WifiMenu";

    interface Listener {
        void status(String text);
        void progress(String phase, double mbps);
    }

    static final class Geo {
        String ip, country, code, region, city, isp;

        /** Флаг-эмодзи из двухбуквенного кода страны. */
        String flag() {
            if (code == null || code.length() != 2) return "";
            String c = code.toUpperCase(Locale.US);
            if (c.charAt(0) < 'A' || c.charAt(0) > 'Z' || c.charAt(1) < 'A' || c.charAt(1) > 'Z') return "";
            return new String(Character.toChars(0x1F1E6 + c.charAt(0) - 'A')) + new String(Character.toChars(0x1F1E6 + c.charAt(1) - 'A'));
        }
    }

    static final class Server {
        String name, base, dl, ul, ping;
        int ms = -1;
    }

    static final class Result {
        String server, error;
        double dl, ul, ping = -1, jitter = -1;
        boolean cancelled;
    }

    // ---------- HTTP ----------

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) { b.write(buf, 0, n); if (b.size() > 2000000) break; }
        return b.toString("UTF-8");
    }

    static String get(String url, int timeoutMs) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept-Encoding", "identity");
            if (c.getResponseCode() != 200) return null;
            return read(c.getInputStream());
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ---------- внешний IP и страна ----------

    /** Разбирает ответ ipwho.is, ipinfo.io или ip-api.com. */
    static Geo parseGeo(String body) {
        try {
            JSONObject o = new JSONObject(body);
            if (o.has("success") && !o.optBoolean("success", true)) return null;
            if (o.has("status") && !"success".equals(o.optString("status"))) return null;
            Geo g = new Geo();
            g.ip = o.optString("ip", o.optString("query", ""));
            if (g.ip.isEmpty()) return null;
            String country = o.optString("country", "");
            g.code = o.optString("country_code", o.optString("countryCode", ""));
            if (g.code.isEmpty() && country.length() == 2) g.code = country; // ipinfo.io отдаёт только код
            g.country = country.length() == 2 || country.isEmpty()
                    ? (g.code.isEmpty() ? "" : new Locale("", g.code).getDisplayCountry(new Locale("ru")))
                    : country;
            g.region = o.optString("region", o.optString("regionName", ""));
            g.city = o.optString("city", "");
            JSONObject conn = o.optJSONObject("connection");
            g.isp = conn != null ? conn.optString("isp", "") : o.optString("isp", o.optString("org", ""));
            return g;
        } catch (Exception e) {
            return null;
        }
    }

    static Geo lookupGeo() {
        for (String u : geoUrls) {
            String body = get(u, 6000);
            if (body == null) continue;
            Geo g = parseGeo(body);
            if (g != null) return g;
        }
        return null;
    }

    // ---------- серверы LibreSpeed ----------

    static String normalizeBase(String s) {
        if (s.startsWith("//")) s = "https:" + s;
        else if (!s.startsWith("http")) s = "https://" + s;
        return s.endsWith("/") ? s : s + "/";
    }

    private static String join(String base, String path) {
        while (path.startsWith("/")) path = path.substring(1);
        return base + path;
    }

    static List<Server> parseServers(String body) {
        List<Server> list = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(body);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Server s = new Server();
                s.name = o.optString("name", "?");
                s.base = normalizeBase(o.getString("server"));
                s.dl = o.optString("dlURL", "garbage.php");
                s.ul = o.optString("ulURL", "empty.php");
                s.ping = o.optString("pingURL", "empty.php");
                list.add(s);
            }
        } catch (Exception ignored) { }
        return list;
    }

    private static int pingOnce(Server s) {
        long t = System.nanoTime();
        String r = get(join(s.base, s.ping) + "?r=" + Math.random(), 2500);
        return r == null ? -1 : (int) ((System.nanoTime() - t) / 1000000L);
    }

    /** Ближайший по задержке: пингуем все параллельно, берём второй замер (первый включает установку TLS). */
    private static Server pickBest(List<Server> list, final AtomicBoolean cancel) {
        ExecutorService ex = Executors.newFixedThreadPool(16);
        List<Callable<Server>> jobs = new ArrayList<>();
        for (final Server s : list) {
            jobs.add(new Callable<Server>() {
                @Override public Server call() {
                    if (cancel.get()) return s;
                    int first = pingOnce(s);
                    s.ms = first < 0 ? -1 : pingOnce(s);
                    return s;
                }
            });
        }
        try { ex.invokeAll(jobs, 12, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        ex.shutdownNow();
        Server best = null;
        for (Server s : list) if (s.ms >= 0 && (best == null || s.ms < best.ms)) best = s;
        return best;
    }

    // ---------- замер ----------

    static Result measure(Listener l, int secs, AtomicBoolean cancel) {
        Result r = new Result();
        l.status("Загружаю список серверов LibreSpeed…");
        String body = get(serverListUrl, 8000);
        List<Server> list = body == null ? new ArrayList<Server>() : parseServers(body);
        if (list.isEmpty()) { r.error = "Не удалось получить список серверов LibreSpeed (нет доступа в интернет?)"; return r; }
        if (cancel.get()) { r.cancelled = true; return r; }
        l.status("Выбираю ближайший сервер (" + list.size() + ")…");
        Server best = pickBest(list, cancel);
        if (best == null) { r.error = "Ни один сервер LibreSpeed не ответил"; return r; }
        r.server = best.name;
        if (cancel.get()) { r.cancelled = true; return r; }

        l.status("Задержка до " + best.name + "…");
        List<Integer> pings = new ArrayList<>();
        for (int i = 0; i < 10 && !cancel.get(); i++) {
            int ms = pingOnce(best);
            if (ms >= 0) pings.add(ms);
        }
        if (!pings.isEmpty()) {
            double sum = 0, jit = 0;
            for (int p : pings) sum += p;
            for (int i = 1; i < pings.size(); i++) jit += Math.abs(pings.get(i) - pings.get(i - 1));
            r.ping = sum / pings.size();
            r.jitter = pings.size() > 1 ? jit / (pings.size() - 1) : 0;
        }
        if (cancel.get()) { r.cancelled = true; return r; }
        r.dl = transfer(true, best, secs, l, cancel);
        if (cancel.get()) { r.cancelled = true; return r; }
        r.ul = transfer(false, best, secs, l, cancel);
        r.cancelled = cancel.get();
        if (r.dl <= 0 && r.ul <= 0 && !r.cancelled) r.error = "Сервер не отдал данные";
        return r;
    }

    private static byte[] payload;

    private static synchronized byte[] payload() {
        if (payload == null) {
            payload = new byte[1 << 20];
            new Random(42).nextBytes(payload);
        }
        return payload;
    }

    /** Скачивание или отдача в несколько потоков в течение secs секунд; возвращает Мбит/с. */
    private static double transfer(final boolean down, final Server s, final int secs, Listener l, final AtomicBoolean cancel) {
        final String phase = down ? "Скачивание" : "Отдача";
        final AtomicLong bytes = new AtomicLong();
        final AtomicBoolean stop = new AtomicBoolean();
        final List<HttpURLConnection> conns = Collections.synchronizedList(new ArrayList<HttpURLConnection>());
        final long start = System.nanoTime();
        final long end = start + secs * 1000000000L;
        int n = down ? 4 : 3;
        final byte[] pl = down ? null : payload();
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Thread t = new Thread(new Runnable() { @Override public void run() {
                byte[] buf = new byte[65536];
                while (!stop.get() && !cancel.get() && System.nanoTime() < end) {
                    HttpURLConnection c = null;
                    try {
                        if (down) {
                            c = (HttpURLConnection) new URL(join(s.base, s.dl) + "?ckSize=100&r=" + Math.random()).openConnection();
                            c.setConnectTimeout(5000);
                            c.setReadTimeout(8000);
                            c.setRequestProperty("User-Agent", UA);
                            c.setRequestProperty("Accept-Encoding", "identity");
                            conns.add(c);
                            InputStream in = c.getInputStream();
                            int k;
                            while (!stop.get() && !cancel.get() && System.nanoTime() < end && (k = in.read(buf)) > 0) bytes.addAndGet(k);
                        } else {
                            c = (HttpURLConnection) new URL(join(s.base, s.ul) + "?r=" + Math.random()).openConnection();
                            c.setConnectTimeout(5000);
                            c.setReadTimeout(8000);
                            c.setDoOutput(true);
                            c.setRequestMethod("POST");
                            c.setFixedLengthStreamingMode(pl.length);
                            c.setRequestProperty("User-Agent", UA);
                            c.setRequestProperty("Content-Type", "application/octet-stream");
                            conns.add(c);
                            OutputStream out = c.getOutputStream();
                            for (int off = 0; off < pl.length && !stop.get() && !cancel.get() && System.nanoTime() < end; off += 16384) {
                                int len = Math.min(16384, pl.length - off);
                                out.write(pl, off, len);
                                bytes.addAndGet(len);
                            }
                            out.flush();
                            if (off(stop, cancel, end)) break;
                            c.getResponseCode();
                        }
                    } catch (Exception e) {
                        if (off(stop, cancel, end)) break;
                        try { Thread.sleep(200); } catch (InterruptedException ie) { break; }
                    } finally {
                        if (c != null) c.disconnect();
                    }
                }
            } }, "speed-" + phase);
            t.setDaemon(true);
            t.start();
            threads.add(t);
        }
        // первая секунда - разгон TCP, в расчёт не берём
        double warm = secs >= 5 ? 1.0 : 0.3;
        long warmBytes = -1;
        double warmAt = 0;
        double mbps = 0;
        while (!cancel.get() && System.nanoTime() < end) {
            try { Thread.sleep(250); } catch (InterruptedException e) { break; }
            double el = (System.nanoTime() - start) / 1e9;
            long b = bytes.get();
            if (warmBytes < 0 && el >= warm) { warmBytes = b; warmAt = el; }
            if (warmBytes >= 0 && el - warmAt >= 0.4) {
                mbps = (b - warmBytes) * 8.0 / 1e6 / (el - warmAt);
                l.progress(phase, mbps);
            }
        }
        double el = (System.nanoTime() - start) / 1e9;
        long b = bytes.get();
        stop.set(true);
        synchronized (conns) { for (HttpURLConnection c : conns) c.disconnect(); }
        if (warmBytes >= 0 && el - warmAt > 0.4) mbps = (b - warmBytes) * 8.0 / 1e6 / (el - warmAt);
        else if (el > 0.2) mbps = b * 8.0 / 1e6 / el;
        return mbps;
    }

    private static boolean off(AtomicBoolean stop, AtomicBoolean cancel, long end) {
        return stop.get() || cancel.get() || System.nanoTime() >= end;
    }
}
