package com.gathin.tabletguard;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Transparent foreground service (350ms guard loop) synchronizing policy, usage durations,
 * kioskHealth telemetry, and parent commands with https://tv.tqd.me.
 */
public final class TabletGuardService extends Service {

    public static final String ACTION_SYNC_NOW = "com.gathin.tabletguard.SYNC_NOW";
    public static final String ACTION_TEST_LOCK = "com.gathin.tabletguard.TEST_LOCK";
    public static final String ACTION_ENTER_KIDS_MODE = "com.gathin.tabletguard.ENTER_KIDS_MODE";
    public static final String ACTION_ENTER_PARENT_MODE = "com.gathin.tabletguard.ENTER_PARENT_MODE";
    public static final String ACTION_ENFORCE_ESCAPE = "com.gathin.tabletguard.ENFORCE_ESCAPE";
    public static final String ACTION_UPDATE_UI = "com.gathin.tabletguard.UI_UPDATED";
    public static final String ACTION_LOCK_TASK_SYNC = "com.gathin.tabletguard.LOCK_TASK_SYNC";
    public static final String ACTION_HOME_RESUMED = "com.gathin.tabletguard.HOME_RESUMED";

    private static final String CHANNEL_ID = "tqd_tablet_guard_channel";
    private static final int NOTIF_ID = 3101;
    private static final long GUARD_LOOP_MS = 350L;

    private DeviceStore store;
    private LockOverlayManager overlay;
    private PowerManager powerManager;
    private KeyguardManager keyguardManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService netExecutor = Executors.newSingleThreadExecutor();

    private volatile boolean running = false;
    private volatile long lastSyncCallMs = 0L;
    private volatile long lastUsageCollectMs = 0L;
    private volatile long lastBringHomeMs = 0L;
    private volatile long lastDoSyncMs = 0L;
    private volatile long lastEscapeRecordMs = 0L;
    private volatile String lastEscapeRecordPkg = "";
    private volatile long continuousActiveMs = 0L;
    private volatile long lastTickMs = 0L;
    private volatile long lastEyeCareBannerMs = 0L;
    private volatile long lastReportedReqId = 0L;
    private volatile long secondAccMs = 0L;
    private volatile String activeSessionPkg = "";
    private volatile long activeSessionStartMs = 0L;
    private volatile long lastAppSwitchSyncMs = 0L;
    private volatile long lastNotifUpdateMs = 0L;
    private volatile int lastBannerReleaseCode = 0;

    private final Runnable tickTask = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            evaluateState();
            long now = System.currentTimeMillis();
            if (now - lastSyncCallMs >= 5000L) {
                lastSyncCallMs = now;
                triggerSyncAsync();
            }
            mainHandler.postDelayed(this, GUARD_LOOP_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        store = new DeviceStore(this);
        powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        keyguardManager = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        overlay = new LockOverlayManager(this, store, new LockOverlayManager.Listener() {
            @Override
            public void onPinUnlocked(boolean enteredParentMode) {
                if (enteredParentMode) {
                    syncDeviceOwnerAndLockTask(false, false);
                }
                updateNotification();
                notifyUiUpdated();
                triggerSyncAsync();
            }

            @Override
            public void onRequestSent(String statusText) {
                notifyUiUpdated();
            }
        });
        ensureNotificationChannel();
        startForegroundCompat();
        running = true;
        lastTickMs = System.currentTimeMillis();
        netExecutor.execute(() -> {
            ApiClient.registerDevice(store);
            triggerSyncAsync();
        });
        mainHandler.post(tickTask);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String act = intent.getAction();
            if (ACTION_SYNC_NOW.equals(act)) {
                triggerSyncAsync();
            } else if (ACTION_TEST_LOCK.equals(act)) {
                store.setParentMode(false);
                store.setTempUnlockUntilMs(0L);
                store.setManualLocked(true, "Kiểm tra màn hình khóa PIN phụ huynh");
                evaluateState();
            } else if (ACTION_ENTER_KIDS_MODE.equals(act)) {
                enterKidsModeNow(false);
            } else if (ACTION_ENTER_PARENT_MODE.equals(act)) {
                enterParentModeNow(true);
            } else if (ACTION_ENFORCE_ESCAPE.equals(act)) {
                String pkg = intent.getStringExtra("pkg");
                String label = intent.getStringExtra("label");
                handleAccessibilityEnforce(pkg, label);
            } else if (ACTION_HOME_RESUMED.equals(act)) {
                overlay.hideHomeShield();
                if (!isEffectivelyLockedNow()) {
                    evaluateState();
                }
            }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        mainHandler.removeCallbacks(tickTask);
        overlay.setStatusBarShieldEnabled(false);
        overlay.hideHomeShield();
        overlay.hideLock();
        overlay.hideBanner();
        netExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void handleAccessibilityEnforce(String pkg, String label) {
        if (!store.isPaired() || !store.isSubscriptionActive() || store.isParentMode()) return;
        evaluateState();
        if (pkg != null && !pkg.isEmpty()) {
            if (isEffectivelyLockedNow()) {
                String msg = store.isManualLocked()
                        ? (store.getLockReason().isEmpty() ? "🔒 Bố mẹ đang khóa máy tính bảng" : store.getLockReason())
                        : (store.isCurrentlyBedtime() ? "🌙 Đang trong giờ đi ngủ" : "⏳ Đã hết thời gian sử dụng hôm nay");
                overlay.showLock(msg, pkg, label);
            } else if (UsageTracker.getOtherLauncherPackages(this).contains(pkg)) {
                if (!UsageTracker.isDefaultHomeLauncher(this)) {
                    overlay.showHomeShield();
                }
                bringKidsHomeToFront();
            } else if (UsageTracker.isProtectedSystemOrEscapePackage(pkg)) {
                overlay.showLock("🔐 Nhập PIN Bố Mẹ để mở Cài đặt", pkg, label != null ? label : "Cài đặt hệ thống");
            } else if (!"com.android.systemui".equals(pkg)) {
                String msg = store.isStrictWhitelist() ? "🛡️ Ứng dụng chưa được bố mẹ mở" : "🚫 Ứng dụng đang tạm khóa";
                overlay.showLock(msg, pkg, label);
            }
        }
        triggerSyncAsync();
    }

    private void enterKidsModeNow(boolean bringHome) {
        store.setParentMode(false);
        syncDeviceOwnerAndLockTask(true, isEffectivelyLockedNow());
        updateNotification();
        notifyUiUpdated();
        if (bringHome) bringKidsHomeToFront();
        triggerSyncAsync();
    }

    private void enterParentModeNow(boolean launchStockHome) {
        store.setParentMode(true);
        store.setManualLocked(false, "");
        store.setCountdownEndMs(0L);
        overlay.setStatusBarShieldEnabled(false);
        overlay.hideHomeShield();
        overlay.hideLock();
        syncDeviceOwnerAndLockTask(false, false);
        updateNotification();
        notifyUiUpdated();
        if (launchStockHome) {
            ComponentName stock = UsageTracker.getStockLauncherComponent(this);
            if (stock != null) {
                try {
                    Intent hi = new Intent(Intent.ACTION_MAIN);
                    hi.addCategory(Intent.CATEGORY_HOME);
                    hi.setComponent(stock);
                    hi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                    startActivity(hi);
                } catch (Throwable ignored) {}
            }
        }
        triggerSyncAsync();
    }

    private void syncDeviceOwnerAndLockTask(boolean kidsActive, boolean lockedNow) {
        TabletDeviceAdminReceiver.syncDeviceOwnerPolicy(this, store, kidsActive, lockedNow);
        Intent lt = new Intent(ACTION_LOCK_TASK_SYNC);
        lt.setPackage(getPackageName());
        lt.putExtra("kidsActive", kidsActive);
        sendBroadcast(lt);
    }

    private boolean isEffectivelyLockedNow() {
        long now = System.currentTimeMillis();
        boolean tempUnlocked = now < store.getTempUnlockUntilMs();
        return store.isManualLocked() || (!tempUnlocked && (store.isCurrentlyBedtime() || store.getRemainingSec() <= 0));
    }

    private void performSafeHomeAction() {
        if (UsageTracker.isDefaultHomeLauncher(this)) {
            TabletAccessibilityService.performHomeActionStatic();
        }
    }

    private void bringKidsHomeToFront() {
        long now = System.currentTimeMillis();
        if (now - lastBringHomeMs < 150L) return;
        lastBringHomeMs = now;
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra(MainActivity.EXTRA_ENTER_KIDS_MODE, true);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        } catch (Throwable ignored) {}
    }

    private void ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID,
                        "TQD KidGuard Tablet Trạng thái",
                        NotificationManager.IMPORTANCE_LOW
                );
                ch.setDescription("Hiển thị chế độ Trẻ em/Bố Mẹ và thời gian còn lại trên máy tính bảng");
                nm.createNotificationChannel(ch);
            }
        }
    }

    private Notification buildNotification() {
        boolean parentMode = store.isParentMode();
        Intent openIntent = new Intent(this, MainActivity.class);
        if (parentMode) {
            openIntent.putExtra(MainActivity.EXTRA_ENTER_KIDS_MODE, true);
        }
        openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                this,
                parentMode ? 1 : 0,
                openIntent,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                        ? (PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)
                        : PendingIntent.FLAG_UPDATE_CURRENT
        );

        String title;
        String text;
        if (parentMode) {
            title = "👨‍👩‍👧 Đang ở Màn hình Bố Mẹ";
            text = "Chạm vào đây để bật lại Màn hình Trẻ em";
        } else {
            title = "🛡️ TQD KidGuard Tablet — Màn hình Trẻ em";
            int remSec = store.getRemainingSec();
            String remLabel = remSec >= 60 ? ((remSec / 60) + " phút") : (remSec + " giây");
            text = store.isPaired()
                    ? ("Còn lại " + remLabel + " • " + store.getOwnerName())
                    : ("Chưa ghép nối • Mã của máy: " + store.getPairingCode());
        }

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .setOngoing(true)
                .setContentIntent(pi);
        return b.build();
    }

    private void startForegroundCompat() {
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private void updateNotification() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification());
        } catch (Throwable ignored) {}
    }

    private int readBatteryPercent() {
        try {
            Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bat == null) return -1;
            int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level >= 0 && scale > 0) return (level * 100) / scale;
        } catch (Throwable ignored) {}
        return -1;
    }

    private boolean isScreenInteractiveUnlocked() {
        boolean on = powerManager == null || powerManager.isInteractive();
        boolean keyguard = keyguardManager != null && keyguardManager.isKeyguardLocked();
        return on && !keyguard;
    }

    private static boolean isPhoneCallPkg(String pkg) {
        return pkg != null && (pkg.contains("incallui")
                || pkg.contains("telecom")
                || pkg.contains("dialer")
                || "com.android.phone".equals(pkg));
    }

    private void recordEscapeDebounced(String pkg, String label, long now) {
        if (pkg.equals(lastEscapeRecordPkg) && (now - lastEscapeRecordMs) < 1500L) {
            return;
        }
        lastEscapeRecordPkg = pkg;
        lastEscapeRecordMs = now;
        store.recordEscapeAttempt(label);
    }

    private JSONObject buildKioskHealthJson() {
        JSONObject kh = new JSONObject();
        try {
            boolean isDo = TabletDeviceAdminReceiver.isDeviceOwner(this);
            boolean isAdmin = TabletDeviceAdminReceiver.isDeviceAdmin(this);
            boolean hasA11y = TabletAccessibilityService.isConnected();
            boolean isHome = UsageTracker.isDefaultHomeLauncher(this);
            boolean hasUsage = UsageTracker.hasUsageAccess(this);
            boolean hasOverlay = UsageTracker.canDrawOverlays(this);
            boolean canInstall = AppUpdater.canRequestPackageInstalls(this);

            int tier = isDo ? 3 : ((hasA11y && isAdmin) ? 2 : 1);

            kh.put("kioskTier", tier);
            kh.put("isDeviceOwner", isDo);
            kh.put("isDeviceAdmin", isAdmin);
            kh.put("hasAccessibility", hasA11y);
            kh.put("isDefaultHome", isHome);
            kh.put("hasUsageAccess", hasUsage);
            kh.put("hasOverlay", hasOverlay);
            kh.put("canInstallUpdates", canInstall);
            kh.put("escapeAttemptsToday", store.getEscapeAttemptsToday());
            kh.put("lastEscapeAttempt", store.getLastEscapeAttempt());
            kh.put("lastEscapeAt", store.getLastEscapeAt());
        } catch (Throwable ignored) {}
        return kh;
    }

    private void evaluateState() {
        long now = System.currentTimeMillis();
        long delta = Math.max(0L, Math.min(5000L, now - lastTickMs));
        lastTickMs = now;

        if (now - lastUsageCollectMs >= 10000L) {
            lastUsageCollectMs = now;
            UsageTracker.DailySummary summary = UsageTracker.collectDailyUsage(this);
            if (summary.totalMinutes > 0 || !UsageTracker.hasUsageAccess(this)) {
                store.setUsedTodayMin(summary.totalMinutes);
            }
        }

        boolean screenOn = isScreenInteractiveUnlocked();
        String fgPkg = UsageTracker.getForegroundPackage(this);
        if (fgPkg.isEmpty() && TabletAccessibilityService.isConnected()) {
            fgPkg = TabletAccessibilityService.getLastObservedPackage();
        }
        if (!screenOn) {
            activeSessionPkg = "";
            activeSessionStartMs = 0L;
        } else if (!fgPkg.isEmpty() && !fgPkg.equals(activeSessionPkg) && !"com.android.systemui".equals(fgPkg)) {
            activeSessionPkg = fgPkg;
            activeSessionStartMs = now;
            if (now - lastAppSwitchSyncMs >= 2000L && store.isPaired() && !store.isParentMode()) {
                lastAppSwitchSyncMs = now;
                triggerSyncAsync();
            }
        }

        boolean kidsActive = store.isPaired() && store.isSubscriptionActive() && !store.isParentMode();

        if (!kidsActive) {
            overlay.setStatusBarShieldEnabled(false);
            overlay.hideHomeShield();
            overlay.hideLock();
            if (now - lastDoSyncMs >= 8000L) {
                lastDoSyncMs = now;
                TabletDeviceAdminReceiver.syncDeviceOwnerPolicy(this, store, false, false);
            }
            return;
        }

        boolean installerAllowed = !fgPkg.isEmpty()
                && UsageTracker.isInstallerPackage(fgPkg)
                && now < store.getUpdateBypassUntilMs();
        boolean settingsAllowed = !fgPkg.isEmpty()
                && UsageTracker.isSettingsOrAdminPackage(fgPkg)
                && now < store.getSettingsBypassUntilMs();
        if (installerAllowed) {
            overlay.setStatusBarShieldEnabled(false);
            overlay.hideHomeShield();
            overlay.hideLock();
            return;
        }

        overlay.setStatusBarShieldEnabled(screenOn && !settingsAllowed);

        if (now - lastDoSyncMs >= 4000L) {
            lastDoSyncMs = now;
            syncDeviceOwnerAndLockTask(true, isEffectivelyLockedNow());
        }

        if (screenOn && !store.isManualLocked() && !overlay.isLockVisible() && !overlay.isHomeShieldVisible() && !isPhoneCallPkg(fgPkg)) {
            secondAccMs += delta;
            if (secondAccMs >= 1000L) {
                int decSec = (int) (secondAccMs / 1000L);
                secondAccMs %= 1000L;
                int remBefore = store.getRemainingSec();
                int remAfter = store.decrementRemainingSec(decSec);
                store.incrementUsedActiveSec(decSec);
                if ((remBefore / 60) != (remAfter / 60) || now - lastNotifUpdateMs >= 10000L) {
                    lastNotifUpdateMs = now;
                    updateNotification();
                    notifyUiUpdated();
                }
            }
        } else {
            secondAccMs = 0L;
        }

        long cdEnd = store.getCountdownEndMs();
        if (cdEnd > 0L && now >= cdEnd) {
            store.setCountdownEndMs(0L);
            store.setManualLocked(true, "Đã hết thời gian hẹn giờ của bố mẹ");
        }

        boolean tempUnlocked = now < store.getTempUnlockUntilMs();
        Set<String> safePkgs = UsageTracker.getAlwaysAllowedSystemPackages(this);

        // Eye-care 20-20-20 reminder while using allowed apps
        if (screenOn && !fgPkg.isEmpty() && !safePkgs.contains(fgPkg) && !overlay.isLockVisible() && !overlay.isHomeShieldVisible() && store.isEyeCareEnabled()) {
            continuousActiveMs += delta;
            long eyeMs = store.getEyeCareIntervalMin() * 60000L;
            if (continuousActiveMs >= eyeMs && now - lastEyeCareBannerMs >= eyeMs) {
                lastEyeCareBannerMs = now;
                continuousActiveMs = 0L;
                overlay.showBanner(
                        "👀 Nghỉ mắt 20 giây nhé con!",
                        "Con đã dùng máy tính bảng " + store.getEyeCareIntervalMin() + " phút rồi, hãy nhìn ra xa 6 mét để bảo vệ mắt.",
                        "#1E3A8A",
                        12000L
                );
            }
        } else if (fgPkg.equals(getPackageName()) || overlay.isLockVisible() || overlay.isHomeShieldVisible() || !screenOn) {
            continuousActiveMs = 0L;
        }

        if (store.isManualLocked()) {
            if (!fgPkg.isEmpty() && !fgPkg.equals(getPackageName()) && !isPhoneCallPkg(fgPkg) && !"com.android.systemui".equals(fgPkg)) {
                performSafeHomeAction();
                bringKidsHomeToFront();
            }
            String msg = store.getLockReason().isEmpty() ? "Bố mẹ đang khóa máy tính bảng tạm thời" : store.getLockReason();
            overlay.showLock(msg, "", "");
            return;
        }

        // Prevent switching to stock Home launcher or Samsung DeX without parent PIN
        if (!fgPkg.isEmpty() && UsageTracker.getOtherLauncherPackages(this).contains(fgPkg)) {
            overlay.hideLock();
            if (!overlay.isHomeShieldVisible()) {
                recordEscapeDebounced(fgPkg, "Màn hình chính khác (" + fgPkg + ")", now);
            }
            if (!UsageTracker.isDefaultHomeLauncher(this)) {
                overlay.showHomeShield();
            }
            performSafeHomeAction();
            bringKidsHomeToFront();
            return;
        }

        // Protect OEM Settings, PackageInstaller, PermissionController, Play Store, Files, Optimizers
        if (!fgPkg.isEmpty() && UsageTracker.canDrawOverlays(this) && UsageTracker.hasUsageAccess(this)) {
            if (!settingsAllowed && UsageTracker.isProtectedSystemOrEscapePackage(fgPkg)) {
                String label = UsageTracker.getAppLabel(this, fgPkg);
                recordEscapeDebounced(fgPkg, label + " (" + fgPkg + ")", now);
                performSafeHomeAction();
                bringKidsHomeToFront();
                overlay.showLock("🔐 Nhập PIN Bố Mẹ để mở Cài đặt", fgPkg, label);
                return;
            }
        }

        if (!tempUnlocked && store.isCurrentlyBedtime()) {
            if (!fgPkg.isEmpty() && !fgPkg.equals(getPackageName()) && !isPhoneCallPkg(fgPkg) && !"com.android.systemui".equals(fgPkg)) {
                performSafeHomeAction();
                bringKidsHomeToFront();
            }
            overlay.showLock("🌙 Đang trong giờ đi ngủ", "", "");
            return;
        }

        if (!tempUnlocked && store.getRemainingSec() <= 0) {
            if (!fgPkg.isEmpty() && !fgPkg.equals(getPackageName()) && !isPhoneCallPkg(fgPkg) && !"com.android.systemui".equals(fgPkg)) {
                performSafeHomeAction();
                bringKidsHomeToFront();
            }
            overlay.showLock("⏳ Đã hết thời gian sử dụng hôm nay", "", "");
            return;
        }

        if (!tempUnlocked && !fgPkg.isEmpty() && !safePkgs.contains(fgPkg)) {
            boolean allowedByTool = (store.isToolEnabled("calculator", true) && fgPkg.contains("calculator"))
                    || (store.isToolEnabled("camera", false) && fgPkg.contains("camera"))
                    || (store.isToolEnabled("clock", true) && (fgPkg.contains("deskclock") || fgPkg.contains("clock")));
            if (!allowedByTool) {
                if (store.isStrictWhitelist()) {
                    Set<String> allowed = store.getAllowedPackages();
                    if (!allowed.contains(fgPkg)) {
                        overlay.showLock("🛡️ Ứng dụng chưa được bố mẹ mở", fgPkg, UsageTracker.getAppLabel(this, fgPkg));
                        return;
                    }
                } else if (store.getBlockedPackages().contains(fgPkg)) {
                    overlay.showLock("🚫 Ứng dụng đang tạm khóa", fgPkg, UsageTracker.getAppLabel(this, fgPkg));
                    return;
                }
            }
        }

        overlay.hideLock();
        overlay.hideHomeShield();
    }

    private void triggerSyncAsync() {
        netExecutor.execute(() -> {
            if (!running) return;
            boolean screenOn = isScreenInteractiveUnlocked();
            String rawFg = UsageTracker.getForegroundPackage(this);
            String curPkg = !rawFg.isEmpty() ? rawFg : activeSessionPkg;
            String curLabel = UsageTracker.getAppLabel(this, curPkg);
            String curCategory = UsageTracker.classifyCategory(this, curPkg);
            int curSessionSec = (!curPkg.isEmpty() && curPkg.equals(activeSessionPkg) && activeSessionStartMs > 0L)
                    ? (int) Math.max(0L, (System.currentTimeMillis() - activeSessionStartMs) / 1000L)
                    : 0;
            UsageTracker.DailySummary summary = UsageTracker.collectDailyUsage(this);
            List<UsageTracker.AppItem> installed = UsageTracker.getInstalledLaunchableApps(this);
            List<UsageTracker.SessionItem> recentSessions = UsageTracker.collectRecentSessions(this, 25);
            int battery = readBatteryPercent();

            JSONObject res = ApiClient.syncDevice(
                    store,
                    battery,
                    overlay.isLockVisible() || store.isManualLocked(),
                    curPkg,
                    curLabel,
                    curCategory,
                    curSessionSec,
                    screenOn,
                    summary.totalMinutes,
                    summary.apps,
                    installed,
                    recentSessions,
                    AppUpdater.getInstalledVersionCode(this),
                    AppUpdater.getInstalledVersionName(this),
                    AppUpdater.canRequestPackageInstalls(this),
                    store.getUpdateStatus(),
                    buildKioskHealthJson()
            );
            if (res == null || !res.optBoolean("ok", false)) return;

            boolean wasPaired = store.isPaired();
            boolean nowPaired = res.optBoolean("paired", false);
            store.setLastSyncAtMs(System.currentTimeMillis());
            store.setPaired(nowPaired);
            if (!wasPaired && nowPaired) {
                store.setParentMode(false);
                store.setTempUnlockUntilMs(0L);
                if (store.getRemainingSec() <= 0) {
                    store.setRemainingSec(res.optInt("dailyLimitMin", 120) * 60);
                }
            }
            store.setOwnerName(res.optString("ownerName", "Bố Mẹ"));
            store.setOwnerAvatar(res.optString("ownerAvatar", ""));
            store.setDeviceName(res.optString("deviceName", store.getDeviceName()));
            store.setChildName(res.optString("childName", ""));
            store.setChildAvatar(res.optString("childAvatar", ""));
            store.setPinCode(res.optString("pinCode", store.getPinCode()));
            store.setDailyLimitMin(res.optInt("dailyLimitMin", 120));
            store.setSubscriptionActive(res.optBoolean("subscriptionActive", true));
            store.setPolicyJson(res.optJSONObject("policy"));
            store.setRewardsSummary(res.optJSONArray("openRewards"));

            JSONObject rel = res.optJSONObject("latestRelease");
            if (rel != null) {
                int relCode = rel.optInt("versionCode", 0);
                String relName = rel.optString("versionName", "");
                String relUrl = rel.optString("apkUrl", "");
                String relSha = rel.optString("sha256", "");
                String relNotes = rel.optString("releaseNotes", "");
                store.setLatestVersionCode(relCode);
                store.setLatestVersionName(relName);
                store.setLatestApkUrl(relUrl);
                store.setLatestApkSha256(relSha);
                store.setLatestReleaseNotes(relNotes);

                int instCode = AppUpdater.getInstalledVersionCode(this);
                if (relCode > instCode) {
                    if ("up_to_date".equals(store.getUpdateStatus())) {
                        store.setUpdateStatus("available");
                    }
                    boolean silentAutoInstall = TabletDeviceAdminReceiver.isDeviceOwner(this);
                    AppUpdater.checkAndDownloadAsync(this, store, silentAutoInstall, () -> {
                        notifyUiUpdated();
                        if ("ready".equals(store.getUpdateStatus()) && relCode > lastBannerReleaseCode) {
                            lastBannerReleaseCode = relCode;
                            overlay.showBanner(
                                    "🚀 Có bản cập nhật v" + relName,
                                    "Đã tải sẵn! Bấm nút Cập nhật trên màn hình chính hoặc đợi bố mẹ kích hoạt.",
                                    "#1D4ED8",
                                    6000L
                            );
                        }
                    });
                } else {
                    store.setUpdateStatus("up_to_date");
                    AppUpdater.clearAllCachedApks(this);
                }
            }

            JSONObject latestReq = res.optJSONObject("latestRequest");
            if (latestReq != null) {
                long rId = latestReq.optLong("id", 0L);
                String st = latestReq.optString("status", "");
                if (rId >= lastReportedReqId) {
                    lastReportedReqId = rId;
                    if ("approved".equals(st)) {
                        store.setLastRequestState("approved", "✅ Bố mẹ đã duyệt +" + latestReq.optInt("grantedMinutes", 15) + " phút!");
                    } else if ("rejected".equals(st)) {
                        String pNote = latestReq.optString("parentNote", "");
                        store.setLastRequestState("rejected", pNote.isEmpty() ? "❌ Bố mẹ chưa đồng ý lúc này" : ("❌ " + pNote));
                    } else if ("pending".equals(st)) {
                        store.setLastRequestState("pending", "⏳ Đang chờ bố mẹ duyệt trên tv.tqd.me...");
                    }
                    overlay.updateRequestStatusText();
                }
            } else if ("pending".equals(store.getLastRequestStatus())) {
                store.setLastRequestState("", "");
                overlay.updateRequestStatusText();
            }

            JSONArray cmds = res.optJSONArray("commands");
            if (cmds != null) {
                for (int i = 0; i < cmds.length(); i++) {
                    JSONObject c = cmds.optJSONObject(i);
                    if (c != null) handleRemoteCommand(c);
                }
            }

            updateNotification();
            notifyUiUpdated();
        });
    }

    private void handleRemoteCommand(JSONObject cmd) {
        String type = cmd.optString("commandType", "");
        JSONObject p = cmd.optJSONObject("payload");
        if (p == null) p = new JSONObject();

        switch (type) {
            case "lock":
                store.setParentMode(false);
                store.setTempUnlockUntilMs(0L);
                store.setCountdownEndMs(0L);
                store.setManualLocked(true, p.optString("message", "Bố mẹ đã khóa máy tính bảng từ xa"));
                syncDeviceOwnerAndLockTask(true, true);
                break;

            case "unlock": {
                store.setManualLocked(false, "");
                store.setCountdownEndMs(0L);
                store.setTempUnlockUntilMs(0L);
                if (store.getRemainingSec() <= 0 && p.optInt("minutes", 0) > 0) {
                    store.setRemainingSec(p.optInt("minutes", 15) * 60);
                }
                final String msg = p.optString("message", "Con có thể sử dụng máy tính bảng lại rồi.");
                mainHandler.post(() -> {
                    overlay.hideLock();
                    evaluateState();
                    overlay.showBanner("🔓 Bố mẹ đã mở khóa!", msg, "#166534", 5000L);
                });
                break;
            }

            case "enter_kids_mode":
                mainHandler.post(() -> {
                    enterKidsModeNow(true);
                    overlay.showBanner("🛡️ Đã bật Màn hình Trẻ em", "Máy tính bảng đã chuyển về chế độ Trẻ em.", "#1D4ED8", 4000L);
                });
                break;

            case "enter_parent_mode":
                mainHandler.post(() -> {
                    enterParentModeNow(true);
                    overlay.showBanner("👨‍👩‍👧 Đã bật Màn hình Bố Mẹ", "Bố mẹ có thể dùng máy tính bảng bình thường.", "#166534", 4500L);
                });
                break;

            case "set_remaining_time": {
                int mins = Math.max(0, Math.min(720, p.optInt("minutes", 0)));
                store.setTempUnlockUntilMs(0L);
                store.setCountdownEndMs(0L);
                store.setManualLocked(mins == 0, mins == 0 ? p.optString("message", "Đã hết thời gian sử dụng") : "");
                store.setRemainingSec(mins * 60);
                final String msg = p.optString("message", "Bố mẹ đã đặt thời gian còn lại: " + mins + " phút.");
                mainHandler.post(() -> {
                    evaluateState();
                    updateNotification();
                    notifyUiUpdated();
                    if (mins > 0) {
                        overlay.hideLock();
                        overlay.showBanner("⏱️ Đã chỉnh thời gian: " + mins + " phút", msg, "#1D4ED8", 5500L);
                    }
                });
                break;
            }

            case "grant_time": {
                int mins = Math.max(5, p.optInt("minutes", 15));
                String mode = p.optString("mode", "add");
                store.setTempUnlockUntilMs(0L);
                store.setManualLocked(false, "");
                store.setCountdownEndMs(0L);
                if ("set".equals(mode)) {
                    store.setRemainingSec(mins * 60);
                } else {
                    store.addRemainingSec(mins * 60);
                }
                final int remNowMin = Math.max(1, (store.getRemainingSec() + 59) / 60);
                final String bannerTitle = "set".equals(mode)
                        ? ("✅ Bố mẹ đã đặt còn " + mins + " phút!")
                        : ("🎁 Bố mẹ đã duyệt thêm +" + mins + " phút!");
                final String msg = p.optString("message", "Thời gian còn lại hiện là " + remNowMin + " phút.");
                mainHandler.post(() -> {
                    overlay.hideLock();
                    evaluateState();
                    updateNotification();
                    notifyUiUpdated();
                    overlay.showBanner(bannerTitle, msg, "#15803D", 6000L);
                });
                break;
            }

            case "reward_time": {
                int mins = Math.max(5, p.optInt("minutes", 15));
                store.setTempUnlockUntilMs(0L);
                store.addRemainingSec(mins * 60);
                store.setManualLocked(false, "");
                final String msg = p.optString("message", "Con được thưởng +" + mins + " phút!");
                mainHandler.post(() -> {
                    overlay.hideLock();
                    evaluateState();
                    updateNotification();
                    notifyUiUpdated();
                    overlay.showBanner("🏆 Thưởng hoàn thành nhiệm vụ!", msg, "#1D4ED8", 7000L);
                });
                break;
            }

            case "timer": {
                int mins = Math.max(1, p.optInt("minutes", 5));
                store.setCountdownEndMs(System.currentTimeMillis() + mins * 60000L);
                overlay.showBanner("⏱️ Bố mẹ hẹn giờ " + mins + " phút", p.optString("message", "Máy tính bảng sẽ tự khóa sau " + mins + " phút."), "#B45309", 7000L);
                break;
            }

            case "message": {
                String msg = p.optString("message", "");
                if (!msg.isEmpty()) {
                    boolean rej = p.optBoolean("rejected", false);
                    overlay.showBanner(rej ? "💬 Phản hồi của Bố Mẹ" : "💌 Lời nhắn từ Bố Mẹ", msg, rej ? "#991B1B" : "#1E40AF", 8000L);
                }
                break;
            }

            case "update_pin": {
                String newPin = p.optString("newPin", "");
                if (!newPin.isEmpty()) store.setPinCode(newPin);
                break;
            }

            case "update_app": {
                int verCode = p.optInt("versionCode", store.getLatestVersionCode());
                String verName = p.optString("versionName", store.getLatestVersionName());
                String apkUrl = p.optString("apkUrl", store.getLatestApkUrl());
                String sha = p.optString("sha256", store.getLatestApkSha256());
                if (verCode > 0) store.setLatestVersionCode(verCode);
                if (!verName.isEmpty()) store.setLatestVersionName(verName);
                if (!apkUrl.isEmpty()) store.setLatestApkUrl(apkUrl);
                if (!sha.isEmpty()) store.setLatestApkSha256(sha);

                if (verCode <= AppUpdater.getInstalledVersionCode(this)) {
                    store.setUpdateStatus("up_to_date");
                    notifyUiUpdated();
                    break;
                }
                overlay.showBanner(
                        "⬇️ Đang cập nhật TQD KidGuard v" + verName,
                        "Đang tải và xác thực gói cài đặt...",
                        "#1D4ED8",
                        5000L
                );
                AppUpdater.checkAndDownloadAsync(this, store, true, () -> {
                    notifyUiUpdated();
                    if ("need_permission".equals(store.getUpdateStatus())) {
                        overlay.showBanner(
                                "⚙️ Cần cấp quyền cài đặt ứng dụng",
                                "Mở TQD KidGuard → bấm 'Cấp quyền Tự động cập nhật' để hoàn tất nâng cấp v" + verName,
                                "#B45309",
                                8000L
                        );
                    }
                });
                break;
            }

            case "update_policy":
                if (p.has("dailyLimitMin")) store.setDailyLimitMin(p.optInt("dailyLimitMin", 120));
                if (p.has("policy")) store.setPolicyJson(p.optJSONObject("policy"));
                syncDeviceOwnerAndLockTask(!store.isParentMode() && store.isPaired() && store.isSubscriptionActive(), isEffectivelyLockedNow());
                break;

            default:
                break;
        }
    }

    private void notifyUiUpdated() {
        Intent i = new Intent(ACTION_UPDATE_UI);
        i.setPackage(getPackageName());
        sendBroadcast(i);
    }
}
