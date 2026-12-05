package com.gathin.tabletguard;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Self-contained HTTPS + SHA-256 verified OTA updater using Android's official PackageInstaller session API,
 * targeting https://tv.tqd.me/tablet.apk.
 */
public final class AppUpdater {

    private static final ExecutorService DL_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean DOWNLOADING = new AtomicBoolean(false);

    private AppUpdater() {}

    public static int getInstalledVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return (int) pi.getLongVersionCode();
            }
            return pi.versionCode;
        } catch (Throwable e) {
            return 0;
        }
    }

    public static String getInstalledVersionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "";
        } catch (Throwable e) {
            return "";
        }
    }

    public static boolean canRequestPackageInstalls(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true;
        try {
            if (TabletDeviceAdminReceiver.isDeviceOwner(ctx)) return true;
            return ctx.getPackageManager().canRequestPackageInstalls();
        } catch (Throwable e) {
            return false;
        }
    }

    public static File getUpdatesDir(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "updates");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File getCachedApkFile(Context ctx, int versionCode) {
        return new File(getUpdatesDir(ctx), "tqd-tablet-guard-v" + versionCode + ".apk");
    }

    public static boolean hasVerifiedCachedApk(Context ctx, int versionCode, String expectedSha256) {
        if (versionCode <= 0) return false;
        File f = getCachedApkFile(ctx, versionCode);
        if (!f.exists() || f.length() < 10240L) return false;
        if (expectedSha256 == null || expectedSha256.trim().isEmpty()) return true;
        String actual = sha256File(f);
        return actual != null && actual.equalsIgnoreCase(expectedSha256.trim());
    }

    public static void clearOldCachedApks(Context ctx, int keepVersionCode) {
        try {
            File dir = getUpdatesDir(ctx);
            File[] files = dir.listFiles();
            if (files == null) return;
            String keepName = "tqd-tablet-guard-v" + keepVersionCode + ".apk";
            for (File f : files) {
                if (!f.getName().equals(keepName)) {
                    f.delete();
                }
            }
        } catch (Throwable ignored) {}
    }

    public static void clearAllCachedApks(Context ctx) {
        clearOldCachedApks(ctx, -1);
    }

    public static boolean isDownloading() {
        return DOWNLOADING.get();
    }

    public static void checkAndDownloadAsync(
            Context ctx,
            DeviceStore store,
            boolean launchInstallWhenReady,
            Runnable onStatusChanged
    ) {
        final Context appCtx = ctx.getApplicationContext();
        int latestCode = store.getLatestVersionCode();
        int installedCode = getInstalledVersionCode(appCtx);
        if (latestCode <= installedCode) {
            store.setUpdateStatus("up_to_date");
            clearAllCachedApks(appCtx);
            if (onStatusChanged != null) onStatusChanged.run();
            return;
        }

        String apkUrl = store.getLatestApkUrl();
        if (apkUrl.isEmpty()) {
            apkUrl = ApiClient.BASE_URL + "/tablet.apk?v=" + latestCode;
        }
        final String targetUrl = apkUrl;
        final String expectedSha = store.getLatestApkSha256();
        final File targetFile = getCachedApkFile(appCtx, latestCode);

        if (hasVerifiedCachedApk(appCtx, latestCode, expectedSha)) {
            if (launchInstallWhenReady) {
                commitInstallSession(appCtx, store, targetFile);
            } else if (!"installing".equals(store.getUpdateStatus())
                    && !"need_permission".equals(store.getUpdateStatus())) {
                store.setUpdateStatus(canRequestPackageInstalls(appCtx) ? "ready" : "need_permission");
            }
            if (onStatusChanged != null) onStatusChanged.run();
            return;
        }

        long now = System.currentTimeMillis();
        if (!launchInstallWhenReady && now - store.getLastAutoDownloadAttemptMs() < 300000L) {
            return;
        }
        if (!DOWNLOADING.compareAndSet(false, true)) {
            return;
        }

        store.setLastAutoDownloadAttemptMs(now);
        store.setUpdateStatus("downloading");
        if (onStatusChanged != null) onStatusChanged.run();

        DL_EXECUTOR.execute(() -> {
            try {
                boolean ok = downloadVerifiedApk(appCtx, targetUrl, latestCode, expectedSha, targetFile);
                if (ok) {
                    clearOldCachedApks(appCtx, latestCode);
                    if (launchInstallWhenReady) {
                        commitInstallSession(appCtx, store, targetFile);
                    } else {
                        store.setUpdateStatus(canRequestPackageInstalls(appCtx) ? "ready" : "need_permission");
                    }
                } else {
                    store.setUpdateStatus("error:Tải bản mới thất bại hoặc sai checksum");
                }
            } catch (Throwable e) {
                store.setUpdateStatus("error:" + e.getClass().getSimpleName());
            } finally {
                DOWNLOADING.set(false);
                if (onStatusChanged != null) onStatusChanged.run();
            }
        });
    }

    public static boolean commitInstallSession(Context ctx, DeviceStore store, File apkFile) {
        if (!canRequestPackageInstalls(ctx)) {
            store.setUpdateStatus("need_permission");
            return false;
        }
        if (apkFile == null || !apkFile.exists() || apkFile.length() < 10240L) {
            store.setUpdateStatus("available");
            return false;
        }

        PackageInstaller.Session session = null;
        try {
            store.setUpdateBypassUntilMs(System.currentTimeMillis() + 120000L);
            store.setUpdateStatus("installing");

            PackageInstaller pi = ctx.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(ctx.getPackageName());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            }

            int sessionId = pi.createSession(params);
            session = pi.openSession(sessionId);

            try (InputStream in = new FileInputStream(apkFile);
                 OutputStream out = session.openWrite("tqd_tablet_update.apk", 0, apkFile.length())) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                session.fsync(out);
            }

            Intent cbIntent = new Intent(ctx, UpdateReceiver.class);
            cbIntent.setAction(UpdateReceiver.ACTION_INSTALL_RESULT);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // PackageInstaller needs a mutable PendingIntent on API 31+ to attach EXTRA_STATUS and EXTRA_INTENT.
                flags |= PendingIntent.FLAG_MUTABLE;
            }
            PendingIntent statusPi = PendingIntent.getBroadcast(
                    ctx.getApplicationContext(), 4201, cbIntent, flags);
            session.commit(statusPi.getIntentSender());
            return true;
        } catch (Throwable e) {
            store.setUpdateBypassUntilMs(0L);
            store.setUpdateStatus("error:" + e.getMessage());
            if (session != null) {
                try { session.abandon(); } catch (Throwable ignored) {}
            }
            return false;
        }
    }

    private static boolean downloadVerifiedApk(
            Context ctx,
            String rawUrl,
            int versionCode,
            String expectedSha256,
            File destFile
    ) {
        if (rawUrl == null || !rawUrl.startsWith("https://")) return false;
        String currentUrl = rawUrl.contains("?") ? rawUrl : (rawUrl + "?v=" + versionCode);
        File partFile = new File(getUpdatesDir(ctx), "tqd-tablet-guard-v" + versionCode + ".part");
        if (partFile.exists()) partFile.delete();

        HttpURLConnection conn = null;
        try {
            for (int hop = 0; hop < 5; hop++) {
                if (!currentUrl.startsWith("https://")) return false;
                URL url = new URL(currentUrl);
                conn = (HttpURLConnection) url.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(25000);
                conn.setRequestProperty("Cache-Control", "no-cache");

                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (loc == null || loc.isEmpty()) return false;
                    currentUrl = loc;
                    continue;
                }
                if (code != 200) {
                    conn.disconnect();
                    return false;
                }

                MessageDigest md = MessageDigest.getInstance("SHA-256");
                long total = 0L;
                try (InputStream is = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(partFile)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = is.read(buf)) > 0) {
                        md.update(buf, 0, n);
                        fos.write(buf, 0, n);
                        total += n;
                    }
                    fos.getFD().sync();
                } finally {
                    conn.disconnect();
                    conn = null;
                }

                if (total < 10240L) {
                    partFile.delete();
                    return false;
                }
                if (expectedSha256 != null && !expectedSha256.trim().isEmpty()) {
                    String actualHex = toHex(md.digest());
                    if (!actualHex.equalsIgnoreCase(expectedSha256.trim())) {
                        partFile.delete();
                        return false;
                    }
                }
                if (destFile.exists()) destFile.delete();
                return partFile.renameTo(destFile);
            }
            return false;
        } catch (Throwable e) {
            if (partFile.exists()) partFile.delete();
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String sha256File(File f) {
        try (InputStream is = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
            return toHex(md.digest());
        } catch (Throwable e) {
            return null;
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b & 0xff));
        }
        return sb.toString();
    }
}
