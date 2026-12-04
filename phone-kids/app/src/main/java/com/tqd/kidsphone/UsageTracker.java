package com.tqd.kidsphone;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Transparent screen-time & foreground package tracker built on Android's official UsageStatsManager.
 * Collects ONLY app package names and usage durations (never reads text, messages, or media content).
 */
public final class UsageTracker {

    public static final class AppItem {
        public final String pkg;
        public final String label;
        public final int minutes;

        public AppItem(String pkg, String label, int minutes) {
            this.pkg = pkg;
            this.label = label;
            this.minutes = minutes;
        }
    }

    public static final class DailySummary {
        public final int totalMinutes;
        public final List<AppItem> apps;

        public DailySummary(int totalMinutes, List<AppItem> apps) {
            this.totalMinutes = totalMinutes;
            this.apps = apps;
        }
    }

    private UsageTracker() {}

    @SuppressWarnings("deprecation")
    public static boolean hasUsageAccess(Context ctx) {
        try {
            AppOpsManager appOps = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
            if (appOps == null) return false;
            int mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable e) {
            return false;
        }
    }

    public static boolean canDrawOverlays(Context ctx) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx);
    }

    public static Set<String> getAlwaysAllowedSystemPackages(Context ctx) {
        Set<String> safe = new HashSet<>();
        safe.add(ctx.getPackageName());
        safe.add("com.android.systemui");
        safe.add("com.android.phone");
        safe.add("com.android.incallui");
        safe.add("com.android.server.telecom");
        safe.add("com.android.dialer");
        safe.add("com.android.contacts");
        safe.add("com.huawei.systemmanager");
        try {
            InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                for (InputMethodInfo info : imm.getEnabledInputMethodList()) {
                    safe.add(info.getPackageName());
                }
            }
        } catch (Throwable ignored) {}
        return safe;
    }

    public static Set<String> getOtherLauncherPackages(Context ctx) {
        Set<String> out = new HashSet<>();
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent homeIntent = new Intent(Intent.ACTION_MAIN);
            homeIntent.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> resolved = pm.queryIntentActivities(homeIntent, 0);
            String selfPkg = ctx.getPackageName();
            for (ResolveInfo ri : resolved) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (pkg != null && !pkg.equals(selfPkg) && !"com.android.settings".equals(pkg)) {
                    out.add(pkg);
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static ComponentName getStockLauncherComponent(Context ctx) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent homeIntent = new Intent(Intent.ACTION_MAIN);
            homeIntent.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> resolved = pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY);
            if (resolved == null || resolved.isEmpty()) {
                resolved = pm.queryIntentActivities(homeIntent, 0);
            }
            String selfPkg = ctx.getPackageName();
            for (ResolveInfo ri : resolved) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (pkg != null && !pkg.equals(selfPkg) && !"com.android.settings".equals(pkg)) {
                    return new ComponentName(pkg, ri.activityInfo.name);
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static boolean isDefaultHomeLauncher(Context ctx) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent homeIntent = new Intent(Intent.ACTION_MAIN);
            homeIntent.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null && ctx.getPackageName().equals(ri.activityInfo.packageName);
        } catch (Throwable e) {
            return false;
        }
    }

    public static List<AppItem> getInstalledLaunchableApps(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(mainIntent, 0);
        Map<String, String> seen = new HashMap<>();
        String selfPkg = ctx.getPackageName();

        for (ResolveInfo ri : resolved) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg == null || pkg.equals(selfPkg) || seen.containsKey(pkg)) continue;
            if ("com.android.settings".equals(pkg)) continue;
            CharSequence lbl = ri.loadLabel(pm);
            seen.put(pkg, lbl != null ? lbl.toString() : pkg);
        }

        List<AppItem> out = new ArrayList<>();
        for (Map.Entry<String, String> e : seen.entrySet()) {
            out.add(new AppItem(e.getKey(), e.getValue(), 0));
        }
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    public static String getAppLabel(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return "";
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence cs = pm.getApplicationLabel(ai);
            return cs != null ? cs.toString() : pkg;
        } catch (Throwable e) {
            return pkg;
        }
    }

    public static String getForegroundPackage(Context ctx) {
        if (!hasUsageAccess(ctx)) return "";
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return "";
            long now = System.currentTimeMillis();
            UsageEvents events = usm.queryEvents(now - 20000L, now);
            if (events == null) return "";
            UsageEvents.Event ev = new UsageEvents.Event();
            String lastPkg = "";
            while (events.hasNextEvent()) {
                events.getNextEvent(ev);
                int t = ev.getEventType();
                if (t == UsageEvents.Event.MOVE_TO_FOREGROUND
                        || (Build.VERSION.SDK_INT >= 29 && t == UsageEvents.Event.ACTIVITY_RESUMED)) {
                    if (ev.getPackageName() != null) lastPkg = ev.getPackageName();
                }
            }
            return lastPkg;
        } catch (Throwable e) {
            return "";
        }
    }

    public static DailySummary collectDailyUsage(Context ctx) {
        List<AppItem> list = new ArrayList<>();
        if (!hasUsageAccess(ctx)) return new DailySummary(0, list);
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return new DailySummary(0, list);

            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            long start = cal.getTimeInMillis();
            long now = System.currentTimeMillis();

            Map<String, UsageStats> agg = usm.queryAndAggregateUsageStats(start, now);
            if (agg == null) return new DailySummary(0, list);

            Set<String> excluded = getAlwaysAllowedSystemPackages(ctx);
            int totalMin = 0;

            for (UsageStats st : agg.values()) {
                String pkg = st.getPackageName();
                if (pkg == null || excluded.contains(pkg) || pkg.contains("launcher")) continue;
                int mins = (int) (st.getTotalTimeInForeground() / 60000L);
                if (mins > 0) {
                    totalMin += mins;
                    list.add(new AppItem(pkg, getAppLabel(ctx, pkg), mins));
                }
            }
            Collections.sort(list, (a, b) -> Integer.compare(b.minutes, a.minutes));
            if (list.size() > 30) list = list.subList(0, 30);
            return new DailySummary(totalMin, list);
        } catch (Throwable e) {
            return new DailySummary(0, list);
        }
    }
}
