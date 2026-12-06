package com.tqd.kidsphone;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/**
 * Receives Android PackageInstaller session callbacks for OTA self-updates.
 */
public final class UpdateReceiver extends BroadcastReceiver {

    public static final String ACTION_INSTALL_RESULT = "com.tqd.kidsphone.INSTALL_RESULT";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        DeviceStore store = new DeviceStore(context);
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1);
        String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirmIntent = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirmIntent != null) {
                store.setUpdateBypassUntilMs(System.currentTimeMillis() + 120000L);
                confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    context.startActivity(confirmIntent);
                } catch (Throwable e) {
                    store.setUpdateStatus("error:Không mở được hộp thoại cài đặt");
                }
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            store.setUpdateBypassUntilMs(0L);
            store.setUpdateStatus("up_to_date");
            AppUpdater.clearAllCachedApks(context);
        } else if (status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE) {
            store.setUpdateBypassUntilMs(0L);
            store.setUpdateStatus("error:Khác chữ ký APK với bản cũ — cần gỡ bản cũ 1 lần rồi cài lại");
        } else {
            store.setUpdateBypassUntilMs(0L);
            store.setUpdateStatus("error:" + (msg != null && !msg.isEmpty() ? msg : ("status_" + status)));
        }

        Intent ui = new Intent(KidsGuardService.ACTION_UPDATE_UI);
        ui.setPackage(context.getPackageName());
        context.sendBroadcast(ui);
    }
}
