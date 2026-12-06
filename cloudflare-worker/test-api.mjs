#!/usr/bin/env node
import assert from "node:assert/strict";
import fs from "node:fs";
import { spawn, execFileSync } from "node:child_process";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const rootDir = path.dirname(__dirname);
const versionJson = JSON.parse(fs.readFileSync(path.join(rootDir, "releases", "version.json"), "utf8"));

function resolveWranglerRunner() {
  if (process.platform === "win32") {
    const candidates = [
      path.join(__dirname, "node_modules", "wrangler", "bin", "wrangler.js"),
      path.join(process.env.APPDATA || "", "npm", "node_modules", "wrangler", "bin", "wrangler.js")
    ];
    for (const c of candidates) {
      if (c && fs.existsSync(c)) {
        return { cmd: process.execPath, prefix: [c] };
      }
    }
  }
  return { cmd: "wrangler", prefix: [] };
}

const WRANGLER = resolveWranglerRunner();

function runWranglerSync(args) {
  execFileSync(WRANGLER.cmd, [...WRANGLER.prefix, ...args], {
    cwd: __dirname,
    stdio: "inherit"
  });
}
const PORT = 18787;
const BASE = `http://127.0.0.1:${PORT}`;

async function req(p, opts = {}) {
  const headers = { "Content-Type": "application/json", Connection: "close", ...(opts.headers || {}) };
  if (opts.token) headers["Authorization"] = `Bearer ${opts.token}`;
  const res = await fetch(BASE + p, {
    method: opts.method || "GET",
    headers,
    redirect: opts.redirect || "follow",
    body: opts.body ? JSON.stringify(opts.body) : undefined
  });
  const ct = res.headers.get("content-type") || "";
  const body = ct.includes("json") ? await res.json() : await res.text();
  return { status: res.status, headers: res.headers, body };
}

async function waitForServer() {
  for (let i = 0; i < 40; i++) {
    try {
      const r = await fetch(BASE + "/manifest.json");
      if (r.status === 200) return;
    } catch (_) {}
    await new Promise(r => setTimeout(r, 350));
  }
  throw new Error("wrangler dev did not become ready in time");
}

async function runTests() {
  console.log("==> Resetting local D1 state...");
  runWranglerSync(["d1", "execute", "tqd_parental_db", "--local", "--file=schema.sql"]);
  runWranglerSync([
    "d1", "execute", "tqd_parental_db", "--local",
    "--command=DELETE FROM users; DELETE FROM sessions; DELETE FROM devices; DELETE FROM license_keys; DELETE FROM access_requests; DELETE FROM device_commands; DELETE FROM usage_daily; DELETE FROM rewards; DELETE FROM proof_submissions; DELETE FROM proof_blobs; DELETE FROM quiz_attempts;"
  ]);

  console.log(`==> Starting local wrangler dev on :${PORT}...`);
  const child = spawn(WRANGLER.cmd, [...WRANGLER.prefix, "dev", "--local", "--port", String(PORT)], {
    cwd: __dirname,
    stdio: ["ignore", "pipe", "pipe"]
  });

  let logs = "";
  child.stdout.on("data", d => { logs += d.toString(); });
  child.stderr.on("data", d => { logs += d.toString(); });

  try {
    await waitForServer();

    // 1. Static & PWA routes
    const home = await req("/");
    assert.equal(home.status, 200);
    assert.ok(home.body.includes("Dùng thử miễn phí 7 ngày"));
    assert.ok(home.body.includes("Yêu Cầu Xin Thêm Giờ Chờ Duyệt"));
    assert.ok(home.body.includes("Con Đang Xem / Chơi Gì Lúc Này"));
    assert.ok(home.body.includes("reqInboxModal"));

    const mf = await req("/manifest.json");
    assert.equal(mf.status, 200);
    assert.equal(mf.body.short_name, "TQD KidGuard");

    const svg = await req("/icon.svg");
    assert.equal(svg.status, 200);
    assert.ok(svg.body.includes("<svg"));

    const guide = await req("/huongdan.html");
    assert.equal(guide.status, 200);

    const apkRedir = await req("/phone.apk", { redirect: "manual" });
    assert.equal(apkRedir.status, 302);
    assert.ok(apkRedir.headers.get("location").includes("tqd-kids-phone.apk"));
    console.log("[PASS] 1. Static, PWA & APK redirect routes");

    // 2. Register Admin + Trial Parent
    const regAdmin = await req("/api/auth/register", {
      method: "POST",
      body: { username: "dungtq", password: "AdminPass123", displayName: "Ba Dũng", defaultPin: "1601" }
    });
    assert.equal(regAdmin.status, 200);
    assert.equal(regAdmin.body.user.role, "admin");
    assert.equal(regAdmin.body.subscription.status, "admin");
    const adminToken = regAdmin.body.token;

    const regParent = await req("/api/auth/register", {
      method: "POST",
      body: { username: "parent1", password: "pass1234", displayName: "Mẹ Lan", defaultPin: "2468" }
    });
    assert.equal(regParent.status, 200);
    assert.equal(regParent.body.user.role, "user");
    assert.equal(regParent.body.subscription.status, "trial");
    assert.equal(regParent.body.subscription.active, true);
    assert.equal(regParent.body.subscription.daysLeft, 7);
    const parentToken = regParent.body.token;
    console.log("[PASS] 2. Register Admin + 7-day Trial Parent");

    // 3. Login + Wrong password + Change password
    const badLogin = await req("/api/auth/login", {
      method: "POST",
      body: { username: "parent1", password: "wrong" }
    });
    assert.equal(badLogin.status, 401);

    const okLogin = await req("/api/auth/login", {
      method: "POST",
      body: { username: "parent1", password: "pass1234" }
    });
    assert.equal(okLogin.status, 200);
    assert.ok(okLogin.body.token);

    const chgPass = await req("/api/auth/change-password", {
      method: "POST",
      token: parentToken,
      body: { currentPassword: "pass1234", newPassword: "newpass567" }
    });
    assert.equal(chgPass.status, 200);

    const loginNew = await req("/api/auth/login", {
      method: "POST",
      body: { username: "parent1", password: "newpass567" }
    });
    assert.equal(loginNew.status, 200);
    console.log("[PASS] 3. PBKDF2 Login & Change Password");

    // 4. Admin Key Generation & Non-Admin Guard
    const forbiddenKey = await req("/api/admin/keys/generate", {
      method: "POST",
      token: parentToken,
      body: { planType: "365d", count: 1 }
    });
    assert.equal(forbiddenKey.status, 403);

    const genKey = await req("/api/admin/keys/generate", {
      method: "POST",
      token: adminToken,
      body: { planType: "365d", count: 2, note: "Test customer" }
    });
    assert.equal(genKey.status, 200);
    assert.equal(genKey.body.keys.length, 2);
    const licKey = genKey.body.keys[0].licenseKey;
    const licKey2 = genKey.body.keys[1].licenseKey;
    assert.match(licKey, /^TQD-[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}$/);
    console.log("[PASS] 4. Admin Key Generation & Role Guard");

    // 5. License Activation & Double-Use Guard
    const actRes = await req("/api/license/activate", {
      method: "POST",
      token: parentToken,
      body: { licenseKey: licKey }
    });
    assert.equal(actRes.status, 200);
    assert.equal(actRes.body.subscription.status, "active");
    assert.ok(actRes.body.subscription.daysLeft >= 365);

    const regParent2 = await req("/api/auth/register", {
      method: "POST",
      body: { username: "parent2", password: "pass1234", displayName: "Bố Minh", defaultPin: "1122" }
    });
    assert.equal(regParent2.status, 200);
    const parent2Token = regParent2.body.token;

    const reuseRes = await req("/api/license/activate", {
      method: "POST",
      token: parent2Token,
      body: { licenseKey: licKey }
    });
    assert.equal(reuseRes.status, 409);
    console.log("[PASS] 5. License Key Activation & Double-Redemption Guard");

    // 6. Device Register, Pair & Policy
    const devReg = await req("/api/device/register-code", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceType: "phone", appFlavor: "phone-kids", model: "Huawei CLT-L29" }
    });
    assert.equal(devReg.status, 200);
    assert.equal(devReg.body.pairingCode.length, 6);
    assert.ok(devReg.body.deviceToken);
    const devToken = devReg.body.deviceToken;
    const pairCode = devReg.body.pairingCode;

    const pairRes = await req("/api/devices/pair", {
      method: "POST",
      token: parentToken,
      body: { pairingCode: pairCode, deviceName: "Máy của Bống", deviceType: "phone" }
    });
    assert.equal(pairRes.status, 200);
    assert.equal(pairRes.body.pairedDevice.deviceId, "phone_test01");

    const polRes = await req("/api/devices/policy", {
      method: "POST",
      token: parentToken,
      body: {
        deviceId: "phone_test01",
        dailyLimitMin: 90,
        policy: {
          strictWhitelist: true,
          allowedPackages: ["com.duolingo"],
          bedtimeWeekdayEnabled: true,
          parentPhone: "0912345678",
          parentPhone2: "0987654321",
          allowZaloCalls: true,
          zaloFreeCallMin: 15,
          kidsTools: { camera: true }
        }
      }
    });
    assert.equal(polRes.status, 200);
    console.log("[PASS] 6. Phone Registration, Pairing & Policy Update");

    // 7. Device Sync + Usage Tracking + Pending Command Delivery
    const sync1 = await req("/api/device/sync", {
      method: "POST",
      body: {
        deviceId: "phone_test01",
        deviceToken: devToken,
        batteryLevel: 84,
        isLocked: false,
        currentApp: "com.duolingo",
        currentAppLabel: "Duolingo",
        usedTodayMin: 35,
        dayKey: "2026-12-04",
        kioskHealth: {
          kioskTier: 2,
          isDeviceOwner: false,
          isDeviceAdmin: true,
          hasAccessibility: true,
          isDefaultHome: true,
          hasUsageAccess: true,
          hasOverlay: true,
          hasNotificationAccess: true
        },
        apps: [
          { pkg: "com.duolingo", label: "Duolingo", minutes: 20 },
          { pkg: "com.roblox.client.vnggames", label: "Roblox", minutes: 15 }
        ],
        installedApps: [
          { pkg: "com.duolingo", label: "Duolingo" },
          { pkg: "com.roblox.client.vnggames", label: "Roblox" }
        ]
      }
    });
    assert.equal(sync1.status, 200);
    assert.equal(sync1.body.paired, true);
    assert.equal(sync1.body.subscriptionActive, true);
    assert.equal(sync1.body.dailyLimitMin, 90);
    assert.equal(sync1.body.policy.strictWhitelist, true);
    assert.equal(sync1.body.policy.parentPhone, "0912345678");
    assert.equal(sync1.body.policy.parentPhone2, "0987654321");
    assert.equal(sync1.body.policy.allowZaloCalls, true);
    assert.equal(sync1.body.policy.zaloFreeCallMin, 15);
    assert.ok(Array.isArray(sync1.body.policy.zaloCallClasses));
    assert.equal(sync1.body.policy.kidsTools.camera, false);
    assert.ok(sync1.body.commands.some(c => c.commandType === "update_policy"));

    const mePhoneHealth = await req("/api/me", { token: parentToken });
    const phoneDevHealth = mePhoneHealth.body.devices.find(d => d.deviceId === "phone_test01");
    assert.equal(phoneDevHealth.runtime.kioskHealth.hasNotificationAccess, true);

    const usageRes = await req("/api/devices/usage?deviceId=phone_test01&day=2026-12-04", { token: parentToken });
    assert.equal(usageRes.status, 200);
    assert.equal(usageRes.body.apps.length, 2);
    assert.equal(usageRes.body.apps[0].minutes, 20);
    console.log("[PASS] 7. Device Sync, UsageStats Storage & Command Delivery");

    // 8. Child Access Request Anti-Spam (50 taps -> 1 row) -> Parent Approval -> Delivered Once
    let reqId = 0;
    for (let i = 1; i <= 50; i++) {
      const childReq = await req("/api/device/request-access", {
        method: "POST",
        body: {
          deviceId: "phone_test01",
          deviceToken: devToken,
          requestType: "more_time",
          requestedMinutes: 15,
          reason: "Con làm nốt bài Duolingo ạ #" + i
        }
      });
      assert.equal(childReq.status, 200);
      if (i === 1) {
        assert.equal(childReq.body.deduplicated, false);
        reqId = childReq.body.requestId;
      } else {
        assert.equal(childReq.body.deduplicated, true);
        assert.equal(childReq.body.requestId, reqId);
      }
    }

    const listReq = await req("/api/requests", { token: parentToken });
    assert.equal(listReq.status, 200);
    const pendingList8 = listReq.body.requests.filter(r => r.status === "pending");
    assert.equal(pendingList8.length, 1);
    assert.equal(pendingList8[0].attemptCount, 50);
    assert.equal(pendingList8[0].requestedMinutes, 15);
    assert.ok(pendingList8[0].expiresAt > Date.now());
    assert.ok("childName" in pendingList8[0]);

    const resolveRes = await req("/api/requests/resolve", {
      method: "POST",
      token: parentToken,
      body: { requestId: reqId, action: "approve", grantedMinutes: 15, parentNote: "Học ngoan nhé!" }
    });
    assert.equal(resolveRes.status, 200);
    assert.equal(resolveRes.body.grantedMinutes, 15);

    // Re-resolving the same request must return 409 (prevent double grant)
    const dupResolve = await req("/api/requests/resolve", {
      method: "POST",
      token: parentToken,
      body: { requestId: reqId, action: "approve", grantedMinutes: 15 }
    });
    assert.equal(dupResolve.status, 409);

    // Omitting grantedMinutes should default to reqRow.requested_minutes (25), never 60 or hardcoded 15
    const childReq2 = await req("/api/device/request-access", {
      method: "POST",
      body: {
        deviceId: "phone_test01",
        deviceToken: devToken,
        requestType: "more_time",
        requestedMinutes: 25,
        reason: "Con xin 25 phút ôn toán"
      }
    });
    assert.equal(childReq2.status, 200);
    const resolveDefault = await req("/api/requests/resolve", {
      method: "POST",
      token: parentToken,
      body: { requestId: childReq2.body.requestId, action: "approve" }
    });
    assert.equal(resolveDefault.status, 200);
    assert.equal(resolveDefault.body.grantedMinutes, 25);

    const sync2 = await req("/api/device/sync", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken, batteryLevel: 83 }
    });
    assert.equal(sync2.status, 200);
    const grantCmds = sync2.body.commands.filter(c => c.commandType === "grant_time");
    assert.equal(grantCmds.length, 2);
    assert.equal(grantCmds[0].payload.minutes, 15);
    assert.equal(grantCmds[1].payload.minutes, 25);
    assert.equal(sync2.body.latestRequest.status, "approved");

    // Confirm delivered commands aren't re-delivered
    const sync3 = await req("/api/device/sync", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken }
    });
    assert.equal(sync3.body.commands.length, 0);
    console.log("[PASS] 8. Child Access Request -> Parent Approval -> Delivered Once");

    // 9. Rewards Flow
    const rwCreate = await req("/api/rewards", {
      method: "POST",
      token: parentToken,
      body: { deviceId: "phone_test01", title: "Đọc sách 15 phút", bonusMinutes: 20 }
    });
    assert.equal(rwCreate.status, 200);

    const rwDone = await req("/api/rewards/complete", {
      method: "POST",
      token: parentToken,
      body: { rewardId: rwCreate.body.id }
    });
    assert.equal(rwDone.status, 200);

    const sync4 = await req("/api/device/sync", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken }
    });
    assert.ok(sync4.body.commands.some(c => c.commandType === "reward_time" && c.payload.minutes === 20));
    console.log("[PASS] 9. Rewards Creation & Bonus Time Delivery");

    // 10. Expired Trial Enforcement + Recovery via Key
    const expReg = await req("/api/auth/register", {
      method: "POST",
      body: { username: "expireduser", password: "pass1234", displayName: "Hết Hạn" }
    });
    assert.equal(expReg.status, 200);
    const expToken = expReg.body.token;
    runWranglerSync([
      "d1", "execute", "tqd_parental_db", "--local",
      "--command=UPDATE users SET trial_ends_at = 1000 WHERE username = 'expireduser';"
    ]);

    const expMe = await req("/api/me", { token: expToken });
    assert.equal(expMe.body.subscription.status, "expired");
    assert.equal(expMe.body.subscription.active, false);

    const expPair = await req("/api/devices/pair", {
      method: "POST",
      token: expToken,
      body: { pairingCode: pairCode }
    });
    assert.equal(expPair.status, 402);

    const recoverAct = await req("/api/license/activate", {
      method: "POST",
      token: expToken,
      body: { licenseKey: licKey2 }
    });
    assert.equal(recoverAct.status, 200);
    assert.equal(recoverAct.body.subscription.active, true);
    console.log("[PASS] 10. Expired Trial Enforcement (402) & License Recovery");

    // 11. Parent, Child & Admin Profile Management
    const profRes = await req("/api/profile/update", {
      method: "POST",
      token: parentToken,
      body: { displayName: "Mẹ Lan", avatar: "👩", phone: "0912345678", email: "melan@tqd.me" }
    });
    assert.equal(profRes.status, 200);
    assert.equal(profRes.body.user.displayName, "Mẹ Lan");
    assert.equal(profRes.body.user.avatar, "👩");
    assert.equal(profRes.body.user.phone, "0912345678");

    // Verify sanitizeAvatar strips unsafe strings and accepts compact data:image PNG/JPEG
    const badAv = await req("/api/profile/update", {
      method: "POST",
      token: parentToken,
      body: { avatar: "javascript:alert(1)" }
    });
    assert.equal(badAv.status, 200);
    assert.equal(badAv.body.user.avatar, "");

    const pngAv = await req("/api/profile/update", {
      method: "POST",
      token: parentToken,
      body: { avatar: "data:image/png;base64,iVBORw0KGgo=" }
    });
    assert.equal(pngAv.status, 200);
    assert.equal(pngAv.body.user.avatar, "data:image/png;base64,iVBORw0KGgo=");

    await req("/api/profile/update", {
      method: "POST",
      token: parentToken,
      body: { avatar: "👩" }
    });

    const childUpd = await req("/api/devices/update", {
      method: "POST",
      token: parentToken,
      body: { deviceId: "phone_test01", deviceName: "Máy của Bống", childName: "Bé Bống", childAvatar: "👧" }
    });
    assert.equal(childUpd.status, 200);
    const updatedPhone = childUpd.body.devices.find(d => d.deviceId === "phone_test01");
    assert.ok(updatedPhone);
    assert.equal(updatedPhone.childName, "Bé Bống");
    assert.equal(updatedPhone.childAvatar, "👧");

    const syncProf = await req("/api/device/sync", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken }
    });
    assert.equal(syncProf.status, 200);
    assert.equal(syncProf.body.ownerName, "Mẹ Lan");
    assert.equal(syncProf.body.ownerAvatar, "👩");
    assert.equal(syncProf.body.childName, "Bé Bống");
    assert.equal(syncProf.body.childAvatar, "👧");

    // Non-admin must get 403 on /api/admin/users/update
    const nonAdmRes = await req("/api/admin/users/update", {
      method: "POST",
      token: parentToken,
      body: { userId: 1, displayName: "Hack" }
    });
    assert.equal(nonAdmRes.status, 403);

    const admUsers = await req("/api/admin/users", { token: adminToken });
    assert.equal(admUsers.status, 200);
    const parentRow = admUsers.body.users.find(u => u.displayName === "Mẹ Lan");
    assert.ok(parentRow);
    assert.equal(parentRow.avatar, "👩");

    const admUpd = await req("/api/admin/users/update", {
      method: "POST",
      token: adminToken,
      body: {
        userId: parentRow.id,
        displayName: "Bố Tùng Admin Sửa",
        avatar: "👨",
        phone: "0988777666",
        email: "botung@tqd.me"
      }
    });
    assert.equal(admUpd.status, 200);
    assert.equal(admUpd.body.user.displayName, "Bố Tùng Admin Sửa");
    assert.equal(admUpd.body.user.avatar, "👨");

    const meAfterAdm = await req("/api/me", { token: parentToken });
    assert.equal(meAfterAdm.body.user.displayName, "Bố Tùng Admin Sửa");
    assert.equal(meAfterAdm.body.user.avatar, "👨");
    console.log("[PASS] 11. Parent, Child & Admin Profile Management");

    // 12. Pending Requests 15-min Auto-Expiry & Bulk Clear
    const expReqRes = await req("/api/device/request-access", {
      method: "POST",
      body: {
        deviceId: "phone_test01",
        deviceToken: devToken,
        requestType: "more_time",
        requestedMinutes: 15,
        reason: "Yêu cầu cũ quá 15 phút"
      }
    });
    assert.equal(expReqRes.status, 200);
    const expiredId = expReqRes.body.requestId;
    const oldCreatedAt = Date.now() - 16 * 60 * 1000;
    runWranglerSync([
      "d1", "execute", "tqd_parental_db", "--local",
      `--command=UPDATE access_requests SET created_at = ${oldCreatedAt} WHERE id = ${expiredId};`
    ]);

    const listAfterTtl = await req("/api/requests", { token: parentToken });
    assert.equal(listAfterTtl.status, 200);
    assert.equal(listAfterTtl.body.requests.filter(r => r.status === "pending").length, 0);

    const resolveExpired = await req("/api/requests/resolve", {
      method: "POST",
      token: parentToken,
      body: { requestId: expiredId, action: "approve", grantedMinutes: 15 }
    });
    assert.equal(resolveExpired.status, 404);

    const clearReqRes = await req("/api/device/request-access", {
      method: "POST",
      body: {
        deviceId: "phone_test01",
        deviceToken: devToken,
        requestType: "more_time",
        requestedMinutes: 15,
        reason: "Xin để dọn hàng loạt"
      }
    });
    assert.equal(clearReqRes.status, 200);
    const clearAllRes = await req("/api/requests/clear-pending", {
      method: "POST",
      token: parentToken,
      body: {}
    });
    assert.equal(clearAllRes.status, 200);
    assert.equal(clearAllRes.body.clearedCount, 1);

    const listAfterClear = await req("/api/requests", { token: parentToken });
    assert.equal(listAfterClear.body.requests.filter(r => r.status === "pending").length, 0);
    console.log("[PASS] 12. 15-Minute Auto-Expiry Purge & Bulk Clear Pending");

    // 13. Exact Remaining Time Control, Race-Condition Guard, Set vs Add Mode & Live Activity Timeline
    // Flush previous pending commands on phone_test01 first
    await req("/api/device/sync", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken }
    });

    const set15Res = await req("/api/devices/command", {
      method: "POST",
      token: parentToken,
      body: { deviceId: "phone_test01", commandType: "set_remaining_time", payload: { minutes: 15 } }
    });
    assert.equal(set15Res.status, 200);
    assert.equal(set15Res.body.remainingSec, 900);
    assert.equal(set15Res.body.isLocked, false);

    // Simulate in-flight Android sync carrying stale 4500s BEFORE consuming set_remaining_time
    const raceSync = await req("/api/device/sync", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken, remainingSec: 4500 }
    });
    assert.equal(raceSync.status, 200);
    const setCmd = raceSync.body.commands.find(c => c.commandType === "set_remaining_time");
    assert.ok(setCmd);
    assert.equal(setCmd.payload.minutes, 15);

    const meRace = await req("/api/me", { token: parentToken });
    const devRace = meRace.body.devices.find(d => d.deviceId === "phone_test01");
    assert.equal(devRace.runtime.remainingSec, 900);

    // Next sync reports live YouTube activity + timeline + applied remainingSec
    const nowTs = Date.now();
    const liveSync = await req("/api/device/sync", {
      method: "POST",
      body: {
        deviceId: "phone_test01",
        deviceToken: devToken,
        remainingSec: 840,
        usedActiveMin: 1,
        screenOn: true,
        currentApp: "com.google.android.youtube",
        currentAppLabel: "YouTube",
        currentAppCategory: "video",
        currentAppSessionSec: 420,
        recentActivity: [
          { pkg: "com.google.android.youtube", label: "YouTube", category: "video", startedAt: nowTs - 420000, durationSec: 420 },
          { pkg: "com.dts.freefireth", label: "Free Fire", category: "game", startedAt: nowTs - 1200000, durationSec: 600 }
        ]
      }
    });
    assert.equal(liveSync.status, 200);

    const meLive = await req("/api/me", { token: parentToken });
    const devLive = meLive.body.devices.find(d => d.deviceId === "phone_test01");
    assert.equal(devLive.runtime.remainingSec, 840);
    assert.equal(devLive.runtime.screenOn, true);
    assert.equal(devLive.runtime.currentAppLabel, "YouTube");
    assert.equal(devLive.runtime.currentAppCategory, "video");
    assert.equal(devLive.runtime.recentActivity.length, 2);

    // Setting 0 minutes immediately locks device server-side
    const set0Res = await req("/api/devices/command", {
      method: "POST",
      token: parentToken,
      body: { deviceId: "phone_test01", commandType: "set_remaining_time", payload: { minutes: 0 } }
    });
    assert.equal(set0Res.status, 200);
    assert.equal(set0Res.body.remainingSec, 0);
    assert.equal(set0Res.body.isLocked, true);

    // Even if remaining was 60m (3600s), approving a +15m request with mode:"set" sets exact 900s (never 75m!)
    await req("/api/devices/command", {
      method: "POST",
      token: parentToken,
      body: { deviceId: "phone_test01", commandType: "set_remaining_time", payload: { minutes: 60 } }
    });
    const setModeReq = await req("/api/device/request-access", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken, requestType: "more_time", requestedMinutes: 15, reason: "Xin +15p" }
    });
    const resolveSetMode = await req("/api/requests/resolve", {
      method: "POST",
      token: parentToken,
      body: { requestId: setModeReq.body.requestId, action: "approve", grantedMinutes: 15, mode: "set" }
    });
    assert.equal(resolveSetMode.status, 200);
    assert.equal(resolveSetMode.body.mode, "set");
    assert.equal(resolveSetMode.body.remainingSec, 900);
    console.log("[PASS] 13. Exact Remaining Time, Race-Condition Guard, Set Mode & Live Activity");

    // 14. OTA Auto-Update Release Metadata, Checksum & Remote Trigger
    const latestRes = await req("/api/app/latest");
    assert.equal(latestRes.status, 200);
    assert.equal(latestRes.body.release.versionCode, versionJson.phone.versionCode);
    assert.equal(latestRes.body.release.versionName, versionJson.phone.versionName);
    assert.match(latestRes.body.release.sha256, /^[a-f0-9]{64}$/i);
    assert.ok(latestRes.body.release.sizeBytes > 10000);
    assert.ok(latestRes.body.release.apkUrl.includes("/phone.apk"));

    // Flush any queued command then report older app version (3.4 / #5)
    await req("/api/device/sync", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken }
    });
    const syncVer = await req("/api/device/sync", {
      method: "POST",
      body: {
        deviceId: "phone_test01",
        deviceToken: devToken,
        appVersionCode: 5,
        appVersionName: "3.4",
        canInstallUpdates: true,
        updateStatus: "available"
      }
    });
    assert.equal(syncVer.status, 200);
    assert.equal(syncVer.body.latestRelease.versionName, latestRes.body.release.versionName);
    assert.equal(syncVer.body.latestRelease.sha256, latestRes.body.release.sha256);

    const meVer = await req("/api/me", { token: parentToken });
    assert.equal(meVer.status, 200);
    assert.equal(meVer.body.latestRelease.versionName, latestRes.body.release.versionName);
    const devVer = meVer.body.devices.find(d => d.deviceId === "phone_test01");
    assert.equal(devVer.runtime.appVersionCode, 5);
    assert.equal(devVer.runtime.appVersionName, "3.4");
    assert.equal(devVer.runtime.canInstallUpdates, true);

    const trigUpd = await req("/api/devices/command", {
      method: "POST",
      token: parentToken,
      body: { deviceId: "phone_test01", commandType: "update_app", payload: {} }
    });
    assert.equal(trigUpd.status, 200);

    const syncUpdCmd = await req("/api/device/sync", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken }
    });
    const updCmd = syncUpdCmd.body.commands.find(c => c.commandType === "update_app");
    assert.ok(updCmd);
    assert.equal(updCmd.payload.versionCode, latestRes.body.release.versionCode);
    assert.equal(updCmd.payload.sha256, latestRes.body.release.sha256);
    assert.equal(updCmd.payload.forcePrompt, true);
    console.log("[PASS] 14. OTA Auto-Update Release Metadata, Checksum & Remote Trigger");

    // 15. Dual Phone+Tablet OTA, Tablet Sync & Kiosk Shield Health Persistence
    assert.ok(home.body.includes("kioskShieldCard"));
    assert.ok(home.body.includes("kioskOemModal"));
    assert.ok(home.body.includes("dlTabletVerTag"));

    const tabApkRedir = await req("/tablet.apk", { redirect: "manual" });
    assert.equal(tabApkRedir.status, 302);
    assert.ok(tabApkRedir.headers.get("location").includes("tqd-tablet-guard.apk"));
    assert.equal(tabApkRedir.headers.get("cache-control"), "no-store");

    assert.ok(latestRes.body.phone);
    assert.ok(latestRes.body.tablet);
    assert.equal(latestRes.body.phone.sha256, versionJson.phone.sha256);
    assert.equal(latestRes.body.tablet.versionCode, versionJson.tablet.versionCode);
    assert.equal(latestRes.body.tablet.versionName, versionJson.tablet.versionName);
    assert.equal(latestRes.body.tablet.sha256, versionJson.tablet.sha256);
    assert.match(latestRes.body.tablet.sha256, /^[a-f0-9]{64}$/i);
    assert.ok(latestRes.body.tablet.sizeBytes > 10000);
    assert.ok(latestRes.body.tablet.apkUrl.includes("/tablet.apk"));

    assert.ok(meVer.body.latestReleases);
    assert.equal(meVer.body.latestReleases.phone.sha256, latestRes.body.phone.sha256);
    assert.equal(meVer.body.latestReleases.tablet.sha256, latestRes.body.tablet.sha256);

    const tabReg = await req("/api/device/register-code", {
      method: "POST",
      body: { deviceId: "tablet_test01", deviceType: "tablet", appFlavor: "guard", model: "SM-T505" }
    });
    assert.equal(tabReg.status, 200);
    const tabToken = tabReg.body.deviceToken;

    const tabPair = await req("/api/devices/pair", {
      method: "POST",
      token: parentToken,
      body: { pairingCode: tabReg.body.pairingCode, deviceName: "Tablet của Bống", deviceType: "tablet" }
    });
    assert.equal(tabPair.status, 200);
    assert.equal(tabPair.body.pairedDevice.deviceType, "tablet");

    const escapeTs = Date.now();
    const tabSync = await req("/api/device/sync", {
      method: "POST",
      body: {
        deviceId: "tablet_test01",
        deviceToken: tabToken,
        appVersionCode: 1,
        appVersionName: "1.0",
        canInstallUpdates: true,
        kioskHealth: {
          kioskTier: 2,
          isDeviceOwner: false,
          isDeviceAdmin: true,
          hasAccessibility: true,
          isDefaultHome: true,
          hasUsageAccess: true,
          hasOverlay: true,
          canInstallUpdates: true,
          escapeAttemptsToday: 4,
          lastEscapeAttempt: "com.android.settings",
          lastEscapeAt: escapeTs
        }
      }
    });
    assert.equal(tabSync.status, 200);
    assert.equal(tabSync.body.latestRelease.versionCode, latestRes.body.tablet.versionCode);
    assert.equal(tabSync.body.latestRelease.sha256, latestRes.body.tablet.sha256);
    assert.ok(tabSync.body.latestRelease.apkUrl.includes("/tablet.apk"));

    // Subsequent partial sync preserves kioskHealth cleanly
    const tabSyncPartial = await req("/api/device/sync", {
      method: "POST",
      body: { deviceId: "tablet_test01", deviceToken: tabToken, batteryLevel: 92 }
    });
    assert.equal(tabSyncPartial.status, 200);

    const meTab = await req("/api/me", { token: parentToken });
    const tabDev = meTab.body.devices.find(d => d.deviceId === "tablet_test01");
    assert.ok(tabDev);
    assert.equal(tabDev.batteryLevel, 92);
    assert.ok(tabDev.runtime.kioskHealth);
    assert.equal(tabDev.runtime.kioskHealth.kioskTier, 2);
    assert.equal(tabDev.runtime.kioskHealth.isDeviceOwner, false);
    assert.equal(tabDev.runtime.kioskHealth.isDeviceAdmin, true);
    assert.equal(tabDev.runtime.kioskHealth.hasAccessibility, true);
    assert.equal(tabDev.runtime.kioskHealth.isDefaultHome, true);
    assert.equal(tabDev.runtime.kioskHealth.hasUsageAccess, true);
    assert.equal(tabDev.runtime.kioskHealth.hasOverlay, true);
    assert.equal(tabDev.runtime.kioskHealth.canInstallUpdates, true);
    assert.equal(tabDev.runtime.kioskHealth.escapeAttemptsToday, 4);
    assert.equal(tabDev.runtime.kioskHealth.lastEscapeAttempt, "com.android.settings");
    assert.equal(tabDev.runtime.kioskHealth.lastEscapeAt, escapeTs);

    const tabUpd = await req("/api/devices/command", {
      method: "POST",
      token: parentToken,
      body: { deviceId: "tablet_test01", commandType: "update_app", payload: {} }
    });
    assert.equal(tabUpd.status, 200);
    assert.equal(tabUpd.body.latestRelease.sha256, latestRes.body.tablet.sha256);
    assert.ok(tabUpd.body.latestRelease.apkUrl.includes("/tablet.apk"));

    const tabSyncCmd = await req("/api/device/sync", {
      method: "POST",
      body: { deviceId: "tablet_test01", deviceToken: tabToken }
    });
    const tabUpdCmd = tabSyncCmd.body.commands.find(c => c.commandType === "update_app");
    assert.ok(tabUpdCmd);
    assert.equal(tabUpdCmd.payload.versionCode, latestRes.body.tablet.versionCode);
    assert.equal(tabUpdCmd.payload.versionName, latestRes.body.tablet.versionName);
    assert.equal(tabUpdCmd.payload.sha256, latestRes.body.tablet.sha256);
    assert.ok(tabUpdCmd.payload.apkUrl.includes("/tablet.apk"));
    assert.equal(tabUpdCmd.payload.forcePrompt, true);
    console.log("[PASS] 15. Dual Phone+Tablet OTA, Tablet Sync & Kiosk Shield Health");

    // 16. Homework Photo Proof Submission, Auth Isolation, Rate Limit, Resolve & Telegram Webhook
    const sampleJpegB64 = "/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////////////////////////////////wgALCAABAAEBAREA/8QAFBABAAAAAAAAAAAAAAAAAAAAAP/aAAgBAQABPxA=";

    // Oversize (>150KB) must reject 413
    const bigRes = await req("/api/device/submit-proof", {
      method: "POST",
      body: {
        deviceId: "phone_test01",
        deviceToken: devToken,
        title: "Quá nặng",
        photoBase64: "A".repeat(210000)
      }
    });
    assert.equal(bigRes.status, 413);

    // Create linked open reward first
    const rwHw = await req("/api/rewards", {
      method: "POST",
      token: parentToken,
      body: { deviceId: "phone_test01", title: "Làm 2 bài Toán lớp 3", bonusMinutes: 15 }
    });
    assert.equal(rwHw.status, 200);
    const rwHwId = rwHw.body.id;

    const proof1 = await req("/api/device/submit-proof", {
      method: "POST",
      body: {
        deviceId: "phone_test01",
        deviceToken: devToken,
        rewardId: rwHwId,
        title: "Làm 2 bài Toán lớp 3",
        note: "Con làm xong rồi ạ",
        photoBase64: sampleJpegB64
      }
    });
    assert.equal(proof1.status, 200);
    const proofId1 = proof1.body.proofId;
    assert.ok(proofId1 > 0);

    // Unauthenticated image fetch must be 401
    const unauthImg = await fetch(`${BASE}/api/proofs/${proofId1}/image`);
    assert.equal(unauthImg.status, 401);

    // Other parent (parent2) cannot view parent1's proof image -> 404
    const crossImg = await fetch(`${BASE}/api/proofs/${proofId1}/image?token=${encodeURIComponent(parent2Token)}`);
    assert.equal(crossImg.status, 404);

    // Authenticated parent1 fetch returns 200 image/jpeg
    const authImg = await fetch(`${BASE}/api/proofs/${proofId1}/image`, {
      headers: { Authorization: `Bearer ${parentToken}` }
    });
    assert.equal(authImg.status, 200);
    assert.ok((authImg.headers.get("content-type") || "").includes("image/jpeg"));

    // Listing proofs must NOT expose photo_base64
    const listProofs = await req("/api/proofs", { token: parentToken });
    assert.equal(listProofs.status, 200);
    assert.equal(listProofs.body.proofs.length, 1);
    assert.equal(listProofs.body.proofs[0].hasImage, true);
    assert.equal("photoBase64" in listProofs.body.proofs[0], false);

    // Approve proof -> marks reward completed & returns 409 on duplicate resolve
    const resProof = await req("/api/proofs/resolve", {
      method: "POST",
      token: parentToken,
      body: { proofId: proofId1, action: "approve", grantedMinutes: 15, parentNote: "Giỏi lắm!" }
    });
    assert.equal(resProof.status, 200);
    assert.equal(resProof.body.status, "approved");

    const dupProofRes = await req("/api/proofs/resolve", {
      method: "POST",
      token: parentToken,
      body: { proofId: proofId1, action: "approve", grantedMinutes: 15 }
    });
    assert.equal(dupProofRes.status, 409);

    const rwAfterProof = await req("/api/rewards?deviceId=phone_test01", { token: parentToken });
    const doneRw = rwAfterProof.body.rewards.find(r => r.id === rwHwId);
    assert.equal(doneRw.status, "completed");

    // Configure Telegram token for webhook verification & test callback_query approve + rate limit (3 max in 10 min)
    await req("/api/settings/telegram", {
      method: "POST",
      token: parentToken,
      body: { botToken: "123456:TEST_BOT_TOKEN", chatId: "999888777", test: false }
    });
    const proof2 = await req("/api/device/submit-proof", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken, title: "Dọn bàn học", photoBase64: sampleJpegB64 }
    });
    assert.equal(proof2.status, 200);
    const proof3 = await req("/api/device/submit-proof", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken, title: "Đọc sách", photoBase64: sampleJpegB64 }
    });
    assert.equal(proof3.status, 200);
    const proof4Rate = await req("/api/device/submit-proof", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken, title: "Spam", photoBase64: sampleJpegB64 }
    });
    assert.equal(proof4Rate.status, 429);

    const cryptoMod = await import("node:crypto");
    const whSecret = cryptoMod.createHash("sha256").update("123456:TEST_BOT_TOKEN").digest("hex").slice(0, 24);
    const badWh = await req(`/api/telegram/webhook/wrongsecret123456`, {
      method: "POST",
      body: { callback_query: { id: "cb1", data: `proof:approve:${proof2.body.proofId}:20` } }
    });
    assert.equal(badWh.status, 403);

    const goodWh = await req(`/api/telegram/webhook/${whSecret}`, {
      method: "POST",
      body: { callback_query: { id: "cb2", data: `proof:approve:${proof2.body.proofId}:20` } }
    });
    assert.equal(goodWh.status, 200);
    assert.equal(goodWh.body.status, "approved");
    assert.equal(goodWh.body.grantedMinutes, 20);
    console.log("[PASS] 16. Homework Photo Proof, Auth Isolation, Rate Limit & Telegram Webhook");

    // 17. Grade-3 Quiz Submission, Fail Cooldown (429), Pass Auto-Grant, Stars & Daily Cap
    await req("/api/devices/policy", {
      method: "POST",
      token: parentToken,
      body: {
        deviceId: "phone_test01",
        dailyLimitMin: 90,
        policy: { childGrade: 3, quizEnabled: true, quizAutoGrant: true, quizBonusMinutes: 5, quizDailyCapMinutes: 10, quizFailCooldownMin: 5 }
      }
    });

    // Fail attempt (2/5) -> triggers cooldown
    const qFail = await req("/api/device/quiz-submit", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken, subject: "math", grade: 3, totalQuestions: 5, correctCount: 2, dayKey: "2026-12-06" }
    });
    assert.equal(qFail.status, 200);
    assert.equal(qFail.body.passed, false);
    assert.equal(qFail.body.grantedMinutes, 0);
    assert.ok(qFail.body.cooldownUntilMs > Date.now());

    // Immediate retry during cooldown -> 429
    const qBlocked = await req("/api/device/quiz-submit", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken, subject: "math", grade: 3, totalQuestions: 5, correctCount: 5, dayKey: "2026-12-06" }
    });
    assert.equal(qBlocked.status, 429);

    // Backdate fail attempt by 6 minutes to test pass + daily cap (cap=10, bonus=5)
    const pastTs = Date.now() - 6 * 60 * 1000;
    runWranglerSync([
      "d1", "execute", "tqd_parental_db", "--local",
      `--command=UPDATE quiz_attempts SET created_at = ${pastTs} WHERE device_id = 'phone_test01';`
    ]);

    const qPass1 = await req("/api/device/quiz-submit", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken, subject: "math", grade: 3, totalQuestions: 5, correctCount: 5, dayKey: "2026-12-06" }
    });
    assert.equal(qPass1.status, 200);
    assert.equal(qPass1.body.passed, true);
    assert.equal(qPass1.body.grantedMinutes, 5);
    assert.equal(qPass1.body.starsEarned, 2);

    const qPass2 = await req("/api/device/quiz-submit", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken, subject: "english", grade: 3, totalQuestions: 5, correctCount: 4, dayKey: "2026-12-06" }
    });
    assert.equal(qPass2.status, 200);
    assert.equal(qPass2.body.grantedMinutes, 5);
    assert.equal(qPass2.body.earnedTodayMin, 10);

    // 3rd pass hits daily cap=10 -> grantedMinutes=0, still earns stars!
    const qPass3 = await req("/api/device/quiz-submit", {
      method: "POST",
      body: { deviceId: "phone_test01", deviceToken: devToken, subject: "vietnamese", grade: 3, totalQuestions: 5, correctCount: 5, dayKey: "2026-12-06" }
    });
    assert.equal(qPass3.status, 200);
    assert.equal(qPass3.body.passed, true);
    assert.equal(qPass3.body.grantedMinutes, 0);
    assert.equal(qPass3.body.starsEarned, 2);
    assert.equal(qPass3.body.starsTotal, 5);

    const qStats = await req("/api/quiz/stats?deviceId=phone_test01&day=2026-12-06", { token: parentToken });
    assert.equal(qStats.status, 200);
    assert.equal(qStats.body.earnedTodayMin, 10);
    assert.equal(qStats.body.starsTotal, 5);
    assert.equal(qStats.body.attempts.length, 4);
    console.log("[PASS] 17. Grade-3 Quiz, Cooldown (429), Auto-Grant, Stars & Daily Cap");

    console.log("\nALL 17 END-TO-END WORKER + D1 TEST GROUPS PASSED!");
  } catch (err) {
    console.error("TEST FAILED:", err);
    console.error("WRANGLER LOGS:\n" + logs);
    process.exitCode = 1;
  } finally {
    child.kill("SIGTERM");
  }
}

runTests();
