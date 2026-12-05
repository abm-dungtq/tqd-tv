package com.gathin.tabletguard;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.UserManager;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Official Device Admin & Device Owner Lock Task controller for TQD KidGuard Tablet.
 * Prevents unauthorized uninstallation in Kids Mode and enforces Lock Task Mode & User Restrictions
 * when provisioned as Device Owner.
 */
public final class TabletDeviceAdminReceiver extends DeviceAdminReceiver {

    public static ComponentName getComponentName(Context ctx) {
        return new ComponentName(ctx.getApplicationContext(), TabletDeviceAdminReceiver.class);
    }

    public static DevicePolicyManager getDpm(Context ctx) {
        if (ctx == null) return null;
        return (DevicePolicyManager) ctx.getApplicationContext().getSystemService(Context.DEVICE_POLICY_SERVICE);
    }

    public static boolean isDeviceAdmin(Context ctx) {
        try {
            DevicePolicyManager dpm = getDpm(ctx);
            return dpm != null && dpm.isAdminActive(getComponentName(ctx));
        } catch (Throwable e) {
            return false;
        }
    }

    public static boolean isDeviceOwner(Context ctx) {
        try {
            DevicePolicyManager dpm = getDpm(ctx);
            return dpm != null && dpm.isDeviceOwnerApp(ctx.getApplicationContext().getPackageName());
        } catch (Throwable e) {
            return false;
        }
    }

    public static boolean isInLockTaskMode(Context ctx) {
        try {
            ActivityManager am = (ActivityManager) ctx.getApplicationContext().getSystemService(Context.ACTIVITY_SERVICE);
            return am != null && am.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE;
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * Applies or relaxes Device Owner Lock Task whitelist & restrictions.
     * In Kids Mode (when paired & not parent mode), locks down system escape vectors.
     * In Parent Mode (unlocked via parent PIN), relaxes restrictions for maintenance.
     */
    public static void syncDeviceOwnerPolicy(Context ctx, DeviceStore store, boolean kidsModeActive, boolean lockedNow) {
        if (!isDeviceOwner(ctx)) return;
        DevicePolicyManager dpm = getDpm(ctx);
        if (dpm == null) return;
        ComponentName cn = getComponentName(ctx);

        try {
            if (kidsModeActive) {
                Set<String> pkgs = new LinkedHashSet<>();
                pkgs.add(ctx.getPackageName());
                if (!lockedNow && store != null) {
                    boolean strict = store.isStrictWhitelist();
                    Set<String> allowed = store.getAllowedPackages();
                    Set<String> blocked = store.getBlockedPackages();
                    List<UsageTracker.AppItem> installed = UsageTracker.getInstalledLaunchableApps(ctx);
                    for (UsageTracker.AppItem item : installed) {
                        if (UsageTracker.isProtectedSystemOrEscapePackage(item.pkg)) continue;
                        if (strict) {
                            if (allowed.contains(item.pkg)) pkgs.add(item.pkg);
                        } else if (!blocked.contains(item.pkg)) {
                            pkgs.add(item.pkg);
                        }
                    }
                    // Include enabled utility/IME packages if not locked
                    pkgs.addAll(UsageTracker.getEnabledInputMethodPackages(ctx));
                }
                dpm.setLockTaskPackages(cn, pkgs.toArray(new String[0]));

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    dpm.setLockTaskFeatures(cn, DevicePolicyManager.LOCK_TASK_FEATURE_NONE);
                }

                applyUserRestrictions(dpm, cn, true);
            } else {
                dpm.setLockTaskPackages(cn, new String[0]);
                applyUserRestrictions(dpm, cn, false);
            }
        } catch (Throwable ignored) {}
    }

    private static void applyUserRestrictions(DevicePolicyManager dpm, ComponentName cn, boolean add) {
        List<String> restrictions = new ArrayList<>();
        restrictions.add(UserManager.DISALLOW_SAFE_BOOT);
        restrictions.add(UserManager.DISALLOW_UNINSTALL_APPS);
        restrictions.add(UserManager.DISALLOW_ADD_USER);
        restrictions.add(UserManager.DISALLOW_APPS_CONTROL);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            restrictions.add(UserManager.DISALLOW_CONFIG_DATE_TIME);
        }
        for (String r : restrictions) {
            try {
                if (add) {
                    dpm.addUserRestriction(cn, r);
                } else {
                    dpm.clearUserRestriction(cn, r);
                }
            } catch (Throwable ignored) {}
        }
    }

    public static void ensureLockTaskStarted(Activity activity) {
        if (activity == null || !isDeviceOwner(activity)) return;
        try {
            DevicePolicyManager dpm = getDpm(activity);
            if (dpm != null && dpm.isLockTaskPermitted(activity.getPackageName()) && !isInLockTaskMode(activity)) {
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

    public static void deactivateDeviceAdmin(Context ctx) {
        try {
            DevicePolicyManager dpm = getDpm(ctx);
            if (dpm == null) return;
            ComponentName cn = getComponentName(ctx);
            if (dpm.isDeviceOwnerApp(ctx.getPackageName())) {
                applyUserRestrictions(dpm, cn, false);
                dpm.setLockTaskPackages(cn, new String[0]);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    dpm.clearDeviceOwnerApp(ctx.getPackageName());
                }
            } else if (dpm.isAdminActive(cn)) {
                dpm.removeActiveAdmin(cn);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public CharSequence onDisableRequested(Context context, Intent intent) {
        if (context != null) {
            DeviceStore store = new DeviceStore(context);
            if (store.isPaired() && !store.isParentMode() && System.currentTimeMillis() >= store.getSettingsBypassUntilMs()) {
                store.recordEscapeAttempt("Tắt Device Admin");
            }
        }
        return "Cần nhập mã PIN Bố Mẹ trong TQD KidGuard trước khi tắt quyền bảo vệ chống gỡ.";
    }

    @Override
    public void onDisabled(Context context, Intent intent) {
        super.onDisabled(context, intent);
    }
}
