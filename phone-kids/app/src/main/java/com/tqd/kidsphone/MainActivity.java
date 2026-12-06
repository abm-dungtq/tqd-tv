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

import org.json.JSONArray;
import org.json.JSONObject;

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
    private TextView starsPillView;
    private TextView pairBannerView;
    private TextView countdownBigView;
    private TextView timeSummaryView;
    private ProgressBar timeProgress;
    private Button askTimeBtn;
    private LinearLayout lockHubCard;
    private TextView lockHubTitleView;
    private TextView lockHubSubView;
    private LinearLayout lockHubActionsBox;
    private LinearLayout bottomNavBar;
    private Button navAppsBtn;
    private Button navEarnBtn;
    private Button navToolsBtn;
    private LinearLayout appsTabPane;
    private LinearLayout earnTabPane;
    private LinearLayout toolsTabPane;
    private TextView quizProgressSubView;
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
    private Button btnNotifAccessPerm;
    private LinearLayout toolsCard;
    private LinearLayout toolsContainer;
    private LinearLayout rewardsCard;
    private LinearLayout rewardsListBox;
    private LinearLayout appsContainer;
    private String activeKidsTab = "apps";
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

    private int getStatusBarHeightPx() {
        try {
            int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
            int h = resId > 0 ? getResources().getDimensionPixelSize(resId) : 0;
            if (h <= 0) h = dp(24);
            return Math.min(h, dp(48));
        } catch (Throwable ignored) {
            return dp(24);
        }
    }

    private void buildContentView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#070B14"));
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int topPad = Math.max(dp(24), getStatusBarHeightPx() + dp(10));
        root.setPadding(dp(16), topPad, dp(16), dp(26));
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

        starsPillView = new TextView(this);
        starsPillView.setText("⭐ 0");
        starsPillView.setTextColor(Color.parseColor("#FDE68A"));
        starsPillView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        starsPillView.setTypeface(Typeface.DEFAULT_BOLD);
        starsPillView.setPadding(dp(10), dp(6), dp(10), dp(6));
        GradientDrawable spBg = new GradientDrawable();
        spBg.setColor(Color.parseColor("#2A1D06"));
        spBg.setCornerRadius(dp(999));
        spBg.setStroke(dp(1), Color.parseColor("#F59E0B"));
        starsPillView.setBackground(spBg);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spLp.rightMargin = dp(6);
        topRow.addView(starsPillView, spLp);

        Button parentBtn = makeBtn("🔐", "#1E293B", v ->
                showParentPinPrompt("🔐 Menu Bố Mẹ", this::openParentMenuDialog));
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

        countdownBigView = new TextView(this);
        countdownBigView.setTextColor(Color.WHITE);
        countdownBigView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
        countdownBigView.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        countdownBigView.setText("02:00:00");
        statusCard.addView(countdownBigView);

        timeSummaryView = new TextView(this);
        timeSummaryView.setTextColor(Color.parseColor("#BAE6FD"));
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
            Intent si = new Intent(this, KidsGuardService.class);
            si.setAction(KidsGuardService.ACTION_SYNC_NOW);
            startGuardServiceWithIntent(si);
            Toast.makeText(this, "Đang đồng bộ với tv.tqd.me...", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sbLp.leftMargin = dp(6);
        quickRow.addView(syncBtn, sbLp);

        statusCard.addView(quickRow, qrLp);

        root.addView(statusCard, scLp);

        // Lock + Earn Hub Card (shown when hard-locked, bedtime, or remaining == 0)
        lockHubCard = makeCard("#111827", "#F59E0B");
        lockHubCard.setVisibility(View.GONE);
        LinearLayout.LayoutParams lhLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lhLp.topMargin = dp(12);

        lockHubTitleView = new TextView(this);
        lockHubTitleView.setTextColor(Color.parseColor("#FDE68A"));
        lockHubTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        lockHubTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        lockHubCard.addView(lockHubTitleView);

        lockHubSubView = new TextView(this);
        lockHubSubView.setTextColor(Color.parseColor("#CBD5E1"));
        lockHubSubView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        lockHubSubView.setPadding(0, dp(4), 0, dp(12));
        lockHubCard.addView(lockHubSubView);

        lockHubActionsBox = new LinearLayout(this);
        lockHubActionsBox.setOrientation(LinearLayout.VERTICAL);
        lockHubCard.addView(lockHubActionsBox);
        root.addView(lockHubCard, lhLp);

        // 3-Tab Switcher for Kids Home
        bottomNavBar = new LinearLayout(this);
        bottomNavBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomNavBar.setPadding(dp(4), dp(4), dp(4), dp(4));
        GradientDrawable navBg = new GradientDrawable();
        navBg.setColor(Color.parseColor("#0F172A"));
        navBg.setCornerRadius(dp(14));
        navBg.setStroke(dp(1), Color.parseColor("#26324B"));
        bottomNavBar.setBackground(navBg);
        LinearLayout.LayoutParams bnLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bnLp.topMargin = dp(12);

        navAppsBtn = makeBtn("🏠 Ứng dụng", "#2563EB", v -> switchKidsTab("apps"));
        LinearLayout.LayoutParams n1Lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        n1Lp.rightMargin = dp(4);
        bottomNavBar.addView(navAppsBtn, n1Lp);

        navEarnBtn = makeBtn("🎯 Kiếm giờ", "#0F172A", v -> switchKidsTab("earn"));
        LinearLayout.LayoutParams n2Lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        n2Lp.leftMargin = dp(2);
        n2Lp.rightMargin = dp(2);
        bottomNavBar.addView(navEarnBtn, n2Lp);

        navToolsBtn = makeBtn("🧰 Tiện ích", "#0F172A", v -> switchKidsTab("tools"));
        LinearLayout.LayoutParams n3Lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        n3Lp.leftMargin = dp(4);
        bottomNavBar.addView(navToolsBtn, n3Lp);
        root.addView(bottomNavBar, bnLp);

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

        btnNotifAccessPerm = makeBtn("7. Bật Nhận cuộc gọi Zalo (Thông báo)", "#B91C1C", v ->
                runWithParentPinIfNeeded("🔐 Nhập PIN để bật Nhận cuộc gọi Zalo", this::openNotificationListenerSetup));
        LinearLayout.LayoutParams naLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        naLp.topMargin = dp(8);
        permsCard.addView(btnNotifAccessPerm, naLp);
        root.addView(permsCard, pcLp);

        // Tab Panes
        appsTabPane = new LinearLayout(this);
        appsTabPane.setOrientation(LinearLayout.VERTICAL);
        root.addView(appsTabPane, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        earnTabPane = new LinearLayout(this);
        earnTabPane.setOrientation(LinearLayout.VERTICAL);
        earnTabPane.setVisibility(View.GONE);
        root.addView(earnTabPane, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        toolsTabPane = new LinearLayout(this);
        toolsTabPane.setOrientation(LinearLayout.VERTICAL);
        toolsTabPane.setVisibility(View.GONE);
        root.addView(toolsTabPane, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // EARN TAB: Quiz Card + Homework Camera Card + Clickable Rewards Card
        LinearLayout quizCard = makeCard("#10213A", "#38BDF8");
        LinearLayout.LayoutParams qzLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qzLp.topMargin = dp(12);
        TextView qzTitle = new TextView(this);
        qzTitle.setText("🧠 Thử thách Lớp " + store.getChildGrade() + " — Kiếm +5 phút");
        qzTitle.setTextColor(Color.WHITE);
        qzTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        qzTitle.setTypeface(Typeface.DEFAULT_BOLD);
        quizCard.addView(qzTitle);

        quizProgressSubView = new TextView(this);
        quizProgressSubView.setTextColor(Color.parseColor("#93C5FD"));
        quizProgressSubView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        quizProgressSubView.setPadding(0, dp(4), 0, dp(10));
        quizCard.addView(quizProgressSubView);

        LinearLayout qzRow = new LinearLayout(this);
        qzRow.setOrientation(LinearLayout.HORIZONTAL);
        Button btnMath = makeBtn("🔢 Giải Toán", "#2563EB", v -> openQuizActivity("math"));
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        mLp.rightMargin = dp(4);
        qzRow.addView(btnMath, mLp);
        Button btnOther = makeBtn("🇬🇧 Anh / 📖 Việt", "#0284C7", v -> openQuizActivity("english"));
        LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        oLp.leftMargin = dp(4);
        qzRow.addView(btnOther, oLp);
        quizCard.addView(qzRow);
        earnTabPane.addView(quizCard, qzLp);

        LinearLayout camCard = makeCard("#1E1B38", "#8B5CF6");
        LinearLayout.LayoutParams cmLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cmLp.topMargin = dp(12);
        TextView cmTitle = new TextView(this);
        cmTitle.setText("📷 Chụp bài tập / việc đã làm gửi Bố Mẹ");
        cmTitle.setTextColor(Color.WHITE);
        cmTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        cmTitle.setTypeface(Typeface.DEFAULT_BOLD);
        camCard.addView(cmTitle);
        TextView cmSub = new TextView(this);
        cmSub.setText("Chụp trang vở đã làm hoặc góc học tập gọn gàng để bố mẹ duyệt thưởng thêm giờ.");
        cmSub.setTextColor(Color.parseColor("#C4B5FD"));
        cmSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        cmSub.setPadding(0, dp(4), 0, dp(10));
        camCard.addView(cmSub);
        Button btnCam = makeBtn("📸 Mở máy ảnh gửi bài", "#7C3AED", v -> openHomeworkCamera(0L, "Bài tập Toán / Vở"));
        camCard.addView(btnCam, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));
        earnTabPane.addView(camCard, cmLp);

        // Open Interactive Rewards Card (inside Earn Tab)
        rewardsCard = makeCard("#102A1C", "#22C55E");
        LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rcLp.topMargin = dp(12);
        TextView rwHead = new TextView(this);
        rwHead.setText("🏆 Nhiệm vụ bố mẹ giao (chạm để chụp nộp):");
        rwHead.setTextColor(Color.parseColor("#86EFAC"));
        rwHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        rwHead.setTypeface(Typeface.DEFAULT_BOLD);
        rwHead.setPadding(0, 0, 0, dp(6));
        rewardsCard.addView(rwHead);

        rewardsListBox = new LinearLayout(this);
        rewardsListBox.setOrientation(LinearLayout.VERTICAL);
        rewardsCard.addView(rewardsListBox);
        earnTabPane.addView(rewardsCard, rcLp);

        // TOOLS TAB: Configurable Kids Tools Card
        toolsCard = makeCard("#0F172A", "#06B6D4");
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tcLp.topMargin = dp(12);
        TextView toolsHead = new TextView(this);
        toolsHead.setText("🧰 Công cụ học tập & liên lạc Bố Mẹ");
        toolsHead.setTextColor(Color.parseColor("#7DD3FC"));
        toolsHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        toolsHead.setTypeface(Typeface.DEFAULT_BOLD);
        toolsHead.setPadding(0, 0, 0, dp(8));
        toolsCard.addView(toolsHead);

        toolsContainer = new LinearLayout(this);
        toolsContainer.setOrientation(LinearLayout.VERTICAL);
        toolsCard.addView(toolsContainer);
        toolsTabPane.addView(toolsCard, tcLp);

        // APPS TAB: Whitelisted Apps Header & Grid
        TextView appsTitle = new TextView(this);
        appsTitle.setText("📱 Ứng dụng của con");
        appsTitle.setTextColor(Color.WHITE);
        appsTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        appsTitle.setTypeface(Typeface.DEFAULT_BOLD);
        appsTitle.setPadding(0, dp(14), 0, dp(8));
        appsTabPane.addView(appsTitle);

        appsContainer = new LinearLayout(this);
        appsContainer.setOrientation(LinearLayout.VERTICAL);
        appsTabPane.addView(appsContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(scroll);
    }

    private void switchKidsTab(String tab) {
        activeKidsTab = tab;
        appsTabPane.setVisibility("apps".equals(tab) ? View.VISIBLE : View.GONE);
        earnTabPane.setVisibility("earn".equals(tab) ? View.VISIBLE : View.GONE);
        toolsTabPane.setVisibility("tools".equals(tab) ? View.VISIBLE : View.GONE);
        setButtonBgColor(navAppsBtn, "apps".equals(tab) ? "#2563EB" : "#0F172A");
        setButtonBgColor(navEarnBtn, "earn".equals(tab) ? "#2563EB" : "#0F172A");
        setButtonBgColor(navToolsBtn, "tools".equals(tab) ? "#2563EB" : "#0F172A");
    }

    private void openQuizActivity(String subject) {
        if (!store.isPaired()) {
            Toast.makeText(this, "Máy chưa ghép nối trên tv.tqd.me!", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(this, QuizActivity.class);
        i.putExtra(QuizActivity.EXTRA_SUBJECT, subject);
        startActivity(i);
    }

    private void openHomeworkCamera(long rewardId, String title) {
        if (!store.isPaired()) {
            Toast.makeText(this, "Máy chưa ghép nối trên tv.tqd.me!", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(this, HomeworkCameraActivity.class);
        i.putExtra(HomeworkCameraActivity.EXTRA_REWARD_ID, rewardId);
        i.putExtra(HomeworkCameraActivity.EXTRA_REWARD_TITLE, title);
        startActivity(i);
    }

    private boolean isHardDeviceLockedNow() {
        if (!store.isPaired() || !store.isSubscriptionActive() || store.isParentMode()) return false;
        if (store.isManualLocked()) return true;
        if (System.currentTimeMillis() < store.getTempUnlockUntilMs()) return false;
        return store.isCurrentlyBedtime() || store.getRemainingSec() <= 0;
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
                ? "Chúc con học tốt & vui khỏe 🌟"
                : ("Chưa ghép nối • Mã ghép: " + store.getPairingCode()));
        starsPillView.setText("⭐ " + store.getQuizStarsTotal());
        quizProgressSubView.setText("Hôm nay: +" + store.getQuizEarnedTodayMin() + "/"
                + store.getQuizDailyCapMin() + " phút • ⭐ " + store.getQuizStarsTotal() + " Sao");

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
        boolean hasNotifAccess = !store.isAllowZaloCalls() || CallNotificationListenerService.isServiceEnabled(this);

        boolean allCoreSetup = hasUsage && hasOverlay && isDefaultHome && hasInstallPerm && isAdmin && hasAccessibility && hasNotifAccess;
        permsCard.setVisibility(allCoreSetup ? View.GONE : View.VISIBLE);
        btnUsagePerm.setVisibility(hasUsage ? View.GONE : View.VISIBLE);
        btnOverlayPerm.setVisibility(hasOverlay ? View.GONE : View.VISIBLE);
        btnDefaultHomePerm.setVisibility(isDefaultHome ? View.GONE : View.VISIBLE);
        btnInstallPerm.setVisibility(hasInstallPerm ? View.GONE : View.VISIBLE);
        btnDeviceAdminPerm.setVisibility(isAdmin ? View.GONE : View.VISIBLE);
        btnAccessibilityPerm.setVisibility(hasAccessibility ? View.GONE : View.VISIBLE);
        btnNotifAccessPerm.setVisibility(hasNotifAccess ? View.GONE : View.VISIBLE);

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
        populateRewardsSection();
        populateAppsGrid();

        boolean hardLocked = isHardDeviceLockedNow();
        if (hardLocked) {
            lockHubCard.setVisibility(View.VISIBLE);
            bottomNavBar.setVisibility(View.GONE);
            appsTabPane.setVisibility(View.GONE);
            earnTabPane.setVisibility(View.GONE);
            toolsTabPane.setVisibility(View.GONE);
            populateLockEarnHub();
        } else {
            lockHubCard.setVisibility(View.GONE);
            bottomNavBar.setVisibility(View.VISIBLE);
            switchKidsTab(activeKidsTab);
        }
    }

    private void populateLockEarnHub() {
        lockHubActionsBox.removeAllViews();
        boolean bedtime = store.isCurrentlyBedtime();
        boolean manual = store.isManualLocked();
        if (bedtime) {
            lockHubTitleView.setText("🌙 Đã đến giờ đi ngủ rồi");
            lockHubSubView.setText("Nghỉ ngơi giữ sức khỏe nhé con! Con vẫn có thể gọi cho Bố/Mẹ nếu cần.");
        } else if (manual) {
            lockHubTitleView.setText("🔒 Bố mẹ đang tạm khóa máy");
            lockHubSubView.setText(store.getLockReason().isEmpty()
                    ? "Con có thể làm bài tập chụp ảnh hoặc xin bố mẹ mở lại."
                    : store.getLockReason());
        } else {
            lockHubTitleView.setText("⏳ Hết giờ dùng máy rồi!");
            lockHubSubView.setText("Con có thể giải 5 câu Lớp " + store.getChildGrade()
                    + " hoặc chụp ảnh bài tập đã làm gửi Bố Mẹ để kiếm thêm giờ ngay:");
        }

        if (!bedtime && !manual && store.isQuizEnabled()) {
            Button qBtn = makeBtn("🧠 Giải 5 câu Lớp " + store.getChildGrade() + " (+" + store.getQuizBonusMin() + " phút)", "#2563EB",
                    v -> openQuizActivity("math"));
            lockHubActionsBox.addView(qBtn, makeLockActionLp(0));
        }
        if (!bedtime && store.isProofCameraEnabled()) {
            Button cBtn = makeBtn("📷 Chụp bài tập / việc đã làm gửi Bố Mẹ", "#7C3AED",
                    v -> openHomeworkCamera(0L, "Bài tập Toán / Vở"));
            lockHubActionsBox.addView(cBtn, makeLockActionLp(8));
        }
        if (store.isToolEnabled("askTime", true)) {
            Button aBtn = makeBtn("🙋 Xin Bố Mẹ thêm giờ", "#0284C7", v -> openQuickRequestDialog());
            lockHubActionsBox.addView(aBtn, makeLockActionLp(8));
        }
        if (store.isToolEnabled("callParent", true)) {
            LinearLayout callRow = new LinearLayout(this);
            callRow.setOrientation(LinearLayout.HORIZONTAL);
            String p1 = store.getParentPhone();
            String p2 = store.getParentPhone2();
            if (!p1.isEmpty()) {
                Button cb1 = makeBtn("📞 Gọi " + store.getParentLabel1(), "#15803D", v -> launchCallParent(p1));
                LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, dp(48), 1f);
                if (!p2.isEmpty()) lp1.rightMargin = dp(4);
                callRow.addView(cb1, lp1);
            }
            if (!p2.isEmpty()) {
                Button cb2 = makeBtn("📞 Gọi " + store.getParentLabel2(), "#0E7490", v -> launchCallParent(p2));
                LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, dp(48), 1f);
                if (!p1.isEmpty()) lp2.leftMargin = dp(4);
                callRow.addView(cb2, lp2);
            }
            if (callRow.getChildCount() > 0) {
                lockHubActionsBox.addView(callRow, makeLockActionLp(8));
            }
        }
        Button pinBtn = makeBtn("🔑 Bố Mẹ nhập PIN mở khóa", "#1E293B",
                v -> showParentPinPrompt("🔑 Mở khóa máy", () -> {
                    store.setManualLocked(false, "");
                    store.setTempUnlockUntilMs(System.currentTimeMillis() + 30 * 60000L);
                    refreshUi();
                    Toast.makeText(this, "🔓 Đã mở khóa 30 phút!", Toast.LENGTH_SHORT).show();
                }));
        lockHubActionsBox.addView(pinBtn, makeLockActionLp(8));
    }

    private LinearLayout.LayoutParams makeLockActionLp(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        lp.topMargin = dp(topDp);
        return lp;
    }

    private void populateRewardsSection() {
        rewardsListBox.removeAllViews();
        JSONArray open = store.getOpenRewardsJson();
        if (open.length() == 0 || !store.isToolEnabled("rewards", true)) {
            rewardsCard.setVisibility(View.GONE);
            return;
        }
        rewardsCard.setVisibility(View.VISIBLE);
        for (int i = 0; i < open.length(); i++) {
            JSONObject rw = open.optJSONObject(i);
            if (rw == null) continue;
            final long rwId = rw.optLong("id", 0L);
            final String title = rw.optString("title", "");
            int mins = rw.optInt("bonusMinutes", 15);
            boolean hasPending = rw.optBoolean("hasPendingProof", false);
            if (title.isEmpty()) continue;

            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(10), dp(10), dp(10), dp(10));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#0B1F16"));
            bg.setCornerRadius(dp(12));
            bg.setStroke(dp(1), Color.parseColor(hasPending ? "#F59E0B" : "#22C55E"));
            item.setBackground(bg);

            LinearLayout txtCol = new LinearLayout(this);
            txtCol.setOrientation(LinearLayout.VERTICAL);
            TextView tvTitle = new TextView(this);
            tvTitle.setText(title);
            tvTitle.setTextColor(Color.WHITE);
            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            txtCol.addView(tvTitle);

            TextView tvSub = new TextView(this);
            tvSub.setText(hasPending ? "⏳ Đang chờ bố mẹ xem ảnh duyệt..." : ("🎁 Thưởng +" + mins + " phút khi hoàn thành"));
            tvSub.setTextColor(Color.parseColor(hasPending ? "#FDE68A" : "#86EFAC"));
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            txtCol.addView(tvSub);
            item.addView(txtCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button snapBtn = makeBtn(hasPending ? "📷 Gửi lại" : "📷 Nộp", hasPending ? "#B45309" : "#16A34A",
                    v -> openHomeworkCamera(rwId, title));
            item.addView(snapBtn);

            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) ilp.topMargin = dp(8);
            rewardsListBox.addView(item, ilp);
        }
    }

    private void setButtonBgColor(Button b, String colorHex) {
        if (b == null) return;
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(colorHex));
        gd.setCornerRadius(dp(11));
        b.setBackground(gd);
    }

    private void populateToolsSection() {
        toolsContainer.removeAllViews();
        List<Button> buttons = new ArrayList<>();

        if (store.isToolEnabled("callParent", true)) {
            String p1 = store.getParentPhone();
            String p2 = store.getParentPhone2();
            if (!p1.isEmpty()) {
                buttons.add(makeBtn("📞 Gọi " + store.getParentLabel1(), "#15803D", v -> launchCallParent(p1)));
            }
            if (!p2.isEmpty()) {
                buttons.add(makeBtn("📞 Gọi " + store.getParentLabel2(), "#0E7490", v -> launchCallParent(p2)));
            }
            if (p1.isEmpty() && p2.isEmpty()) {
                buttons.add(makeBtn("📞 Gọi Bố / Mẹ", "#15803D", v ->
                        Toast.makeText(this, "Bố mẹ hãy nhập SĐT trên tv.tqd.me nhé!", Toast.LENGTH_LONG).show()));
            }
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

    private void launchCallParent(String phone) {
        if (phone == null || phone.trim().isEmpty()) {
            Toast.makeText(this, "Bố mẹ hãy nhập SĐT trên tv.tqd.me nhé!", Toast.LENGTH_LONG).show();
            return;
        }
        String clean = phone.trim();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && checkSelfPermission("android.permission.CALL_PHONE") != PackageManager.PERMISSION_GRANTED) {
            store.setCameraPermBypassUntilMs(System.currentTimeMillis() + 15000L);
            requestPermissions(new String[]{"android.permission.CALL_PHONE"}, 102);
        }
        boolean canDirectCall = Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                || checkSelfPermission("android.permission.CALL_PHONE") == PackageManager.PERMISSION_GRANTED;
        CallStateTracker.markCallAnswerGrace("com.android.incallui", 6000L);
        try {
            Intent callIntent = new Intent(canDirectCall ? Intent.ACTION_CALL : Intent.ACTION_DIAL, Uri.parse("tel:" + clean));
            callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(callIntent);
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
        int h = remSec / 3600;
        int m = (remSec % 3600) / 60;
        int s = remSec % 60;
        if (countdownBigView != null) {
            countdownBigView.setText(String.format(Locale.US, "%02d:%02d:%02d", h, m, s));
            countdownBigView.setTextColor(Color.parseColor(
                    remSec <= 60 ? "#FCA5A5" : (remSec <= 600 ? "#FDE68A" : "#FFFFFF")));
        }
        int remMin = remSec / 60;
        int remS = remSec % 60;
        int usedMin = store.getUsedActiveMin();
        int denomMin = Math.max(1, Math.max(store.getDailyLimitMin(), usedMin + remMin));
        timeSummaryView.setText(String.format(Locale.US,
                "⏱️ Còn lại: %dp %02ds  •  Đã dùng: %d / %d phút",
                remMin, remS, usedMin, store.getDailyLimitMin()));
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

    private void openNotificationListenerSetup() {
        prepareSettingsBypass();
        new AlertDialog.Builder(this)
                .setTitle("🔔 Bật nhận cuộc gọi Zalo khi khóa")
                .setMessage("TQD KidGuard chỉ lắng nghe thông báo cuộc gọi đến của Zalo/Điện thoại để hiện nút Trả lời/Từ chối an toàn — không đọc tin nhắn.\n\nTrong màn hình tiếp theo, hãy bật 'TQD KidGuard — Nhận cuộc gọi Bố/Mẹ & Zalo'.")
                .setPositiveButton("Mở Cài đặt Thông báo", (d, w) -> {
                    prepareSettingsBypass();
                    try {
                        startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                    } catch (Throwable e) {
                        Toast.makeText(this, "Không mở được Cài đặt Thông báo", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void openParentMenuDialog() {
        String[] opts = {
                "👨‍👩‍👧 Về Màn hình Bố Mẹ",
                "🛡️ Bảo vệ Kiosk & Bảo trì",
                "🔔 Bật nhận cuộc gọi Zalo (Thông báo)"
        };
        new AlertDialog.Builder(this)
                .setTitle("🔐 Menu Bố Mẹ")
                .setItems(opts, (d, which) -> {
                    if (which == 0) switchToParentHome();
                    else if (which == 1) openProtectionMaintenanceDialog();
                    else if (which == 2) openNotificationListenerSetup();
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void openProtectionMaintenanceDialog() {
        boolean isOwner = KidDeviceAdminReceiver.isDeviceOwnerActive(this);
        boolean isAdmin = isOwner || KidDeviceAdminReceiver.isDeviceAdminActive(this);
        boolean hasAcc = KioskAccessibilityService.isServiceEnabled(this);
        boolean hasNotif = CallNotificationListenerService.isServiceEnabled(this);
        boolean isHome = UsageTracker.isDefaultHomeLauncher(this);
        boolean hasUsage = UsageTracker.hasUsageAccess(this);
        boolean hasOverlay = UsageTracker.canDrawOverlays(this);
        boolean canInstall = AppUpdater.canRequestPackageInstalls(this);

        StringBuilder msg = new StringBuilder();
        msg.append("🔗 Mã ghép nối: ").append(store.getPairingCode()).append("\n");
        msg.append("👨‍👩‍👧 Bố/Mẹ: ").append(store.getOwnerName()).append("\n\n");
        msg.append(isHome ? "✅" : "❌").append(" Màn hình chính mặc định (Home)\n");
        msg.append(hasAcc ? "✅" : "❌").append(" Chặn thoát tức thì (Accessibility)\n");
        msg.append(isAdmin ? "✅" : "❌").append(" Chống gỡ ứng dụng (Device Admin)\n");
        msg.append(isOwner ? "✅" : "⚪").append(" Device Owner (Khóa cứng tuyệt đối)\n");
        msg.append(hasUsage ? "✅" : "❌").append(" Thống kê sử dụng (Usage Access)\n");
        msg.append(hasOverlay ? "✅" : "❌").append(" Hiển thị nổi (Overlay)\n");
        msg.append(hasNotif ? "✅" : "❌").append(" Nhận cuộc gọi Zalo (Thông báo)\n");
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
