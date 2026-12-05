package com.gathin.tabletguard;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * Shared circular avatar renderer supporting both emoji strings and compressed data:image/* Base64 URIs.
 */
public final class AvatarHelper {

    private AvatarHelper() {}

    public static FrameLayout buildHolder(Context ctx, int sizeDp) {
        int px = dp(ctx, sizeDp);
        FrameLayout frame = new FrameLayout(ctx);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.parseColor("#1E3A8A"));
        bg.setStroke(dp(ctx, 2), Color.parseColor("#38BDF8"));
        frame.setBackground(bg);

        TextView tv = new TextView(ctx);
        tv.setTag("avatar_text");
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(14, sizeDp * 0.48f));
        frame.addView(tv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        ImageView iv = new ImageView(ctx);
        iv.setTag("avatar_img");
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setVisibility(View.GONE);
        frame.addView(iv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        frame.setMinimumWidth(px);
        frame.setMinimumHeight(px);
        return frame;
    }

    public static void bind(FrameLayout frame, Context ctx, String avatar, String fallbackEmoji, int sizeDp) {
        if (frame == null) return;
        TextView tv = frame.findViewWithTag("avatar_text");
        ImageView iv = frame.findViewWithTag("avatar_img");
        String val = avatar != null ? avatar.trim() : "";

        if (val.startsWith("data:image/")) {
            Bitmap bmp = decodeCircularBitmap(val, dp(ctx, sizeDp));
            if (bmp != null && iv != null) {
                iv.setImageBitmap(bmp);
                iv.setVisibility(View.VISIBLE);
                if (tv != null) tv.setVisibility(View.GONE);
                return;
            }
        }

        if (iv != null) {
            iv.setImageDrawable(null);
            iv.setVisibility(View.GONE);
        }
        if (tv != null) {
            tv.setVisibility(View.VISIBLE);
            tv.setText(!val.isEmpty() ? val : (fallbackEmoji != null ? fallbackEmoji : "🛡️"));
        }
    }

    private static Bitmap decodeCircularBitmap(String dataUri, int targetPx) {
        try {
            int comma = dataUri.indexOf(',');
            if (comma < 0) return null;
            byte[] bytes = Base64.decode(dataUri.substring(comma + 1), Base64.DEFAULT);
            Bitmap raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (raw == null) return null;

            int side = Math.min(raw.getWidth(), raw.getHeight());
            int x = Math.max(0, (raw.getWidth() - side) / 2);
            int y = Math.max(0, (raw.getHeight() - side) / 2);
            Bitmap square = Bitmap.createBitmap(raw, x, y, side, side);
            if (square != raw) raw.recycle();

            int px = Math.max(48, targetPx);
            Bitmap scaled = Bitmap.createScaledBitmap(square, px, px, true);
            if (scaled != square) square.recycle();

            Bitmap out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            Rect rect = new Rect(0, 0, px, px);
            canvas.drawOval(0, 0, px, px, paint);
            paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
            canvas.drawBitmap(scaled, rect, rect, paint);
            scaled.recycle();
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int dp(Context ctx, int d) {
        return Math.round(d * ctx.getResources().getDisplayMetrics().density);
    }
}
