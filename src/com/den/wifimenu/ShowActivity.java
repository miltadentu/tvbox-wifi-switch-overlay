package com.den.wifimenu;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

/** Невидимая точка входа для adb/ssh: am start -n com.den.wifimenu/.ShowActivity */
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
        if (Settings.canDrawOverlays(app)) {
            app.startService(new Intent(app, OverlayService.class));
            finish();
            return;
        }
        new Thread(new Runnable() { @Override public void run() {
            Wifi.su("appops set " + app.getPackageName() + " SYSTEM_ALERT_WINDOW allow", "appops");
            runOnUiThread(new Runnable() { @Override public void run() {
                if (Settings.canDrawOverlays(app)) app.startService(new Intent(app, OverlayService.class));
                else Toast.makeText(app, "WiFi Menu: нет права показа поверх окон (проверь root)", Toast.LENGTH_LONG).show();
                finish();
            }});
        }}).start();
    }
}
