package com.tqd.kidsphone;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Manages the transparent Lock Screen overlay (with Parent Request + PIN Pad)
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
    private TextView lockTitleView;
    private TextView lockSubView;
    private TextView requestStatusView;
    private LinearLayout pinSectionView;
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

    public boolean isLockVisible() {
        return lockView != null;
    }

    public void showLock(String reason, String blockedPkg, String blockedLabel) {
        mainHandler.post(() -> {
            if (!UsageTracker.canDrawOverlays(ctx) || wm == null) return;
            activeBlockedPkg = blockedPkg != null ? blockedPkg : "";
            activeBlockedLabel = blockedLabel != null ? blockedLabel : "";

            if (lockView != null) {
                if (lockTitleView != null) lockTitleView.setText(reason);
                if (lockSubView != null) {
                    lockSubView.setText(activeBlockedLabel.isEmpty()
                            ? "Nhờ bố mẹ duyệt thêm thời gian hoặc nhập PIN phụ huynh."
                            : ("Ứng dụng: " + activeBlockedLabel + " chưa được mở lúc này."));
                }
                updateRequestStatusText();
                return;
            }

            ScrollView scroll = new ScrollView(ctx);
            scroll.setBackgroundColor(Color.parseColor("#F5070B14"));
            scroll.setFillViewport(true);

            LinearLayout root = new LinearLayout(ctx);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER_HORIZONTAL);
            root.setPadding(dp(22), dp(36), dp(22), dp(28));
            scroll.addView(root);

            TextView badge = new TextView(ctx);
            badge.setText("🛡️ TQD KidGuard");
            badge.setTextColor(Color.parseColor("#7DD3FC"));
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setGravity(Gravity.CENTER);
            root.addView(badge);

            TextView icon = new TextView(ctx);
            icon.setText("⏳");
            icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44);
            icon.setGravity(Gravity.CENTER);
            icon.setPadding(0, dp(10), 0, dp(4));
            root.addView(icon);

            lockTitleView = new TextView(ctx);
            lockTitleView.setText(reason);
            lockTitleView.setTextColor(Color.WHITE);
            lockTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
            lockTitleView.setTypeface(Typeface.DEFAULT_BOLD);
            lockTitleView.setGravity(Gravity.CENTER);
            root.addView(lockTitleView);

            lockSubView = new TextView(ctx);
            lockSubView.setText(activeBlockedLabel.isEmpty()
                    ? "Nhờ bố mẹ duyệt thêm thời gian hoặc nhập PIN phụ huynh."
                    : ("Ứng dụng: " + activeBlockedLabel + " chưa được mở lúc này."));
            lockSubView.setTextColor(Color.parseColor("#94A3B8"));
            lockSubView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            lockSubView.setGravity(Gravity.CENTER);
            lockSubView.setPadding(0, dp(6), 0, dp(14));
            root.addView(lockSubView);

            requestStatusView = new TextView(ctx);
            requestStatusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            requestStatusView.setTypeface(Typeface.DEFAULT_BOLD);
            requestStatusView.setGravity(Gravity.CENTER);
            requestStatusView.setPadding(dp(12), dp(8), dp(12), dp(8));
            updateRequestStatusText();
            root.addView(requestStatusView);

            // Request card
            LinearLayout reqCard = makeCard("#131A2B", "#3B82F6");
            TextView reqTitle = new TextView(ctx);
            reqTitle.setText("🙋 Xin bố mẹ mở khóa / thêm giờ");
            reqTitle.setTextColor(Color.parseColor("#E0F2FE"));
            reqTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            reqTitle.setTypeface(Typeface.DEFAULT_BOLD);
            reqTitle.setPadding(0, 0, 0, dp(10));
            reqCard.addView(reqTitle);

            reqCard.addView(makeActionButton("📖 Xin thêm +15 phút học bài", "#16A34A", v ->
                    sendParentRequest("more_time", 15, "Con xin thêm 15 phút để học bài ạ")));
            reqCard.addView(makeSpacer(8));
            reqCard.addView(makeActionButton("🎮 Xin thêm +15 phút giải trí", "#2563EB", v ->
                    sendParentRequest("more_time", 15, "Con xin bố mẹ thêm 15 phút chơi nhé")));
            reqCard.addView(makeSpacer(8));
            reqCard.addView(makeActionButton("🔓 Xin mở khóa +30 phút", "#0284C7", v ->
                    sendParentRequest("unlock", 30, "Con xin bố mẹ mở khóa máy 30 phút ạ")));

            LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rcLp.topMargin = dp(8);
            root.addView(reqCard, rcLp);

            // Home + Toggle PIN buttons
            LinearLayout rowBtns = new LinearLayout(ctx);
            rowBtns.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rbLp.topMargin = dp(12);

            Button homeBtn = makeActionButton("🏠 Về Màn hình Trẻ em", "#1E293B", v -> {
                Intent i = new Intent(ctx, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                ctx.startActivity(i);
                hideLock();
            });
            LinearLayout.LayoutParams b1Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            b1Lp.rightMargin = dp(6);
            rowBtns.addView(homeBtn, b1Lp);

            Button pinToggleBtn = makeActionButton("🔑 Nhập PIN Phụ huynh", "#334155", v -> {
                if (pinSectionView != null) {
                    boolean show = pinSectionView.getVisibility() != View.VISIBLE;
                    pinSectionView.setVisibility(show ? View.VISIBLE : View.GONE);
                    enteredPin.setLength(0);
                    refreshPinDots();
                }
            });
            LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            b2Lp.leftMargin = dp(6);
            rowBtns.addView(pinToggleBtn, b2Lp);
            root.addView(rowBtns, rbLp);

            // PIN Pad (collapsed by default)
            pinSectionView = makeCard("#0F172A", "#475569");
            pinSectionView.setVisibility(View.GONE);
            LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            psLp.topMargin = dp(12);

            pinDotsView = new TextView(ctx);
            pinDotsView.setText("○  ○  ○  ○");
            pinDotsView.setTextColor(Color.WHITE);
            pinDotsView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
            pinDotsView.setGravity(Gravity.CENTER);
            pinDotsView.setPadding(0, dp(4), 0, dp(4));
            pinSectionView.addView(pinDotsView);

            pinErrorView = new TextView(ctx);
            pinErrorView.setText("Nhập mã PIN 4–6 số của Bố Mẹ");
            pinErrorView.setTextColor(Color.parseColor("#94A3B8"));
            pinErrorView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            pinErrorView.setGravity(Gravity.CENTER);
            pinErrorView.setPadding(0, 0, 0, dp(8));
            pinSectionView.addView(pinErrorView);

            GridLayout pad = new GridLayout(ctx);
            pad.setColumnCount(3);
            pad.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
            String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✓"};
            for (String k : keys) {
                Button kb = new Button(ctx);
                kb.setText(k);
                kb.setTextColor(Color.WHITE);
                kb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                kb.setTypeface(Typeface.DEFAULT_BOLD);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor("✓".equals(k) ? Color.parseColor("#16A34A") : Color.parseColor("#1E293B"));
                bg.setCornerRadius(dp(12));
                kb.setBackground(bg);
                kb.setOnClickListener(v -> onKeypadClick(k));
                GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
                glp.width = 0;
                glp.height = dp(48);
                glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
                glp.setMargins(dp(4), dp(4), dp(4), dp(4));
                pad.addView(kb, glp);
            }
            pinSectionView.addView(pad);
            root.addView(pinSectionView, psLp);

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    overlayType(),
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
            );
            lp.gravity = Gravity.CENTER;
            try {
                wm.addView(scroll, lp);
                lockView = scroll;
            } catch (Throwable ignored) {}
        });
    }

    private void onKeypadClick(String k) {
        if ("⌫".equals(k)) {
            if (enteredPin.length() > 0) enteredPin.deleteCharAt(enteredPin.length() - 1);
            refreshPinDots();
        } else if ("✓".equals(k)) {
            if (enteredPin.toString().equals(store.getPinCode())) {
                enteredPin.setLength(0);
                store.setManualLocked(false, "");
                store.setTempUnlockUntilMs(System.currentTimeMillis() + 30 * 60000L);
                hideLock();
                if (listener != null) listener.onPinUnlocked();
                showBanner("🔓 Đã mở khóa Phụ huynh", "Tạm mở khóa trong 30 phút.", "#166534", 4000);
            } else {
                enteredPin.setLength(0);
                refreshPinDots();
                if (pinErrorView != null) {
                    pinErrorView.setText("❌ Mã PIN không đúng, thử lại!");
                    pinErrorView.setTextColor(Color.parseColor("#FCA5A5"));
                }
            }
        } else if (enteredPin.length() < 6) {
            enteredPin.append(k);
            refreshPinDots();
            if (enteredPin.toString().equals(store.getPinCode())) {
                enteredPin.setLength(0);
                store.setManualLocked(false, "");
                store.setTempUnlockUntilMs(System.currentTimeMillis() + 30 * 60000L);
                hideLock();
                if (listener != null) listener.onPinUnlocked();
                showBanner("🔓 Đã mở khóa Phụ huynh", "Tạm mở khóa trong 30 phút.", "#166534", 4000);
            }
        }
    }

    private void refreshPinDots() {
        if (pinDotsView == null) return;
        StringBuilder sb = new StringBuilder();
        int len = Math.max(4, enteredPin.length());
        for (int i = 0; i < len; i++) {
            if (i > 0) sb.append("  ");
            sb.append(i < enteredPin.length() ? "●" : "○");
        }
        pinDotsView.setText(sb.toString());
    }

    private void sendParentRequest(String reqType, int mins, String reason) {
        if (!store.isPaired()) {
            if (requestStatusView != null) {
                requestStatusView.setText("⚠️ Máy chưa ghép nối với tài khoản bố mẹ trên tv.tqd.me!");
                requestStatusView.setTextColor(Color.parseColor("#FCA5A5"));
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
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(colorHex));
        gd.setCornerRadius(dp(12));
        b.setBackground(gd);
        b.setOnClickListener(click);
        return b;
    }

    private View makeSpacer(int heightDp) {
        View v = new View(ctx);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(heightDp)));
        return v;
    }
}
