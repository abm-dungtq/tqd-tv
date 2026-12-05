package com.gathin.tabletguard;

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
import android.util.DisplayMetrics;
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
 * Tablet-First Persistent Kids Home Launcher & Parental Mode Switcher for TQD KidGuard Tablet.
 * Uses strictly weighted LinearLayout rows (zero GridLayout width=0 bugs), split-pane landscape header,
 * 5-column landscape / 4-column portrait app grid, Device Owner Lock Task integration,
 * and PIN-protected anti-escape setup & maintenance controls.
 */
public final class MainActivity extends Activity {

    public static final String EXTRA_ENTER_KIDS_MODE = "enter_kids_mode";

    private DeviceStore store;
    private FrameLayout headerAvatarView;
    private TextView headerTitleView;
    private TextView headerSubView;
    private TextView kioskTierBadgeView;
    private TextView pairBannerView;
    private TextView countdownBigView;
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
    private Button btnAdminPerm;
    private Button btnA11yPerm;
    private LinearLayout toolsCard;
    private LinearLayout toolsContainer;
    private LinearLayout rewardsCard;
    private TextView rewardsTextView;
    private LinearLayout appsContainer;
    private boolean triggeredZeroLock = false;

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
            if (intent == null) return;
            String act = intent.getAction();
            if (TabletGuardService.ACTION_LOCK_TASK_SYNC.equals(act)) {
                syncLockTaskState();
            } else {
                refreshUi();
            }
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

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        buildContentView();
        refreshUi();
    }

    @Override
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode, Configuration newConfig) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig);
        enforceFullscreenAgainstMultiWindow(isInMultiWindowMode);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode) {
        super.onMultiWindowModeChanged(isInMultiWindowMode);
        enforceFullscreenAgainstMultiWindow(isInMultiWindowMode);
    }

    private void enforceFullscreenAgainstMultiWindow(boolean isInMultiWindowMode) {
        if (isInMultiWindowMode && store != null && store.isPaired() && store.isSubscriptionActive() && !store.isParentMode()) {
            store.recordEscapeAttempt("Chia đôi màn hình / Đa cửa sổ");
            Toast.makeText(this, "🛡️ Chế độ Trẻ em không hỗ trợ chia đôi màn hình!", Toast.LENGTH_SHORT).show();
            try {
                Intent i = new Intent(this, MainActivity.class);
                i.putExtra(EXTRA_ENTER_KIDS_MODE, true);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
            } catch (Throwable ignored) {}
        }
    }

    private boolean handleLaunchIntent(Intent intent) {
        boolean forceKids = intent != null && intent.getBooleanExtra(EXTRA_ENTER_KIDS_MODE, false);
        boolean fromAppIcon = intent != null
                && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
                && !intent.hasCategory(Intent.CATEGORY_HOME);
        boolean fromHomeKey = intent != null && intent.hasCategory(Intent.CATEGORY_HOME);

        if (forceKids || (fromAppIcon && store.isParentMode())) {
            boolean wasParent = store.isParentMode();
            store.setParentMode(false);
            Intent ki = new Intent(this, TabletGuardService.class);
            ki.setAction(TabletGuardService.ACTION_ENTER_KIDS_MODE);
            startGuardServiceWithIntent(ki);
            if (wasParent) {
                Toast.makeText(this, "🛡️ Đã bật Màn hình Trẻ em", Toast.LENGTH_SHORT).show();
            }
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
    protected void onResume() {
        super.onResume();
        if (store.isParentMode() && getIntent() != null && getIntent().hasCategory(Intent.CATEGORY_HOME)) {
            if (handleLaunchIntent(getIntent())) return;
        }
        IntentFilter f = new IntentFilter();
        f.addAction(TabletGuardService.ACTION_UPDATE_UI);
        f.addAction(TabletGuardService.ACTION_LOCK_TASK_SYNC);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(uiReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(uiReceiver, f);
        }

        if (!store.isParentMode()) {
            Intent resumeIntent = new Intent(this, TabletGuardService.class);
            resumeIntent.setAction(TabletGuardService.ACTION_HOME_RESUMED);
            startGuardServiceWithIntent(resumeIntent);
        }

        Intent syncIntent = new Intent(this, TabletGuardService.class);
        syncIntent.setAction(TabletGuardService.ACTION_SYNC_NOW);
        startGuardServiceWithIntent(syncIntent);

        syncLockTaskState();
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

    private void syncLockTaskState() {
        if (store == null) return;
        boolean kidsActive = store.isPaired() && store.isSubscriptionActive() && !store.isParentMode();
        if (kidsActive && TabletDeviceAdminReceiver.isDeviceOwner(this)) {
            TabletDeviceAdminReceiver.syncDeviceOwnerPolicy(this, store, true,
                    store.isManualLocked() || store.getRemainingSec() <= 0 || store.isCurrentlyBedtime());
            TabletDeviceAdminReceiver.ensureLockTaskStarted(this);
        } else if (store.isParentMode() || !store.isPaired()) {
            TabletDeviceAdminReceiver.stopLockTaskSafely(this);
        }
    }

    private void startGuardService() {
        startGuardServiceWithIntent(new Intent(this, TabletGuardService.class));
    }

    private void startGuardServiceWithIntent(Intent i) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(i);
            } else {
                startService(i);
            }
        } catch (Throwable ignored) {}
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private boolean isLandscapeLayout() {
        Configuration cfg = getResources().getConfiguration();
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return cfg.orientation == Configuration.ORIENTATION_LANDSCAPE || dm.widthPixels > dm.heightPixels;
    }

    private void buildContentView() {
        boolean landscape = isLandscapeLayout();

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#070B14"));
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(landscape ? 24 : 16), dp(18), dp(landscape ? 24 : 16), dp(24));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Top Bar (Avatar + Greeting + Kiosk Tier Pill + Parent Mode)
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        headerAvatarView = AvatarHelper.buildHolder(this, 52);
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(52), dp(52));
        avLp.setMargins(0, 0, dp(12), 0);
        topRow.addView(headerAvatarView, avLp);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        headerTitleView = new TextView(this);
        headerTitleView.setText("🛡️ TQD KidGuard Tablet");
        headerTitleView.setTextColor(Color.WHITE);
        headerTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        headerTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleBox.addView(headerTitleView);

        headerSubView = new TextView(this);
        headerSubView.setTextColor(Color.parseColor("#94A3B8"));
        headerSubView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        titleBox.addView(headerSubView);

        topRow.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        kioskTierBadgeView = new TextView(this);
        kioskTierBadgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        kioskTierBadgeView.setTypeface(Typeface.DEFAULT_BOLD);
        kioskTierBadgeView.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout.LayoutParams ktLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ktLp.rightMargin = dp(8);
        topRow.addView(kioskTierBadgeView, ktLp);

        Button parentBtn = makeBtn("🔐 Màn Bố Mẹ", "#1E293B", v -> openParentMenuDialog());
        topRow.addView(parentBtn);
        root.addView(topRow);

        // Status & Countdown Card (Left) + Kids Tools Card (Right in landscape, stacked in portrait)
        LinearLayout statusCard = makeCard("#131A2B", "#3B82F6");

        pairBannerView = new TextView(this);
        pairBannerView.setTextColor(Color.parseColor("#FDE68A"));
        pairBannerView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        pairBannerView.setTypeface(Typeface.DEFAULT_BOLD);
        pairBannerView.setPadding(0, 0, 0, dp(8));
        statusCard.addView(pairBannerView);

        countdownBigView = new TextView(this);
        countdownBigView.setTextColor(Color.WHITE);
        countdownBigView.setTextSize(TypedValue.COMPLEX_UNIT_SP, landscape ? 36 : 30);
        countdownBigView.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        countdownBigView.setText("02:00:00");
        statusCard.addView(countdownBigView);

        timeSummaryView = new TextView(this);
        timeSummaryView.setTextColor(Color.parseColor("#93C5FD"));
        timeSummaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        timeSummaryView.setTypeface(Typeface.DEFAULT_BOLD);
        timeSummaryView.setPadding(0, dp(2), 0, 0);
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
            Intent si = new Intent(this, TabletGuardService.class);
            si.setAction(TabletGuardService.ACTION_SYNC_NOW);
            startGuardServiceWithIntent(si);
            Toast.makeText(this, "Đang đồng bộ với tv.tqd.me...", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sbLp.leftMargin = dp(6);
        quickRow.addView(syncBtn, sbLp);
        statusCard.addView(quickRow, qrLp);

        // Configurable Kids Tools Card
        toolsCard = makeCard("#0F172A", "#06B6D4");
        TextView toolsHead = new TextView(this);
        toolsHead.setText("🧰 Công cụ học tập & tiện ích của con");
        toolsHead.setTextColor(Color.parseColor("#7DD3FC"));
        toolsHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        toolsHead.setTypeface(Typeface.DEFAULT_BOLD);
        toolsHead.setPadding(0, 0, 0, dp(8));
        toolsCard.addView(toolsHead);

        toolsContainer = new LinearLayout(this);
        toolsContainer.setOrientation(LinearLayout.VERTICAL);
        toolsCard.addView(toolsContainer);

        if (landscape) {
            // Split-pane landscape header row
            LinearLayout splitHeader = new LinearLayout(this);
            splitHeader.setOrientation(LinearLayout.HORIZONTAL);
            splitHeader.setBaselineAligned(false);
            LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            shLp.topMargin = dp(14);

            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.1f);
            leftLp.rightMargin = dp(8);
            splitHeader.addView(statusCard, leftLp);

            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.0f);
            rightLp.leftMargin = dp(8);
            splitHeader.addView(toolsCard, rightLp);

            root.addView(splitHeader, shLp);
        } else {
            LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            scLp.topMargin = dp(14);
            root.addView(statusCard, scLp);

            LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tcLp.topMargin = dp(12);
            root.addView(toolsCard, tcLp);
        }

        // In-App OTA Update Card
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

        // Permissions & Anti-Escape Setup Card (PIN-protected when paired in Kids Mode)
        permsCard = makeCard("#2E1010", "#EF4444");
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pcLp.topMargin = dp(12);
        TextView permHead = new TextView(this);
        permHead.setText("⚙️ Hoàn tất thiết lập bảo vệ chống thoát cho Máy tính bảng");
        permHead.setTextColor(Color.parseColor("#FCA5A5"));
        permHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        permHead.setTypeface(Typeface.DEFAULT_BOLD);
        permsCard.addView(permHead);

        btnUsagePerm = addSetupButton(permsCard, "1. Cấp quyền Thống kê sử dụng", "#B91C1C",
                v -> runWithParentPinIfActive("🔐 Nhập PIN để cấp quyền Thống kê", () -> {
                    store.setSettingsBypassUntilMs(System.currentTimeMillis() + 45000L);
                    openIntentSafely(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
                }));

        btnOverlayPerm = addSetupButton(permsCard, "2. Cấp quyền Hiển thị trên ứng dụng khác", "#B91C1C",
                v -> runWithParentPinIfActive("🔐 Nhập PIN để cấp quyền Hiển thị nổi", () -> {
                    store.setSettingsBypassUntilMs(System.currentTimeMillis() + 45000L);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        openIntentSafely(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                    }
                }));

        btnDefaultHomePerm = addSetupButton(permsCard, "3. Đặt làm Màn hình chính mặc định", "#B91C1C",
                v -> runWithParentPinIfActive("🔐 Nhập PIN để đặt Home mặc định", () -> {
                    store.setSettingsBypassUntilMs(System.currentTimeMillis() + 45000L);
                    openIntentSafely(new Intent(Settings.ACTION_HOME_SETTINGS));
                }));

        btnInstallPerm = addSetupButton(permsCard, "4. Cấp quyền Tự động cập nhật", "#B91C1C",
                v -> runWithParentPinIfActive("🔐 Nhập PIN để cấp quyền Tự cập nhật", this::openUnknownSourcesSettings));

        btnAdminPerm = addSetupButton(permsCard, "5. Chống gỡ ứng dụng (Device Admin)", "#9A3412",
                v -> runWithParentPinIfActive("🔐 Nhập PIN để bật Chống gỡ (Device Admin)", this::requestDeviceAdminActivation));

        btnA11yPerm = addSetupButton(permsCard, "6. Chặn thoát tức thì (Hỗ trợ tiếp cận <50ms)", "#9A3412",
                v -> runWithParentPinIfActive("🔐 Nhập PIN để bật Chặn thoát tức thì", () -> {
                    store.setSettingsBypassUntilMs(System.currentTimeMillis() + 60000L);
                    openIntentSafely(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                }));

        root.addView(permsCard, pcLp);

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

        // Whitelisted Apps Header & Responsive Weighted Grid
        TextView appsTitle = new TextView(this);
        appsTitle.setText("📱 Ứng dụng của con");
        appsTitle.setTextColor(Color.WHITE);
        appsTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        appsTitle.setTypeface(Typeface.DEFAULT_BOLD);
        appsTitle.setPadding(0, dp(16), 0, dp(10));
        root.addView(appsTitle);

        appsContainer = new LinearLayout(this);
        appsContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(appsContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(scroll);
    }

    private Button addSetupButton(LinearLayout parent, String label, String colorHex, View.OnClickListener click) {
        Button b = makeBtn(label, colorHex, click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        parent.addView(b, lp);
        return b;
    }

    private void refreshUi() {
        if (store == null || headerTitleView == null) return;
        boolean paired = store.isPaired();
        String childName = store.getChildName();
        String childAvatar = store.getChildAvatar();
        String ownerAvatar = store.getOwnerAvatar();
        headerTitleView.setText(!childName.isEmpty() ? ("👋 " + childName) : "🛡️ TQD KidGuard Tablet");
        AvatarHelper.bind(
                headerAvatarView,
                this,
                !childAvatar.isEmpty() ? childAvatar : ownerAvatar,
                !childName.isEmpty() ? "🧒" : "🛡️",
                52
        );
        headerSubView.setText(paired
                ? ("Bố/Mẹ: " + store.getOwnerName() + " • Mã " + store.getFormattedPairingCode())
                : ("Chưa ghép nối • Mã ghép: " + store.getFormattedPairingCode()));

        boolean isDo = TabletDeviceAdminReceiver.isDeviceOwner(this);
        boolean isAdmin = TabletDeviceAdminReceiver.isDeviceAdmin(this);
        boolean hasA11y = TabletAccessibilityService.isConnected();
        GradientDrawable tierBg = new GradientDrawable();
        tierBg.setCornerRadius(dp(999));
        if (isDo) {
            kioskTierBadgeView.setText("🔒 Cấp 3 • Device Owner");
            kioskTierBadgeView.setTextColor(Color.parseColor("#86EFAC"));
            tierBg.setColor(Color.parseColor("#2622C55E"));
            tierBg.setStroke(dp(1), Color.parseColor("#22C55E"));
        } else if (hasA11y && isAdmin) {
            kioskTierBadgeView.setText("🛡️ Cấp 2 • Nâng cao");
            kioskTierBadgeView.setTextColor(Color.parseColor("#7DD3FC"));
            tierBg.setColor(Color.parseColor("#2638BDF8"));
            tierBg.setStroke(dp(1), Color.parseColor("#38BDF8"));
        } else {
            kioskTierBadgeView.setText("⚠️ Cấp 1 • Cơ bản");
            kioskTierBadgeView.setTextColor(Color.parseColor("#FDE68A"));
            tierBg.setColor(Color.parseColor("#2DF59E0B"));
            tierBg.setStroke(dp(1), Color.parseColor("#F59E0B"));
        }
        kioskTierBadgeView.setBackground(tierBg);

        if (!paired) {
            pairBannerView.setVisibility(View.VISIBLE);
            pairBannerView.setText("🔗 Mã ghép nối máy tính bảng: " + store.getFormattedPairingCode()
                    + "\nMở https://tv.tqd.me trên điện thoại bố mẹ để kết nối.");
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
        boolean homeSatisfied = isDefaultHome || ("Amazon".equalsIgnoreCase(Build.MANUFACTURER) && hasA11y);

        boolean allConfigured = hasUsage && hasOverlay && homeSatisfied && hasInstallPerm && isAdmin && hasA11y;
        permsCard.setVisibility(allConfigured ? View.GONE : View.VISIBLE);
        btnUsagePerm.setVisibility(hasUsage ? View.GONE : View.VISIBLE);
        btnOverlayPerm.setVisibility(hasOverlay ? View.GONE : View.VISIBLE);
        btnDefaultHomePerm.setVisibility(homeSatisfied ? View.GONE : View.VISIBLE);
        btnInstallPerm.setVisibility(hasInstallPerm ? View.GONE : View.VISIBLE);
        btnAdminPerm.setVisibility(isAdmin ? View.GONE : View.VISIBLE);
        btnA11yPerm.setVisibility(hasA11y ? View.GONE : View.VISIBLE);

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
            updateStatusView.setText("🚀 Có phiên bản mới TQD KidGuard Tablet " + verLbl + "\n" + msgLine);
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

        int cols = isLandscapeLayout() ? 2 : 2;
        for (int i = 0; i < buttons.size(); i += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rlp.topMargin = dp(8);

            for (int c = 0; c < cols; c++) {
                int idx = i + c;
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                clp.setMargins(c == 0 ? 0 : dp(4), 0, c == cols - 1 ? 0 : dp(4), 0);
                if (idx < buttons.size()) {
                    row.addView(buttons.get(idx), clp);
                } else {
                    row.addView(new View(this), clp);
                }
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
        timerTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44);
        timerTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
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
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            appsContainer.addView(empty);
            return;
        }

        // Responsive Tablet Grid: 5 cols in landscape, 4 cols in portrait (always weighted LinearLayout rows!)
        int cols = isLandscapeLayout() ? 5 : 4;
        PackageManager pm = getPackageManager();
        for (int i = 0; i < visible.size(); i += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rlp.topMargin = dp(10);

            for (int col = 0; col < cols; col++) {
                int idx = i + col;
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                clp.setMargins(dp(5), 0, dp(5), 0);

                if (idx >= visible.size()) {
                    View spacer = new View(this);
                    row.addView(spacer, clp);
                    continue;
                }

                UsageTracker.AppItem app = visible.get(idx);
                LinearLayout tile = new LinearLayout(this);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER);
                tile.setPadding(dp(10), dp(14), dp(10), dp(12));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#131A2B"));
                bg.setCornerRadius(dp(18));
                bg.setStroke(dp(1), Color.parseColor("#26324B"));
                tile.setBackground(bg);

                ImageView iv = new ImageView(this);
                try {
                    Drawable icon = pm.getApplicationIcon(app.pkg);
                    iv.setImageDrawable(icon);
                } catch (Throwable ignored) {}
                tile.addView(iv, new LinearLayout.LayoutParams(dp(50), dp(50)));

                TextView tv = new TextView(this);
                tv.setText(app.label);
                tv.setTextColor(Color.WHITE);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                tv.setMaxLines(2);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setGravity(Gravity.CENTER);
                tv.setPadding(0, dp(7), 0, 0);
                tile.addView(tv);

                tile.setOnClickListener(v -> launchAllowedApp(app.pkg));
                row.addView(tile, clp);
            }
            appsContainer.addView(row, rlp);
        }
    }

    private void launchAllowedApp(String pkg) {
        if (store != null && store.isPaired() && store.isSubscriptionActive() && !store.isParentMode()) {
            if (store.isManualLocked()
                    || (System.currentTimeMillis() >= store.getTempUnlockUntilMs()
                    && (store.isCurrentlyBedtime() || store.getRemainingSec() <= 0))) {
                Intent lockIntent = new Intent(this, TabletGuardService.class);
                lockIntent.setAction(TabletGuardService.ACTION_ENFORCE_ESCAPE);
                lockIntent.putExtra("pkg", pkg);
                lockIntent.putExtra("label", UsageTracker.getAppLabel(this, pkg));
                startGuardServiceWithIntent(lockIntent);
                return;
            }
        }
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
        if (store == null || timeSummaryView == null || timeProgress == null || countdownBigView == null) return;
        int remSec = store.getRemainingSec();
        int hrs = remSec / 3600;
        int mins = (remSec % 3600) / 60;
        int secs = remSec % 60;
        if (hrs > 0) {
            countdownBigView.setText(String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs));
        } else {
            countdownBigView.setText(String.format(Locale.US, "%02d:%02d", mins, secs));
        }
        countdownBigView.setTextColor(remSec <= 60 ? Color.parseColor("#FCA5A5") : Color.WHITE);

        int remTotalMin = remSec / 60;
        int usedMin = store.getUsedActiveMin();
        int denomMin = Math.max(1, Math.max(store.getDailyLimitMin(), usedMin + remTotalMin));
        timeSummaryView.setText(String.format(Locale.US,
                "⏱️ Còn lại hôm nay • Đã dùng: %d phút / Giới hạn: %d phút", usedMin, store.getDailyLimitMin()));
        timeProgress.setProgress(Math.min(100, (remSec * 100) / (denomMin * 60)));

        if (remSec > 0) {
            triggeredZeroLock = false;
        } else if (!triggeredZeroLock
                && store.isPaired()
                && store.isSubscriptionActive()
                && !store.isParentMode()
                && System.currentTimeMillis() >= store.getTempUnlockUntilMs()) {
            triggeredZeroLock = true;
            Intent lockIntent = new Intent(this, TabletGuardService.class);
            lockIntent.setAction(TabletGuardService.ACTION_ENFORCE_ESCAPE);
            startGuardServiceWithIntent(lockIntent);
        }
    }

    private void openQuickRequestDialog() {
        if (!store.isPaired()) {
            Toast.makeText(this, "Máy chưa ghép nối trên tv.tqd.me (mã: " + store.getFormattedPairingCode() + ")", Toast.LENGTH_LONG).show();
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
            runWithParentPinIfActive("🔐 Nhập PIN để cấp quyền Tự cập nhật", this::openUnknownSourcesSettings);
            return;
        }
        Toast.makeText(this, "⬇️ Đang kiểm tra & tải bản cập nhật mới...", Toast.LENGTH_SHORT).show();
        AppUpdater.checkAndDownloadAsync(this, store, true, () -> runOnUiThread(this::refreshUi));
    }

    private void runWithParentPinIfActive(String title, Runnable action) {
        if (store.isPaired() && !store.isParentMode()) {
            showParentPinPrompt(title, action);
        } else {
            action.run();
        }
    }

    private void openUnknownSourcesSettings() {
        store.setSettingsBypassUntilMs(System.currentTimeMillis() + 45000L);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                return;
            } catch (Throwable ignored) {}
        }
        openIntentSafely(new Intent(Settings.ACTION_SECURITY_SETTINGS));
    }

    private void requestDeviceAdminActivation() {
        store.setSettingsBypassUntilMs(System.currentTimeMillis() + 45000L);
        try {
            Intent intent = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
            intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, TabletDeviceAdminReceiver.getComponentName(this));
            intent.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Giúp TQD KidGuard ngăn trẻ tự ý gỡ ứng dụng khi đang ở Chế độ Trẻ em.");
            startActivity(intent);
        } catch (Throwable e) {
            openIntentSafely(new Intent(Settings.ACTION_SECURITY_SETTINGS));
        }
    }

    private void openIntentSafely(Intent intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable ignored) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable ignored2) {}
        }
    }

    private void openParentMenuDialog() {
        boolean isAdmin = TabletDeviceAdminReceiver.isDeviceAdmin(this);
        boolean isDo = TabletDeviceAdminReceiver.isDeviceOwner(this);
        showParentPinPrompt("🔐 Xác nhận PIN Bố Mẹ", () -> {
            if (!isAdmin && !isDo) {
                switchToParentHome();
                return;
            }
            String[] items = new String[]{
                    "👨‍👩‍👧 Chuyển sang Màn hình Bố Mẹ",
                    "🛡️ Tắt bảo vệ chống gỡ (Device Admin) để bảo trì/gỡ app"
            };
            new AlertDialog.Builder(this)
                    .setTitle("👨‍👩‍👧 Tùy chọn Phụ huynh")
                    .setItems(items, (d, which) -> {
                        if (which == 0) {
                            switchToParentHome();
                        } else {
                            TabletDeviceAdminReceiver.stopLockTaskSafely(this);
                            TabletDeviceAdminReceiver.deactivateDeviceAdmin(this);
                            Toast.makeText(this, "Đã tắt Device Admin — bố mẹ có thể bảo trì hoặc gỡ app bình thường.", Toast.LENGTH_LONG).show();
                            refreshUi();
                        }
                    })
                    .setNegativeButton("Đóng", null)
                    .show();
        });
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
        TabletDeviceAdminReceiver.stopLockTaskSafely(this);
        Intent pi = new Intent(this, TabletGuardService.class);
        pi.setAction(TabletGuardService.ACTION_ENTER_PARENT_MODE);
        startGuardServiceWithIntent(pi);
        Toast.makeText(this, "👨‍👩‍👧 Đã về Màn hình Bố Mẹ! Chạm thông báo TQD KidGuard để bật lại Chế độ Trẻ em.", Toast.LENGTH_LONG).show();
        finish();
    }

    private LinearLayout makeCard(String fillHex, String strokeHex) {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fillHex));
        gd.setCornerRadius(dp(18));
        gd.setStroke(dp(1), Color.parseColor(strokeHex));
        ll.setBackground(gd);
        return ll;
    }

    private Button makeBtn(String label, String colorHex, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(colorHex));
        gd.setCornerRadius(dp(12));
        b.setBackground(gd);
        b.setOnClickListener(click);
        return b;
    }
}
