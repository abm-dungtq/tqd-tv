package com.tqd.kidsphone;

import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Lightweight HTTPS client communicating with https://tv.tqd.me backend.
 */
public final class ApiClient {

    public static final String BASE_URL = "https://tv.tqd.me";

    private ApiClient() {}

    public static JSONObject registerDevice(DeviceStore store) {
        try {
            JSONObject body = new JSONObject();
            body.put("deviceId", store.getDeviceId());
            body.put("pairingCode", store.getPairingCode());
            body.put("deviceType", "phone");
            body.put("appFlavor", "phone-kids");
            body.put("model", Build.MANUFACTURER + " " + Build.MODEL);
            JSONObject res = postJson("/api/device/register-code", body, null);
            if (res != null && res.optBoolean("ok", false)) {
                store.setPairingCode(res.optString("pairingCode", store.getPairingCode()));
                String tok = res.optString("deviceToken", "");
                if (!tok.isEmpty()) store.setDeviceToken(tok);
                store.setPaired(res.optBoolean("paired", false));
                store.setOwnerName(res.optString("ownerName", "Bố Mẹ"));
                store.setDeviceName(res.optString("deviceName", Build.MODEL));
                store.setPinCode(res.optString("pinCode", "1601"));
            }
            return res;
        } catch (Throwable e) {
            return null;
        }
    }

    public static JSONObject syncDevice(
            DeviceStore store,
            int batteryLevel,
            boolean isLocked,
            String currentApp,
            String currentLabel,
            String currentCategory,
            int currentSessionSec,
            boolean screenOn,
            int usedTodayMin,
            List<UsageTracker.AppItem> usageApps,
            List<UsageTracker.AppItem> installedApps,
            List<UsageTracker.SessionItem> recentActivity,
            int appVersionCode,
            String appVersionName,
            boolean canInstallUpdates,
            String updateStatus,
            JSONObject kioskHealth
    ) {
        try {
            if (store.getDeviceToken().isEmpty()) {
                registerDevice(store);
            }
            JSONObject body = new JSONObject();
            body.put("deviceId", store.getDeviceId());
            body.put("deviceToken", store.getDeviceToken());
            body.put("batteryLevel", batteryLevel);
            body.put("isLocked", isLocked);
            body.put("currentApp", currentApp != null ? currentApp : "");
            body.put("currentAppLabel", currentLabel != null ? currentLabel : "");
            body.put("currentAppCategory", currentCategory != null ? currentCategory : "app");
            body.put("currentAppSessionSec", Math.max(0, currentSessionSec));
            body.put("screenOn", screenOn);
            body.put("remainingSec", store.getRemainingSec());
            body.put("usedActiveMin", store.getUsedActiveMin());
            body.put("usedTodayMin", usedTodayMin);
            body.put("bonusTodayMin", store.getBonusTodayMin());
            body.put("parentMode", store.isParentMode());
            body.put("appVersionCode", appVersionCode);
            body.put("appVersionName", appVersionName != null ? appVersionName : "");
            body.put("canInstallUpdates", canInstallUpdates);
            body.put("updateStatus", updateStatus != null ? updateStatus : "up_to_date");
            body.put("dayKey", DeviceStore.todayKey());
            if (kioskHealth != null) {
                body.put("kioskHealth", kioskHealth);
            }

            JSONArray appsArr = new JSONArray();
            if (usageApps != null) {
                for (UsageTracker.AppItem it : usageApps) {
                    JSONObject o = new JSONObject();
                    o.put("pkg", it.pkg);
                    o.put("label", it.label);
                    o.put("minutes", it.minutes);
                    appsArr.put(o);
                }
            }
            body.put("apps", appsArr);

            JSONArray instArr = new JSONArray();
            if (installedApps != null) {
                for (UsageTracker.AppItem it : installedApps) {
                    JSONObject o = new JSONObject();
                    o.put("pkg", it.pkg);
                    o.put("label", it.label);
                    instArr.put(o);
                }
            }
            body.put("installedApps", instArr);

            JSONArray recArr = new JSONArray();
            if (recentActivity != null) {
                for (UsageTracker.SessionItem s : recentActivity) {
                    JSONObject o = new JSONObject();
                    o.put("pkg", s.pkg);
                    o.put("label", s.label);
                    o.put("category", s.category);
                    o.put("startedAt", s.startedAt);
                    o.put("durationSec", s.durationSec);
                    recArr.put(o);
                }
            }
            body.put("recentActivity", recArr);

            return postJson("/api/device/sync", body, store.getDeviceToken());
        } catch (Throwable e) {
            return null;
        }
    }

    public static JSONObject requestAccess(
            DeviceStore store,
            String requestType,
            String pkg,
            String appLabel,
            int requestedMinutes,
            String reason
    ) {
        try {
            if (store.getDeviceToken().isEmpty()) {
                registerDevice(store);
            }
            JSONObject body = new JSONObject();
            body.put("deviceId", store.getDeviceId());
            body.put("deviceToken", store.getDeviceToken());
            body.put("requestType", requestType);
            body.put("packageName", pkg != null ? pkg : "");
            body.put("appLabel", appLabel != null ? appLabel : "");
            body.put("requestedMinutes", requestedMinutes);
            body.put("reason", reason);
            return postJson("/api/device/request-access", body, store.getDeviceToken());
        } catch (Throwable e) {
            return null;
        }
    }

    public static JSONObject submitProof(
            DeviceStore store,
            long rewardId,
            String title,
            String note,
            String photoBase64
    ) {
        try {
            if (store.getDeviceToken().isEmpty()) {
                registerDevice(store);
            }
            JSONObject body = new JSONObject();
            body.put("deviceId", store.getDeviceId());
            body.put("deviceToken", store.getDeviceToken());
            body.put("rewardId", rewardId);
            body.put("title", title != null ? title : "");
            body.put("note", note != null ? note : "");
            body.put("photoBase64", photoBase64 != null ? photoBase64 : "");
            return postJson("/api/device/submit-proof", body, store.getDeviceToken());
        } catch (Throwable e) {
            return null;
        }
    }

    public static JSONObject submitQuiz(
            DeviceStore store,
            String subject,
            int grade,
            int totalQuestions,
            int correctCount
    ) {
        try {
            if (store.getDeviceToken().isEmpty()) {
                registerDevice(store);
            }
            JSONObject body = new JSONObject();
            body.put("deviceId", store.getDeviceId());
            body.put("deviceToken", store.getDeviceToken());
            body.put("subject", subject != null ? subject : "math");
            body.put("grade", grade);
            body.put("totalQuestions", totalQuestions);
            body.put("correctCount", correctCount);
            body.put("dayKey", DeviceStore.todayKey());
            return postJson("/api/device/quiz-submit", body, store.getDeviceToken());
        } catch (Throwable e) {
            return null;
        }
    }

    private static JSONObject postJson(String path, JSONObject body, String deviceToken) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(BASE_URL + path);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(10000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            if (deviceToken != null && !deviceToken.isEmpty()) {
                conn.setRequestProperty("X-Device-Token", deviceToken);
            }
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            int code = conn.getResponseCode();
            InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
            if (is == null) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
            return new JSONObject(sb.toString());
        } catch (Throwable e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
