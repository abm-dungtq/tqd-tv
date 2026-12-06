package com.tqd.kidsphone;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Locale;

/**
 * Listens ONLY for active incoming call notifications (GSM & Zalo VoIP) so KidGuard can
 * surface its own safe Answer/Decline banner below the StatusBar touch shield on Android 10+.
 */
public final class CallNotificationListenerService extends NotificationListenerService {

    private DeviceStore store;

    public static boolean isServiceEnabled(Context ctx) {
        try {
            String flat = Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
            if (flat == null || flat.isEmpty()) return false;
            ComponentName cn = new ComponentName(ctx.getApplicationContext(), CallNotificationListenerService.class);
            String full = cn.flattenToString();
            String shortName = cn.flattenToShortString();
            return flat.contains(full) || flat.contains(shortName);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        store = new DeviceStore(this);
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) return;
        if (store == null) store = new DeviceStore(this);
        if (!store.isPaired() || !store.isSubscriptionActive() || store.isParentMode()) return;

        String pkg = sbn.getPackageName();
        if (pkg == null) return;
        boolean isZalo = CallStateTracker.ZALO_PACKAGE.equals(pkg);
        boolean isGsm = CallStateTracker.isAllowedGsmCallPackage(pkg);
        if (!isZalo && !isGsm) return;
        if (isZalo && !store.isAllowZaloCalls()) return;

        Notification n = sbn.getNotification();
        Bundle extras = n.extras;
        String extraType = extras != null ? String.valueOf(extras.getString("EXTRA_KEY_TYPE", "")) : "";
        String title = extractText(extras, Notification.EXTRA_TITLE);
        String text = extractText(extras, Notification.EXTRA_TEXT);
        String joinedLow = (extraType + " " + title + " " + text).toLowerCase(Locale.US);

        // Strictly reject missed call summaries and normal chat notifications
        if (joinedLow.contains("miss_call")
                || joinedLow.contains("nhỡ")
                || joinedLow.contains("missed")) {
            return;
        }

        PendingIntent answerPi = null;
        PendingIntent declinePi = null;
        boolean hasAnswerAction = false;
        boolean hasCallBackAction = false;

        if (n.actions != null) {
            for (Notification.Action act : n.actions) {
                if (act == null || act.title == null || act.actionIntent == null) continue;
                String aLow = act.title.toString().trim().toLowerCase(Locale.US);
                if (aLow.contains("gọi lại") || aLow.contains("call back") || aLow.contains("callback")) {
                    hasCallBackAction = true;
                } else if (aLow.contains("trả lời")
                        || aLow.contains("nghe")
                        || aLow.contains("chấp nhận")
                        || aLow.contains("answer")
                        || aLow.contains("accept")) {
                    answerPi = act.actionIntent;
                    hasAnswerAction = true;
                } else if (aLow.contains("từ chối")
                        || aLow.contains("kết thúc")
                        || aLow.contains("cúp")
                        || aLow.contains("hủy")
                        || aLow.contains("decline")
                        || aLow.contains("reject")
                        || aLow.contains("hang")
                        || aLow.contains("end")) {
                    declinePi = act.actionIntent;
                }
            }
        }
        if (hasCallBackAction) return;

        boolean isIncomingCall = Notification.CATEGORY_CALL.equals(n.category)
                || n.fullScreenIntent != null
                || (isZalo && hasAnswerAction);
        if (!isIncomingCall) return;

        PendingIntent fallbackContent = answerPi != null ? answerPi : (n.fullScreenIntent != null ? n.fullScreenIntent : n.contentIntent);
        String displayCaller = !title.isEmpty() ? title : (isZalo ? "Cuộc gọi Zalo" : "Cuộc gọi đến");
        String displaySub = !text.isEmpty() ? text : (isZalo ? "Cuộc gọi Zalo đến" : "Cuộc gọi điện thoại đến");

        CallStateTracker.PendingIncomingCall call = new CallStateTracker.PendingIncomingCall(
                sbn.getKey(),
                pkg,
                displayCaller,
                displaySub,
                isZalo,
                answerPi,
                declinePi,
                fallbackContent,
                System.currentTimeMillis()
        );
        CallStateTracker.setPendingIncomingCall(call);
        notifyService(KidsGuardService.ACTION_INCOMING_CALL);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn == null) return;
        CallStateTracker.PendingIncomingCall cur = CallStateTracker.getPendingIncomingCall();
        if (cur != null && sbn.getKey().equals(cur.notifKey)) {
            CallStateTracker.clearPendingIncomingCallIfKey(sbn.getKey());
            notifyService(KidsGuardService.ACTION_INCOMING_CALL);
        }
    }

    private void notifyService(String action) {
        try {
            Intent svc = new Intent(this, KidsGuardService.class);
            svc.setAction(action);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svc);
            } else {
                startService(svc);
            }
        } catch (Throwable ignored) {}
    }

    private static String extractText(Bundle extras, String key) {
        if (extras == null) return "";
        CharSequence cs = extras.getCharSequence(key);
        return cs != null ? cs.toString().trim() : "";
    }
}
