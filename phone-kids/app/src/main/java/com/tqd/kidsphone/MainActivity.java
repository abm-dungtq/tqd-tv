package com.tqd.kidsphone;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Transparent Kids Home Launcher & Parental Status Screen for Android Phones.
 */
public final class MainActivity extends Activity {

    private DeviceStore store;
    private TextView headerSubView;
    private TextView pairBannerView;
    private TextView timeSummaryView;
    private ProgressBar timeProgress;
    private LinearLayout permsCard;
    private Button btnUsagePerm;
    private Button btnOverlayPerm;
    private LinearLayout rewardsCard;
    private TextView rewardsTextView;
    private GridLayout appsGrid;

    private final BroadcastReceiver uiReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshUi();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new DeviceStore(this);
        buildContentView();
        startGuardService();

        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 101);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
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
    }

    @Override
    protected void onPause() {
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
        scroll.addView(root);

        // Top Bar
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("🛡️ TQD KidGuard");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleBox.addView(title);

        headerSubView = new TextView(this);
        headerSubView.setTextColor(Color.parseColor("#94A3B8"));
        headerSubView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        titleBox.addView(headerSubView);

        topRow.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button parentBtn = makeBtn("🔐 Phụ huynh", "#1E293B", v -> showParentPinPrompt());
        topRow.addView(parentBtn);
        root.addView(topRow);

        // Status & Time Card
        LinearLayout statusCard = makeCard("#131A2B", "#3B82F6");
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scLp.topMargin = dp(14);

        pairBannerView = new TextView(this);
        pairBannerView.setTextColor(Color.parseColor("#FDE68A"));
        pairBannerView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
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

        Button askBtn = makeBtn("🙋 Xin thêm giờ", "#2563EB", v -> openQuickRequestDialog());
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        abLp.rightMargin = dp(6);
        quickRow.addView(askBtn, abLp);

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

        // Permissions Setup Card (auto-hidden when granted)
        permsCard = makeCard("#2E1010", "#EF4444");
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pcLp.topMargin = dp(12);
        TextView permHead = new TextView(this);
        permHead.setText("⚙️ Cần cấp 2 quyền để giới hạn giờ dùng chính xác");
        permHead.setTextColor(Color.parseColor("#FCA5A5"));
        permHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        permHead.setTypeface(Typeface.DEFAULT_BOLD);
        permsCard.addView(permHead);

        btnUsagePerm = makeBtn("1. Cấp quyền Thống kê sử dụng", "#B91C1C", v -> {
            try {
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            } catch (Throwable ignored) {}
        });
        LinearLayout.LayoutParams upLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        upLp.topMargin = dp(8);
        permsCard.addView(btnUsagePerm, upLp);

        btnOverlayPerm = makeBtn("2. Cấp quyền Hiển thị trên ứng dụng khác", "#B91C1C", v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
                } catch (Throwable ignored) {}
            }
        });
        LinearLayout.LayoutParams opLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        opLp.topMargin = dp(8);
        permsCard.addView(btnOverlayPerm, opLp);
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

        // Whitelisted Apps Header
        TextView appsTitle = new TextView(this);
        appsTitle.setText("📱 Ứng dụng của con");
        appsTitle.setTextColor(Color.WHITE);
        appsTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        appsTitle.setTypeface(Typeface.DEFAULT_BOLD);
        appsTitle.setPadding(0, dp(16), 0, dp(8));
        root.addView(appsTitle);

        appsGrid = new GridLayout(this);
        appsGrid.setColumnCount(3);
        appsGrid.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
        root.addView(appsGrid);

        setContentView(scroll);
    }

    private void refreshUi() {
        boolean paired = store.isPaired();
        headerSubView.setText(paired
                ? ("Kết nối: " + store.getOwnerName() + " • Mã " + store.getPairingCode())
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

        int totalLimit = store.getDailyLimitMin() + store.getBonusTodayMin();
        int used = store.getUsedTodayMin();
        int rem = Math.max(0, totalLimit - used);
        timeSummaryView.setText("⏱️ Đã dùng: " + used + " / " + totalLimit + " phút  •  Còn lại: " + rem + " phút");
        timeProgress.setProgress(Math.min(100, (used * 100) / Math.max(1, totalLimit)));

        boolean hasUsage = UsageTracker.hasUsageAccess(this);
        boolean hasOverlay = UsageTracker.canDrawOverlays(this);
        permsCard.setVisibility((hasUsage && hasOverlay) ? View.GONE : View.VISIBLE);
        btnUsagePerm.setVisibility(hasUsage ? View.GONE : View.VISIBLE);
        btnOverlayPerm.setVisibility(hasOverlay ? View.GONE : View.VISIBLE);

        List<String> rewards = store.getOpenRewardTitles();
        if (rewards.isEmpty()) {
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

    private void populateAppsGrid() {
        appsGrid.removeAllViews();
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

        PackageManager pm = getPackageManager();
        for (UsageTracker.AppItem app : visible) {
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

            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = 0;
            glp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            glp.setMargins(dp(5), dp(5), dp(5), dp(5));
            appsGrid.addView(tile, glp);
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

    private void openQuickRequestDialog() {
        if (!store.isPaired()) {
            Toast.makeText(this, "Máy chưa ghép nối trên tv.tqd.me (mã: " + store.getPairingCode() + ")", Toast.LENGTH_LONG).show();
            return;
        }
        String[] opts = {"📖 Xin +15 phút học bài", "🎮 Xin +15 phút giải trí", "⏱️ Xin +30 phút cuối tuần"};
        int[] mins = {15, 15, 30};
        new AlertDialog.Builder(this)
                .setTitle("🙋 Gửi yêu cầu tới bố mẹ")
                .setItems(opts, (d, which) -> new Thread(() -> {
                    org.json.JSONObject r = ApiClient.requestAccess(
                            store, "more_time", "", "", mins[which], opts[which]);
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

    private void showParentPinPrompt() {
        EditText inp = new EditText(this);
        inp.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        inp.setHint("Nhập mã PIN (mặc định 1601)");
        new AlertDialog.Builder(this)
                .setTitle("🔐 Xác nhận Phụ huynh")
                .setView(inp)
                .setPositiveButton("Mở cài đặt", (d, w) -> {
                    if (inp.getText().toString().trim().equals(store.getPinCode())) {
                        showParentMenuDialog();
                    } else {
                        Toast.makeText(this, "❌ Mã PIN không đúng!", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void showParentMenuDialog() {
        String info = "ID thiết bị: " + store.getDeviceId()
                + "\nMã ghép nối: " + store.getPairingCode()
                + "\nĐã ghép: " + (store.isPaired() ? store.getOwnerName() : "Chưa")
                + "\nPIN hiện tại: " + store.getPinCode();
        String[] actions = {
                "🔄 Đồng bộ cấu hình ngay",
                "🏠 Đổi Màn hình chính mặc định (Thoát chế độ Trẻ em)",
                "⚙️ Mở Cài đặt Android"
        };
        new AlertDialog.Builder(this)
                .setTitle("⚙️ Cài đặt Phụ huynh")
                .setItems(actions, (d, idx) -> {
                    if (idx == 0) {
                        Intent si = new Intent(this, KidsGuardService.class);
                        si.setAction(KidsGuardService.ACTION_SYNC_NOW);
                        startGuardServiceWithIntent(si);
                    } else if (idx == 1) {
                        try {
                            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
                        } catch (Throwable e) {
                            startActivity(new Intent(Settings.ACTION_SETTINGS));
                        }
                    } else {
                        startActivity(new Intent(Settings.ACTION_SETTINGS));
                    }
                })
                .setNegativeButton("Xem thông tin máy", (d, w) ->
                        new AlertDialog.Builder(this).setTitle("Thông tin TQD KidGuard").setMessage(info).setPositiveButton("OK", null).show())
                .show();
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
        b.setPadding(dp(12), dp(9), dp(12), dp(9));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(colorHex));
        gd.setCornerRadius(dp(11));
        b.setBackground(gd);
        b.setOnClickListener(click);
        return b;
    }
}
