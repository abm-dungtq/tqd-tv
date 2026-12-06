package com.tqd.kidsphone;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Persistent configuration, pairing credentials, policy rules, and daily counters.
 */
public final class DeviceStore {

    private static final String PREFS = "tqd_kids_phone_store";
    private final SharedPreferences sp;

    public DeviceStore(Context ctx) {
        this.sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        ensureIdentity(ctx.getApplicationContext());
    }

    private void ensureIdentity(Context ctx) {
        String id = sp.getString("device_id", "");
        if (!id.isEmpty()) return;
        String raw = "";
        try {
            raw = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ANDROID_ID);
        } catch (Throwable ignored) {}
        String clean = (raw != null ? raw : "").replaceAll("[^a-zA-Z0-9]", "").toLowerCase(Locale.US);
        if (clean.length() < 4) {
            clean = Long.toHexString(System.currentTimeMillis());
        } else if (clean.length() > 10) {
            clean = clean.substring(clean.length() - 10);
        }
        String devId = "phone_" + clean;
        String code = computeDeterministicCode(devId);
        sp.edit()
                .putString("device_id", devId)
                .putString("pairing_code", code)
                .apply();
    }

    private static String computeDeterministicCode(String deviceId) {
        long hash = 2166136261L;
        for (int i = 0; i < deviceId.length(); i++) {
            hash ^= deviceId.charAt(i);
            hash *= 16777619L;
            hash &= 0x7FFFFFFFL;
        }
        int num = 100000 + (int) (hash % 900000L);
        return String.format(Locale.US, "%06d", num);
    }

    public static String todayKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    public String getDeviceId() { return sp.getString("device_id", ""); }
    public String getDeviceToken() { return sp.getString("device_token", ""); }
    public void setDeviceToken(String t) { sp.edit().putString("device_token", t != null ? t : "").apply(); }

    public String getPairingCode() { return sp.getString("pairing_code", "100000"); }
    public void setPairingCode(String c) {
        if (c != null && c.length() == 6) sp.edit().putString("pairing_code", c).apply();
    }

    public boolean isPaired() { return sp.getBoolean("paired", false); }
    public void setPaired(boolean v) { sp.edit().putBoolean("paired", v).apply(); }

    public boolean isParentMode() { return sp.getBoolean("parent_mode", false); }
    public void setParentMode(boolean v) { sp.edit().putBoolean("parent_mode", v).apply(); }

    public String getOwnerName() { return sp.getString("owner_name", "Bố Mẹ"); }
    public void setOwnerName(String s) {
        sp.edit().putString("owner_name", (s != null && !s.isEmpty()) ? s : "Bố Mẹ").apply();
    }

    public String getOwnerAvatar() { return sp.getString("owner_avatar", ""); }
    public void setOwnerAvatar(String s) {
        sp.edit().putString("owner_avatar", s != null ? s : "").apply();
    }

    public String getChildName() { return sp.getString("child_name", ""); }
    public void setChildName(String s) {
        sp.edit().putString("child_name", s != null ? s.trim() : "").apply();
    }

    public String getChildAvatar() { return sp.getString("child_avatar", ""); }
    public void setChildAvatar(String s) {
        sp.edit().putString("child_avatar", s != null ? s : "").apply();
    }

    public String getDeviceName() { return sp.getString("device_name", android.os.Build.MODEL); }
    public void setDeviceName(String s) {
        if (s != null && !s.isEmpty()) sp.edit().putString("device_name", s).apply();
    }

    public String getPinCode() { return sp.getString("pin_code", "1601"); }
    public void setPinCode(String p) {
        if (p != null && p.matches("\\d{4,6}")) sp.edit().putString("pin_code", p).apply();
    }

    public boolean isSubscriptionActive() { return sp.getBoolean("sub_active", true); }
    public void setSubscriptionActive(boolean active) { sp.edit().putBoolean("sub_active", active).apply(); }

    public int getDailyLimitMin() { return sp.getInt("daily_limit_min", 120); }
    public void setDailyLimitMin(int m) { sp.edit().putInt("daily_limit_min", Math.max(10, m)).apply(); }

    public int getBonusTodayMin() {
        resetDailyIfNeeded();
        return sp.getInt("bonus_today_min", 0);
    }

    public void addBonusTodayMin(int addMin) {
        resetDailyIfNeeded();
        int cur = sp.getInt("bonus_today_min", 0);
        sp.edit().putInt("bonus_today_min", Math.max(0, cur + addMin)).apply();
    }

    public int getUsedTodayMin() { return sp.getInt("used_today_min", 0); }
    public void setUsedTodayMin(int m) { sp.edit().putInt("used_today_min", Math.max(0, m)).apply(); }

    private void ensureQuotaDay() {
        String today = todayKey();
        if (!sp.getBoolean("quota_v34_init", false)) {
            int initRemSec = Math.max(0, (getDailyLimitMin() - getUsedTodayMin()) * 60);
            sp.edit()
                    .putBoolean("quota_v34_init", true)
                    .putString("quota_day_key", today)
                    .putInt("remaining_sec", initRemSec)
                    .putInt("used_active_sec", getUsedTodayMin() * 60)
                    .putInt("bonus_today_min", 0)
                    .putLong("temp_unlock_until", 0L)
                    .apply();
            return;
        }
        String savedDay = sp.getString("quota_day_key", "");
        if (!today.equals(savedDay)) {
            sp.edit()
                    .putString("quota_day_key", today)
                    .putInt("remaining_sec", getDailyLimitMin() * 60)
                    .putInt("used_active_sec", 0)
                    .putInt("bonus_today_min", 0)
                    .putLong("temp_unlock_until", 0L)
                    .apply();
        }
    }

    public int getRemainingSec() {
        ensureQuotaDay();
        return Math.max(0, sp.getInt("remaining_sec", getDailyLimitMin() * 60));
    }

    public void setRemainingSec(int sec) {
        ensureQuotaDay();
        int clamped = Math.max(0, Math.min(86400, sec));
        sp.edit().putInt("remaining_sec", clamped).apply();
    }

    public int decrementRemainingSec(int deltaSec) {
        if (deltaSec <= 0) return getRemainingSec();
        ensureQuotaDay();
        int next = Math.max(0, sp.getInt("remaining_sec", 0) - deltaSec);
        sp.edit().putInt("remaining_sec", next).apply();
        return next;
    }

    public int addRemainingSec(int addSec) {
        ensureQuotaDay();
        int cur = Math.max(0, sp.getInt("remaining_sec", 0));
        int next = Math.max(0, Math.min(86400, cur + addSec));
        sp.edit().putInt("remaining_sec", next).apply();
        return next;
    }

    public int getUsedActiveSec() {
        ensureQuotaDay();
        return Math.max(0, sp.getInt("used_active_sec", 0));
    }

    public void incrementUsedActiveSec(int deltaSec) {
        if (deltaSec <= 0) return;
        ensureQuotaDay();
        int next = Math.max(0, sp.getInt("used_active_sec", 0) + deltaSec);
        sp.edit().putInt("used_active_sec", next).apply();
    }

    public int getUsedActiveMin() {
        return getUsedActiveSec() / 60;
    }

    public long getLastRequestSentMs() { return sp.getLong("last_req_sent_ms", 0L); }
    public void setLastRequestSentMs(long ts) { sp.edit().putLong("last_req_sent_ms", ts).apply(); }

    public long getUpdateBypassUntilMs() { return sp.getLong("update_bypass_until_ms", 0L); }
    public void setUpdateBypassUntilMs(long ts) { sp.edit().putLong("update_bypass_until_ms", ts).apply(); }

    public long getSettingsBypassUntilMs() { return sp.getLong("settings_bypass_until_ms", 0L); }
    public void setSettingsBypassUntilMs(long ts) { sp.edit().putLong("settings_bypass_until_ms", ts).apply(); }

    public long getCameraPermBypassUntilMs() { return sp.getLong("camera_perm_bypass_until_ms", 0L); }
    public void setCameraPermBypassUntilMs(long ts) { sp.edit().putLong("camera_perm_bypass_until_ms", ts).apply(); }

    public int getLatestVersionCode() { return sp.getInt("latest_ver_code", 0); }
    public void setLatestVersionCode(int v) { sp.edit().putInt("latest_ver_code", Math.max(0, v)).apply(); }

    public String getLatestVersionName() { return sp.getString("latest_ver_name", ""); }
    public void setLatestVersionName(String s) { sp.edit().putString("latest_ver_name", s != null ? s : "").apply(); }

    public String getLatestApkUrl() { return sp.getString("latest_apk_url", ""); }
    public void setLatestApkUrl(String s) { sp.edit().putString("latest_apk_url", s != null ? s : "").apply(); }

    public String getLatestApkSha256() { return sp.getString("latest_apk_sha256", ""); }
    public void setLatestApkSha256(String s) { sp.edit().putString("latest_apk_sha256", s != null ? s : "").apply(); }

    public String getLatestReleaseNotes() { return sp.getString("latest_rel_notes", ""); }
    public void setLatestReleaseNotes(String s) { sp.edit().putString("latest_rel_notes", s != null ? s : "").apply(); }

    public String getUpdateStatus() { return sp.getString("update_status", "up_to_date"); }
    public void setUpdateStatus(String s) { sp.edit().putString("update_status", s != null ? s : "up_to_date").apply(); }

    public long getLastAutoDownloadAttemptMs() { return sp.getLong("last_auto_dl_ms", 0L); }
    public void setLastAutoDownloadAttemptMs(long ts) { sp.edit().putLong("last_auto_dl_ms", ts).apply(); }

    private void resetDailyIfNeeded() {
        String today = todayKey();
        String savedDay = sp.getString("bonus_day_key", "");
        if (!today.equals(savedDay)) {
            sp.edit().putString("bonus_day_key", today).putInt("bonus_today_min", 0).apply();
        }
    }

    private void ensureEscapeDay() {
        String today = todayKey();
        String savedDay = sp.getString("escape_day_key", "");
        if (!today.equals(savedDay)) {
            sp.edit()
                    .putString("escape_day_key", today)
                    .putInt("escape_attempts_today", 0)
                    .putString("last_escape_attempt", "")
                    .putLong("last_escape_at", 0L)
                    .apply();
        }
    }

    public int getEscapeAttemptsToday() {
        ensureEscapeDay();
        return Math.max(0, sp.getInt("escape_attempts_today", 0));
    }

    public String getLastEscapeAttempt() {
        ensureEscapeDay();
        return sp.getString("last_escape_attempt", "");
    }

    public long getLastEscapeAtMs() {
        ensureEscapeDay();
        return Math.max(0L, sp.getLong("last_escape_at", 0L));
    }

    public synchronized void recordEscapeAttempt(String target) {
        ensureEscapeDay();
        int next = Math.max(0, sp.getInt("escape_attempts_today", 0)) + 1;
        String clean = target != null ? target.trim() : "";
        if (clean.length() > 120) clean = clean.substring(0, 120);
        sp.edit()
                .putString("escape_day_key", todayKey())
                .putInt("escape_attempts_today", next)
                .putString("last_escape_attempt", clean)
                .putLong("last_escape_at", System.currentTimeMillis())
                .apply();
    }

    public boolean isManualLocked() { return sp.getBoolean("manual_locked", false); }
    public String getLockReason() { return sp.getString("lock_reason", ""); }
    public void setManualLocked(boolean locked, String reason) {
        sp.edit()
                .putBoolean("manual_locked", locked)
                .putString("lock_reason", reason != null ? reason : "")
                .apply();
    }

    public long getTempUnlockUntilMs() { return sp.getLong("temp_unlock_until", 0L); }
    public void setTempUnlockUntilMs(long ts) { sp.edit().putLong("temp_unlock_until", ts).apply(); }

    public long getCountdownEndMs() { return sp.getLong("countdown_end_ms", 0L); }
    public void setCountdownEndMs(long ts) { sp.edit().putLong("countdown_end_ms", ts).apply(); }

    public String getLastRequestStatus() { return sp.getString("last_req_status", ""); }
    public String getLastRequestNote() { return sp.getString("last_req_note", ""); }
    public void setLastRequestState(String status, String note) {
        sp.edit()
                .putString("last_req_status", status != null ? status : "")
                .putString("last_req_note", note != null ? note : "")
                .apply();
    }

    public long getLastSyncAtMs() { return sp.getLong("last_sync_ms", 0L); }
    public void setLastSyncAtMs(long ts) { sp.edit().putLong("last_sync_ms", ts).apply(); }

    public void setPolicyJson(JSONObject obj) {
        if (obj != null) sp.edit().putString("policy_json", obj.toString()).apply();
    }

    public JSONObject getPolicyJson() {
        try {
            String raw = sp.getString("policy_json", "{}");
            return new JSONObject(raw);
        } catch (Throwable e) {
            return new JSONObject();
        }
    }

    public boolean isStrictWhitelist() {
        return getPolicyJson().optBoolean("strictWhitelist", false);
    }

    public Set<String> getAllowedPackages() {
        return extractPackageSet("allowedPackages");
    }

    public Set<String> getBlockedPackages() {
        return extractPackageSet("blockedPackages");
    }

    private Set<String> extractPackageSet(String key) {
        Set<String> set = new HashSet<>();
        JSONArray arr = getPolicyJson().optJSONArray(key);
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String p = arr.optString(i, "").trim();
                if (!p.isEmpty()) set.add(p);
            }
        }
        return set;
    }

    public boolean isEyeCareEnabled() {
        return getPolicyJson().optBoolean("eyeCareEnabled", true);
    }

    public int getEyeCareIntervalMin() {
        return Math.max(10, getPolicyJson().optInt("eyeCareIntervalMin", 20));
    }

    public String getParentPhone() {
        return getPolicyJson().optString("parentPhone", "").trim();
    }

    public String getParentPhone2() {
        return getPolicyJson().optString("parentPhone2", "").trim();
    }

    public String getParentLabel1() {
        String lbl = getPolicyJson().optString("parentPhoneLabel1", "Bố").trim();
        return lbl.isEmpty() ? "Bố" : lbl;
    }

    public String getParentLabel2() {
        String lbl = getPolicyJson().optString("parentPhoneLabel2", "Mẹ").trim();
        return lbl.isEmpty() ? "Mẹ" : lbl;
    }

    public boolean isAllowZaloCalls() {
        return getPolicyJson().optBoolean("allowZaloCalls", true);
    }

    public int getZaloFreeCallMin() {
        return Math.max(0, Math.min(60, getPolicyJson().optInt("zaloFreeCallMin", 10)));
    }

    public List<String> getZaloCallClassPatterns() {
        List<String> out = new ArrayList<>();
        JSONArray arr = getPolicyJson().optJSONArray("zaloCallClasses");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String p = arr.optString(i, "").trim().toLowerCase(Locale.US);
                if (!p.isEmpty()) out.add(p);
            }
        }
        if (out.isEmpty()) {
            out.add("zm.voip.ui.incall");
            out.add("zmincallactivity");
            out.add("groupcallactivity");
        }
        return out;
    }

    public boolean isToolEnabled(String key, boolean defaultVal) {
        if ("camera".equals(key)) return false;
        JSONObject tools = getPolicyJson().optJSONObject("kidsTools");
        if (tools == null) return defaultVal;
        return tools.optBoolean(key, defaultVal);
    }

    public int getChildGrade() {
        return Math.max(1, Math.min(9, getPolicyJson().optInt("childGrade", 3)));
    }

    public boolean isQuizEnabled() {
        return getPolicyJson().optBoolean("quizEnabled", true) && isToolEnabled("quiz", true);
    }

    public boolean isProofCameraEnabled() {
        return getPolicyJson().optBoolean("proofCameraEnabled", true) && isToolEnabled("homeworkCamera", true);
    }

    public int getQuizBonusMin() {
        return Math.max(1, Math.min(30, getPolicyJson().optInt("quizBonusMinutes", 5)));
    }

    public int getQuizDailyCapMin() {
        return Math.max(0, Math.min(120, getPolicyJson().optInt("quizDailyCapMinutes", 25)));
    }

    public int getQuizFailCooldownMin() {
        return Math.max(1, Math.min(30, getPolicyJson().optInt("quizFailCooldownMin", 5)));
    }

    public int getQuizEarnedTodayMin() {
        ensureQuotaDay();
        return Math.max(0, sp.getInt("quiz_earned_today_min", 0));
    }

    public void setQuizEarnedTodayMin(int min) {
        ensureQuotaDay();
        sp.edit().putInt("quiz_earned_today_min", Math.max(0, min)).apply();
    }

    public int getQuizStarsTotal() {
        return Math.max(0, sp.getInt("quiz_stars_total", 0));
    }

    public void setQuizStarsTotal(int stars) {
        sp.edit().putInt("quiz_stars_total", Math.max(0, stars)).apply();
    }

    public long getQuizCooldownUntilMs() {
        return Math.max(0L, sp.getLong("quiz_cooldown_until_ms", 0L));
    }

    public void setQuizCooldownUntilMs(long ts) {
        sp.edit().putLong("quiz_cooldown_until_ms", Math.max(0L, ts)).apply();
    }

    public int getPendingProofsCount() {
        return Math.max(0, sp.getInt("pending_proofs_count", 0));
    }

    public void setPendingProofsCount(int count) {
        sp.edit().putInt("pending_proofs_count", Math.max(0, count)).apply();
    }

    public boolean isCurrentlyBedtime() {
        JSONObject p = getPolicyJson();
        Calendar cal = Calendar.getInstance();
        int dow = cal.get(Calendar.DAY_OF_WEEK);
        boolean isWeekend = (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY);
        boolean enabled = isWeekend
                ? p.optBoolean("bedtimeWeekendEnabled", false)
                : p.optBoolean("bedtimeWeekdayEnabled", false);
        if (!enabled) return false;
        String start = isWeekend
                ? p.optString("bedtimeWeekendStart", "22:30")
                : p.optString("bedtimeWeekdayStart", "21:30");
        String end = isWeekend
                ? p.optString("bedtimeWeekendEnd", "07:00")
                : p.optString("bedtimeWeekdayEnd", "06:30");
        return isTimeInWindow(cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE), parseHm(start, 21 * 60 + 30), parseHm(end, 6 * 60 + 30));
    }

    private static int parseHm(String hm, int def) {
        try {
            String[] parts = hm.split(":");
            return Integer.parseInt(parts[0].trim()) * 60 + Integer.parseInt(parts[1].trim());
        } catch (Throwable e) {
            return def;
        }
    }

    private static boolean isTimeInWindow(int cur, int start, int end) {
        if (start == end) return false;
        if (start < end) return cur >= start && cur < end;
        return cur >= start || cur < end;
    }

    public void setRewardsSummary(JSONArray arr) {
        sp.edit().putString("rewards_json", arr != null ? arr.toString() : "[]").apply();
    }

    public JSONArray getOpenRewardsJson() {
        try {
            return new JSONArray(sp.getString("rewards_json", "[]"));
        } catch (Throwable ignored) {
            return new JSONArray();
        }
    }

    public List<String> getOpenRewardTitles() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString("rewards_json", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) {
                    out.add(o.optString("title", "") + " (+" + o.optInt("bonusMinutes", 15) + "p)");
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }
}
