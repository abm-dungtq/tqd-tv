package com.tqd.kidsphone;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * In-app single-shot Camera1 homework/chore proof capture.
 * Compresses JPEG in memory (<= 960px, <= 110KB) and uploads directly to https://tv.tqd.me
 * without opening OEM Camera / Gallery / DCIM (zero Kiosk escape).
 */
@SuppressWarnings("deprecation")
public final class HomeworkCameraActivity extends Activity implements SurfaceHolder.Callback {

    public static final String EXTRA_REWARD_ID = "reward_id";
    public static final String EXTRA_REWARD_TITLE = "reward_title";
    private static final int REQ_CAMERA_PERM = 201;

    private DeviceStore store;
    private long selectedRewardId = 0L;
    private String selectedTitle = "Bài tập Toán / Vở";

    private SurfaceView previewSurface;
    private ImageView capturedPreview;
    private TextView selectedTitleBadge;
    private EditText noteInput;
    private LinearLayout chipsRow;
    private LinearLayout captureControlsRow;
    private LinearLayout confirmControlsRow;
    private Button shutterBtn;
    private Button sendBtn;

    private Camera camera;
    private boolean surfaceReady = false;
    private boolean takingPicture = false;
    private String capturedBase64 = "";
    private Bitmap capturedBitmap;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new DeviceStore(this);
        if (getIntent() != null) {
            selectedRewardId = getIntent().getLongExtra(EXTRA_REWARD_ID, 0L);
            String t = getIntent().getStringExtra(EXTRA_REWARD_TITLE);
            if (t != null && !t.trim().isEmpty()) {
                selectedTitle = t.trim();
            }
        }
        buildView();
        ensureCameraPermission();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (capturedBase64.isEmpty() && surfaceReady && hasCameraPermission()) {
            openCameraSafe();
        }
    }

    @Override
    protected void onPause() {
        releaseCamera();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        releaseCamera();
        recycleCapturedBitmap();
        super.onDestroy();
    }

    private boolean hasCameraPermission() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                || checkSelfPermission("android.permission.CAMERA") == PackageManager.PERMISSION_GRANTED;
    }

    private void ensureCameraPermission() {
        if (!hasCameraPermission() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            store.setCameraPermBypassUntilMs(System.currentTimeMillis() + 20000L);
            requestPermissions(new String[]{"android.permission.CAMERA"}, REQ_CAMERA_PERM);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA_PERM) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (surfaceReady) openCameraSafe();
            } else {
                Toast.makeText(this, "Cần cấp quyền Máy ảnh để chụp bài tập gửi bố mẹ.", Toast.LENGTH_LONG).show();
            }
        }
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
        root.setPadding(dp(16), getStatusBarHeightPx() + dp(10), dp(16), dp(24));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Top bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(makeBtn("← Quay lại", "#1E293B", v -> finish()));

        TextView head = new TextView(this);
        head.setText("📷 Chụp Bài Tập / Việc Đã Làm");
        head.setTextColor(Color.WHITE);
        head.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setPadding(dp(10), 0, 0, 0);
        top.addView(head, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(top);

        // Task / preset selector chips
        selectedTitleBadge = new TextView(this);
        selectedTitleBadge.setTextColor(Color.parseColor("#7DD3FC"));
        selectedTitleBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        selectedTitleBadge.setTypeface(Typeface.DEFAULT_BOLD);
        selectedTitleBadge.setPadding(0, dp(10), 0, dp(6));
        root.addView(selectedTitleBadge);

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(chipsRow);
        root.addView(hsv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        populateTaskChips();

        // Camera preview frame (3:4 portrait box)
        FrameLayout camBox = new FrameLayout(this);
        GradientDrawable camBg = new GradientDrawable();
        camBg.setColor(Color.BLACK);
        camBg.setCornerRadius(dp(18));
        camBg.setStroke(dp(2), Color.parseColor("#38BDF8"));
        camBox.setBackground(camBg);
        camBox.setClipToOutline(true);

        previewSurface = new SurfaceView(this);
        previewSurface.getHolder().addCallback(this);
        camBox.addView(previewSurface, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        capturedPreview = new ImageView(this);
        capturedPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        capturedPreview.setVisibility(View.GONE);
        camBox.addView(capturedPreview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int boxH = Math.min(dp(380), Math.max(dp(260), (getResources().getDisplayMetrics().widthPixels * 4) / 3));
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, boxH);
        cbLp.topMargin = dp(10);
        root.addView(camBox, cbLp);

        noteInput = new EditText(this);
        noteInput.setHint("Nhắn thêm cho bố mẹ (tùy chọn, VD: Con làm xong trang 25 rồi ạ)");
        noteInput.setTextColor(Color.WHITE);
        noteInput.setHintTextColor(Color.parseColor("#64748B"));
        noteInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        noteInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable niBg = new GradientDrawable();
        niBg.setColor(Color.parseColor("#131D33"));
        niBg.setCornerRadius(dp(12));
        niBg.setStroke(dp(1), Color.parseColor("#334155"));
        noteInput.setBackground(niBg);
        LinearLayout.LayoutParams niLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        niLp.topMargin = dp(10);
        root.addView(noteInput, niLp);

        // Shutter row
        captureControlsRow = new LinearLayout(this);
        captureControlsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crLp.topMargin = dp(12);
        shutterBtn = makeBtn("📸 Chụp ảnh rõ nét", "#2563EB", v -> takeShot());
        captureControlsRow.addView(shutterBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));
        root.addView(captureControlsRow, crLp);

        // Confirm row (Retake / Send)
        confirmControlsRow = new LinearLayout(this);
        confirmControlsRow.setOrientation(LinearLayout.HORIZONTAL);
        confirmControlsRow.setVisibility(View.GONE);
        LinearLayout.LayoutParams ccLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ccLp.topMargin = dp(12);

        Button retakeBtn = makeBtn("🔄 Chụp lại", "#334155", v -> resetToLiveCamera());
        LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(0, dp(52), 1f);
        rtLp.rightMargin = dp(6);
        confirmControlsRow.addView(retakeBtn, rtLp);

        sendBtn = makeBtn("✅ Gửi Bố Mẹ duyệt", "#16A34A", v -> uploadProof());
        LinearLayout.LayoutParams sdLp = new LinearLayout.LayoutParams(0, dp(52), 1.5f);
        sdLp.leftMargin = dp(6);
        confirmControlsRow.addView(sendBtn, sdLp);
        root.addView(confirmControlsRow, ccLp);

        setContentView(scroll);
    }

    private void populateTaskChips() {
        chipsRow.removeAllViews();
        JSONArray openRewards = store.getOpenRewardsJson();
        for (int i = 0; i < openRewards.length(); i++) {
            JSONObject rw = openRewards.optJSONObject(i);
            if (rw == null) continue;
            long id = rw.optLong("id", 0L);
            String title = rw.optString("title", "");
            int mins = rw.optInt("bonusMinutes", 15);
            if (title.isEmpty()) continue;
            addTaskChip(id, title, "🏆 " + title + " (+" + mins + "p)");
        }
        String[] presets = {
                "✏️ Bài tập Toán / Vở",
                "📖 Đọc sách",
                "🧹 Dọn bàn học",
                "🏠 Việc nhà phụ bố mẹ"
        };
        for (String p : presets) {
            addTaskChip(0L, p, p);
        }
        updateSelectedBadge();
    }

    private void addTaskChip(long rwId, String title, String label) {
        Button b = makeBtn(label, (selectedRewardId == rwId && selectedTitle.equals(title)) ? "#2563EB" : "#1E293B", v -> {
            selectedRewardId = rwId;
            selectedTitle = title;
            populateTaskChips();
        });
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        lp.rightMargin = dp(6);
        chipsRow.addView(b, lp);
    }

    private void updateSelectedBadge() {
        selectedTitleBadge.setText("📌 Nội dung gửi: " + selectedTitle);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        if (capturedBase64.isEmpty() && hasCameraPermission()) {
            openCameraSafe();
        }
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (camera != null && capturedBase64.isEmpty()) {
            try {
                camera.stopPreview();
                camera.setPreviewDisplay(holder);
                camera.startPreview();
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        releaseCamera();
    }

    private void openCameraSafe() {
        releaseCamera();
        try {
            int backId = 0;
            Camera.CameraInfo info = new Camera.CameraInfo();
            int num = Camera.getNumberOfCameras();
            for (int i = 0; i < num; i++) {
                Camera.getCameraInfo(i, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) {
                    backId = i;
                    break;
                }
            }
            camera = Camera.open(backId);
            Camera.Parameters params = camera.getParameters();
            List<String> focusModes = params.getSupportedFocusModes();
            if (focusModes != null) {
                if (focusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                    params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                } else if (focusModes.contains(Camera.Parameters.FOCUS_MODE_AUTO)) {
                    params.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
                }
            }
            Camera.Size bestPic = chooseBestSize(params.getSupportedPictureSizes(), 1280, 960);
            if (bestPic != null) params.setPictureSize(bestPic.width, bestPic.height);
            Camera.Size bestPrev = chooseBestSize(params.getSupportedPreviewSizes(), 1280, 960);
            if (bestPrev != null) params.setPreviewSize(bestPrev.width, bestPrev.height);
            camera.setParameters(params);
            camera.setDisplayOrientation(90);
            camera.setPreviewDisplay(previewSurface.getHolder());
            camera.startPreview();
        } catch (Throwable e) {
            Toast.makeText(this, "Không mở được camera: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private static Camera.Size chooseBestSize(List<Camera.Size> sizes, int targetW, int targetH) {
        if (sizes == null || sizes.isEmpty()) return null;
        Camera.Size best = sizes.get(0);
        int bestDiff = Integer.MAX_VALUE;
        for (Camera.Size s : sizes) {
            int diff = Math.abs(s.width - targetW) + Math.abs(s.height - targetH);
            if (s.width >= 640 && s.height >= 480 && diff < bestDiff) {
                bestDiff = diff;
                best = s;
            }
        }
        return best;
    }

    private void releaseCamera() {
        if (camera != null) {
            try { camera.stopPreview(); } catch (Throwable ignored) {}
            try { camera.release(); } catch (Throwable ignored) {}
            camera = null;
        }
    }

    private void takeShot() {
        if (!hasCameraPermission()) {
            ensureCameraPermission();
            return;
        }
        if (camera == null || takingPicture) return;
        takingPicture = true;
        shutterBtn.setEnabled(false);
        shutterBtn.setText("⏳ Đang lấy nét & chụp...");
        try {
            camera.takePicture(null, null, (data, cam) -> {
                takingPicture = false;
                if (data == null || data.length == 0) {
                    resetToLiveCamera();
                    return;
                }
                new Thread(() -> processCapturedBytes(data)).start();
            });
        } catch (Throwable e) {
            takingPicture = false;
            resetToLiveCamera();
        }
    }

    private void processCapturedBytes(byte[] rawJpeg) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.length, opts);
            int maxSrc = Math.max(opts.outWidth, opts.outHeight);
            int sample = 1;
            while ((maxSrc / sample) > 1600) sample *= 2;

            BitmapFactory.Options decOpts = new BitmapFactory.Options();
            decOpts.inSampleSize = sample;
            Bitmap rawBmp = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.length, decOpts);
            if (rawBmp == null) {
                runOnUiThread(this::resetToLiveCamera);
                return;
            }

            // Rotate 90 degrees for portrait back camera if landscape buffer
            Bitmap rotated = rawBmp;
            if (rawBmp.getWidth() > rawBmp.getHeight()) {
                Matrix m = new Matrix();
                m.postRotate(90f);
                rotated = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.getWidth(), rawBmp.getHeight(), m, true);
                if (rotated != rawBmp) rawBmp.recycle();
            }

            // Scale max dimension to 960px
            int w = rotated.getWidth();
            int h = rotated.getHeight();
            int maxDim = Math.max(w, h);
            Bitmap scaled = rotated;
            if (maxDim > 960) {
                float scale = 960f / maxDim;
                scaled = Bitmap.createScaledBitmap(rotated, Math.round(w * scale), Math.round(h * scale), true);
                if (scaled != rotated) rotated.recycle();
            }

            byte[] finalJpeg = null;
            int[] qualities = {72, 60, 48, 38};
            for (int q : qualities) {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                scaled.compress(Bitmap.CompressFormat.JPEG, q, baos);
                byte[] candidate = baos.toByteArray();
                finalJpeg = candidate;
                if (candidate.length <= 112640) break;
            }
            if (finalJpeg == null) {
                scaled.recycle();
                runOnUiThread(this::resetToLiveCamera);
                return;
            }

            final String b64 = Base64.encodeToString(finalJpeg, Base64.NO_WRAP);
            final Bitmap previewBmp = scaled;
            runOnUiThread(() -> {
                releaseCamera();
                recycleCapturedBitmap();
                capturedBitmap = previewBmp;
                capturedBase64 = b64;
                previewSurface.setVisibility(View.GONE);
                capturedPreview.setVisibility(View.VISIBLE);
                capturedPreview.setImageBitmap(previewBmp);
                captureControlsRow.setVisibility(View.GONE);
                confirmControlsRow.setVisibility(View.VISIBLE);
                shutterBtn.setEnabled(true);
                shutterBtn.setText("📸 Chụp ảnh rõ nét");
            });
        } catch (Throwable e) {
            runOnUiThread(this::resetToLiveCamera);
        }
    }

    private void resetToLiveCamera() {
        capturedBase64 = "";
        recycleCapturedBitmap();
        capturedPreview.setVisibility(View.GONE);
        previewSurface.setVisibility(View.VISIBLE);
        confirmControlsRow.setVisibility(View.GONE);
        captureControlsRow.setVisibility(View.VISIBLE);
        shutterBtn.setEnabled(true);
        shutterBtn.setText("📸 Chụp ảnh rõ nét");
        if (surfaceReady && hasCameraPermission()) openCameraSafe();
    }

    private void uploadProof() {
        if (capturedBase64.isEmpty()) return;
        sendBtn.setEnabled(false);
        sendBtn.setText("⏳ Đang gửi...");
        final String note = noteInput.getText() != null ? noteInput.getText().toString().trim() : "";
        final String b64 = capturedBase64;

        new Thread(() -> {
            JSONObject res = ApiClient.submitProof(store, selectedRewardId, selectedTitle, note, b64);
            runOnUiThread(() -> {
                if (res != null && res.optBoolean("ok", false)) {
                    store.setPendingProofsCount(store.getPendingProofsCount() + 1);
                    Intent upd = new Intent(KidsGuardService.ACTION_UPDATE_UI);
                    upd.setPackage(getPackageName());
                    sendBroadcast(upd);
                    Toast.makeText(this, "✅ Đã gửi ảnh cho bố mẹ duyệt! Chờ nhé con.", Toast.LENGTH_LONG).show();
                    finish();
                } else {
                    sendBtn.setEnabled(true);
                    sendBtn.setText("✅ Gửi Bố Mẹ duyệt");
                    String err = res != null ? res.optString("error", "") : "";
                    Toast.makeText(this, !err.isEmpty() ? ("⚠️ " + err) : "⚠️ Không gửi được ảnh (kiểm tra mạng)", Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    private void recycleCapturedBitmap() {
        if (capturedBitmap != null) {
            capturedPreview.setImageDrawable(null);
            try { capturedBitmap.recycle(); } catch (Throwable ignored) {}
            capturedBitmap = null;
        }
    }

    private Button makeBtn(String label, String colorHex, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(dp(12), dp(9), dp(12), dp(9));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(colorHex));
        gd.setCornerRadius(dp(12));
        b.setBackground(gd);
        b.setOnClickListener(click);
        return b;
    }
}
