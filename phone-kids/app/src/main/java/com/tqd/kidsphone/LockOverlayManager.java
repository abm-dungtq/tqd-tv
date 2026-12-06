package com.tqd.kidsphone;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Manages the transparent Lock Screen overlay (with Parent Request + fixed LinearLayout PIN Pad)
 * and non-blocking top Banners (Parent messages, rewards, 20-20-20 eye-care).
 */
public final class LockOverlayManager {

    public interface Listener {
        void onPinUnlocked();
        void onRequestSent(String statusText);
    }

    private final Context ctx;
    private final DeviceStore store;
    private final WindowManager wm;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Listener listener;

    private View lockView;
    private TextView lockBadgeView;
    private FrameLayout lockAvatarView;
    private TextView lockTitleView;
    private TextView lockSubView;
    private TextView requestStatusView;
    private LinearLayout reqCardView;
    private LinearLayout pinSectionView;
    private Button tabAskBtn;
    private Button tabPinBtn;
    private Button callParentBtn1;
    private Button callParentBtn2;
    private TextView pinDotsView;
    private TextView pinErrorView;
    private final StringBuilder enteredPin = new StringBuilder();
    private String activeBlockedPkg = "";
    private String activeBlockedLabel = "";

    private View bannerView;
    private TextView bannerTitleView;
    private TextView bannerMsgView;
    private GradientDrawable bannerBg;
    private final Runnable hideBannerTask = this::hideBanner;

    private View incomingCallView;
    private final Runnable hideIncomingCallTask = this::hideIncomingCallBanner;

    private View statusShieldView;

    public LockOverlayManager(Context ctx, DeviceStore store, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.store = store;
        this.wm = (WindowManager) this.ctx.getSystemService(Context.WINDOW_SERVICE);
        this.listener = listener;
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics());
    }

    private int overlayType() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private boolean isHardDeviceLocked() {
        if (store.isManualLocked()) return true;
        long now = System.currentTimeMillis();
        if (now < store.getTempUnlockUntilMs()) return false;
        return store.isCurrentlyBedtime() || store.getRemainingSec() <= 0;
    }

    public boolean isLockVisible() {
        return lockView != null;
    }

    public void showLock(String reason, String blockedPkg, String blockedLabel) {
        mainHandler.post(() -> {
            if (!UsageTracker.canDrawOverlays(ctx) || wm == null) return;
            activeBlockedPkg = blockedPkg != null ? blockedPkg : "";
            activeBlockedLabel = blockedLabel != null ? blockedLabel : "";

            if (lockView != null) {
                refreshHeaderProfile();
                if (lockTitleView != null) lockTitleView.setText(reason);
                if (lockSubView != null) {
                    lockSubView.setText(activeBlockedLabel.isEmpty()
                            ? ("Nhờ " + store.getOwnerName() + " duyệt thêm thời gian hoặc nhập PIN phụ huynh.")
                            : ("Ứng dụng: " + activeBlockedLabel + " chưa được mở lúc này."));
                }
                refreshCallButtonVisibility();
                updateRequestStatusText();
                return;
            }

            ScrollView scroll = new ScrollView(ctx);
            scroll.setBackgroundColor(Color.parseColor("#F5070B14"));
            scroll.setFillViewport(true);

            LinearLayout root = new LinearLayout(ctx);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER_HORIZONTAL);
            int topPad = Math.max(dp(34), getStatusBarHeightPx() + dp(10));
            root.setPadding(dp(20), topPad, dp(20), dp(26));
            scroll.addView(root, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            lockBadgeView = new TextView(ctx);
            lockBadgeView.setText("🛡️ TQD KidGuard");
            lockBadgeView.setTextColor(Color.parseColor("#7DD3FC"));
            lockBadgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            lockBadgeView.setTypeface(Typeface.DEFAULT_BOLD);
            lockBadgeView.setGravity(Gravity.CENTER);
            root.addView(lockBadgeView);

            lockAvatarView = AvatarHelper.buildHolder(ctx, 64);
            LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(64), dp(64));
            avLp.topMargin = dp(10);
            avLp.bottomMargin = dp(6);
            root.addView(lockAvatarView, avLp);
            refreshHeaderProfile();

            lockTitleView = new TextView(ctx);
            lockTitleView.setText(reason);
            lockTitleView.setTextColor(Color.WHITE);
            lockTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
            lockTitleView.setTypeface(Typeface.DEFAULT_BOLD);
            lockTitleView.setGravity(Gravity.CENTER);
            root.addView(lockTitleView);

            lockSubView = new TextView(ctx);
            lockSubView.setText(activeBlockedLabel.isEmpty()
                    ? ("Nhờ " + store.getOwnerName() + " duyệt thêm thời gian hoặc nhập PIN phụ huynh.")
                    : ("Ứng dụng: " + activeBlockedLabel + " chưa được mở lúc này."));
            lockSubView.setTextColor(Color.parseColor("#94A3B8"));
            lockSubView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            lockSubView.setGravity(Gravity.CENTER);
            lockSubView.setPadding(0, dp(4), 0, dp(10));
            root.addView(lockSubView);

            requestStatusView = new TextView(ctx);
            requestStatusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            requestStatusView.setTypeface(Typeface.DEFAULT_BOLD);
            requestStatusView.setGravity(Gravity.CENTER);
            requestStatusView.setPadding(dp(12), dp(6), dp(12), dp(8));
            updateRequestStatusText();
            root.addView(requestStatusView);

            // 2-Tab Switcher: Ask Parent vs Enter PIN
            LinearLayout tabRow = new LinearLayout(ctx);
            tabRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            trLp.topMargin = dp(4);

            tabAskBtn = makeActionButton("🙋 Xin bố mẹ", "#2563EB", v -> switchLockTab(false));
            LinearLayout.LayoutParams t1Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            t1Lp.rightMargin = dp(6);
            tabRow.addView(tabAskBtn, t1Lp);

            tabPinBtn = makeActionButton("🔑 Nhập PIN", "#334155", v -> switchLockTab(true));
            LinearLayout.LayoutParams t2Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            t2Lp.leftMargin = dp(6);
            tabRow.addView(tabPinBtn, t2Lp);
            root.addView(tabRow, trLp);

            // Tab A: Request Card
            reqCardView = makeCard("#131A2B", "#3B82F6");
            TextView reqTitle = new TextView(ctx);
            reqTitle.setText("🙋 Gửi yêu cầu tới bố mẹ");
            reqTitle.setTextColor(Color.parseColor("#E0F2FE"));
            reqTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            reqTitle.setTypeface(Typeface.DEFAULT_BOLD);
            reqTitle.setPadding(0, 0, 0, dp(10));
            reqCardView.addView(reqTitle);

            reqCardView.addView(makeFullButton("📖 Xin thêm +15 phút học bài", "#16A34A", v ->
                    sendParentRequest("more_time", 15, "Con xin thêm 15 phút để học bài ạ")));
            reqCardView.addView(makeSpacer(8));
            reqCardView.addView(makeFullButton("🎮 Xin thêm +15 phút giải trí", "#2563EB", v ->
                    sendParentRequest("more_time", 15, "Con xin bố mẹ thêm 15 phút chơi nhé")));
            reqCardView.addView(makeSpacer(8));
            reqCardView.addView(makeFullButton("🔓 Xin mở khóa +30 phút", "#0284C7", v ->
                    sendParentRequest("unlock", 30, "Con xin bố mẹ mở khóa máy 30 phút ạ")));

            LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rcLp.topMargin = dp(10);
            root.addView(reqCardView, rcLp);

            // Tab B: Fixed LinearLayout 3x4 PIN Pad
            pinSectionView = makeCard("#0F172A", "#38BDF8");
            pinSectionView.setVisibility(View.GONE);
            LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            psLp.topMargin = dp(10);

            pinDotsView = new TextView(ctx);
            pinDotsView.setText("○  ○  ○  ○");
            pinDotsView.setTextColor(Color.WHITE);
            pinDotsView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
            pinDotsView.setGravity(Gravity.CENTER);
            pinDotsView.setPadding(0, dp(4), 0, dp(4));
            pinSectionView.addView(pinDotsView);

            pinErrorView = new TextView(ctx);
            pinErrorView.setText("Nhập mã PIN 4–6 số của Bố Mẹ");
            pinErrorView.setTextColor(Color.parseColor("#94A3B8"));
            pinErrorView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            pinErrorView.setGravity(Gravity.CENTER);
            pinErrorView.setPadding(0, 0, 0, dp(10));
            pinSectionView.addView(pinErrorView);

            String[][] rows = {
                    {"1", "2", "3"},
                    {"4", "5", "6"},
                    {"7", "8", "9"},
                    {"⌫", "0", "✓"}
            };
            for (String[] rKeys : rows) {
                LinearLayout keyRow = new LinearLayout(ctx);
                keyRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams krLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                krLp.topMargin = dp(6);
                for (String k : rKeys) {
                    Button kb = new Button(ctx);
                    kb.setText(k);
                    kb.setContentDescription("PIN_" + k);
                    kb.setTextColor(Color.WHITE);
                    kb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
                    kb.setTypeface(Typeface.DEFAULT_BOLD);
                    GradientDrawable bg = new GradientDrawable();
                    if ("✓".equals(k)) bg.setColor(Color.parseColor("#16A34A"));
                    else if ("⌫".equals(k)) bg.setColor(Color.parseColor("#7F1D1D"));
                    else bg.setColor(Color.parseColor("#1E293B"));
                    bg.setCornerRadius(dp(12));
                    kb.setBackground(bg);
                    kb.setOnClickListener(v -> onKeypadClick(k));

                    LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, dp(54), 1f);
                    klp.setMargins(dp(4), 0, dp(4), 0);
                    keyRow.addView(kb, klp);
                }
                pinSectionView.addView(keyRow, krLp);
            }
            root.addView(pinSectionView, psLp);

            // Bottom utility row: Back to Kids Home + Direct Call Parent (1 or 2 numbers)
            LinearLayout utilRow = new LinearLayout(ctx);
            utilRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams urLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            urLp.topMargin = dp(12);

            Button homeBtn = makeActionButton("🏠 Về Màn hình Trẻ em", "#1E293B", v -> {
                Intent i = new Intent(ctx, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                ctx.startActivity(i);
                if (!isHardDeviceLocked()) {
                    hideLock();
                }
            });
            LinearLayout.LayoutParams b1Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            b1Lp.rightMargin = dp(4);
            utilRow.addView(homeBtn, b1Lp);

            callParentBtn1 = makeActionButton("📞 Gọi " + store.getParentLabel1(), "#15803D", v ->
                    dialParentDirect(store.getParentPhone()));
            LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            b2Lp.leftMargin = dp(4);
            b2Lp.rightMargin = dp(4);
            utilRow.addView(callParentBtn1, b2Lp);

            callParentBtn2 = makeActionButton("📞 Gọi " + store.getParentLabel2(), "#0E7490", v ->
                    dialParentDirect(store.getParentPhone2()));
            LinearLayout.LayoutParams b3Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            b3Lp.leftMargin = dp(4);
            utilRow.addView(callParentBtn2, b3Lp);
            root.addView(utilRow, urLp);

            refreshCallButtonVisibility();

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    overlayType(),
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_FULLSCREEN,
                    PixelFormat.TRANSLUCENT
            );
            lp.gravity = Gravity.CENTER;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
            applyImmersiveFlags(scroll);
            try {
                wm.addView(scroll, lp);
                lockView = scroll;
            } catch (Throwable ignored) {}
        });
    }

    private void switchLockTab(boolean showPin) {
        if (reqCardView != null) reqCardView.setVisibility(showPin ? View.GONE : View.VISIBLE);
        if (pinSectionView != null) pinSectionView.setVisibility(showPin ? View.VISIBLE : View.GONE);
        setButtonBg(tabAskBtn, showPin ? "#334155" : "#2563EB");
        setButtonBg(tabPinBtn, showPin ? "#2563EB" : "#334155");
        if (showPin) {
            enteredPin.setLength(0);
            refreshPinDots();
            if (pinErrorView != null) {
                pinErrorView.setText("Nhập mã PIN 4–6 số của Bố Mẹ");
                pinErrorView.setTextColor(Color.parseColor("#94A3B8"));
            }
        }
    }

    private void dialParentDirect(String phone) {
        if (phone == null || phone.trim().isEmpty()) return;
        String clean = phone.trim();
        boolean canDirectCall = Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                || ctx.checkSelfPermission("android.permission.CALL_PHONE") == PackageManager.PERMISSION_GRANTED;
        CallStateTracker.markCallAnswerGrace("com.android.incallui", 6000L);
        hideLock();
        try {
            Intent callIntent = new Intent(canDirectCall ? Intent.ACTION_CALL : Intent.ACTION_DIAL, Uri.parse("tel:" + clean));
            callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(callIntent);
        } catch (Throwable ignored) {
            try {
                Intent fallback = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + clean));
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(fallback);
            } catch (Throwable ignored2) {}
        }
    }

    private void refreshCallButtonVisibility() {
        boolean toolOn = store.isToolEnabled("callParent", true);
        if (callParentBtn1 != null) {
            boolean show1 = toolOn && !store.getParentPhone().isEmpty();
            callParentBtn1.setText("📞 Gọi " + store.getParentLabel1());
            callParentBtn1.setVisibility(show1 ? View.VISIBLE : View.GONE);
        }
        if (callParentBtn2 != null) {
            boolean show2 = toolOn && !store.getParentPhone2().isEmpty();
            callParentBtn2.setText("📞 Gọi " + store.getParentLabel2());
            callParentBtn2.setVisibility(show2 ? View.VISIBLE : View.GONE);
        }
    }

    public void showIncomingCallBanner(CallStateTracker.PendingIncomingCall call) {
        mainHandler.post(() -> {
            if (call == null || !UsageTracker.canDrawOverlays(ctx) || wm == null) return;
            mainHandler.removeCallbacks(hideIncomingCallTask);
            if (incomingCallView != null) {
                try { wm.removeView(incomingCallView); } catch (Throwable ignored) {}
                incomingCallView = null;
            }

            LinearLayout card = makeCard("#0F2942", "#22C55E");
            card.setPadding(dp(14), dp(12), dp(14), dp(12));

            TextView head = new TextView(ctx);
            head.setText((call.isZalo ? "📞 Cuộc gọi Zalo đến: " : "📞 Cuộc gọi đến: ") + call.callerTitle);
            head.setTextColor(Color.WHITE);
            head.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            head.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(head);

            if (!call.callerSub.isEmpty() && !call.callerSub.equals(call.callerTitle)) {
                TextView sub = new TextView(ctx);
                sub.setText(call.callerSub);
                sub.setTextColor(Color.parseColor("#CBD5E1"));
                sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                sub.setPadding(0, dp(2), 0, 0);
                card.addView(sub);
            }

            LinearLayout btnRow = new LinearLayout(ctx);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            brLp.topMargin = dp(10);

            Button ansBtn = makeActionButton("✅ Trả lời", "#16A34A", v -> {
                CallStateTracker.markCallAnswerGrace(call.pkg, 6000L);
                CallStateTracker.clearPendingIncomingCall();
                hideLock();
                hideIncomingCallBanner();
                try {
                    if (call.answerIntent != null) call.answerIntent.send();
                    else if (call.contentIntent != null) call.contentIntent.send();
                } catch (Throwable ignored) {
                    try {
                        if (call.contentIntent != null) call.contentIntent.send();
                    } catch (Throwable ignored2) {}
                }
            });
            ansBtn.setMinimumHeight(dp(48));
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(0, dp(48), 1f);
            aLp.rightMargin = dp(5);
            btnRow.addView(ansBtn, aLp);

            Button decBtn = makeActionButton("❌ Từ chối", "#DC2626", v -> {
                CallStateTracker.clearPendingIncomingCall();
                hideIncomingCallBanner();
                try {
                    if (call.declineIntent != null) call.declineIntent.send();
                } catch (Throwable ignored) {}
            });
            decBtn.setMinimumHeight(dp(48));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(0, dp(48), 1f);
            dLp.leftMargin = dp(5);
            btnRow.addView(decBtn, dLp);

            card.addView(btnRow, brLp);

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    overlayType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
                    PixelFormat.TRANSLUCENT
            );
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = getStatusBarHeightPx() + dp(8);
            try {
                wm.addView(card, lp);
                incomingCallView = card;
                mainHandler.postDelayed(hideIncomingCallTask, 45000L);
            } catch (Throwable ignored) {}
        });
    }

    public void hideIncomingCallBanner() {
        mainHandler.post(() -> {
            mainHandler.removeCallbacks(hideIncomingCallTask);
            if (incomingCallView != null && wm != null) {
                try { wm.removeView(incomingCallView); } catch (Throwable ignored) {}
                incomingCallView = null;
            }
        });
    }

    private void refreshHeaderProfile() {
        if (lockBadgeView != null) {
            String cn = store.getChildName();
            lockBadgeView.setText(!cn.isEmpty()
                    ? ("🛡️ TQD KidGuard • " + cn)
                    : ("🛡️ TQD KidGuard • " + store.getOwnerName()));
        }
        if (lockAvatarView != null) {
            String av = !store.getChildAvatar().isEmpty() ? store.getChildAvatar() : store.getOwnerAvatar();
            AvatarHelper.bind(lockAvatarView, ctx, av, !store.getChildName().isEmpty() ? "🧒" : "⏳", 64);
        }
    }

    private void onKeypadClick(String k) {
        if ("⌫".equals(k)) {
            if (enteredPin.length() > 0) enteredPin.deleteCharAt(enteredPin.length() - 1);
            refreshPinDots();
            return;
        }
        if ("✓".equals(k)) {
            verifyEnteredPin(true);
            return;
        }
        if (enteredPin.length() < 6) {
            enteredPin.append(k);
            refreshPinDots();
            if (pinErrorView != null) {
                pinErrorView.setText("Đã nhập " + enteredPin.length() + " số...");
                pinErrorView.setTextColor(Color.parseColor("#93C5FD"));
            }
            verifyEnteredPin(false);
        }
    }

    private void verifyEnteredPin(boolean showErrorOnMismatch) {
        String target = store.getPinCode();
        if (enteredPin.toString().equals(target)) {
            enteredPin.setLength(0);
            store.setManualLocked(false, "");
            store.setCountdownEndMs(0L);
            store.setTempUnlockUntilMs(System.currentTimeMillis() + 30 * 60000L);
            boolean switchToParent = UsageTracker.isProtectedSystemOrEscapePackage(activeBlockedPkg)
                    || UsageTracker.getOtherLauncherPackages(ctx).contains(activeBlockedPkg);
            if (switchToParent) {
                store.setParentMode(true);
                store.setSettingsBypassUntilMs(System.currentTimeMillis() + 120000L);
            }
            hideLock();
            if (listener != null) listener.onPinUnlocked();
            showBanner(
                    switchToParent ? "👨‍👩‍👧 Đã chuyển Màn hình Bố Mẹ" : "🔓 Đã mở khóa Phụ huynh",
                    switchToParent ? "Chạm thông báo TQD KidGuard để bật lại Chế độ Trẻ em." : "Tạm mở khóa trong 30 phút.",
                    "#166534",
                    4500
            );
        } else if (showErrorOnMismatch) {
            int count = enteredPin.length();
            enteredPin.setLength(0);
            refreshPinDots();
            if (pinErrorView != null) {
                pinErrorView.setText("❌ Sai mã PIN (" + count + " số). Thử lại!");
                pinErrorView.setTextColor(Color.parseColor("#FCA5A5"));
            }
        }
    }

    private void refreshPinDots() {
        if (pinDotsView == null) return;
        StringBuilder sb = new StringBuilder();
        int len = Math.max(Math.max(4, store.getPinCode().length()), enteredPin.length());
        for (int i = 0; i < len; i++) {
            if (i > 0) sb.append("  ");
            sb.append(i < enteredPin.length() ? "●" : "○");
        }
        pinDotsView.setText(sb.toString());
    }

    private void sendParentRequest(String reqType, int mins, String reason) {
        if (!store.isPaired()) {
            if (requestStatusView != null) {
                requestStatusView.setVisibility(View.VISIBLE);
                requestStatusView.setText("⚠️ Máy chưa ghép nối với tài khoản bố mẹ trên tv.tqd.me!");
                requestStatusView.setTextColor(Color.parseColor("#FCA5A5"));
            }
            return;
        }
        long waitSec = 60L - (System.currentTimeMillis() - store.getLastRequestSentMs()) / 1000L;
        if (waitSec > 0 && waitSec <= 60) {
            if (requestStatusView != null) {
                requestStatusView.setVisibility(View.VISIBLE);
                requestStatusView.setText("⏳ Đã gửi yêu cầu rồi, chờ bố mẹ duyệt (thử lại sau " + waitSec + "s)");
                requestStatusView.setTextColor(Color.parseColor("#FDE68A"));
            }
            return;
        }
        store.setLastRequestState("pending", "Đang gửi yêu cầu tới bố mẹ...");
        updateRequestStatusText();
        new Thread(() -> {
            org.json.JSONObject res = ApiClient.requestAccess(
                    store, reqType, activeBlockedPkg, activeBlockedLabel, mins, reason);
            mainHandler.post(() -> {
                if (res != null && res.optBoolean("ok", false)) {
                    store.setLastRequestSentMs(System.currentTimeMillis());
                    store.setLastRequestState("pending", "⏳ Đã gửi! Đang chờ bố mẹ duyệt trên tv.tqd.me...");
                } else {
                    store.setLastRequestState("error", "⚠️ Không gửi được (kiểm tra mạng Wi-Fi/4G)");
                }
                updateRequestStatusText();
                if (listener != null) listener.onRequestSent(store.getLastRequestNote());
            });
        }).start();
    }

    public void updateRequestStatusText() {
        mainHandler.post(() -> {
            if (requestStatusView == null) return;
            String st = store.getLastRequestStatus();
            String note = store.getLastRequestNote();
            if (st.isEmpty() && note.isEmpty()) {
                requestStatusView.setVisibility(View.GONE);
                return;
            }
            requestStatusView.setVisibility(View.VISIBLE);
            requestStatusView.setText(note);
            if ("approved".equals(st)) requestStatusView.setTextColor(Color.parseColor("#86EFAC"));
            else if ("rejected".equals(st) || "error".equals(st)) requestStatusView.setTextColor(Color.parseColor("#FCA5A5"));
            else requestStatusView.setTextColor(Color.parseColor("#FDE68A"));
        });
    }

    public void hideLock() {
        mainHandler.post(() -> {
            if (lockView != null && wm != null) {
                try { wm.removeView(lockView); } catch (Throwable ignored) {}
                lockView = null;
                pinSectionView = null;
                reqCardView = null;
            }
        });
    }

    public void showBanner(String title, String msg, String bgHex, long durationMs) {
        mainHandler.post(() -> {
            if (!UsageTracker.canDrawOverlays(ctx) || wm == null) return;
            mainHandler.removeCallbacks(hideBannerTask);
            if (bannerView == null) {
                LinearLayout box = new LinearLayout(ctx);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(dp(16), dp(12), dp(16), dp(12));
                bannerBg = new GradientDrawable();
                bannerBg.setCornerRadius(dp(16));
                bannerBg.setStroke(dp(1), Color.parseColor("#60A5FA"));
                box.setBackground(bannerBg);

                bannerTitleView = new TextView(ctx);
                bannerTitleView.setTextColor(Color.WHITE);
                bannerTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                bannerTitleView.setTypeface(Typeface.DEFAULT_BOLD);
                box.addView(bannerTitleView);

                bannerMsgView = new TextView(ctx);
                bannerMsgView.setTextColor(Color.parseColor("#E2E8F0"));
                bannerMsgView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                bannerMsgView.setPadding(0, dp(3), 0, 0);
                box.addView(bannerMsgView);

                box.setOnClickListener(v -> hideBanner());

                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        overlayType(),
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                        PixelFormat.TRANSLUCENT
                );
                lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                lp.y = dp(36);
                try {
                    wm.addView(box, lp);
                    bannerView = box;
                } catch (Throwable e) {
                    return;
                }
            }
            bannerBg.setColor(Color.parseColor(bgHex));
            bannerTitleView.setText(title);
            bannerMsgView.setText(msg);
            mainHandler.postDelayed(hideBannerTask, Math.max(3000L, durationMs));
        });
    }

    public void hideBanner() {
        mainHandler.post(() -> {
            if (bannerView != null && wm != null) {
                try { wm.removeView(bannerView); } catch (Throwable ignored) {}
                bannerView = null;
            }
        });
    }

    public void showStatusBarShield() {
        mainHandler.post(() -> {
            if (!UsageTracker.canDrawOverlays(ctx) || wm == null || statusShieldView != null) return;
            View strip = new View(ctx);
            strip.setBackgroundColor(Color.TRANSPARENT);
            strip.setClickable(true);
            strip.setOnTouchListener((v, ev) -> true);

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    getStatusBarHeightPx(),
                    overlayType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
            );
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = 0;
            lp.y = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
            try {
                wm.addView(strip, lp);
                statusShieldView = strip;
            } catch (Throwable ignored) {}
        });
    }

    public void hideStatusBarShield() {
        mainHandler.post(() -> {
            if (statusShieldView != null && wm != null) {
                try { wm.removeView(statusShieldView); } catch (Throwable ignored) {}
                statusShieldView = null;
            }
        });
    }

    private int getStatusBarHeightPx() {
        try {
            int resId = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
            int h = resId > 0 ? ctx.getResources().getDimensionPixelSize(resId) : 0;
            if (h <= 0) h = dp(24);
            return Math.min(h, dp(48));
        } catch (Throwable ignored) {
            return dp(24);
        }
    }

    @SuppressWarnings("deprecation")
    private static void applyImmersiveFlags(View view) {
        if (view == null) return;
        view.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        );
    }

    private LinearLayout makeCard(String fillHex, String strokeHex) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(14), dp(14), dp(14), dp(14));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fillHex));
        gd.setCornerRadius(dp(16));
        gd.setStroke(dp(1), Color.parseColor(strokeHex));
        ll.setBackground(gd);
        return ll;
    }

    private Button makeActionButton(String label, String colorHex, View.OnClickListener click) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(dp(10), dp(10), dp(10), dp(10));
        setButtonBg(b, colorHex);
        b.setOnClickListener(click);
        return b;
    }

    private Button makeFullButton(String label, String colorHex, View.OnClickListener click) {
        Button b = makeActionButton(label, colorHex, click);
        b.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private void setButtonBg(Button b, String colorHex) {
        if (b == null) return;
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(colorHex));
        gd.setCornerRadius(dp(12));
        b.setBackground(gd);
    }

    private View makeSpacer(int heightDp) {
        View v = new View(ctx);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(heightDp)));
        return v;
    }
}
