package com.tqd.kidsphone;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;

import java.util.List;
import java.util.Locale;

/**
 * Transparent official AccessibilityService reacting in <50ms to foreground window package changes ONLY.
 * Strictly sets canRetrieveWindowContent="false" and never reads user text, keystrokes, or notifications.
 */
public final class KioskAccessibilityService extends AccessibilityService {

    private DeviceStore store;
    private KeyguardManager keyguardManager;
    private long lastHomeDispatchMs = 0L;
    private long lastRecordedAtMs = 0L;
    private String lastRecordedTarget = "";
    private long lastServiceNudgeMs = 0L;

    public static boolean isServiceEnabled(Context ctx) {
        try {
            AccessibilityManager am = (AccessibilityManager) ctx.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (am != null) {
                List<AccessibilityServiceInfo> list = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
                String selfPkg = ctx.getPackageName();
                String svcName = KioskAccessibilityService.class.getName();
                for (AccessibilityServiceInfo info : list) {
                    if (info == null || info.getResolveInfo() == null || info.getResolveInfo().serviceInfo == null) continue;
                    ServiceInfo si = info.getResolveInfo().serviceInfo;
                    if (selfPkg.equals(si.packageName) && svcName.equals(si.name)) {
                        return true;
                    }
                }
            }
            int enabled = Settings.Secure.getInt(ctx.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 0);
            if (enabled == 1) {
                String flat = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
                if (flat != null) {
                    String full = ctx.getPackageName() + "/" + KioskAccessibilityService.class.getName();
                    String shortName = ctx.getPackageName() + "/." + KioskAccessibilityService.class.getSimpleName();
                    return flat.contains(full) || flat.contains(shortName);
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        store = new DeviceStore(this);
        keyguardManager = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        notifyUiUpdated();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        if (store == null) store = new DeviceStore(this);
        if (keyguardManager == null) {
            keyguardManager = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        }

        if (!store.isPaired() || !store.isSubscriptionActive() || store.isParentMode()) return;

        CharSequence pkgCs = event.getPackageName();
        String pkg = pkgCs != null ? pkgCs.toString().trim() : "";
        if (pkg.isEmpty()) return;

        CharSequence clsCs = event.getClassName();
        String cls = clsCs != null ? clsCs.toString().trim() : "";
        String clsLow = cls.toLowerCase(Locale.US);

        CallStateTracker.onForegroundWindow(pkg, cls, store);
        if (pkg.equals(getPackageName())) {
            nudgeGuardService(KidsGuardService.ACTION_CALL_STATE_CHANGED, null);
            return;
        }
        long now = System.currentTimeMillis();

        // Allow verified OTA PackageInstaller window during active update bypass
        if (now < store.getUpdateBypassUntilMs() && UsageTracker.isInstallerPackage(pkg)) {
            return;
        }

        // Allow PIN-verified setup inside Settings / protected system apps during temporary bypass
        if (now < store.getSettingsBypassUntilMs()
                && (UsageTracker.isProtectedSystemOrEscapePackage(pkg) || "com.android.systemui".equals(pkg))) {
            return;
        }

        // Allow brief system runtime permission prompt (CAMERA / CALL_PHONE) triggered inside KidGuard
        if (now < store.getCameraPermBypassUntilMs()
                && ("com.android.permissioncontroller".equals(pkg)
                || "com.google.android.permissioncontroller".equals(pkg)
                || "com.android.packageinstaller".equals(pkg))) {
            return;
        }

        // 1. Block SystemUI Recents / Notification Shade / Quick Settings / Split-Screen dock & Huawei Control Center
        if ("com.android.systemui".equals(pkg)) {
            boolean keyguardLocked = keyguardManager != null && keyguardManager.isKeyguardLocked();
            if (!keyguardLocked && isSystemUiEscapeWindow(clsLow)) {
                collapseShadeAndReturnHome(pkg + ":" + shortClassName(cls));
            }
            return;
        }
        if ("com.huawei.controlcenter".equals(pkg)) {
            collapseShadeAndReturnHome(pkg);
            return;
        }

        // 2. Immediately block protected OEM Settings, PackageInstallers, SecurityCenter, SystemManager,
        //    PermissionController, PlayStore, DocumentsUI, Recents, or other Home Launchers
        if (UsageTracker.isProtectedSystemOrEscapePackage(pkg)
                || UsageTracker.getOtherLauncherPackages(this).contains(pkg)
                || isRecentsOrSplitWindow(clsLow)) {
            blockEscapeAndReturnHome(pkg, null);
            return;
        }

        // 3. Enforce hard lock (manual lock / bedtime / quota == 0) & blocked/non-whitelisted user apps immediately
        boolean tempUnlocked = now < store.getTempUnlockUntilMs();
        if (CallStateTracker.isAllowedCallComponent(pkg, cls, store)) {
            nudgeGuardService(KidsGuardService.ACTION_CALL_STATE_CHANGED, null);
            return;
        }
        if (CallStateTracker.ZALO_PACKAGE.equals(pkg)
                && store.isAllowZaloCalls()
                && CallStateTracker.isInCallAnswerGrace(CallStateTracker.ZALO_PACKAGE)
                && !clsLow.contains("maintab")
                && !clsLow.contains("chat")
                && !clsLow.contains("video")) {
            nudgeGuardService(KidsGuardService.ACTION_CALL_STATE_CHANGED, null);
            return;
        }
        if (UsageTracker.isSafeUtilitySystemPackage(this, pkg)) {
            return;
        }

        boolean hardLocked = store.isManualLocked()
                || (!tempUnlocked && (store.isCurrentlyBedtime() || store.getRemainingSec() <= 0));
        if (hardLocked) {
            blockAppAndTriggerLockOverlay(pkg, "");
            return;
        }

        if (!tempUnlocked) {
            boolean allowedByTool = (store.isToolEnabled("calculator", true) && pkg.contains("calculator"))
                    || (store.isToolEnabled("clock", true) && (pkg.contains("deskclock") || pkg.contains("clock")));
            if (!allowedByTool) {
                boolean blocked = store.isStrictWhitelist()
                        ? !store.getAllowedPackages().contains(pkg)
                        : store.getBlockedPackages().contains(pkg);
                if (blocked) {
                    blockAppAndTriggerLockOverlay(pkg, pkg);
                }
            }
        }
    }

    @Override
    public void onInterrupt() {
    }

    private static boolean isRecentsOrSplitWindow(String clsLow) {
        return clsLow.contains("recents")
                || clsLow.contains("overview")
                || clsLow.contains("splitscreen")
                || clsLow.contains("docked");
    }

    private static boolean isSystemUiEscapeWindow(String clsLow) {
        if (clsLow.isEmpty()) return false;
        if (clsLow.contains("volume") || clsLow.contains("keyguard") || clsLow.contains("bouncer")
                || clsLow.contains("screenshot") || clsLow.contains("lockscreen")
                || clsLow.contains("pip") || clsLow.contains("toast")) {
            return false;
        }
        return isRecentsOrSplitWindow(clsLow)
                || "android.widget.framelayout".equals(clsLow)
                || clsLow.contains("statusbar")
                || clsLow.contains("notificationshade")
                || clsLow.contains("notificationpanel")
                || clsLow.contains("quicksettings")
                || clsLow.contains("qspanel")
                || clsLow.contains("controlcenter")
                || clsLow.contains("shade")
                || clsLow.contains("hwstatusbar")
                || clsLow.contains("superstatusbar");
    }

    private void collapseShadeAndReturnHome(String targetLabel) {
        recordEscapeDebounced(targetLabel);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
        } else {
            try {
                @SuppressWarnings("deprecation")
                Intent close = new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
                sendBroadcast(close);
            } catch (Throwable ignored) {}
            performGlobalAction(GLOBAL_ACTION_BACK);
        }
        performGlobalAction(GLOBAL_ACTION_HOME);
        bringKidsHomeToFront();
        nudgeGuardService(KidsGuardService.ACTION_ESCAPE_BLOCKED, "com.android.systemui");
    }

    private void blockEscapeAndReturnHome(String pkg, String lockPkg) {
        recordEscapeDebounced(pkg);
        performGlobalAction(GLOBAL_ACTION_HOME);
        bringKidsHomeToFront();
        nudgeGuardService(KidsGuardService.ACTION_ESCAPE_BLOCKED, lockPkg != null ? lockPkg : pkg);
    }

    private void blockAppAndTriggerLockOverlay(String pkg, String blockedPkgForOverlay) {
        performGlobalAction(GLOBAL_ACTION_HOME);
        bringKidsHomeToFront();
        nudgeGuardService(KidsGuardService.ACTION_EVALUATE_NOW, blockedPkgForOverlay);
    }

    private void bringKidsHomeToFront() {
        long now = System.currentTimeMillis();
        if (now - lastHomeDispatchMs < 150L) return;
        lastHomeDispatchMs = now;
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        } catch (Throwable ignored) {}
    }

    private void nudgeGuardService(String action, String pkgExtra) {
        long now = System.currentTimeMillis();
        if (now - lastServiceNudgeMs < 200L) return;
        lastServiceNudgeMs = now;
        try {
            Intent svc = new Intent(this, KidsGuardService.class);
            svc.setAction(action);
            if (pkgExtra != null && !pkgExtra.isEmpty()) {
                svc.putExtra(KidsGuardService.EXTRA_BLOCKED_PKG, pkgExtra);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svc);
            } else {
                startService(svc);
            }
        } catch (Throwable ignored) {}
    }

    private void recordEscapeDebounced(String target) {
        long now = System.currentTimeMillis();
        if (target != null && target.equals(lastRecordedTarget) && (now - lastRecordedAtMs) < 1200L) {
            return;
        }
        lastRecordedTarget = target != null ? target : "";
        lastRecordedAtMs = now;
        store.recordEscapeAttempt(lastRecordedTarget);
    }

    private static String shortClassName(String cls) {
        if (cls == null || cls.isEmpty()) return "";
        int dot = cls.lastIndexOf('.');
        return dot >= 0 && dot + 1 < cls.length() ? cls.substring(dot + 1) : cls;
    }

    private void notifyUiUpdated() {
        try {
            Intent i = new Intent(KidsGuardService.ACTION_UPDATE_UI);
            i.setPackage(getPackageName());
            sendBroadcast(i);
        } catch (Throwable ignored) {}
    }
}
