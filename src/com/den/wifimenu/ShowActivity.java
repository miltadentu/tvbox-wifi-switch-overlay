package com.den.wifimenu;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

/**
 * Точка входа приложения (значок на ТВ-экране) и команды из adb/ssh:
 *   am start -n com.den.wifimenu/.ShowActivity            - показать меню
 *   am start -n com.den.wifimenu/.ShowActivity --ez hide true  - скрыть
 */
public class ShowActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Wifi.init(this);
        Wifi.log("ShowActivity hide=" + getIntent().getBooleanExtra("hide", false) + " overlayAllowed=" + Settings.canDrawOverlays(this));
        if (getIntent().getBooleanExtra("hide", false)) {
            stopService(new Intent(this, OverlayService.class));
            finish();
            return;
        }
        final android.content.Context app = getApplicationContext();
        app.startService(new Intent(app, WatchService.class));
        if (Settings.canDrawOverlays(app)) {
            app.startService(new Intent(app, OverlayService.class));
            finish();
            return;
        }
        // первый запуск: пробуем выдать право сами через root, иначе открываем системный запрос
        new Thread(new Runnable() { @Override public void run() {
            Wifi.su("appops set " + app.getPackageName() + " SYSTEM_ALERT_WINDOW allow", "appops");
            runOnUiThread(new Runnable() { @Override public void run() {
                if (Settings.canDrawOverlays(app)) {
                    app.startService(new Intent(app, OverlayService.class));
                } else {
                    Toast.makeText(app, "Разреши WiFi Menu показ поверх других окон и запусти снова", Toast.LENGTH_LONG).show();
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + app.getPackageName())));
                    } catch (Exception e) {
                        Wifi.log("overlay permission screen: " + e);
                    }
                }
                finish();
            } });
        } }).start();
    }
}
