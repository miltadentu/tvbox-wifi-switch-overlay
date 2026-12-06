package com.den.wifimenu;

import android.content.*;
import android.net.NetworkInfo;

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

    private void connected(Context app) throws InterruptedException {
        String status = "", ssid = null;
        for (int k = 0; k < 4 && ssid == null; k++) {
            status = Wifi.status();
            ssid = Parse.connectedSsid(status);
            if (ssid == null) Thread.sleep(1500);
        }
        if (ssid == null) return;
        History.setLastSsid(app, ssid);
        String f = Parse.first(status, "Frequency: (\\d+)"), sp = Parse.first(status, "Link speed: (\\d+)");
        if (History.add(app, true, ssid, f == null ? 0 : Integer.parseInt(f), sp == null ? 0 : Integer.parseInt(sp))) {
            Wifi.log("история: подключено " + ssid);
            Wifi.syncLogs(app);
        }
    }

    private void disconnected(Context app) {
        String ssid = History.lastSsid(app);
        if (ssid == null) return;
        if (History.add(app, false, ssid, 0, 0)) {
            Wifi.log("история: отключено " + ssid);
            Wifi.syncLogs(app);
        }
    }
}
