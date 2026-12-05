package com.gathin.tabletguard;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.accessibility.AccessibilityEvent;

import java.lang.ref.WeakReference;
import java.util.Locale;

/**
 * Strictly transparent AccessibilityService (canRetrieveWindowContent="false", TYPE_WINDOW_STATE_CHANGED ONLY).
 * Reads ONLY the foreground window package/class name — zero screen content, text, or keystrokes —
 * to intercept escape vectors (Settings, PackageInstaller, Play Store, OEM optimizers, Recents,
 * Notification/Quick Settings shade, Split-Screen/DeX, other launchers) in <50ms during Kids Mode.
 */
public final class TabletAccessibilityService extends AccessibilityService {

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static volatile WeakReference<TabletAccessibilityService> instanceRef = new WeakReference<>(null);
    private static volatile String lastObservedPkg = "";
    private static volatile String lastRecordedEscapeTarget = "";
    private static volatile long lastRecordedEscapeAtMs = 0L;
    private static volatile long lastEnforceAtMs = 0L;

    public static boolean isConnected() {
        return instanceRef.get() != null;
    }

    public static String getLastObservedPackage() {
        return lastObservedPkg;
    }

    public static boolean performHomeActionStatic() {
        TabletAccessibilityService svc = instanceRef.get();
        if (svc == null) return false;
        try {
            return svc.performGlobalAction(GLOBAL_ACTION_HOME);
        } catch (Throwable e) {
            return false;
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instanceRef = new WeakReference<>(this);
        Intent i = new Intent(this, TabletGuardService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try { startForegroundService(i); } catch (Throwable ignored) {}
        } else {
            try { startService(i); } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        CharSequence pkgCs = event.getPackageName();
        if (pkgCs == null) return;
        String pkg = pkgCs.toString();
        if (pkg.isEmpty()) return;

        lastObservedPkg = pkg;

        DeviceStore store = new DeviceStore(this);
        if (!store.isPaired() || !store.isSubscriptionActive() || store.isParentMode()) {
            return;
        }
        if (pkg.equals(getPackageName())) {
            return;
        }

        String cls = event.getClassName() != null ? event.getClassName().toString() : "";
        String clsLow = cls.toLowerCase(Locale.US);
        long now = System.currentTimeMillis();

        // 0. Respect SHA-256 verified OTA installer bypass and PIN-verified settings setup bypass first
        if (now < store.getUpdateBypassUntilMs() && UsageTracker.isInstallerPackage(pkg)) {
            return;
        }
        if (now < store.getSettingsBypassUntilMs()
                && (UsageTracker.isProtectedSystemOrEscapePackage(pkg) || "com.android.systemui".equals(pkg))) {
            return;
        }

        // 1. Collapse Notification / Quick Settings shade, Control Center, Recents, Taskbar, or Split-Screen divider
        if ("com.android.systemui".equals(pkg) || "com.huawei.controlcenter".equals(pkg)) {
            if ("com.huawei.controlcenter".equals(pkg) || (isInteractiveUnlocked() && isSystemUiEscapeWindow(clsLow))) {
                collapseShadeOrRecents(clsLow);
                recordAttemptDebounced(store, "Thanh thông báo / Đa nhiệm", now);
                notifyGuardEnforce(pkg, "Cài đặt nhanh / Đa nhiệm");
            }
            return;
        }

        // Allow active IME keyboards and phone calls
        if (UsageTracker.getEnabledInputMethodPackages(this).contains(pkg) || isPhoneCallPkg(pkg)) {
            return;
        }

        // 2. Block other launchers (including Stock Launcher Recents, Split-Screen & Samsung DeX)
        if (UsageTracker.getOtherLauncherPackages(this).contains(pkg)
                || clsLow.contains("recents")
                || clsLow.contains("overview")
                || clsLow.contains("splitscreen")
                || clsLow.contains("docked")) {
            returnToKidsHome(false);
            recordAttemptDebounced(store, "Màn hình chính khác / Đa nhiệm (" + pkg + ")", now);
            notifyGuardEnforce(pkg, "Màn hình khác");
            return;
        }

        // 3. Block OEM Settings, PackageInstaller, PermissionController, Play Store, Files, Optimizers
        if (UsageTracker.isProtectedSystemOrEscapePackage(pkg)) {
            returnToKidsHome(true);
            recordAttemptDebounced(store, UsageTracker.getAppLabel(this, pkg) + " (" + pkg + ")", now);
            notifyGuardEnforce(pkg, UsageTracker.getAppLabel(this, pkg));
            return;
        }

        // 4. Enforce lock / bedtime / time-up / app blacklist / strict whitelist immediately
        boolean tempUnlocked = now < store.getTempUnlockUntilMs();
        if (store.isManualLocked()
                || (!tempUnlocked && (store.isCurrentlyBedtime() || store.getRemainingSec() <= 0))) {
            returnToKidsHome(false);
            notifyGuardEnforce(pkg, UsageTracker.getAppLabel(this, pkg));
            return;
        }

        if (!tempUnlocked && !UsageTracker.getAlwaysAllowedSystemPackages(this).contains(pkg)) {
            boolean allowedTool = (store.isToolEnabled("calculator", true) && pkg.contains("calculator"))
                    || (store.isToolEnabled("camera", false) && pkg.contains("camera"))
                    || (store.isToolEnabled("clock", true) && (pkg.contains("deskclock") || pkg.contains("clock")));
            if (!allowedTool) {
                boolean blocked = store.isStrictWhitelist()
                        ? !store.getAllowedPackages().contains(pkg)
                        : store.getBlockedPackages().contains(pkg);
                if (blocked) {
                    returnToKidsHome(false);
                    notifyGuardEnforce(pkg, UsageTracker.getAppLabel(this, pkg));
                }
            }
        }
    }

    private boolean isInteractiveUnlocked() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            boolean on = pm == null || pm.isInteractive();
            boolean locked = km != null && km.isKeyguardLocked();
            return on && !locked;
        } catch (Throwable e) {
            return true;
        }
    }

    private static boolean isSystemUiEscapeWindow(String clsLow) {
        if (clsLow.isEmpty()) return false;
        if (clsLow.contains("volume") || clsLow.contains("toast") || clsLow.contains("keyguard")
                || clsLow.contains("bouncer") || clsLow.contains("screenshot")
                || clsLow.contains("lockscreen") || clsLow.contains("pip")) {
            return false;
        }
        return clsLow.contains("shade")
                || clsLow.contains("notificationshade")
                || clsLow.contains("notificationpanel")
                || clsLow.contains("qs")
                || clsLow.contains("qspanel")
                || clsLow.contains("quicksettings")
                || clsLow.contains("statusbar")
                || clsLow.contains("recents")
                || clsLow.contains("overview")
                || clsLow.contains("taskbar")
                || clsLow.contains("split")
                || clsLow.contains("splitscreen")
                || clsLow.contains("docked")
                || clsLow.contains("divider")
                || clsLow.contains("globalactions")
                || clsLow.contains("powermenu")
                || clsLow.contains("devicecontrols")
                || clsLow.contains("dashboard")
                || "android.widget.framelayout".equals(clsLow);
    }

    private void collapseShadeOrRecents(String clsLow) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    && !clsLow.contains("recents")
                    && !clsLow.contains("overview")) {
                performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
            } else {
                try {
                    @SuppressWarnings("deprecation")
                    Intent close = new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
                    sendBroadcast(close);
                } catch (Throwable ignored) {}
                performGlobalAction(GLOBAL_ACTION_BACK);
                if (clsLow.contains("recents") || clsLow.contains("overview")
                        || clsLow.contains("split") || clsLow.contains("docked")) {
                    returnToKidsHome(false);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void returnToKidsHome(boolean includeBack) {
        if (includeBack) {
            try { performGlobalAction(GLOBAL_ACTION_BACK); } catch (Throwable ignored) {}
        }
        boolean defaultHome = UsageTracker.isDefaultHomeLauncher(this);
        if (defaultHome) {
            try { performGlobalAction(GLOBAL_ACTION_HOME); } catch (Throwable ignored) {}
        }
        bringKidsHomeToFront();
        if (!defaultHome) {
            MAIN_HANDLER.postDelayed(() -> {
                DeviceStore st = new DeviceStore(this);
                if (!st.isPaired() || !st.isSubscriptionActive() || st.isParentMode()) return;
                String cur = lastObservedPkg;
                if (!cur.isEmpty() && !cur.equals(getPackageName())
                        && (UsageTracker.getOtherLauncherPackages(this).contains(cur)
                        || UsageTracker.isProtectedSystemOrEscapePackage(cur))) {
                    dispatchKidsHomeActivity();
                }
            }, 160L);
        }
    }

    private void bringKidsHomeToFront() {
        long now = System.currentTimeMillis();
        if (now - lastEnforceAtMs < 100L) return;
        lastEnforceAtMs = now;
        dispatchKidsHomeActivity();
    }

    private void dispatchKidsHomeActivity() {
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra(MainActivity.EXTRA_ENTER_KIDS_MODE, true);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        } catch (Throwable ignored) {}
    }

    private void notifyGuardEnforce(String pkg, String label) {
        try {
            Intent i = new Intent(this, TabletGuardService.class);
            i.setAction(TabletGuardService.ACTION_ENFORCE_ESCAPE);
            i.putExtra("pkg", pkg);
            i.putExtra("label", label);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(i);
            } else {
                startService(i);
            }
        } catch (Throwable ignored) {}
    }

    private static void recordAttemptDebounced(DeviceStore store, String target, long now) {
        if (target.equals(lastRecordedEscapeTarget) && (now - lastRecordedEscapeAtMs) < 1500L) {
            return;
        }
        lastRecordedEscapeTarget = target;
        lastRecordedEscapeAtMs = now;
        store.recordEscapeAttempt(target);
    }

    private static boolean isPhoneCallPkg(String pkg) {
        return pkg != null && (pkg.contains("incallui")
                || pkg.contains("telecom")
                || pkg.contains("dialer")
                || "com.android.phone".equals(pkg));
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        instanceRef = new WeakReference<>(null);
        super.onDestroy();
    }
}
