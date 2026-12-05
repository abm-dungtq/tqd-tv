package com.gathin.tabletguard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Restarts the transparent TabletGuardService cleanly after device reboot or app update.
 */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            Intent svc = new Intent(context, TabletGuardService.class);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(svc);
                } else {
                    context.startService(svc);
                }
            } catch (Throwable ignored) {}
            if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
                try {
                    DeviceStore store = new DeviceStore(context);
                    if (store.isPaired() && !store.isParentMode()) {
                        Intent home = new Intent(context, MainActivity.class);
                        home.putExtra(MainActivity.EXTRA_ENTER_KIDS_MODE, true);
                        home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        context.startActivity(home);
                    }
                } catch (Throwable ignored) {}
            }
        }
    }
}
