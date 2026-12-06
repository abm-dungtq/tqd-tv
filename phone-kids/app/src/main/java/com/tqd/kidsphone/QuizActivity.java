package com.tqd.kidsphone;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.List;
import java.util.Locale;

/**
 * Duolingo-style Grade-3 Quiz Activity for Kids Mode & Lock+Earn Hub.
 * Math uses a numeric keypad (zero random guessing); English/Vietnamese/Science use shuffled choices.
 */
public final class QuizActivity extends Activity {

    public static final String EXTRA_SUBJECT = "subject";
    private static final int TOTAL_QUESTIONS = 5;

    private DeviceStore store;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private String currentSubject = "math";
    private List<Grade3QuizEngine.Question> questions;
    private int currentIndex = 0;
    private int correctCount = 0;
    private boolean answeredCurrent = false;
    private final StringBuilder typedAnswer = new StringBuilder();

    private TextView quotaPill;
    private TextView cooldownBanner;
    private ProgressBar progressBar;
    private TextView progressLabel;
    private LinearLayout subjectRow;
    private LinearLayout questionCard;
    private TextView promptView;
    private TextView numericInputDisplay;
    private TextView feedbackView;
    private LinearLayout keypadContainer;
    private LinearLayout choicesContainer;
    private Button nextBtn;
    private LinearLayout resultCard;
    private TextView resultTitleView;
    private TextView resultBodyView;
    private Button resultRetryBtn;

    private final Runnable cooldownTicker = new Runnable() {
        @Override
        public void run() {
            updateCooldownState();
            if (store != null && System.currentTimeMillis() < store.getQuizCooldownUntilMs()) {
                uiHandler.postDelayed(this, 1000L);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new DeviceStore(this);
        String subj = getIntent() != null ? getIntent().getStringExtra(EXTRA_SUBJECT) : null;
        if (subj != null && !subj.isEmpty()) currentSubject = subj;
        buildView();
        startSubject(currentSubject);
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateCooldownState();
        uiHandler.removeCallbacks(cooldownTicker);
        if (System.currentTimeMillis() < store.getQuizCooldownUntilMs()) {
            uiHandler.postDelayed(cooldownTicker, 1000L);
        }
    }

    @Override
    protected void onPause() {
        uiHandler.removeCallbacks(cooldownTicker);
        super.onPause();
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private int getStatusBarHeightPx() {
        try {
            int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
            int h = resId > 0 ? getResources().getDimensionPixelSize(resId) : 0;
            return Math.max(dp(24), Math.min(h, dp(48)));
        } catch (Throwable ignored) {
            return dp(24);
        }
    }

    private void buildView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0B1120"));
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), getStatusBarHeightPx() + dp(10), dp(16), dp(26));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Header
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        Button backBtn = makeBtn("← Quay lại", "#1E293B", v -> finish());
        top.addView(backBtn);

        TextView title = new TextView(this);
        title.setText("🧠 Thử thách Lớp " + store.getChildGrade());
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(10), 0, dp(8), 0);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        quotaPill = new TextView(this);
        quotaPill.setTextColor(Color.parseColor("#86EFAC"));
        quotaPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        quotaPill.setTypeface(Typeface.DEFAULT_BOLD);
        quotaPill.setPadding(dp(10), dp(6), dp(10), dp(6));
        GradientDrawable qpBg = new GradientDrawable();
        qpBg.setColor(Color.parseColor("#0F291E"));
        qpBg.setCornerRadius(dp(999));
        qpBg.setStroke(dp(1), Color.parseColor("#22C55E"));
        quotaPill.setBackground(qpBg);
        top.addView(quotaPill);
        root.addView(top);

        // Subject selector row
        subjectRow = new LinearLayout(this);
        subjectRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = dp(12);
        String[][] subjects = {
                {"math", "🔢 Toán"},
                {"english", "🇬🇧 Anh"},
                {"vietnamese", "📖 Việt"},
                {"science", "🌍 Khoa học"}
        };
        for (int i = 0; i < subjects.length; i++) {
            final String code = subjects[i][0];
            Button sb = makeBtn(subjects[i][1], "#1E293B", v -> startSubject(code));
            sb.setTag(code);
            sb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            if (i > 0) lp.leftMargin = dp(6);
            subjectRow.addView(sb, lp);
        }
        root.addView(subjectRow, srLp);

        cooldownBanner = new TextView(this);
        cooldownBanner.setTextColor(Color.parseColor("#FDE68A"));
        cooldownBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        cooldownBanner.setTypeface(Typeface.DEFAULT_BOLD);
        cooldownBanner.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable cbBg = new GradientDrawable();
        cbBg.setColor(Color.parseColor("#3B2305"));
        cbBg.setCornerRadius(dp(14));
        cbBg.setStroke(dp(1), Color.parseColor("#F59E0B"));
        cooldownBanner.setBackground(cbBg);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = dp(12);
        cooldownBanner.setVisibility(View.GONE);
        root.addView(cooldownBanner, cbLp);

        // Progress bar
        LinearLayout progRow = new LinearLayout(this);
        progRow.setOrientation(LinearLayout.HORIZONTAL);
        progRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = dp(12);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(TOTAL_QUESTIONS);
        progRow.addView(progressBar, new LinearLayout.LayoutParams(0, dp(10), 1f));

        progressLabel = new TextView(this);
        progressLabel.setTextColor(Color.parseColor("#93C5FD"));
        progressLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        progressLabel.setTypeface(Typeface.DEFAULT_BOLD);
        progressLabel.setPadding(dp(10), 0, 0, 0);
        progRow.addView(progressLabel);
        root.addView(progRow, prLp);

        // Question card
        questionCard = makeCard("#131D33", "#38BDF8");
        LinearLayout.LayoutParams qcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qcLp.topMargin = dp(12);

        promptView = new TextView(this);
        promptView.setTextColor(Color.WHITE);
        promptView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        promptView.setTypeface(Typeface.DEFAULT_BOLD);
        promptView.setGravity(Gravity.CENTER);
        promptView.setPadding(dp(6), dp(10), dp(6), dp(10));
        questionCard.addView(promptView);

        numericInputDisplay = new TextView(this);
        numericInputDisplay.setTextColor(Color.parseColor("#38BDF8"));
        numericInputDisplay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        numericInputDisplay.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        numericInputDisplay.setGravity(Gravity.CENTER);
        numericInputDisplay.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable ndBg = new GradientDrawable();
        ndBg.setColor(Color.parseColor("#090F1E"));
        ndBg.setCornerRadius(dp(12));
        ndBg.setStroke(dp(1), Color.parseColor("#2563EB"));
        numericInputDisplay.setBackground(ndBg);
        questionCard.addView(numericInputDisplay);

        feedbackView = new TextView(this);
        feedbackView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        feedbackView.setTypeface(Typeface.DEFAULT_BOLD);
        feedbackView.setGravity(Gravity.CENTER);
        feedbackView.setPadding(dp(8), dp(10), dp(8), dp(4));
        feedbackView.setVisibility(View.GONE);
        questionCard.addView(feedbackView);

        keypadContainer = new LinearLayout(this);
        keypadContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams kpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        kpLp.topMargin = dp(12);
        buildNumericKeypad();
        questionCard.addView(keypadContainer, kpLp);

        choicesContainer = new LinearLayout(this);
        choicesContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ccLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ccLp.topMargin = dp(12);
        questionCard.addView(choicesContainer, ccLp);

        nextBtn = makeBtn("Câu tiếp theo →", "#2563EB", v -> advanceQuestion());
        nextBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams nbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        nbLp.topMargin = dp(12);
        questionCard.addView(nextBtn, nbLp);

        root.addView(questionCard, qcLp);

        // Result Card
        resultCard = makeCard("#102A1C", "#22C55E");
        resultCard.setVisibility(View.GONE);
        LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rcLp.topMargin = dp(14);

        resultTitleView = new TextView(this);
        resultTitleView.setTextColor(Color.WHITE);
        resultTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        resultTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        resultTitleView.setGravity(Gravity.CENTER);
        resultCard.addView(resultTitleView);

        resultBodyView = new TextView(this);
        resultBodyView.setTextColor(Color.parseColor("#E2E8F0"));
        resultBodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        resultBodyView.setGravity(Gravity.CENTER);
        resultBodyView.setPadding(0, dp(8), 0, dp(14));
        resultCard.addView(resultBodyView);

        resultRetryBtn = makeBtn("🔄 Làm thêm bộ mới", "#2563EB", v -> startSubject(currentSubject));
        resultCard.addView(resultRetryBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        Button doneBtn = makeBtn("🏠 Về Màn hình Trẻ em", "#16A34A", v -> finish());
        LinearLayout.LayoutParams dbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        dbLp.topMargin = dp(8);
        resultCard.addView(doneBtn, dbLp);

        root.addView(resultCard, rcLp);

        setContentView(scroll);
    }

    private void buildNumericKeypad() {
        String[][] rows = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"⌫", "0", "✓ Trả lời"}
        };
        for (String[] r : rows) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(6);
            for (String k : r) {
                Button b = new Button(this);
                b.setText(k);
                b.setAllCaps(false);
                b.setTextColor(Color.WHITE);
                b.setTextSize(TypedValue.COMPLEX_UNIT_SP, k.startsWith("✓") ? 15 : 19);
                b.setTypeface(Typeface.DEFAULT_BOLD);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor(k.startsWith("✓") ? "#16A34A" : ("⌫".equals(k) ? "#7F1D1D" : "#1E293B")));
                bg.setCornerRadius(dp(12));
                b.setBackground(bg);
                b.setOnClickListener(v -> onNumericKeyClick(k));
                LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, dp(52), 1f);
                klp.setMargins(dp(4), 0, dp(4), 0);
                row.addView(b, klp);
            }
            keypadContainer.addView(row, rlp);
        }
    }

    private void onNumericKeyClick(String key) {
        if (answeredCurrent) return;
        if ("⌫".equals(key)) {
            if (typedAnswer.length() > 0) typedAnswer.deleteCharAt(typedAnswer.length() - 1);
            updateNumericDisplay();
        } else if (key.startsWith("✓")) {
            if (typedAnswer.length() == 0) {
                Toast.makeText(this, "Con hãy nhập đáp án nhé!", Toast.LENGTH_SHORT).show();
                return;
            }
            submitNumericAnswer();
        } else if (typedAnswer.length() < 6) {
            typedAnswer.append(key);
            updateNumericDisplay();
        }
    }

    private void updateNumericDisplay() {
        numericInputDisplay.setText(typedAnswer.length() == 0 ? "?" : typedAnswer.toString());
    }

    private void startSubject(String subj) {
        currentSubject = subj;
        for (int i = 0; i < subjectRow.getChildCount(); i++) {
            View v = subjectRow.getChildAt(i);
            if (v instanceof Button) {
                boolean active = subj.equals(v.getTag());
                setBtnBg((Button) v, active ? "#2563EB" : "#1E293B");
            }
        }
        refreshQuotaPill();
        if (updateCooldownState()) {
            return;
        }
        questions = Grade3QuizEngine.generate(subj, store.getChildGrade(), TOTAL_QUESTIONS);
        currentIndex = 0;
        correctCount = 0;
        resultCard.setVisibility(View.GONE);
        questionCard.setVisibility(View.VISIBLE);
        renderCurrentQuestion();
    }

    private void refreshQuotaPill() {
        int earned = store.getQuizEarnedTodayMin();
        int cap = store.getQuizDailyCapMin();
        int stars = store.getQuizStarsTotal();
        quotaPill.setText("+" + earned + "/" + cap + "p • ⭐ " + stars);
    }

    private boolean updateCooldownState() {
        long remMs = store.getQuizCooldownUntilMs() - System.currentTimeMillis();
        if (remMs > 0) {
            long sec = (remMs + 999) / 1000;
            cooldownBanner.setVisibility(View.VISIBLE);
            cooldownBanner.setText(String.format(Locale.US,
                    "⏳ Con hãy ôn lại kiến thức nhé! Lượt mới sẽ mở sau %02d:%02d.",
                    sec / 60, sec % 60));
            questionCard.setVisibility(View.GONE);
            return true;
        }
        cooldownBanner.setVisibility(View.GONE);
        return false;
    }

    private void renderCurrentQuestion() {
        if (questions == null || currentIndex >= questions.size()) {
            finishQuizAndSubmit();
            return;
        }
        Grade3QuizEngine.Question q = questions.get(currentIndex);
        answeredCurrent = false;
        typedAnswer.setLength(0);
        updateNumericDisplay();

        progressBar.setProgress(currentIndex + 1);
        progressLabel.setText("Câu " + (currentIndex + 1) + "/" + TOTAL_QUESTIONS);
        promptView.setText(q.prompt);
        feedbackView.setVisibility(View.GONE);
        nextBtn.setVisibility(View.GONE);

        if (q.numericInput) {
            numericInputDisplay.setVisibility(View.VISIBLE);
            keypadContainer.setVisibility(View.VISIBLE);
            choicesContainer.setVisibility(View.GONE);
        } else {
            numericInputDisplay.setVisibility(View.GONE);
            keypadContainer.setVisibility(View.GONE);
            choicesContainer.setVisibility(View.VISIBLE);
            choicesContainer.removeAllViews();
            String[] labels = {"A", "B", "C", "D"};
            for (int i = 0; i < q.choices.length; i++) {
                final int idx = i;
                Button cb = makeBtn(labels[i] + ".  " + q.choices[i], "#1E293B", v -> submitChoiceAnswer(idx));
                cb.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
                cb.setPadding(dp(14), dp(12), dp(14), dp(12));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(8);
                choicesContainer.addView(cb, lp);
            }
        }
    }

    private void submitNumericAnswer() {
        Grade3QuizEngine.Question q = questions.get(currentIndex);
        boolean ok = typedAnswer.toString().equals(q.numericAnswer);
        showAnswerFeedback(ok, q.explanation);
    }

    private void submitChoiceAnswer(int pickedIdx) {
        if (answeredCurrent) return;
        Grade3QuizEngine.Question q = questions.get(currentIndex);
        boolean ok = pickedIdx == q.correctIndex;
        for (int i = 0; i < choicesContainer.getChildCount(); i++) {
            View child = choicesContainer.getChildAt(i);
            if (child instanceof Button) {
                if (i == q.correctIndex) setBtnBg((Button) child, "#15803D");
                else if (i == pickedIdx) setBtnBg((Button) child, "#B91C1C");
            }
        }
        showAnswerFeedback(ok, q.explanation);
    }

    private void showAnswerFeedback(boolean ok, String explanation) {
        answeredCurrent = true;
        if (ok) correctCount++;
        feedbackView.setVisibility(View.VISIBLE);
        feedbackView.setText((ok ? "✅ Chính xác! " : "❌ Chưa đúng rồi! ") + explanation);
        feedbackView.setTextColor(Color.parseColor(ok ? "#86EFAC" : "#FCA5A5"));
        nextBtn.setText(currentIndex + 1 >= TOTAL_QUESTIONS ? "🏁 Xem kết quả" : "Câu tiếp theo →");
        nextBtn.setVisibility(View.VISIBLE);
    }

    private void advanceQuestion() {
        currentIndex++;
        if (currentIndex >= TOTAL_QUESTIONS) {
            finishQuizAndSubmit();
        } else {
            renderCurrentQuestion();
        }
    }

    private void finishQuizAndSubmit() {
        questionCard.setVisibility(View.GONE);
        resultCard.setVisibility(View.VISIBLE);
        boolean passed = correctCount >= 4;
        resultTitleView.setText(passed
                ? ("🎉 Tuyệt vời! Đúng " + correctCount + "/" + TOTAL_QUESTIONS + " câu")
                : ("💪 Cố gắng lên! Đúng " + correctCount + "/" + TOTAL_QUESTIONS + " câu"));
        resultBodyView.setText("Đang lưu kết quả với bố mẹ...");

        new Thread(() -> {
            JSONObject res = ApiClient.submitQuiz(store, currentSubject, store.getChildGrade(), TOTAL_QUESTIONS, correctCount);
            runOnUiThread(() -> {
                if (res != null && res.optBoolean("ok", false)) {
                    int granted = res.optInt("grantedMinutes", 0);
                    int starsEarned = res.optInt("starsEarned", 0);
                    int starsTotal = res.optInt("starsTotal", store.getQuizStarsTotal());
                    int earnedToday = res.optInt("earnedTodayMin", store.getQuizEarnedTodayMin());
                    long cd = res.optLong("cooldownUntilMs", 0L);

                    store.setQuizEarnedTodayMin(earnedToday);
                    store.setQuizStarsTotal(starsTotal);
                    store.setQuizCooldownUntilMs(cd);
                    if (granted > 0) {
                        store.addRemainingSec(granted * 60);
                        store.setManualLocked(false, "");
                        store.setTempUnlockUntilMs(0L);
                    }
                    refreshQuotaPill();
                    Intent upd = new Intent(KidsGuardService.ACTION_UPDATE_UI);
                    upd.setPackage(getPackageName());
                    sendBroadcast(upd);

                    if (passed && granted > 0) {
                        resultBodyView.setText("🎁 Con được cộng ngay +" + granted + " phút sử dụng và +" + starsEarned + " ⭐!\nTổng thưởng hôm nay: " + earnedToday + "/" + store.getQuizDailyCapMin() + " phút.");
                    } else if (passed && res.optBoolean("pendingApproval", false)) {
                        resultBodyView.setText("⏳ Đã gửi kết quả để bố mẹ duyệt cộng giờ (+ " + starsEarned + " ⭐)!");
                    } else if (passed) {
                        resultBodyView.setText("⭐ Con đạt +" + starsEarned + " Sao thưởng! (Hôm nay đã đạt trần +" + store.getQuizDailyCapMin() + " phút).");
                    } else {
                        resultBodyView.setText("Cần đúng ít nhất 4/5 câu để nhận thưởng. Con nghỉ " + store.getQuizFailCooldownMin() + " phút rồi thử lại nhé!");
                        updateCooldownState();
                    }
                } else {
                    resultBodyView.setText(passed
                            ? "⚠️ Không kết nối được máy chủ (kiểm tra mạng Wi-Fi/4G)."
                            : "Cần đúng ít nhất 4/5 câu để nhận thưởng.");
                }
            });
        }).start();
    }

    private LinearLayout makeCard(String fillHex, String strokeHex) {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(14), dp(14), dp(14), dp(14));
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
        b.setPadding(dp(10), dp(9), dp(10), dp(9));
        setBtnBg(b, colorHex);
        b.setOnClickListener(click);
        return b;
    }

    private void setBtnBg(Button b, String colorHex) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(colorHex));
        gd.setCornerRadius(dp(12));
        b.setBackground(gd);
    }
}
