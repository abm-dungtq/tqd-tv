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
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Transparent screen-time & foreground package tracker built on Android's official UsageStatsManager.
 * Collects ONLY app package names and usage durations (never reads text, messages, or media content).
 */
public final class UsageTracker {

    private static final Set<String> PROTECTED_ESCAPE_PACKAGES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            // Samsung One UI
            "com.samsung.android.lool",
            "com.samsung.android.packageinstaller",
            "com.samsung.android.forest",
            "com.sec.android.app.launcher",
            "com.sec.android.app.desktoplauncher",
            "com.samsung.android.sm.devicesecurity",
            "com.samsung.android.app.appsedge",
            "com.samsung.android.app.cocktailbarservice",
            "com.sec.android.app.samsungapps",
            "com.sec.android.app.myfiles",
            "com.samsung.android.app.galaxyfinder",
            "com.samsung.android.bixby.agent",
            // Xiaomi MIUI / HyperOS
            "com.miui.securitycenter",
            "com.miui.packageinstaller",
            "com.miui.home",
            "com.miui.cleanmaster",
            "com.miui.powerkeeper",
            "com.lbe.security.miui",
            "com.xiaomi.misettings",
            "com.miui.securitycore",
            "com.mi.android.globallauncher",
            "com.xiaomi.market",
            "com.xiaomi.mipicks",
            "com.mi.android.globalFileexplorer",
            // OPPO / Realme / OnePlus ColorOS
            "com.coloros.safecenter",
            "com.oplus.safecenter",
            "com.coloros.securitypermission",
            "com.oplus.securitypermission",
            "com.oppo.launcher",
            "com.oplus.appdetail",
            "com.coloros.packageinstaller",
            "com.coloros.smartsidebar",
            "com.oplus.smartsidebar",
            "com.heytap.market",
            "com.oppo.market",
            "com.coloros.filemanager",
            "com.oneplus.filemanager",
            // Vivo / iQOO FuntouchOS
            "com.iqoo.secure",
            "com.vivo.permissionmanager",
            "com.bbk.launcher2",
            "com.vivo.packageinstaller",
            "com.vivo.appstore",
            "com.android.filemanager",
            // Huawei EMUI / HarmonyOS
            "com.huawei.systemmanager",
            "com.huawei.android.launcher",
            "com.huawei.appmarket",
            "com.huawei.parentcontrol",
            "com.huawei.hwstartupguide",
            "com.huawei.android.packageinstaller",
            "com.huawei.controlcenter",
            "com.huawei.hwdockbar",
            "com.huawei.ohos.hiwindow",
            "com.huawei.ohos.famanager",
            "com.huawei.android.internal.app",
            "com.huawei.filemanager",
            "com.huawei.privatespace",
            "com.huawei.securitymgr",
            "com.huawei.search",
            "com.huawei.hiassistant",
            "com.huawei.browser",
            // Amazon Fire OS
            "com.amazon.firelauncher",
            "com.amazon.settings",
            "com.amazon.venezia",
            "com.amazon.cloud9",
            "com.amazon.tahoe",
            "com.amazon.dee.app",
            "com.amazon.alexa.multimodal.gemini",
            // Lenovo Tab (ZUI)
            "com.tblenovo.launcher",
            "com.zui.launcher",
            "com.zui.safecenter",
            // Google / Stock Android
            "com.android.settings",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.vending",
            "com.android.documentsui",
            "com.google.android.documentsui",
            "com.android.google.wellbeing",
            "com.google.android.apps.wellbeing",
            "com.android.shell",
            "com.google.android.apps.nexuslauncher",
            "com.android.launcher3",
            "com.google.android.tvlauncher",
            "com.google.android.googlequicksearchbox"
    )));

    private static final Set<String> INSTALLER_PACKAGES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller",
            "com.oplus.appdetail",
            "com.coloros.packageinstaller",
            "com.vivo.packageinstaller",
            "com.huawei.android.packageinstaller"
    )));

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

    public static final class SessionItem {
        public final String pkg;
        public final String label;
        public final String category;
        public final long startedAt;
        public final int durationSec;

        public SessionItem(String pkg, String label, String category, long startedAt, int durationSec) {
            this.pkg = pkg;
            this.label = label;
            this.category = category;
            this.startedAt = startedAt;
            this.durationSec = durationSec;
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

    public static Set<String> getEnabledInputMethodPackages(Context ctx) {
        Set<String> imes = new HashSet<>();
        try {
            InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                for (InputMethodInfo info : imm.getEnabledInputMethodList()) {
                    if (info != null && info.getPackageName() != null) {
                        imes.add(info.getPackageName());
                    }
                }
            }
        } catch (Throwable ignored) {}
        return imes;
    }

    public static Set<String> getAlwaysAllowedSystemPackages(Context ctx) {
        Set<String> safe = new HashSet<>();
        safe.add(ctx.getPackageName());
        safe.add("com.android.systemui");
        safe.add("com.android.phone");
        safe.add("com.android.incallui");
        safe.add("com.android.server.telecom");
        safe.add("com.android.dialer");
        safe.addAll(getEnabledInputMethodPackages(ctx));
        return safe;
    }

    public static boolean isProtectedSystemOrEscapePackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        return PROTECTED_ESCAPE_PACKAGES.contains(pkg);
    }

    public static boolean isInstallerPackage(String pkg) {
        return pkg != null && INSTALLER_PACKAGES.contains(pkg);
    }

    public static boolean isPhoneCallPackage(String pkg) {
        return pkg != null && (pkg.contains("incallui")
                || pkg.contains("telecom")
                || pkg.contains("dialer")
                || "com.android.phone".equals(pkg));
    }

    public static boolean isSafeUtilitySystemPackage(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        return getAlwaysAllowedSystemPackages(ctx).contains(pkg);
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
        Set<String> otherLaunchers = getOtherLauncherPackages(ctx);

        for (ResolveInfo ri : resolved) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg == null || pkg.equals(selfPkg) || seen.containsKey(pkg)) continue;
            if (isProtectedSystemOrEscapePackage(pkg) || otherLaunchers.contains(pkg)) continue;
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

    public static String classifyCategory(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return "app";
        String low = pkg.toLowerCase(Locale.US);
        if (low.contains("youtube") || low.contains("tiktok") || low.contains("musically")
                || low.contains("netflix") || low.contains("vieon") || low.contains("fptplay")
                || low.contains("vtv") || low.contains("tv360") || low.contains("zingtv")
                || low.contains("smarttube") || low.contains("video")) {
            return "video";
        }
        if (low.contains("freefire") || low.contains("roblox") || low.contains("minecraft")
                || low.contains("pubg") || low.contains("garena") || low.contains("ngoisao")
                || low.contains("lienquan") || low.contains("brawl") || low.contains("game")
                || low.contains("chess") || low.contains("craft") || low.contains("playgames")) {
            return "game";
        }
        if (low.contains("duolingo") || low.contains("vioedu") || low.contains("azota")
                || low.contains("olm") || low.contains("classroom") || low.contains("monkey")
                || low.contains("elsa") || low.contains("translate") || low.contains("khan")
                || low.contains("docs") || low.contains("acrobat") || low.contains("dictionary")) {
            return "study";
        }
        if (low.contains("facebook") || low.contains("orca") || low.contains("zalo")
                || low.contains("instagram") || low.contains("discord") || low.contains("telegram")
                || low.contains("snapchat") || low.contains("threads") || low.contains("viber")) {
            return "social";
        }
        if (low.contains("chrome") || low.contains("browser") || low.contains("firefox")
                || low.contains("opera") || low.contains("edgemicro") || low.contains("coccoc")
                || low.contains("ucmobile")) {
            return "browser";
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(pkg, 0);
                switch (ai.category) {
                    case ApplicationInfo.CATEGORY_GAME:
                        return "game";
                    case ApplicationInfo.CATEGORY_VIDEO:
                        return "video";
                    case ApplicationInfo.CATEGORY_SOCIAL:
                        return "social";
                    default:
                        break;
                }
            } catch (Throwable ignored) {}
        }
        return "app";
    }

    private static volatile String cachedFgPkg = "";

    public static String getForegroundPackage(Context ctx) {
        if (!hasUsageAccess(ctx)) return "";
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return "";
            long now = System.currentTimeMillis();
            String res = queryLastForeground(usm, now - 120000L, now);
            if (!res.isEmpty()) {
                cachedFgPkg = res;
                return res;
            }
            if (!cachedFgPkg.isEmpty()) {
                return cachedFgPkg;
            }
            res = queryLastForeground(usm, now - 2 * 3600000L, now);
            cachedFgPkg = res;
            return res;
        } catch (Throwable e) {
            return "";
        }
    }

    private static String queryLastForeground(UsageStatsManager usm, long begin, long end) {
        UsageEvents events = usm.queryEvents(begin, end);
        if (events == null) return "";
        UsageEvents.Event ev = new UsageEvents.Event();
        String lastPkg = "";
        while (events.hasNextEvent()) {
            events.getNextEvent(ev);
            int t = ev.getEventType();
            if (t == UsageEvents.Event.MOVE_TO_FOREGROUND
                    || (Build.VERSION.SDK_INT >= 29 && t == UsageEvents.Event.ACTIVITY_RESUMED)) {
                if (ev.getPackageName() != null) lastPkg = ev.getPackageName();
            } else if (t == 16) { // UsageEvents.Event.SCREEN_NON_INTERACTIVE
                lastPkg = "";
                cachedFgPkg = "";
            }
        }
        return lastPkg;
    }

    public static List<SessionItem> collectRecentSessions(Context ctx, int limit) {
        List<SessionItem> sessions = new ArrayList<>();
        if (!hasUsageAccess(ctx)) return sessions;
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return sessions;

            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            long start = cal.getTimeInMillis();
            long now = System.currentTimeMillis();

            UsageEvents events = usm.queryEvents(start, now);
            if (events == null) return sessions;

            Set<String> excluded = getAlwaysAllowedSystemPackages(ctx);
            UsageEvents.Event ev = new UsageEvents.Event();
            String openPkg = "";
            long openTs = 0L;

            while (events.hasNextEvent()) {
                events.getNextEvent(ev);
                int t = ev.getEventType();
                long ts = ev.getTimeStamp();
                String pkg = ev.getPackageName();
                boolean isFg = (t == UsageEvents.Event.MOVE_TO_FOREGROUND)
                        || (Build.VERSION.SDK_INT >= 29 && t == UsageEvents.Event.ACTIVITY_RESUMED);

                if (isFg && pkg != null && !pkg.isEmpty()) {
                    if (!openPkg.isEmpty() && !openPkg.equals(pkg)) {
                        appendOrMergeSession(ctx, sessions, excluded, openPkg, openTs, ts);
                        openPkg = pkg;
                        openTs = ts;
                    } else if (openPkg.isEmpty()) {
                        openPkg = pkg;
                        openTs = ts;
                    }
                } else if (t == 16 && !openPkg.isEmpty()) { // SCREEN_NON_INTERACTIVE
                    appendOrMergeSession(ctx, sessions, excluded, openPkg, openTs, ts);
                    openPkg = "";
                    openTs = 0L;
                }
            }

            if (!openPkg.isEmpty() && openTs > 0L && now > openTs) {
                appendOrMergeSession(ctx, sessions, excluded, openPkg, openTs, now);
            }

            Collections.reverse(sessions);
            if (sessions.size() > limit) {
                return new ArrayList<>(sessions.subList(0, limit));
            }
            return sessions;
        } catch (Throwable e) {
            return sessions;
        }
    }

    private static void appendOrMergeSession(
            Context ctx,
            List<SessionItem> list,
            Set<String> excluded,
            String pkg,
            long startMs,
            long endMs
    ) {
        if (pkg == null || pkg.isEmpty() || excluded.contains(pkg) || pkg.contains("launcher")) return;
        int durSec = (int) Math.max(0L, (endMs - startMs) / 1000L);
        if (durSec < 5) return;

        if (!list.isEmpty()) {
            SessionItem prev = list.get(list.size() - 1);
            long prevEnd = prev.startedAt + prev.durationSec * 1000L;
            if (prev.pkg.equals(pkg) && (startMs - prevEnd) <= 15000L) {
                int mergedSec = (int) Math.max(prev.durationSec, (endMs - prev.startedAt) / 1000L);
                list.set(list.size() - 1, new SessionItem(pkg, prev.label, prev.category, prev.startedAt, mergedSec));
                return;
            }
        }
        String label = getAppLabel(ctx, pkg);
        String category = classifyCategory(ctx, pkg);
        list.add(new SessionItem(pkg, label, category, startMs, durSec));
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
