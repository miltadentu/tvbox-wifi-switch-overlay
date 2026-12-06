package com.den.wifimenu;

import android.content.*;
import android.net.NetworkInfo;
import java.util.List;

/** Записывает в историю каждое подключение и отключение Wi-Fi, кем бы оно ни было вызвано. */
public class WifiStateReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (!"android.net.wifi.STATE_CHANGE".equals(i.getAction())) return;
        NetworkInfo ni = (NetworkInfo) i.getParcelableExtra("networkInfo");
        if (ni == null) return;
        final NetworkInfo.State st = ni.getState();
        if (st != NetworkInfo.State.CONNECTED && st != NetworkInfo.State.DISCONNECTED) return;
        final PendingResult pr = goAsync();
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Wifi.init(app);
                    if (st == NetworkInfo.State.CONNECTED) connected(app); else disconnected(app);
                } catch (Exception e) {
                    Wifi.log("receiver: " + e);
                } finally {
                    pr.finish();
                }
            }
        }).start();
    }

    static void connected(Context app) throws InterruptedException {
        String status = "", ssid = null;
        for (int k = 0; k < 4 && ssid == null; k++) {
            status = Wifi.status();
            ssid = Parse.connectedSsid(status);
            if (ssid == null) Thread.sleep(1500);
        }
        if (ssid == null) return;
        recordConnected(app, ssid, status);
    }

    static void recordConnected(Context app, String ssid, String status) {
        History.setLastSsid(app, ssid);
        Wifi.Live l = Wifi.liveFast(status);
        if (History.add(app, true, ssid, l.freq, l.speed)) {
            Wifi.log("история: подключено " + ssid);
            Wifi.syncLogs(app);
        }
    }

    static void disconnected(Context app) {
        String ssid = History.lastSsid(app);
        if (ssid == null) return;
        if (History.add(app, false, ssid, 0, 0)) {
            Wifi.log("история: отключено " + ssid);
            Wifi.syncLogs(app);
        }
    }

    /** Сверяет историю с реальным состоянием: ловит переключения, о которых не пришло событие. */
    static void reconcile(Context app) {
        String status = Wifi.status();
        String ssid = Parse.connectedSsid(status);
        List<Parse.Ev> all = History.read(app);
        Parse.Ev last = all.isEmpty() ? null : all.get(all.size() - 1);
        if (ssid != null) {
            if (last == null || !last.connected || !last.ssid.equals(ssid)) {
                if (last != null && last.connected) History.add(app, false, last.ssid, 0, 0);
                recordConnected(app, ssid, status);
            }
        } else if (last != null && last.connected) {
            History.setLastSsid(app, last.ssid);
            disconnected(app);
        }
    }
}
