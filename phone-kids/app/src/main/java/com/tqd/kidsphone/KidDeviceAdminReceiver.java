package com.tqd.kidsphone;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.UserManager;
import android.telecom.TelecomManager;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Transparent Device Admin & optional Device Owner receiver preventing unauthorized uninstallation
 * and managing official Android Lock Task Mode & security restrictions in Kids Mode.
 */
public final class KidDeviceAdminReceiver extends DeviceAdminReceiver {

    public static ComponentName getComponentName(Context ctx) {
        return new ComponentName(ctx.getApplicationContext(), KidDeviceAdminReceiver.class);
    }

    public static DevicePolicyManager getDpm(Context ctx) {
        return (DevicePolicyManager) ctx.getApplicationContext().getSystemService(Context.DEVICE_POLICY_SERVICE);
    }

    public static boolean isDeviceAdminActive(Context ctx) {
        try {
            DevicePolicyManager dpm = getDpm(ctx);
            return dpm != null && dpm.isAdminActive(getComponentName(ctx));
        } catch (Throwable e) {
            return false;
        }
    }

    public static boolean isDeviceOwnerActive(Context ctx) {
        try {
            DevicePolicyManager dpm = getDpm(ctx);
            return dpm != null && dpm.isDeviceOwnerApp(ctx.getPackageName());
        } catch (Throwable e) {
            return false;
        }
    }

    public static boolean shouldEnforceLockTask(Context ctx, DeviceStore store) {
        if (store == null || !isDeviceOwnerActive(ctx)) return false;
        if (!store.isPaired() || !store.isSubscriptionActive() || store.isParentMode()) return false;
        long now = System.currentTimeMillis();
        return now >= store.getSettingsBypassUntilMs() && now >= store.getUpdateBypassUntilMs();
    }

    public static boolean isInLockTaskMode(Context ctx) {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                return am.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE;
            }
            return am.isInLockTaskMode();
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * Applies Device Owner Lock Task packages/features and user restrictions for Kids Mode.
     * Returns a signature string of the applied policy so callers avoid redundant IPC writes.
     */
    public static String applyKidsDeviceOwnerPolicies(Context ctx, DeviceStore store) {
        if (!isDeviceOwnerActive(ctx)) return "";
        DevicePolicyManager dpm = getDpm(ctx);
        if (dpm == null) return "";
        ComponentName admin = getComponentName(ctx);

        try {
            dpm.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT);
            dpm.addUserRestriction(admin, UserManager.DISALLOW_UNINSTALL_APPS);
            dpm.addUserRestriction(admin, UserManager.DISALLOW_ADD_USER);
            dpm.addUserRestriction(admin, UserManager.DISALLOW_APPS_CONTROL);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                dpm.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_DATE_TIME);
                dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_NONE);
            }
        } catch (Throwable ignored) {}

        Set<String> pkgs = buildLockTaskPackageSet(ctx, store);
        String[] arr = pkgs.toArray(new String[0]);
        try {
            dpm.setLockTaskPackages(admin, arr);
        } catch (Throwable ignored) {}
        return pkgs.toString();
    }

    public static void clearKidsDeviceOwnerPolicies(Context ctx) {
        if (!isDeviceOwnerActive(ctx)) return;
        DevicePolicyManager dpm = getDpm(ctx);
        if (dpm == null) return;
        ComponentName admin = getComponentName(ctx);

        try { dpm.clearUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT); } catch (Throwable ignored) {}
        try { dpm.clearUserRestriction(admin, UserManager.DISALLOW_UNINSTALL_APPS); } catch (Throwable ignored) {}
        try { dpm.clearUserRestriction(admin, UserManager.DISALLOW_ADD_USER); } catch (Throwable ignored) {}
        try { dpm.clearUserRestriction(admin, UserManager.DISALLOW_APPS_CONTROL); } catch (Throwable ignored) {}
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try { dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_DATE_TIME); } catch (Throwable ignored) {}
        }
        try {
            dpm.setLockTaskPackages(admin, new String[0]);
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    public static boolean deactivateAdminForMaintenance(Context ctx) {
        try {
            DevicePolicyManager dpm = getDpm(ctx);
            if (dpm == null) return false;
            if (isDeviceOwnerActive(ctx)) {
                clearKidsDeviceOwnerPolicies(ctx);
                dpm.clearDeviceOwnerApp(ctx.getPackageName());
            } else if (isDeviceAdminActive(ctx)) {
                dpm.removeActiveAdmin(getComponentName(ctx));
            }
            notifyUiUpdated(ctx);
            return !isDeviceAdminActive(ctx) && !isDeviceOwnerActive(ctx);
        } catch (Throwable e) {
            return false;
        }
    }

    public static void startLockTaskIfPermitted(Activity activity, DeviceStore store) {
        if (activity == null || !shouldEnforceLockTask(activity, store)) return;
        try {
            applyKidsDeviceOwnerPolicies(activity, store);
            if (!isInLockTaskMode(activity)) {
                activity.startLockTask();
            }
        } catch (Throwable ignored) {}
    }

    public static void stopLockTaskSafely(Activity activity) {
        if (activity == null) return;
        try {
            if (isInLockTaskMode(activity)) {
                activity.stopLockTask();
            }
        } catch (Throwable ignored) {}
    }

    private static Set<String> buildLockTaskPackageSet(Context ctx, DeviceStore store) {
        Set<String> out = new LinkedHashSet<>();
        out.add(ctx.getPackageName());

        // Allow emergency/parent phone call handling (NEVER add com.android.contacts)
        out.add("com.android.phone");
        out.add("com.android.incallui");
        out.add("com.android.server.telecom");
        out.add("com.huawei.hwvoipservice");
        out.add("com.android.dialer");
        out.add("com.google.android.dialer");
        out.add("com.samsung.android.dialer");
        out.add("com.samsung.android.incallui");
        if (store != null && store.isAllowZaloCalls()) {
            out.add(CallStateTracker.ZALO_PACKAGE);
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                TelecomManager tm = (TelecomManager) ctx.getSystemService(Context.TELECOM_SERVICE);
                if (tm != null) {
                    String defDialer = tm.getDefaultDialerPackage();
                    if (defDialer != null && !defDialer.isEmpty() && !"com.android.contacts".equals(defDialer)) {
                        out.add(defDialer);
                    }
                }
            }
        } catch (Throwable ignored) {}

        // Always allow enabled keyboard IMEs
        for (String ime : UsageTracker.getEnabledInputMethodPackages(ctx)) {
            if (!UsageTracker.isProtectedSystemOrEscapePackage(ime)) {
                out.add(ime);
            }
        }

        if (store == null) return out;
        long now = System.currentTimeMillis();
        boolean tempUnlocked = now < store.getTempUnlockUntilMs();
        boolean deviceLocked = store.isManualLocked()
                || (!tempUnlocked && (store.isCurrentlyBedtime() || store.getRemainingSec() <= 0));
        if (deviceLocked) {
            return out;
        }

        Set<String> otherLaunchers = UsageTracker.getOtherLauncherPackages(ctx);
        boolean strict = store.isStrictWhitelist();
        Set<String> allowed = store.getAllowedPackages();
        Set<String> blocked = store.getBlockedPackages();

        for (UsageTracker.AppItem item : UsageTracker.getInstalledLaunchableApps(ctx)) {
            String pkg = item.pkg;
            if (pkg == null || pkg.isEmpty()) continue;
            if (UsageTracker.isProtectedSystemOrEscapePackage(pkg) || otherLaunchers.contains(pkg)) continue;
            if (tempUnlocked || (strict ? allowed.contains(pkg) : !blocked.contains(pkg))) {
                out.add(pkg);
            }
        }
        return out;
    }

    @Override
    public void onEnabled(Context context, Intent intent) {
        super.onEnabled(context, intent);
        if (context == null) return;
        DeviceStore store = new DeviceStore(context);
        if (shouldEnforceLockTask(context, store)) {
            applyKidsDeviceOwnerPolicies(context, store);
        }
        notifyUiUpdated(context);
    }

    @Override
    public void onDisabled(Context context, Intent intent) {
        super.onDisabled(context, intent);
        if (context != null) notifyUiUpdated(context);
    }

    @Override
    public CharSequence onDisableRequested(Context context, Intent intent) {
        return "Chú ý: Tắt Quyền quản trị thiết bị sẽ cho phép gỡ cài đặt TQD KidGuard. Chỉ bố mẹ mới được phép thực hiện thao tác này.";
    }

    private static void notifyUiUpdated(Context ctx) {
        try {
            Intent i = new Intent(KidsGuardService.ACTION_UPDATE_UI);
            i.setPackage(ctx.getPackageName());
            ctx.sendBroadcast(i);
        } catch (Throwable ignored) {}
    }
}
