package com.tqd.kidsphone;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Persistent Kids Home Launcher & Parental Mode Switcher for Android Phones.
 */
public final class MainActivity extends Activity {

    public static final String EXTRA_ENTER_KIDS_MODE = "enter_kids_mode";

    private DeviceStore store;
    private FrameLayout headerAvatarView;
    private TextView headerTitleView;
    private TextView headerSubView;
    private TextView pairBannerView;
    private TextView timeSummaryView;
    private ProgressBar timeProgress;
    private Button askTimeBtn;
    private LinearLayout updateCard;
    private TextView updateStatusView;
    private Button btnUpdateNow;
    private LinearLayout permsCard;
    private Button btnUsagePerm;
    private Button btnOverlayPerm;
    private Button btnDefaultHomePerm;
    private Button btnInstallPerm;
    private Button btnDeviceAdminPerm;
    private Button btnAccessibilityPerm;
    private TextView shieldSummaryView;
    private Button btnShieldManage;
    private LinearLayout toolsCard;
    private LinearLayout toolsContainer;
    private LinearLayout rewardsCard;
    private TextView rewardsTextView;
    private LinearLayout appsContainer;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable secondTicker = new Runnable() {
        @Override
        public void run() {
            updateTimeSummaryView();
            uiHandler.postDelayed(this, 1000L);
        }
    };

    private final BroadcastReceiver uiReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            syncLockTaskWithMode();
            refreshUi();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new DeviceStore(this);
        if (handleLaunchIntent(getIntent())) return;

        buildContentView();
        startGuardService();

        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 101);
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!handleLaunchIntent(intent)) {
            refreshUi();
        }
    }

    private boolean handleLaunchIntent(Intent intent) {
        boolean forceKids = intent != null && intent.getBooleanExtra(EXTRA_ENTER_KIDS_MODE, false);
        boolean fromAppIcon = intent != null
                && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
                && !intent.hasCategory(Intent.CATEGORY_HOME);
        boolean fromHomeKey = intent != null && intent.hasCategory(Intent.CATEGORY_HOME);

        if (forceKids || (fromAppIcon && store.isParentMode())) {
            store.setParentMode(false);
            Intent ki = new Intent(this, KidsGuardService.class);
            ki.setAction(KidsGuardService.ACTION_ENTER_KIDS_MODE);
            startGuardServiceWithIntent(ki);
            Toast.makeText(this, "🛡️ Đã bật Màn hình Trẻ em", Toast.LENGTH_SHORT).show();
            return false;
        }

        if (store.isParentMode() && fromHomeKey) {
            ComponentName stock = UsageTracker.getStockLauncherComponent(this);
            if (stock != null) {
                try {
                    Intent hi = new Intent(Intent.ACTION_MAIN);
                    hi.addCategory(Intent.CATEGORY_HOME);
                    hi.setComponent(stock);
                    hi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                    startActivity(hi);
                    finish();
                    return true;
                } catch (Throwable ignored) {}
            }
        }
        return false;
    }

    @Override
    public void onBackPressed() {
        if (store != null && store.isPaired() && !store.isParentMode()) {
            return;
        }
        super.onBackPressed();
    }

    @Override
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode, Configuration newConfig) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig);
        guardMultiWindow(isInMultiWindowMode);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode) {
        super.onMultiWindowModeChanged(isInMultiWindowMode);
        guardMultiWindow(isInMultiWindowMode);
    }

    private void guardMultiWindow(boolean inMultiWindow) {
        if (!inMultiWindow || store == null) return;
        if (store.isPaired() && store.isSubscriptionActive() && !store.isParentMode()) {
            Toast.makeText(this, "🛡️ Không hỗ trợ chia đôi màn hình trong Chế độ Trẻ em", Toast.LENGTH_SHORT).show();
            try {
                Intent relaunch = new Intent(this, MainActivity.class);
                relaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(relaunch);
            } catch (Throwable ignored) {}
        }
    }

    private void syncLockTaskWithMode() {
        if (store == null) return;
        if (KidDeviceAdminReceiver.shouldEnforceLockTask(this, store)) {
            KidDeviceAdminReceiver.startLockTaskIfPermitted(this, store);
        } else {
            KidDeviceAdminReceiver.stopLockTaskSafely(this);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (store.isParentMode() && getIntent() != null && getIntent().hasCategory(Intent.CATEGORY_HOME)) {
            if (handleLaunchIntent(getIntent())) return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInMultiWindowMode()) {
            guardMultiWindow(true);
        }
        syncLockTaskWithMode();
        IntentFilter f = new IntentFilter(KidsGuardService.ACTION_UPDATE_UI);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(uiReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(uiReceiver, f);
        }
        Intent syncIntent = new Intent(this, KidsGuardService.class);
        syncIntent.setAction(KidsGuardService.ACTION_SYNC_NOW);
        startGuardServiceWithIntent(syncIntent);
        refreshUi();
        uiHandler.removeCallbacks(secondTicker);
        uiHandler.postDelayed(secondTicker, 1000L);
    }

    @Override
    protected void onPause() {
        uiHandler.removeCallbacks(secondTicker);
        try { unregisterReceiver(uiReceiver); } catch (Throwable ignored) {}
        super.onPause();
    }

    private void startGuardService() {
        startGuardServiceWithIntent(new Intent(this, KidsGuardService.class));
    }

    private void startGuardServiceWithIntent(Intent i) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(i);
        } else {
            startService(i);
        }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private void buildContentView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#070B14"));
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(22), dp(16), dp(26));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Top Bar
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        headerAvatarView = AvatarHelper.buildHolder(this, 44);
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        avLp.setMargins(0, 0, dp(10), 0);
        topRow.addView(headerAvatarView, avLp);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        headerTitleView = new TextView(this);
        headerTitleView.setText("🛡️ TQD KidGuard");
        headerTitleView.setTextColor(Color.WHITE);
        headerTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        headerTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleBox.addView(headerTitleView);

        headerSubView = new TextView(this);
        headerSubView.setTextColor(Color.parseColor("#94A3B8"));
        headerSubView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        titleBox.addView(headerSubView);

        topRow.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button parentBtn = makeBtn("🔐 Màn Bố Mẹ", "#1E293B", v -> showParentPinPrompt());
        topRow.addView(parentBtn);
        root.addView(topRow);

        // Status & Time Card
        LinearLayout statusCard = makeCard("#131A2B", "#3B82F6");
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scLp.topMargin = dp(14);

        pairBannerView = new TextView(this);
        pairBannerView.setTextColor(Color.parseColor("#FDE68A"));
        pairBannerView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        pairBannerView.setTypeface(Typeface.DEFAULT_BOLD);
        pairBannerView.setPadding(0, 0, 0, dp(8));
        statusCard.addView(pairBannerView);

        timeSummaryView = new TextView(this);
        timeSummaryView.setTextColor(Color.parseColor("#E0F2FE"));
        timeSummaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        timeSummaryView.setTypeface(Typeface.DEFAULT_BOLD);
        statusCard.addView(timeSummaryView);

        timeProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        timeProgress.setMax(100);
        LinearLayout.LayoutParams tpLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        tpLp.topMargin = dp(8);
        statusCard.addView(timeProgress, tpLp);

        LinearLayout quickRow = new LinearLayout(this);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qrLp.topMargin = dp(12);

        askTimeBtn = makeBtn("🙋 Xin thêm giờ", "#2563EB", v -> openQuickRequestDialog());
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        abLp.rightMargin = dp(6);
        quickRow.addView(askTimeBtn, abLp);

        Button syncBtn = makeBtn("🔄 Đồng bộ", "#0F172A", v -> {
            Intent si = new Intent(this, KidsGuardService.class);
            si.setAction(KidsGuardService.ACTION_SYNC_NOW);
            startGuardServiceWithIntent(si);
            Toast.makeText(this, "Đang đồng bộ với tv.tqd.me...", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sbLp.leftMargin = dp(6);
        quickRow.addView(syncBtn, sbLp);

        statusCard.addView(quickRow, qrLp);

        LinearLayout shieldRow = new LinearLayout(this);
        shieldRow.setOrientation(LinearLayout.HORIZONTAL);
        shieldRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        shLp.topMargin = dp(10);

        shieldSummaryView = new TextView(this);
        shieldSummaryView.setTextColor(Color.parseColor("#CBD5E1"));
        shieldSummaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        shieldRow.addView(shieldSummaryView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnShieldManage = makeBtn("⚙️ Bảo trì", "#1E293B", v ->
                runWithParentPinIfNeeded("🔐 Quản lý Bảo vệ & Bảo trì", this::openProtectionMaintenanceDialog));
        shieldRow.addView(btnShieldManage);
        statusCard.addView(shieldRow, shLp);

        root.addView(statusCard, scLp);

        // In-App OTA Update Card (shown whenever server advertises newer versionCode)
        updateCard = makeCard("#0C243D", "#38BDF8");
        LinearLayout.LayoutParams ucLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ucLp.topMargin = dp(12);
        updateStatusView = new TextView(this);
        updateStatusView.setTextColor(Color.parseColor("#E0F2FE"));
        updateStatusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        updateStatusView.setLineSpacing(0f, 1.25f);
        updateCard.addView(updateStatusView);

        btnUpdateNow = makeBtn("⬆️ Cập nhật ngay", "#0284C7", v -> onUpdateNowClicked());
        LinearLayout.LayoutParams ubnLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ubnLp.topMargin = dp(10);
        updateCard.addView(btnUpdateNow, ubnLp);
        updateCard.setVisibility(View.GONE);
        root.addView(updateCard, ucLp);

        // Permissions & Default Home Setup Card (auto-hidden when all 4 are configured)
        permsCard = makeCard("#2E1010", "#EF4444");
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pcLp.topMargin = dp(12);
        TextView permHead = new TextView(this);
        permHead.setText("⚙️ Hoàn tất thiết lập bảo vệ Màn hình Trẻ em");
        permHead.setTextColor(Color.parseColor("#FCA5A5"));
        permHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        permHead.setTypeface(Typeface.DEFAULT_BOLD);
        permsCard.addView(permHead);

        btnUsagePerm = makeBtn("1. Cấp quyền Thống kê sử dụng", "#B91C1C", v ->
                runWithParentPinIfNeeded("🔐 Nhập PIN để cấp quyền Thống kê", this::openUsageSettings));
        LinearLayout.LayoutParams upLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        upLp.topMargin = dp(8);
        permsCard.addView(btnUsagePerm, upLp);

        btnOverlayPerm = makeBtn("2. Cấp quyền Hiển thị trên ứng dụng khác", "#B91C1C", v ->
                runWithParentPinIfNeeded("🔐 Nhập PIN để cấp quyền Hiển thị nổi", this::openOverlaySettings));
        LinearLayout.LayoutParams opLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        opLp.topMargin = dp(8);
        permsCard.addView(btnOverlayPerm, opLp);

        btnDefaultHomePerm = makeBtn("3. Đặt làm Màn hình chính mặc định", "#B91C1C", v ->
                runWithParentPinIfNeeded("🔐 Nhập PIN để đặt Home mặc định", this::openHomeSettings));
        LinearLayout.LayoutParams hpLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hpLp.topMargin = dp(8);
        permsCard.addView(btnDefaultHomePerm, hpLp);

        btnInstallPerm = makeBtn("4. Cấp quyền Tự động cập nhật", "#B91C1C", v -> requestInstallPermissionSafely());
        LinearLayout.LayoutParams ipLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ipLp.topMargin = dp(8);
        permsCard.addView(btnInstallPerm, ipLp);

        btnDeviceAdminPerm = makeBtn("5. Bật Chống gỡ app (Device Admin)", "#B91C1C", v ->
                runWithParentPinIfNeeded("🔐 Nhập PIN để bật Chống gỡ (Device Admin)", this::openDeviceAdminSetup));
        LinearLayout.LayoutParams daLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        daLp.topMargin = dp(8);
        permsCard.addView(btnDeviceAdminPerm, daLp);

        btnAccessibilityPerm = makeBtn("6. Bật Chặn thoát tức thì (Accessibility)", "#B91C1C", v ->
                runWithParentPinIfNeeded("🔐 Nhập PIN để bật Chặn thoát tức thì", this::openAccessibilitySetup));
        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        acLp.topMargin = dp(8);
        permsCard.addView(btnAccessibilityPerm, acLp);
        root.addView(permsCard, pcLp);

        // Configurable Kids Tools Card
        toolsCard = makeCard("#0F172A", "#06B6D4");
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tcLp.topMargin = dp(12);
        TextView toolsHead = new TextView(this);
        toolsHead.setText("🧰 Công cụ học tập & tiện ích của con");
        toolsHead.setTextColor(Color.parseColor("#7DD3FC"));
        toolsHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        toolsHead.setTypeface(Typeface.DEFAULT_BOLD);
        toolsHead.setPadding(0, 0, 0, dp(8));
        toolsCard.addView(toolsHead);

        toolsContainer = new LinearLayout(this);
        toolsContainer.setOrientation(LinearLayout.VERTICAL);
        toolsCard.addView(toolsContainer);
        root.addView(toolsCard, tcLp);

        // Open Rewards Card
        rewardsCard = makeCard("#102A1C", "#22C55E");
        LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rcLp.topMargin = dp(12);
        TextView rwHead = new TextView(this);
        rwHead.setText("🏆 Nhiệm vụ bố mẹ giao để nhận thêm giờ:");
        rwHead.setTextColor(Color.parseColor("#86EFAC"));
        rwHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        rwHead.setTypeface(Typeface.DEFAULT_BOLD);
        rewardsCard.addView(rwHead);

        rewardsTextView = new TextView(this);
        rewardsTextView.setTextColor(Color.parseColor("#E2E8F0"));
        rewardsTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        rewardsTextView.setPadding(0, dp(4), 0, 0);
        rewardsCard.addView(rewardsTextView);
        root.addView(rewardsCard, rcLp);

        // Whitelisted Apps Header
        TextView appsTitle = new TextView(this);
        appsTitle.setText("📱 Ứng dụng của con");
        appsTitle.setTextColor(Color.WHITE);
        appsTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        appsTitle.setTypeface(Typeface.DEFAULT_BOLD);
        appsTitle.setPadding(0, dp(16), 0, dp(8));
        root.addView(appsTitle);

        appsContainer = new LinearLayout(this);
        appsContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(appsContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(scroll);
    }

    private void refreshUi() {
        boolean paired = store.isPaired();
        String childName = store.getChildName();
        String childAvatar = store.getChildAvatar();
        String ownerAvatar = store.getOwnerAvatar();
        headerTitleView.setText(!childName.isEmpty() ? ("👋 " + childName) : "🛡️ TQD KidGuard");
        AvatarHelper.bind(
                headerAvatarView,
                this,
                !childAvatar.isEmpty() ? childAvatar : ownerAvatar,
                !childName.isEmpty() ? "🧒" : "🛡️",
                44
        );
        headerSubView.setText(paired
                ? ("Bố/Mẹ: " + store.getOwnerName() + " • Mã " + store.getPairingCode())
                : ("Chưa ghép nối • Mã ghép: " + store.getPairingCode()));

        if (!paired) {
            pairBannerView.setVisibility(View.VISIBLE);
            pairBannerView.setText("🔗 Mã ghép nối của máy: " + store.getPairingCode() + "\nMở https://tv.tqd.me trên máy bố mẹ để kết nối.");
        } else if (!store.isSubscriptionActive()) {
            pairBannerView.setVisibility(View.VISIBLE);
            pairBannerView.setText("⚠️ Tài khoản bố mẹ đang hết hạn dùng thử / bản quyền — chế độ giới hạn đang tạm nghỉ.");
        } else {
            pairBannerView.setVisibility(View.GONE);
        }

        updateTimeSummaryView();

        askTimeBtn.setVisibility(store.isToolEnabled("askTime", true) ? View.VISIBLE : View.GONE);

        boolean hasUsage = UsageTracker.hasUsageAccess(this);
        boolean hasOverlay = UsageTracker.canDrawOverlays(this);
        boolean isDefaultHome = UsageTracker.isDefaultHomeLauncher(this);
        boolean hasInstallPerm = AppUpdater.canRequestPackageInstalls(this);
        boolean isOwner = KidDeviceAdminReceiver.isDeviceOwnerActive(this);
        boolean isAdmin = isOwner || KidDeviceAdminReceiver.isDeviceAdminActive(this);
        boolean hasAccessibility = KioskAccessibilityService.isServiceEnabled(this);

        int shieldScore = (isDefaultHome ? 1 : 0)
                + (hasAccessibility ? 1 : 0)
                + (isAdmin ? 1 : 0)
                + (isOwner ? 1 : 0)
                + (hasUsage ? 1 : 0)
                + (hasOverlay ? 1 : 0);
        int tier = isOwner ? 3 : ((hasAccessibility && isAdmin) ? 2 : 1);
        int escapes = store.getEscapeAttemptsToday();
        String tierLabel = tier == 3
                ? ("🔒 Cấp 3 — Device Owner (" + shieldScore + "/6 lớp)")
                : (tier == 2
                        ? ("🛡️ Cấp 2 — Nâng cao (" + shieldScore + "/6 lớp)")
                        : ("⚠️ Cấp 1 — Cơ bản (" + shieldScore + "/6 lớp)"));
        if (escapes > 0) {
            tierLabel += " • " + escapes + " lần thử thoát";
        }
        shieldSummaryView.setText(tierLabel);
        shieldSummaryView.setTextColor(Color.parseColor(
                tier == 3 ? "#86EFAC" : (tier == 2 ? "#7DD3FC" : "#FDE68A")));

        boolean allCoreSetup = hasUsage && hasOverlay && isDefaultHome && hasInstallPerm && isAdmin && hasAccessibility;
        permsCard.setVisibility(allCoreSetup ? View.GONE : View.VISIBLE);
        btnUsagePerm.setVisibility(hasUsage ? View.GONE : View.VISIBLE);
        btnOverlayPerm.setVisibility(hasOverlay ? View.GONE : View.VISIBLE);
        btnDefaultHomePerm.setVisibility(isDefaultHome ? View.GONE : View.VISIBLE);
        btnInstallPerm.setVisibility(hasInstallPerm ? View.GONE : View.VISIBLE);
        btnDeviceAdminPerm.setVisibility(isAdmin ? View.GONE : View.VISIBLE);
        btnAccessibilityPerm.setVisibility(hasAccessibility ? View.GONE : View.VISIBLE);

        int latestCode = store.getLatestVersionCode();
        int installedCode = AppUpdater.getInstalledVersionCode(this);
        if (latestCode > installedCode) {
            updateCard.setVisibility(View.VISIBLE);
            String verLbl = !store.getLatestVersionName().isEmpty() ? ("v" + store.getLatestVersionName()) : ("#" + latestCode);
            String st = store.getUpdateStatus();
            String msgLine;
            if (!hasInstallPerm) {
                msgLine = "🔐 Cần cấp quyền 'Cài ứng dụng không rõ nguồn' để tự động cập nhật.";
                btnUpdateNow.setText("🔐 Cấp quyền & Cập nhật " + verLbl);
                btnUpdateNow.setEnabled(true);
            } else if ("downloading".equals(st)) {
                msgLine = "⬇️ Đang tải xuống và kiểm tra SHA-256...";
                btnUpdateNow.setText("⏳ Đang tải...");
                btnUpdateNow.setEnabled(false);
            } else if ("installing".equals(st)) {
                msgLine = "⚙️ Đang mở hộp thoại cài đặt hệ thống...";
                btnUpdateNow.setText("⚙️ Đang cài đặt...");
                btnUpdateNow.setEnabled(true);
            } else if ("ready".equals(st)) {
                msgLine = "📦 Đã tải sẵn bản mới " + verLbl + " — chạm nút bên dưới để cài đè ngay!";
                btnUpdateNow.setText("⬆️ Cài đặt ngay " + verLbl);
                btnUpdateNow.setEnabled(true);
            } else if (st.startsWith("error:")) {
                msgLine = "⚠️ " + st.substring(6);
                btnUpdateNow.setText("🔄 Thử cập nhật lại " + verLbl);
                btnUpdateNow.setEnabled(true);
            } else {
                String notes = store.getLatestReleaseNotes();
                msgLine = notes.isEmpty() ? "Nhấn để tải và nâng cấp lên phiên bản mới." : notes;
                btnUpdateNow.setText("⬆️ Cập nhật lên " + verLbl);
                btnUpdateNow.setEnabled(true);
            }
            updateStatusView.setText("🚀 Có phiên bản mới TQD KidGuard " + verLbl + "\n" + msgLine);
        } else {
            updateCard.setVisibility(View.GONE);
        }

        populateToolsSection();

        List<String> rewards = store.getOpenRewardTitles();
        if (rewards.isEmpty() || !store.isToolEnabled("rewards", true)) {
            rewardsCard.setVisibility(View.GONE);
        } else {
            rewardsCard.setVisibility(View.VISIBLE);
            StringBuilder sb = new StringBuilder();
            for (String r : rewards) {
                if (sb.length() > 0) sb.append("\n");
                sb.append("• ").append(r);
            }
            rewardsTextView.setText(sb.toString());
        }

        populateAppsGrid();
    }

    private void populateToolsSection() {
        toolsContainer.removeAllViews();
        List<Button> buttons = new ArrayList<>();

        if (store.isToolEnabled("callParent", true)) {
            buttons.add(makeBtn("📞 Gọi Bố / Mẹ", "#15803D", v -> launchCallParent()));
        }
        if (store.isToolEnabled("pomodoro", true)) {
            buttons.add(makeBtn("🍅 Tập trung 25p", "#1D4ED8", v -> openPomodoroDialog()));
        }
        if (store.isToolEnabled("calculator", true)) {
            buttons.add(makeBtn("🧮 Máy tính", "#334155", v -> launchUtilityApp("calculator", Intent.CATEGORY_APP_CALCULATOR)));
        }
        if (store.isToolEnabled("clock", true)) {
            buttons.add(makeBtn("⏰ Đồng hồ", "#334155", v -> launchClockApp()));
        }
        if (store.isToolEnabled("camera", false)) {
            buttons.add(makeBtn("📷 Máy ảnh", "#0284C7", v -> launchCameraApp()));
        }

        if (buttons.isEmpty()) {
            toolsCard.setVisibility(View.GONE);
            return;
        }
        toolsCard.setVisibility(View.VISIBLE);

        for (int i = 0; i < buttons.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rlp.topMargin = dp(8);

            Button b1 = buttons.get(i);
            LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i + 1 < buttons.size()) p1.rightMargin = dp(4);
            row.addView(b1, p1);

            if (i + 1 < buttons.size()) {
                Button b2 = buttons.get(i + 1);
                LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                p2.leftMargin = dp(4);
                row.addView(b2, p2);
            }
            toolsContainer.addView(row, rlp);
        }
    }

    private void launchCallParent() {
        String phone = store.getParentPhone();
        if (phone.isEmpty()) {
            Toast.makeText(this, "Bố mẹ hãy nhập SĐT trong tab Thống kê trên tv.tqd.me nhé!", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            Intent dial = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone));
            dial.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(dial);
        } catch (Throwable e) {
            Toast.makeText(this, "Không mở được trình gọi điện", Toast.LENGTH_SHORT).show();
        }
    }

    private void openPomodoroDialog() {
        final TextView timerTv = new TextView(this);
        timerTv.setText("25:00");
        timerTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 42);
        timerTv.setTypeface(Typeface.DEFAULT_BOLD);
        timerTv.setGravity(Gravity.CENTER);
        timerTv.setPadding(dp(16), dp(24), dp(16), dp(16));

        final CountDownTimer[] holder = new CountDownTimer[1];
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("🍅 Đồng hồ tập trung học 25 phút")
                .setMessage("Cố gắng hoàn thành bài học trước khi đồng hồ về 00:00 nhé con!")
                .setView(timerTv)
                .setNegativeButton("Đóng", (d, w) -> {
                    if (holder[0] != null) holder[0].cancel();
                })
                .create();
        dlg.setOnDismissListener(d -> {
            if (holder[0] != null) holder[0].cancel();
        });
        holder[0] = new CountDownTimer(25 * 60000L, 1000L) {
            @Override
            public void onTick(long ms) {
                long s = ms / 1000L;
                timerTv.setText(String.format(Locale.US, "%02d:%02d", s / 60, s % 60));
            }

            @Override
            public void onFinish() {
                timerTv.setText("00:00 🎉");
                Toast.makeText(MainActivity.this, "🎉 Tuyệt vời! Con đã hoàn thành 25 phút học tập trung!", Toast.LENGTH_LONG).show();
            }
        }.start();
        dlg.show();
    }

    private void launchUtilityApp(String pkgHint, String category) {
        try {
            Intent cat = new Intent(Intent.ACTION_MAIN);
            cat.addCategory(category);
            cat.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(cat);
            return;
        } catch (Throwable ignored) {}
        for (UsageTracker.AppItem item : UsageTracker.getInstalledLaunchableApps(this)) {
            if (item.pkg.toLowerCase(Locale.US).contains(pkgHint)) {
                launchAllowedApp(item.pkg);
                return;
            }
        }
        Toast.makeText(this, "Không tìm thấy công cụ này trên máy", Toast.LENGTH_SHORT).show();
    }

    private void launchClockApp() {
        try {
            Intent i = new Intent(AlarmClock.ACTION_SHOW_ALARMS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return;
        } catch (Throwable ignored) {}
        launchUtilityApp("clock", Intent.CATEGORY_LAUNCHER);
    }

    private void launchCameraApp() {
        try {
            Intent i = new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable e) {
            launchUtilityApp("camera", Intent.CATEGORY_LAUNCHER);
        }
    }

    private void populateAppsGrid() {
        appsContainer.removeAllViews();
        List<UsageTracker.AppItem> all = UsageTracker.getInstalledLaunchableApps(this);
        boolean strict = store.isPaired() && store.isSubscriptionActive() && store.isStrictWhitelist();
        Set<String> allowed = store.getAllowedPackages();
        Set<String> blocked = store.getBlockedPackages();

        List<UsageTracker.AppItem> visible = new ArrayList<>();
        for (UsageTracker.AppItem item : all) {
            if (strict) {
                if (allowed.contains(item.pkg)) visible.add(item);
            } else if (!blocked.contains(item.pkg)) {
                visible.add(item);
            }
        }

        if (visible.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Chưa có ứng dụng nào được chọn mở. Bố mẹ có thể bật app trong tab Thống kê trên https://tv.tqd.me.");
            empty.setTextColor(Color.parseColor("#94A3B8"));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            appsContainer.addView(empty);
            return;
        }

        PackageManager pm = getPackageManager();
        int cols = getResources().getConfiguration().smallestScreenWidthDp >= 600 ? 5 : 3;
        for (int i = 0; i < visible.size(); i += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rlp.topMargin = dp(8);

            for (int col = 0; col < cols; col++) {
                int idx = i + col;
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                clp.setMargins(dp(4), 0, dp(4), 0);

                if (idx >= visible.size()) {
                    View spacer = new View(this);
                    row.addView(spacer, clp);
                    continue;
                }

                UsageTracker.AppItem app = visible.get(idx);
                LinearLayout tile = new LinearLayout(this);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER);
                tile.setPadding(dp(8), dp(12), dp(8), dp(10));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#131A2B"));
                bg.setCornerRadius(dp(16));
                bg.setStroke(dp(1), Color.parseColor("#26324B"));
                tile.setBackground(bg);

                ImageView iv = new ImageView(this);
                try {
                    Drawable icon = pm.getApplicationIcon(app.pkg);
                    iv.setImageDrawable(icon);
                } catch (Throwable ignored) {}
                tile.addView(iv, new LinearLayout.LayoutParams(dp(44), dp(44)));

                TextView tv = new TextView(this);
                tv.setText(app.label);
                tv.setTextColor(Color.WHITE);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                tv.setMaxLines(2);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setGravity(Gravity.CENTER);
                tv.setPadding(0, dp(6), 0, 0);
                tile.addView(tv);

                tile.setOnClickListener(v -> launchAllowedApp(app.pkg));
                row.addView(tile, clp);
            }
            appsContainer.addView(row, rlp);
        }
    }

    private void launchAllowedApp(String pkg) {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
            } else {
                Toast.makeText(this, "Không mở được ứng dụng này", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable e) {
            Toast.makeText(this, "Lỗi mở ứng dụng", Toast.LENGTH_SHORT).show();
        }
    }

    private void updateTimeSummaryView() {
        if (store == null || timeSummaryView == null || timeProgress == null) return;
        int remSec = store.getRemainingSec();
        int remMin = remSec / 60;
        int remS = remSec % 60;
        int usedMin = store.getUsedActiveMin();
        int denomMin = Math.max(1, Math.max(store.getDailyLimitMin(), usedMin + remMin));
        timeSummaryView.setText(String.format(java.util.Locale.US,
                "⏱️ Còn lại: %dp %02ds  •  Đã dùng: %d phút", remMin, remS, usedMin));
        timeProgress.setProgress(Math.min(100, (remSec * 100) / (denomMin * 60)));
    }

    private void openQuickRequestDialog() {
        if (!store.isPaired()) {
            Toast.makeText(this, "Máy chưa ghép nối trên tv.tqd.me (mã: " + store.getPairingCode() + ")", Toast.LENGTH_LONG).show();
            return;
        }
        long waitSec = 60L - (System.currentTimeMillis() - store.getLastRequestSentMs()) / 1000L;
        if (waitSec > 0 && waitSec <= 60) {
            Toast.makeText(this, "⏳ Vừa gửi yêu cầu rồi! Chờ bố mẹ duyệt (thử lại sau " + waitSec + " giây).", Toast.LENGTH_LONG).show();
            return;
        }
        String[] opts = {"📖 Xin +15 phút học bài", "🎮 Xin +15 phút giải trí", "⏱️ Xin +30 phút cuối tuần"};
        int[] mins = {15, 15, 30};
        new AlertDialog.Builder(this)
                .setTitle("🙋 Gửi yêu cầu tới bố mẹ")
                .setItems(opts, (d, which) -> new Thread(() -> {
                    org.json.JSONObject r = ApiClient.requestAccess(
                            store, "more_time", "", "", mins[which], opts[which]);
                    if (r != null && r.optBoolean("ok", false)) {
                        store.setLastRequestSentMs(System.currentTimeMillis());
                    }
                    runOnUiThread(() -> Toast.makeText(
                            this,
                            (r != null && r.optBoolean("ok", false))
                                    ? "⏳ Đã gửi yêu cầu! Chờ bố mẹ duyệt trên tv.tqd.me."
                                    : "⚠️ Không gửi được yêu cầu (kiểm tra mạng)",
                            Toast.LENGTH_LONG
                    ).show());
                }).start())
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void onUpdateNowClicked() {
        if (!AppUpdater.canRequestPackageInstalls(this)) {
            requestInstallPermissionSafely();
            return;
        }
        Toast.makeText(this, "⬇️ Đang kiểm tra & tải bản cập nhật mới...", Toast.LENGTH_SHORT).show();
        AppUpdater.checkAndDownloadAsync(this, store, true, () -> runOnUiThread(this::refreshUi));
    }

    private void requestInstallPermissionSafely() {
        runWithParentPinIfNeeded("🔐 Nhập PIN để cấp quyền Tự cập nhật", this::openUnknownSourcesSettings);
    }

    private void runWithParentPinIfNeeded(String title, Runnable action) {
        if (store.isPaired() && !store.isParentMode()) {
            showParentPinPrompt(title, action);
        } else {
            action.run();
        }
    }

    private void prepareSettingsBypass() {
        store.setSettingsBypassUntilMs(System.currentTimeMillis() + 90000L);
        KidDeviceAdminReceiver.clearKidsDeviceOwnerPolicies(this);
        KidDeviceAdminReceiver.stopLockTaskSafely(this);
    }

    private void openUsageSettings() {
        prepareSettingsBypass();
        try { startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); } catch (Throwable ignored) {}
    }

    private void openOverlaySettings() {
        prepareSettingsBypass();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            } catch (Throwable ignored) {}
        }
    }

    private void openHomeSettings() {
        prepareSettingsBypass();
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        } catch (Throwable e) {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Throwable ignored) {}
        }
    }

    private void openDeviceAdminSetup() {
        prepareSettingsBypass();
        try {
            Intent intent = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
            intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, KidDeviceAdminReceiver.getComponentName(this));
            intent.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Ngăn tự ý gỡ TQD KidGuard khi chưa có mã PIN của bố mẹ.");
            startActivity(intent);
        } catch (Throwable e) {
            Toast.makeText(this, "Không mở được cài đặt Quản trị thiết bị", Toast.LENGTH_SHORT).show();
        }
    }

    private void openAccessibilitySetup() {
        prepareSettingsBypass();
        new AlertDialog.Builder(this)
                .setTitle("🛡️ Bật Chặn thoát tức thì (Trợ năng)")
                .setMessage("TQD KidGuard chỉ đọc tên gói ứng dụng đang mở để chặn Cài đặt & thanh thông báo ngay lập tức — hoàn toàn không đọc nội dung, mật khẩu hay tin nhắn.\n\nTrong màn hình tiếp theo, hãy chọn 'TQD KidGuard — Chặn thoát tức thì' và gạt BẬT.")
                .setPositiveButton("Mở Cài đặt Trợ năng", (d, w) -> {
                    prepareSettingsBypass();
                    try {
                        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    } catch (Throwable e) {
                        Toast.makeText(this, "Không mở được Cài đặt Trợ năng", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void openProtectionMaintenanceDialog() {
        boolean isOwner = KidDeviceAdminReceiver.isDeviceOwnerActive(this);
        boolean isAdmin = isOwner || KidDeviceAdminReceiver.isDeviceAdminActive(this);
        boolean hasAcc = KioskAccessibilityService.isServiceEnabled(this);
        boolean isHome = UsageTracker.isDefaultHomeLauncher(this);
        boolean hasUsage = UsageTracker.hasUsageAccess(this);
        boolean hasOverlay = UsageTracker.canDrawOverlays(this);
        boolean canInstall = AppUpdater.canRequestPackageInstalls(this);

        StringBuilder msg = new StringBuilder();
        msg.append(isHome ? "✅" : "❌").append(" Màn hình chính mặc định (Home)\n");
        msg.append(hasAcc ? "✅" : "❌").append(" Chặn thoát tức thì (Accessibility)\n");
        msg.append(isAdmin ? "✅" : "❌").append(" Chống gỡ ứng dụng (Device Admin)\n");
        msg.append(isOwner ? "✅" : "⚪").append(" Device Owner (Khóa cứng tuyệt đối)\n");
        msg.append(hasUsage ? "✅" : "❌").append(" Thống kê sử dụng (Usage Access)\n");
        msg.append(hasOverlay ? "✅" : "❌").append(" Hiển thị nổi (Overlay)\n");
        msg.append(canInstall ? "✅" : "❌").append(" Tự động cập nhật OTA\n");
        msg.append("\n📊 Số lần cố thoát hôm nay: ").append(store.getEscapeAttemptsToday());
        if (!store.getLastEscapeAttempt().isEmpty()) {
            msg.append(" (gần nhất: ").append(store.getLastEscapeAttempt()).append(")");
        }

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("🛡️ Bảo vệ Kiosk & Bảo trì")
                .setMessage(msg.toString())
                .setNegativeButton("Đóng", null);

        if (!hasAcc) {
            b.setPositiveButton("Bật Chặn tức thì", (d, w) -> openAccessibilitySetup());
        } else if (!isAdmin) {
            b.setPositiveButton("Bật Chống gỡ app", (d, w) -> openDeviceAdminSetup());
        }

        if (isAdmin || isOwner) {
            b.setNeutralButton("🔓 Tắt Chống gỡ (Bảo trì)", (d, w) -> confirmDeactivateDeviceAdmin(isOwner));
        }
        b.show();
    }

    private void confirmDeactivateDeviceAdmin(boolean isOwner) {
        new AlertDialog.Builder(this)
                .setTitle("🔓 Tắt Quyền Chống gỡ?")
                .setMessage(isOwner
                        ? "Thiết bị đang bật Device Owner. Thao tác này sẽ tắt Lock Task, bỏ các giới hạn hệ thống và tắt quyền Quản trị để bạn bảo trì hoặc gỡ ứng dụng."
                        : "Thao tác này sẽ tắt Quyền Quản trị thiết bị (Device Admin) để bạn bảo trì hoặc gỡ cài đặt TQD KidGuard.")
                .setPositiveButton("Xác nhận tắt", (d, w) -> {
                    boolean ok = KidDeviceAdminReceiver.deactivateAdminForMaintenance(this);
                    refreshUi();
                    if (ok) {
                        Toast.makeText(this, "✅ Đã tắt quyền Chống gỡ để bảo trì.", Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, "⚠️ Không thể tắt tự động — dùng lệnh ADB: ./scripts/enable-device-owner.sh --remove", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void openUnknownSourcesSettings() {
        prepareSettingsBypass();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                return;
            } catch (Throwable ignored) {}
        }
        try {
            startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
        } catch (Throwable ignored) {}
    }

    private void showParentPinPrompt() {
        showParentPinPrompt("🔐 Về Màn hình Bố Mẹ", this::switchToParentHome);
    }

    private void showParentPinPrompt(String dialogTitle, Runnable onVerified) {
        final StringBuilder entered = new StringBuilder();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(14), dp(16), dp(12));
        box.setBackgroundColor(Color.parseColor("#0F172A"));

        TextView dotsTv = new TextView(this);
        dotsTv.setText("○  ○  ○  ○");
        dotsTv.setTextColor(Color.WHITE);
        dotsTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        dotsTv.setGravity(Gravity.CENTER);
        dotsTv.setPadding(0, dp(4), 0, dp(4));
        box.addView(dotsTv);

        TextView errTv = new TextView(this);
        errTv.setText("Nhập mã PIN của Bố Mẹ");
        errTv.setTextColor(Color.parseColor("#94A3B8"));
        errTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        errTv.setGravity(Gravity.CENTER);
        errTv.setPadding(0, 0, 0, dp(10));
        box.addView(errTv);

        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(dialogTitle)
                .setView(box)
                .setNegativeButton("Hủy", null)
                .create();

        Runnable refreshDots = () -> {
            StringBuilder sb = new StringBuilder();
            int len = Math.max(Math.max(4, store.getPinCode().length()), entered.length());
            for (int i = 0; i < len; i++) {
                if (i > 0) sb.append("  ");
                sb.append(i < entered.length() ? "●" : "○");
            }
            dotsTv.setText(sb.toString());
        };

        Runnable checkPin = () -> {
            if (entered.toString().equals(store.getPinCode())) {
                dlg.dismiss();
                if (onVerified != null) onVerified.run();
            }
        };

        String[][] rows = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"⌫", "0", "✓"}
        };
        for (String[] rKeys : rows) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(6);
            for (String k : rKeys) {
                Button kb = new Button(this);
                kb.setText(k);
                kb.setContentDescription("DLG_PIN_" + k);
                kb.setTextColor(Color.WHITE);
                kb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                kb.setTypeface(Typeface.DEFAULT_BOLD);
                GradientDrawable bg = new GradientDrawable();
                if ("✓".equals(k)) bg.setColor(Color.parseColor("#16A34A"));
                else if ("⌫".equals(k)) bg.setColor(Color.parseColor("#7F1D1D"));
                else bg.setColor(Color.parseColor("#1E293B"));
                bg.setCornerRadius(dp(10));
                kb.setBackground(bg);
                kb.setOnClickListener(v -> {
                    if ("⌫".equals(k)) {
                        if (entered.length() > 0) entered.deleteCharAt(entered.length() - 1);
                        refreshDots.run();
                    } else if ("✓".equals(k)) {
                        if (entered.toString().equals(store.getPinCode())) {
                            dlg.dismiss();
                            if (onVerified != null) onVerified.run();
                        } else {
                            int cnt = entered.length();
                            entered.setLength(0);
                            refreshDots.run();
                            errTv.setText("❌ Sai mã PIN (" + cnt + " số). Thử lại!");
                            errTv.setTextColor(Color.parseColor("#FCA5A5"));
                        }
                    } else if (entered.length() < 6) {
                        entered.append(k);
                        refreshDots.run();
                        errTv.setText("Đã nhập " + entered.length() + " số...");
                        errTv.setTextColor(Color.parseColor("#93C5FD"));
                        checkPin.run();
                    }
                });
                LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, dp(50), 1f);
                klp.setMargins(dp(4), 0, dp(4), 0);
                row.addView(kb, klp);
            }
            box.addView(row, rlp);
        }
        dlg.show();
    }

    private void switchToParentHome() {
        store.setParentMode(true);
        store.setSettingsBypassUntilMs(System.currentTimeMillis() + 120000L);
        KidDeviceAdminReceiver.clearKidsDeviceOwnerPolicies(this);
        KidDeviceAdminReceiver.stopLockTaskSafely(this);
        Intent pi = new Intent(this, KidsGuardService.class);
        pi.setAction(KidsGuardService.ACTION_ENTER_PARENT_MODE);
        startGuardServiceWithIntent(pi);
        Toast.makeText(this, "👨‍👩‍👧 Đã về Màn hình Bố Mẹ! Chạm thông báo TQD KidGuard để bật lại Chế độ Trẻ em.", Toast.LENGTH_LONG).show();
        finish();
    }

    private LinearLayout makeCard(String fillHex, String strokeHex) {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(14), dp(14), dp(14), dp(14));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fillHex));
        gd.setCornerRadius(dp(16));
        gd.setStroke(dp(1), Color.parseColor(strokeHex));
        ll.setBackground(gd);
        return ll;
    }

    private Button makeBtn(String label, String colorHex, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(dp(10), dp(9), dp(10), dp(9));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(colorHex));
        gd.setCornerRadius(dp(11));
        b.setBackground(gd);
        b.setOnClickListener(click);
        return b;
    }
}
