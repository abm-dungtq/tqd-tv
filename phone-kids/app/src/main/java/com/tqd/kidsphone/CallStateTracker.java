package com.tqd.kidsphone;

import android.app.PendingIntent;

import java.util.List;
import java.util.Locale;

/**
 * Thread-safe call state coordinator for GSM & Zalo VoIP calls.
 * Strictly relies on verified foreground component classes and active call notifications
 * — NEVER uses AudioManager.MODE_IN_COMMUNICATION as a Kiosk bypass.
 */
public final class CallStateTracker {

    public static final String ZALO_PACKAGE = "com.zing.zalo";

    public static final class PendingIncomingCall {
        public final String notifKey;
        public final String pkg;
        public final String callerTitle;
        public final String callerSub;
        public final boolean isZalo;
        public final PendingIntent answerIntent;
        public final PendingIntent declineIntent;
        public final PendingIntent contentIntent;
        public final long postedAtMs;

        public PendingIncomingCall(
                String notifKey,
                String pkg,
                String callerTitle,
                String callerSub,
                boolean isZalo,
                PendingIntent answerIntent,
                PendingIntent declineIntent,
                PendingIntent contentIntent,
                long postedAtMs
        ) {
            this.notifKey = notifKey != null ? notifKey : "";
            this.pkg = pkg != null ? pkg : "";
            this.callerTitle = callerTitle != null ? callerTitle : "";
            this.callerSub = callerSub != null ? callerSub : "";
            this.isZalo = isZalo;
            this.answerIntent = answerIntent;
            this.declineIntent = declineIntent;
            this.contentIntent = contentIntent;
            this.postedAtMs = postedAtMs;
        }
    }

    private static volatile String foregroundPkg = "";
    private static volatile String foregroundCls = "";
    private static volatile long foregroundUpdatedMs = 0L;
    private static volatile long zaloCallSessionStartMs = 0L;
    private static volatile String callAnswerGracePkg = "";
    private static volatile long callAnswerGraceUntilMs = 0L;
    private static volatile PendingIncomingCall pendingIncomingCall = null;

    private CallStateTracker() {}

    public static synchronized void onForegroundWindow(String pkg, String cls, DeviceStore store) {
        String p = pkg != null ? pkg.trim() : "";
        String c = cls != null ? cls.trim() : "";
        long now = System.currentTimeMillis();
        foregroundPkg = p;
        foregroundCls = c;
        foregroundUpdatedMs = now;

        if (isAllowedZaloCallComponent(p, c, store)) {
            if (zaloCallSessionStartMs == 0L) {
                zaloCallSessionStartMs = now;
            }
        } else if (!isInCallAnswerGrace(ZALO_PACKAGE) || !"com.zing.zalo".equals(p)) {
            zaloCallSessionStartMs = 0L;
        }
    }

    public static synchronized void markCallAnswerGrace(String pkg, long durationMs) {
        callAnswerGracePkg = pkg != null ? pkg.trim() : "";
        callAnswerGraceUntilMs = System.currentTimeMillis() + Math.max(1000L, Math.min(10000L, durationMs));
    }

    public static synchronized boolean isInCallAnswerGrace(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        long now = System.currentTimeMillis();
        return now < callAnswerGraceUntilMs && pkg.equals(callAnswerGracePkg);
    }

    public static synchronized void clearZaloSessionIfNeeded() {
        if (!ZALO_PACKAGE.equals(foregroundPkg)) {
            zaloCallSessionStartMs = 0L;
        }
    }

    public static synchronized void setPendingIncomingCall(PendingIncomingCall call) {
        pendingIncomingCall = call;
    }

    public static synchronized PendingIncomingCall getPendingIncomingCall() {
        PendingIncomingCall cur = pendingIncomingCall;
        if (cur == null) return null;
        if (System.currentTimeMillis() - cur.postedAtMs > 90000L) {
            pendingIncomingCall = null;
            return null;
        }
        return cur;
    }

    public static synchronized void clearPendingIncomingCallIfKey(String key) {
        if (pendingIncomingCall == null) return;
        if (key == null || key.equals(pendingIncomingCall.notifKey)) {
            pendingIncomingCall = null;
        }
    }

    public static synchronized void clearPendingIncomingCall() {
        pendingIncomingCall = null;
    }

    /**
     * Strictly allows active GSM InCall/Telecom UI packages ONLY.
     * NEVER allowlists com.android.contacts (which exposes Settings/Accounts/SMS on Huawei EMUI).
     */
    public static boolean isAllowedGsmCallPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        if ("com.android.contacts".equals(pkg)) return false;
        return "com.android.incallui".equals(pkg)
                || "com.android.server.telecom".equals(pkg)
                || "com.android.phone".equals(pkg)
                || "com.huawei.hwvoipservice".equals(pkg)
                || "com.samsung.android.incallui".equals(pkg)
                || "com.google.android.dialer".equals(pkg)
                || pkg.contains("incallui")
                || pkg.contains("telecom");
    }

    public static boolean isAllowedZaloCallComponent(String pkg, String cls, DeviceStore store) {
        if (!ZALO_PACKAGE.equals(pkg)) return false;
        if (store != null && !store.isAllowZaloCalls()) return false;
        if (cls == null || cls.isEmpty()) return false;
        String low = cls.toLowerCase(Locale.US);
        if (low.contains("maintab") || low.contains("chat") || low.contains("video")) {
            return false;
        }
        List<String> patterns = store != null ? store.getZaloCallClassPatterns() : null;
        if (patterns != null && !patterns.isEmpty()) {
            for (String pat : patterns) {
                if (pat != null && !pat.isEmpty() && low.contains(pat.toLowerCase(Locale.US))) {
                    return true;
                }
            }
        }
        return low.contains("zm.voip.ui.incall")
                || low.contains("zmincallactivity")
                || low.contains("groupcallactivity");
    }

    public static boolean isAllowedCallComponent(String pkg, String cls, DeviceStore store) {
        return isAllowedGsmCallPackage(pkg) || isAllowedZaloCallComponent(pkg, cls, store);
    }

    public static synchronized boolean isCurrentlyInGsmCall(String usageFgPkg) {
        if (isAllowedGsmCallPackage(usageFgPkg)) return true;
        long now = System.currentTimeMillis();
        if ((now - foregroundUpdatedMs) < 15000L && isAllowedGsmCallPackage(foregroundPkg)) {
            return usageFgPkg == null || usageFgPkg.isEmpty() || isAllowedGsmCallPackage(usageFgPkg);
        }
        return isInCallAnswerGrace("com.android.incallui") && isAllowedGsmCallPackage(usageFgPkg);
    }

    public static synchronized boolean isCurrentlyInZaloCall(String usageFgPkg, DeviceStore store) {
        if (store != null && !store.isAllowZaloCalls()) return false;
        if (!ZALO_PACKAGE.equals(usageFgPkg) && !ZALO_PACKAGE.equals(foregroundPkg)) {
            zaloCallSessionStartMs = 0L;
            return false;
        }
        if (ZALO_PACKAGE.equals(usageFgPkg) || usageFgPkg == null || usageFgPkg.isEmpty()) {
            if (isAllowedZaloCallComponent(foregroundPkg, foregroundCls, store)) {
                return true;
            }
            if (isInCallAnswerGrace(ZALO_PACKAGE)) {
                String low = foregroundCls != null ? foregroundCls.toLowerCase(Locale.US) : "";
                return !low.contains("maintab") && !low.contains("chat") && !low.contains("video");
            }
        }
        return false;
    }

    public static synchronized long getZaloCallElapsedSec() {
        if (zaloCallSessionStartMs <= 0L) return 0L;
        return Math.max(0L, (System.currentTimeMillis() - zaloCallSessionStartMs) / 1000L);
    }
}
