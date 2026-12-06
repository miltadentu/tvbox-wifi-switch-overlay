package com.den.wifimenu;

import android.app.Service;
import android.content.*;
import android.os.IBinder;
import java.util.List;

/**
 * Служба наблюдения: стартует при загрузке бокса, ловит системные переключения Wi-Fi
 * и раз в минуту сверяет историю с реальным состоянием, чтобы хронология всегда была актуальной.
 */
public class WatchService extends Service {
    private WifiStateReceiver rx;
    private volatile boolean alive;

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (rx == null) start();
        return START_STICKY;
    }

    private void start() {
        final Context app = getApplicationContext();
        Wifi.init(app);
        alive = true;
        rx = new WifiStateReceiver();
        registerReceiver(rx, new IntentFilter("android.net.wifi.STATE_CHANGE"));
        Wifi.log("служба наблюдения запущена");
        new Thread(new Runnable() { @Override public void run() {
            try {
                // службу перезапустили (загрузка или обновление): прошлую сессию считаем завершённой
                List<Parse.Ev> all = History.read(app);
                if (!all.isEmpty() && all.get(all.size() - 1).connected) {
                    History.setLastSsid(app, all.get(all.size() - 1).ssid);
                    WifiStateReceiver.disconnected(app);
                }
                while (alive) {
                    Thread.sleep(20000);
                    WifiStateReceiver.reconcile(app);
                    for (int i = 0; i < 4 && alive; i++) Thread.sleep(10000);
                }
            } catch (InterruptedException ignored) {
            } catch (Exception e) {
                Wifi.log("watch: " + e);
            }
        } }, "wifimenu-watch").start();
    }

    @Override
    public void onDestroy() {
        alive = false;
        if (rx != null) unregisterReceiver(rx);
        rx = null;
        super.onDestroy();
    }
}
