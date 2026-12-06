package com.tqd.kidsphone;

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
 * Transparent foreground service synchronizing policy, usage durations, and parent commands with https://tv.tqd.me,
 * while keeping the Kids Home Screen active until unlocked via parent PIN or remote Parent Mode.
 */
public final class KidsGuardService extends Service {

    public static final String ACTION_SYNC_NOW = "com.tqd.kidsphone.SYNC_NOW";
    public static final String ACTION_TEST_LOCK = "com.tqd.kidsphone.TEST_LOCK";
    public static final String ACTION_ENTER_KIDS_MODE = "com.tqd.kidsphone.ENTER_KIDS_MODE";
    public static final String ACTION_ENTER_PARENT_MODE = "com.tqd.kidsphone.ENTER_PARENT_MODE";
    public static final String ACTION_EVALUATE_NOW = "com.tqd.kidsphone.EVALUATE_NOW";
    public static final String ACTION_ESCAPE_BLOCKED = "com.tqd.kidsphone.ESCAPE_BLOCKED";
    public static final String ACTION_INCOMING_CALL = "com.tqd.kidsphone.INCOMING_CALL";
    public static final String ACTION_CALL_STATE_CHANGED = "com.tqd.kidsphone.CALL_STATE_CHANGED";
    public static final String ACTION_UPDATE_UI = "com.tqd.kidsphone.UI_UPDATED";
    public static final String EXTRA_BLOCKED_PKG = "blocked_pkg";
    private static final String CHANNEL_ID = "tqd_kids_guard_channel";
    private static final int NOTIF_ID = 3001;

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
    private volatile String lastDeviceOwnerSig = "";
    private volatile long lastDeviceOwnerCheckMs = 0L;
    private volatile long lastEscapeSyncMs = 0L;
    private volatile long lastEscapeBannerMs = 0L;
    private volatile long lastSvcRecordedAtMs = 0L;
    private volatile String lastSvcRecordedTarget = "";
    private volatile boolean warned5MinCycle = false;
    private volatile boolean warned1MinCycle = false;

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
            mainHandler.postDelayed(this, 350L);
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
            public void onPinUnlocked() {
                if (store.isParentMode()) {
                    enterParentModeNow(false);
                    return;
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
            } else if (ACTION_EVALUATE_NOW.equals(act)) {
                evaluateState();
                String blockedPkg = intent.getStringExtra(EXTRA_BLOCKED_PKG);
                if (blockedPkg != null && !blockedPkg.isEmpty()
                        && store.isPaired() && store.isSubscriptionActive() && !store.isParentMode()
                        && UsageTracker.canDrawOverlays(this)) {
                    String reason = store.isStrictWhitelist()
                            ? "🛡️ Ứng dụng chưa được bố mẹ mở"
                            : "🚫 Ứng dụng đang tạm khóa";
                    overlay.showLock(reason, blockedPkg, UsageTracker.getAppLabel(this, blockedPkg));
                }
            } else if (ACTION_ESCAPE_BLOCKED.equals(act)) {
                evaluateState();
                long now = System.currentTimeMillis();
                if (now - lastEscapeBannerMs >= 3000L) {
                    lastEscapeBannerMs = now;
                    overlay.showBanner(
                            "🛡️ Đã chặn thoát Màn hình Trẻ em",
                            "Cần mã PIN phụ huynh để mở Cài đặt hoặc đổi màn hình chính.",
                            "#991B1B",
                            3500L
                    );
                }
                if (now - lastEscapeSyncMs >= 1500L) {
                    lastEscapeSyncMs = now;
                    triggerSyncAsync();
                }
                notifyUiUpdated();
            } else if (ACTION_INCOMING_CALL.equals(act)) {
                CallStateTracker.PendingIncomingCall pending = CallStateTracker.getPendingIncomingCall();
                if (pending != null && store.isPaired() && store.isSubscriptionActive() && !store.isParentMode()) {
                    overlay.showIncomingCallBanner(pending);
                } else {
                    overlay.hideIncomingCallBanner();
                }
            } else if (ACTION_CALL_STATE_CHANGED.equals(act)) {
                evaluateState();
            }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        mainHandler.removeCallbacks(tickTask);
        overlay.hideLock();
        overlay.hideBanner();
        overlay.hideIncomingCallBanner();
        overlay.hideStatusBarShield();
        netExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void enterKidsModeNow(boolean bringHome) {
        store.setParentMode(false);
        store.setSettingsBypassUntilMs(0L);
        lastDeviceOwnerSig = "";
        updateNotification();
        notifyUiUpdated();
        if (bringHome) bringKidsHomeToFront();
        triggerSyncAsync();
    }

    private void enterParentModeNow(boolean launchStockHome) {
        store.setParentMode(true);
        store.setManualLocked(false, "");
        store.setCountdownEndMs(0L);
        overlay.hideLock();
        overlay.hideIncomingCallBanner();
        overlay.hideStatusBarShield();
        KidDeviceAdminReceiver.clearKidsDeviceOwnerPolicies(this);
        lastDeviceOwnerSig = "CLEARED";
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

    private void bringKidsHomeToFront() {
        long now = System.currentTimeMillis();
        if (now - lastBringHomeMs < 300L) return;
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
                        "TQD KidGuard Trạng thái",
                        NotificationManager.IMPORTANCE_LOW
                );
                ch.setDescription("Hiển thị chế độ Trẻ em/Bố Mẹ và thời gian còn lại");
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
            title = "🛡️ TQD KidGuard — Màn hình Trẻ em";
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

    private void recordServiceEscapeDebounced(String target) {
        long now = System.currentTimeMillis();
        if (target != null && target.equals(lastSvcRecordedTarget) && (now - lastSvcRecordedAtMs) < 2000L) {
            return;
        }
        lastSvcRecordedTarget = target != null ? target : "";
        lastSvcRecordedAtMs = now;
        store.recordEscapeAttempt(lastSvcRecordedTarget);
    }

    private String computeDeviceOwnerPolicySig(long now) {
        boolean tempUnlocked = now < store.getTempUnlockUntilMs();
        boolean locked = store.isManualLocked()
                || (!tempUnlocked && (store.isCurrentlyBedtime() || store.getRemainingSec() <= 0));
        return locked + "|" + tempUnlocked + "|" + store.isStrictWhitelist()
                + "|" + store.isAllowZaloCalls()
                + "|" + store.getAllowedPackages().toString()
                + "|" + store.getBlockedPackages().toString();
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

        // Only enforce & count down when paired AND parent subscription is active AND not in Parent Mode
        if (!store.isPaired() || !store.isSubscriptionActive() || store.isParentMode()) {
            overlay.hideLock();
            overlay.hideIncomingCallBanner();
            overlay.hideStatusBarShield();
            if (KidDeviceAdminReceiver.isDeviceOwnerActive(this)
                    && (!"CLEARED".equals(lastDeviceOwnerSig) || KidDeviceAdminReceiver.isInLockTaskMode(this))) {
                KidDeviceAdminReceiver.clearKidsDeviceOwnerPolicies(this);
                lastDeviceOwnerSig = "CLEARED";
                notifyUiUpdated();
            }
            return;
        }

        if (UsageTracker.canDrawOverlays(this)
                && now >= store.getSettingsBypassUntilMs()
                && now >= store.getUpdateBypassUntilMs()) {
            overlay.showStatusBarShield();
        } else {
            overlay.hideStatusBarShield();
        }

        if (KidDeviceAdminReceiver.isDeviceOwnerActive(this)) {
            if (now < store.getSettingsBypassUntilMs() || now < store.getUpdateBypassUntilMs()) {
                if (!"BYPASS".equals(lastDeviceOwnerSig)) {
                    KidDeviceAdminReceiver.clearKidsDeviceOwnerPolicies(this);
                    lastDeviceOwnerSig = "BYPASS";
                    notifyUiUpdated();
                }
            } else if (now - lastDeviceOwnerCheckMs >= 2000L
                    || lastDeviceOwnerSig.isEmpty()
                    || "CLEARED".equals(lastDeviceOwnerSig)
                    || "BYPASS".equals(lastDeviceOwnerSig)) {
                lastDeviceOwnerCheckMs = now;
                String desiredSig = computeDeviceOwnerPolicySig(now);
                if (!desiredSig.equals(lastDeviceOwnerSig)) {
                    KidDeviceAdminReceiver.applyKidsDeviceOwnerPolicies(this, store);
                    lastDeviceOwnerSig = desiredSig;
                    notifyUiUpdated();
                }
            }
        }

        boolean inGsmCall = CallStateTracker.isCurrentlyInGsmCall(fgPkg);
        boolean inZaloCall = CallStateTracker.isCurrentlyInZaloCall(fgPkg, store);
        boolean inAllowedCall = inGsmCall || inZaloCall;
        if (!inZaloCall) {
            CallStateTracker.clearZaloSessionIfNeeded();
        }
        boolean pauseTimerForCall = inGsmCall
                || (inZaloCall && CallStateTracker.getZaloCallElapsedSec() < store.getZaloFreeCallMin() * 60L);

        if (screenOn && !store.isManualLocked() && !overlay.isLockVisible() && !pauseTimerForCall) {
            secondAccMs += delta;
            if (secondAccMs >= 1000L) {
                int decSec = (int) (secondAccMs / 1000L);
                secondAccMs %= 1000L;
                int remBefore = store.getRemainingSec();
                int remAfter = store.decrementRemainingSec(decSec);
                store.incrementUsedActiveSec(decSec);
                if (remAfter > 360) warned5MinCycle = false;
                if (remAfter > 90) warned1MinCycle = false;
                if (!warned5MinCycle && remAfter <= 300 && remAfter > 240) {
                    warned5MinCycle = true;
                    overlay.showBanner(
                            "⏱️ Còn 5 phút nữa thôi con nhé!",
                            "Hãy lưu lại tiến độ hoặc chuẩn bị hoàn tất việc đang làm.",
                            "#1E3A8A",
                            7000L
                    );
                } else if (!warned1MinCycle && remAfter <= 60 && remAfter > 0) {
                    warned1MinCycle = true;
                    overlay.showBanner(
                            "⏳ Còn 1 phút là hết giờ!",
                            "Chuẩn bị nghỉ mắt hoặc làm bài tập để kiếm thêm giờ nhé.",
                            "#B45309",
                            8000L
                    );
                }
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
        if (screenOn && !fgPkg.isEmpty() && !safePkgs.contains(fgPkg) && !overlay.isLockVisible() && store.isEyeCareEnabled()) {
            continuousActiveMs += delta;
            long eyeMs = store.getEyeCareIntervalMin() * 60000L;
            if (continuousActiveMs >= eyeMs && now - lastEyeCareBannerMs >= eyeMs) {
                lastEyeCareBannerMs = now;
                continuousActiveMs = 0L;
                overlay.showBanner(
                        "👀 Nghỉ mắt 20 giây nhé con!",
                        "Con đã nhìn màn hình " + store.getEyeCareIntervalMin() + " phút rồi, hãy nhìn ra xa 6 mét để bảo vệ mắt.",
                        "#1E3A8A",
                        12000L
                );
            }
        } else if (fgPkg.equals(getPackageName()) || overlay.isLockVisible() || !screenOn) {
            continuousActiveMs = 0L;
        }

        boolean hardDeviceLocked = store.isManualLocked()
                || (!tempUnlocked && (store.isCurrentlyBedtime() || store.getRemainingSec() <= 0));

        // Always keep Kids Home active — kick out other Home launchers even if locked or overlay-blocked
        if (!fgPkg.isEmpty() && UsageTracker.getOtherLauncherPackages(this).contains(fgPkg)) {
            recordServiceEscapeDebounced(fgPkg);
            bringKidsHomeToFront();
            if (!hardDeviceLocked) {
                overlay.hideLock();
            }
            return;
        }

        // Protect OEM Settings, SystemManager, SecurityCenter, PackageInstaller, PlayStore, DocumentsUI, etc.
        // MUST kick out the Activity (bringKidsHomeToFront) because system Activities set HIDE_NON_SYSTEM_OVERLAY_WINDOWS!
        if (!fgPkg.isEmpty() && UsageTracker.isProtectedSystemOrEscapePackage(fgPkg)) {
            boolean allowedInstaller = UsageTracker.isInstallerPackage(fgPkg) && now < store.getUpdateBypassUntilMs();
            boolean allowedSettings = now < store.getSettingsBypassUntilMs();
            if (allowedInstaller || allowedSettings) {
                overlay.hideLock();
                return;
            }
            if (!allowedInstaller && !allowedSettings) {
                recordServiceEscapeDebounced(fgPkg);
                bringKidsHomeToFront();
                if (hardDeviceLocked && UsageTracker.canDrawOverlays(this)) {
                    String lockReason = store.isManualLocked()
                            ? (store.getLockReason().isEmpty() ? "Bố mẹ đang khóa máy tạm thời" : store.getLockReason())
                            : (store.isCurrentlyBedtime() ? "🌙 Đang trong giờ đi ngủ" : "⏳ Đã hết thời gian sử dụng hôm nay");
                    overlay.showLock(lockReason, "", "");
                } else {
                    overlay.hideLock();
                    if (now - lastEscapeBannerMs >= 3000L && UsageTracker.canDrawOverlays(this)) {
                        lastEscapeBannerMs = now;
                        overlay.showBanner(
                                "🔐 Cần mã PIN Bố Mẹ",
                                "Đã chặn mở " + UsageTracker.getAppLabel(this, fgPkg) + " trong Chế độ Trẻ em.",
                                "#991B1B",
                                3500L
                        );
                    }
                }
                return;
            }
        }

        // Always allow active GSM or Zalo VoIP call UI (even when locked, bedtime, or quota == 0)
        if (inAllowedCall) {
            overlay.hideLock();
            overlay.hideIncomingCallBanner();
            return;
        }

        if (store.isManualLocked()) {
            if (getPackageName().equals(fgPkg)) {
                overlay.hideLock();
                notifyUiUpdated();
                return;
            }
            if (!fgPkg.isEmpty()) {
                bringKidsHomeToFront();
            }
            String msg = store.getLockReason().isEmpty() ? "Bố mẹ đang khóa máy tạm thời" : store.getLockReason();
            overlay.showLock(msg, "", "");
            return;
        }

        if (!tempUnlocked && store.isCurrentlyBedtime()) {
            if (getPackageName().equals(fgPkg)) {
                overlay.hideLock();
                notifyUiUpdated();
                return;
            }
            if (!fgPkg.isEmpty()) {
                bringKidsHomeToFront();
            }
            overlay.showLock("🌙 Đang trong giờ đi ngủ", "", "");
            return;
        }

        if (!tempUnlocked && store.getRemainingSec() <= 0) {
            if (getPackageName().equals(fgPkg)) {
                overlay.hideLock();
                notifyUiUpdated();
                return;
            }
            if (!fgPkg.isEmpty()) {
                bringKidsHomeToFront();
            }
            overlay.showLock("⏳ Đã hết thời gian sử dụng hôm nay", "", "");
            return;
        }

        if (!tempUnlocked && !fgPkg.isEmpty() && !safePkgs.contains(fgPkg)) {
            boolean allowedByTool = (store.isToolEnabled("calculator", true) && fgPkg.contains("calculator"))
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
            store.setPendingProofsCount(res.optInt("pendingProofsCount", 0));

            JSONObject qt = res.optJSONObject("quizToday");
            if (qt != null) {
                store.setQuizEarnedTodayMin(qt.optInt("earnedMin", 0));
                store.setQuizStarsTotal(qt.optInt("starsTotal", 0));
                store.setQuizCooldownUntilMs(qt.optLong("cooldownUntilMs", 0L));
            }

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
                    AppUpdater.checkAndDownloadAsync(this, store, false, () -> {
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
                store.setManualLocked(true, p.optString("message", "Bố mẹ đã khóa máy từ xa"));
                break;

            case "unlock": {
                store.setManualLocked(false, "");
                store.setCountdownEndMs(0L);
                store.setTempUnlockUntilMs(0L);
                if (store.getRemainingSec() <= 0 && p.optInt("minutes", 0) > 0) {
                    store.setRemainingSec(p.optInt("minutes", 15) * 60);
                }
                final String msg = p.optString("message", "Con có thể sử dụng máy lại rồi.");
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
                    overlay.showBanner("🛡️ Đã bật Màn hình Trẻ em", "Máy đã chuyển về chế độ Trẻ em.", "#1D4ED8", 4000L);
                });
                break;

            case "enter_parent_mode":
                mainHandler.post(() -> {
                    enterParentModeNow(true);
                    overlay.showBanner("👨‍👩‍👧 Đã bật Màn hình Bố Mẹ", "Bố mẹ có thể dùng điện thoại bình thường.", "#166534", 4500L);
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
                overlay.showBanner("⏱️ Bố mẹ hẹn giờ " + mins + " phút", p.optString("message", "Máy sẽ tự khóa sau " + mins + " phút."), "#B45309", 7000L);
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
                break;

            default:
                break;
        }
    }

    private JSONObject buildKioskHealthJson() {
        JSONObject kh = new JSONObject();
        try {
            boolean isOwner = KidDeviceAdminReceiver.isDeviceOwnerActive(this);
            boolean isAdmin = isOwner || KidDeviceAdminReceiver.isDeviceAdminActive(this);
            boolean hasAcc = KioskAccessibilityService.isServiceEnabled(this);
            boolean isHome = UsageTracker.isDefaultHomeLauncher(this);
            boolean hasUsage = UsageTracker.hasUsageAccess(this);
            boolean hasOverlay = UsageTracker.canDrawOverlays(this);
            boolean hasNotif = CallNotificationListenerService.isServiceEnabled(this);
            boolean canInstall = AppUpdater.canRequestPackageInstalls(this);
            int tier = isOwner ? 3 : ((hasAcc && isAdmin) ? 2 : 1);

            kh.put("kioskTier", tier);
            kh.put("isDeviceOwner", isOwner);
            kh.put("isDeviceAdmin", isAdmin);
            kh.put("hasAccessibility", hasAcc);
            kh.put("isDefaultHome", isHome);
            kh.put("hasUsageAccess", hasUsage);
            kh.put("hasOverlay", hasOverlay);
            kh.put("hasNotificationAccess", hasNotif);
            kh.put("canInstallUpdates", canInstall);
            kh.put("escapeAttemptsToday", store.getEscapeAttemptsToday());
            kh.put("lastEscapeAttempt", store.getLastEscapeAttempt());
            kh.put("lastEscapeAt", store.getLastEscapeAtMs());
        } catch (Throwable ignored) {}
        return kh;
    }

    private void notifyUiUpdated() {
        Intent i = new Intent(ACTION_UPDATE_UI);
        i.setPackage(getPackageName());
        sendBroadcast(i);
    }
}
