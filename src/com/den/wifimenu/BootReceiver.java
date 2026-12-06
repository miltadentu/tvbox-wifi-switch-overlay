package com.den.wifimenu;

import android.content.*;

/** Запускает службу наблюдения при загрузке и после обновления приложения. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        c.getApplicationContext().startService(new Intent(c.getApplicationContext(), WatchService.class));
    }
}
