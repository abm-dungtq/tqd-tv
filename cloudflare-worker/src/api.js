// TQD KidGuard v3.0 — Cloudflare Worker API & Routing

const DAY_MS = 86400 * 1000;
const TRIAL_DAYS = 7;
const REQUEST_TTL_MS = 15 * 60 * 1000;
const PHONE_RELEASE_INFO = typeof LATEST_PHONE_RELEASE !== "undefined"
  ? LATEST_PHONE_RELEASE
  : {
      versionCode: 9,
      versionName: "4.0",
      sizeBytes: 0,
      sha256: "",
      apkUrl: "https://tv.tqd.me/phone.apk?v=9",
      releaseNotes: "Màn hình Trẻ em Tự Giác v4.0: Lock+Earn Hub, Toán & Trắc nghiệm Lớp 3, Chụp ảnh bài tập gửi Bố Mẹ & Call-Aware Kiosk"
    };

const TABLET_RELEASE_INFO = typeof LATEST_TABLET_RELEASE !== "undefined"
  ? LATEST_TABLET_RELEASE
  : {
      versionCode: 6,
      versionName: "3.6",
      sizeBytes: 0,
      sha256: "",
      apkUrl: "https://tv.tqd.me/tablet.apk?v=6",
      releaseNotes: "Giao diện Tablet-First, Khiên Chống Thoát Kiosk đa lớp & tự động cập nhật OTA"
    };

function buildPublicReleaseInfo(info, urlPath, publicBaseUrl) {
  return {
    ...info,
    apkUrl: `${publicBaseUrl}/${urlPath}?v=${info.versionCode}`
  };
}

const PLAN_META = {
  "30d": { days: 30, maxDevices: 5, label: "Gói 1 Tháng (30 ngày)" },
  "90d": { days: 90, maxDevices: 5, label: "Gói 3 Tháng (90 ngày)" },
  "365d": { days: 365, maxDevices: 10, label: "Gói 1 Năm (365 ngày)" },
  "lifetime": { days: -1, maxDevices: 15, label: "Gói Vĩnh Viễn" }
};

const MANIFEST_JSON = JSON.stringify({
  name: "TQD KidGuard — Quản Lý Thiết Bị Gia Đình",
  short_name: "TQD KidGuard",
  start_url: "/",
  display: "standalone",
  background_color: "#0b0f1a",
  theme_color: "#0b0f1a",
  lang: "vi",
  icons: [
    { src: "/icon.svg", sizes: "any", type: "image/svg+xml", purpose: "any maskable" }
  ]
}, null, 2);

const ICON_SVG = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 128 128">
  <defs>
    <linearGradient id="g" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#2563eb"/>
      <stop offset="100%" stop-color="#06b6d4"/>
    </linearGradient>
  </defs>
  <rect width="128" height="128" rx="28" fill="#0b0f1a"/>
  <path d="M64 16L104 32V61C104 86 87 106 64 114C41 106 24 86 24 61V32L64 16Z" fill="url(#g)"/>
  <path d="M54 49L82 64L54 79V49Z" fill="#ffffff"/>
</svg>`;

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Authorization, X-TV-Remote, X-Device-Token"
};

function jsonResp(obj, status = 200) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...CORS_HEADERS
    }
  });
}

function sanitizeRecentActivity(arr) {
  if (!Array.isArray(arr)) return [];
  const allowedCats = new Set(["game", "video", "study", "social", "browser", "app"]);
  const out = [];
  for (const item of arr.slice(0, 25)) {
    if (!item || typeof item !== "object") continue;
    const pkg = String(item.pkg || "").trim().slice(0, 120);
    if (!pkg) continue;
    const label = String(item.label || pkg).trim().slice(0, 80);
    const catRaw = String(item.category || "app").trim();
    const category = allowedCats.has(catRaw) ? catRaw : "app";
    const startedAt = Number(item.startedAt || 0) || 0;
    const durationSec = Math.max(0, Math.min(86400, Math.round(Number(item.durationSec || 0))));
    out.push({ pkg, label, category, startedAt, durationSec });
  }
  return out;
}

function escapeHtml(str) {
  return String(str || "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;");
}

function sanitizeKioskHealth(raw, prevRaw, bodyCanInstallUpdates, prevCanInstallUpdates) {
  const prev = prevRaw && typeof prevRaw === "object" ? prevRaw : null;
  if (!raw || typeof raw !== "object") {
    if (!prev) return null;
    return {
      ...prev,
      canInstallUpdates: typeof bodyCanInstallUpdates === "boolean"
        ? bodyCanInstallUpdates
        : (typeof prev.canInstallUpdates === "boolean" ? prev.canInstallUpdates : !!prevCanInstallUpdates)
    };
  }
  const isDeviceOwner = typeof raw.isDeviceOwner === "boolean" ? raw.isDeviceOwner : !!(prev && prev.isDeviceOwner);
  const isDeviceAdmin = isDeviceOwner || (typeof raw.isDeviceAdmin === "boolean" ? raw.isDeviceAdmin : !!(prev && prev.isDeviceAdmin));
  const hasAccessibility = typeof raw.hasAccessibility === "boolean" ? raw.hasAccessibility : !!(prev && prev.hasAccessibility);
  const isDefaultHome = typeof raw.isDefaultHome === "boolean" ? raw.isDefaultHome : !!(prev && prev.isDefaultHome);
  const hasUsageAccess = typeof raw.hasUsageAccess === "boolean" ? raw.hasUsageAccess : !!(prev && prev.hasUsageAccess);
  const hasOverlay = typeof raw.hasOverlay === "boolean" ? raw.hasOverlay : !!(prev && prev.hasOverlay);
  const hasNotificationAccess = typeof raw.hasNotificationAccess === "boolean"
    ? raw.hasNotificationAccess
    : !!(prev && prev.hasNotificationAccess);
  const canInstallUpdates = typeof raw.canInstallUpdates === "boolean"
    ? raw.canInstallUpdates
    : (typeof bodyCanInstallUpdates === "boolean" ? bodyCanInstallUpdates : !!(prev ? prev.canInstallUpdates : prevCanInstallUpdates));

  const rawTier = Number(raw.kioskTier);
  const computedTier = isDeviceOwner ? 3 : (hasAccessibility && (isDeviceAdmin || isDefaultHome) ? 2 : 1);
  const kioskTier = Number.isFinite(rawTier) && rawTier >= 1 && rawTier <= 3 ? Math.round(rawTier) : computedTier;

  const escapeAttemptsToday = Math.max(
    0,
    Math.min(10000, Math.round(Number(raw.escapeAttemptsToday ?? (prev ? prev.escapeAttemptsToday : 0)) || 0))
  );
  const lastEscapeAttempt = String(raw.lastEscapeAttempt ?? (prev ? prev.lastEscapeAttempt : "") ?? "").trim().slice(0, 120);
  const lastEscapeAt = Math.max(0, Math.round(Number(raw.lastEscapeAt ?? (prev ? prev.lastEscapeAt : 0)) || 0));

  return {
    kioskTier,
    isDeviceOwner,
    isDeviceAdmin,
    hasAccessibility,
    isDefaultHome,
    hasUsageAccess,
    hasOverlay,
    hasNotificationAccess,
    canInstallUpdates,
    escapeAttemptsToday,
    lastEscapeAttempt,
    lastEscapeAt
  };
}

async function purgeExpiredPendingRequests(db, now = Date.now()) {
  await db.prepare("DELETE FROM access_requests WHERE status = 'pending' AND created_at < ?1")
    .bind(now - REQUEST_TTL_MS)
    .run();
}

function toHex(uint8) {
  return Array.from(uint8).map(b => b.toString(16).padStart(2, "0")).join("");
}

function fromHex(hex) {
  const clean = String(hex || "").trim();
  const out = new Uint8Array(clean.length / 2);
  for (let i = 0; i < out.length; i++) {
    out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16);
  }
  return out;
}

function timingSafeEqualStr(a, b) {
  const sa = String(a || "");
  const sb = String(b || "");
  if (sa.length !== sb.length) return false;
  let diff = 0;
  for (let i = 0; i < sa.length; i++) {
    diff |= sa.charCodeAt(i) ^ sb.charCodeAt(i);
  }
  return diff === 0;
}

async function sha256Hex(input) {
  const bytes = new TextEncoder().encode(input);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return toHex(new Uint8Array(digest));
}

async function hashPassword(password) {
  const salt = new Uint8Array(16);
  crypto.getRandomValues(salt);
  const keyMat = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(password),
    "PBKDF2",
    false,
    ["deriveBits"]
  );
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", salt, iterations: 100000, hash: "SHA-256" },
    keyMat,
    256
  );
  return "pbkdf2$" + toHex(salt) + "$" + toHex(new Uint8Array(bits));
}

async function verifyPassword(username, password, storedHash) {
  const stored = String(storedHash || "");
  if (stored.startsWith("pbkdf2$")) {
    const parts = stored.split("$");
    if (parts.length !== 3) return { ok: false, upgradeHash: null };
    const salt = fromHex(parts[1]);
    const expectedHex = parts[2];
    const keyMat = await crypto.subtle.importKey(
      "raw",
      new TextEncoder().encode(password),
      "PBKDF2",
      false,
      ["deriveBits"]
    );
    const bits = await crypto.subtle.deriveBits(
      { name: "PBKDF2", salt, iterations: 100000, hash: "SHA-256" },
      keyMat,
      256
    );
    const actualHex = toHex(new Uint8Array(bits));
    return { ok: timingSafeEqualStr(actualHex, expectedHex), upgradeHash: null };
  }
  const legacyHash = await sha256Hex("tqd_salt_v1:" + username + ":" + password);
  if (timingSafeEqualStr(legacyHash, stored)) {
    const upgradeHash = await hashPassword(password);
    return { ok: true, upgradeHash };
  }
  return { ok: false, upgradeHash: null };
}

function randomToken() {
  const arr = new Uint8Array(24);
  crypto.getRandomValues(arr);
  return toHex(arr);
}

function generateLicenseKeyString() {
  const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const bytes = new Uint8Array(12);
  crypto.getRandomValues(bytes);
  let out = "";
  for (let i = 0; i < 12; i++) {
    if (i > 0 && i % 4 === 0) out += "-";
    out += alphabet[bytes[i] % alphabet.length];
  }
  return "TQD-" + out;
}

function deterministicCode(deviceId) {
  if (deviceId === "50a009620752") return "500962";
  if (deviceId === "tablet01") return "160101";
  let hash = 2166136261;
  for (let i = 0; i < deviceId.length; i++) {
    hash ^= deviceId.charCodeAt(i);
    hash = Math.imul(hash, 16777619) & 0x7fffffff;
  }
  const num = 100000 + (hash % 900000);
  return String(num).padStart(6, "0");
}

function safeJsonParse(raw, fallback) {
  try {
    if (!raw) return fallback;
    const v = JSON.parse(raw);
    return v && typeof v === "object" ? v : fallback;
  } catch (_) {
    return fallback;
  }
}

function sanitizeAvatar(raw) {
  if (raw === null || raw === undefined) return "";
  const s = String(raw).trim();
  if (!s) return "";
  if (s.startsWith("data:image/")) {
    if (s.length <= 32000 && /^data:image\/(png|jpeg|jpg|webp);base64,[A-Za-z0-9+/=]+$/i.test(s)) {
      return s;
    }
    return "";
  }
  const lower = s.toLowerCase();
  if (lower.includes("http:") || lower.includes("https:") || lower.includes("javascript:") || s.includes("<") || s.includes(">")) {
    return "";
  }
  return Array.from(s).slice(0, 8).join("").slice(0, 16);
}

function defaultPolicy() {
  return {
    allowedPackages: [],
    blockedPackages: [],
    bedtimeWeekdayEnabled: false,
    bedtimeWeekdayStart: "21:30",
    bedtimeWeekdayEnd: "06:30",
    bedtimeWeekendEnabled: false,
    bedtimeWeekendStart: "22:30",
    bedtimeWeekendEnd: "07:00",
    eyeCareEnabled: true,
    eyeCareIntervalMin: 20,
    strictWhitelist: false,
    parentPhone: "",
    parentPhone2: "",
    parentPhoneLabel1: "Bố",
    parentPhoneLabel2: "Mẹ",
    allowZaloCalls: true,
    zaloFreeCallMin: 10,
    zaloCallClasses: ["zm.voip.ui.incall", "zmincallactivity", "groupcallactivity"],
    childGrade: 3,
    quizEnabled: true,
    quizAutoGrant: true,
    quizBonusMinutes: 5,
    quizDailyCapMinutes: 25,
    quizFailCooldownMin: 5,
    proofCameraEnabled: true,
    kidsTools: {
      callParent: true,
      pomodoro: true,
      calculator: true,
      camera: false,
      clock: true,
      askTime: true,
      rewards: true,
      quiz: true,
      homeworkCamera: true
    }
  };
}

function sanitizeZaloCallClasses(raw, fallback) {
  if (!Array.isArray(raw)) return fallback;
  const out = [];
  for (const item of raw.slice(0, 10)) {
    const clean = String(item || "").trim().toLowerCase().slice(0, 80);
    if (clean && !out.includes(clean)) out.push(clean);
  }
  return out.length > 0 ? out : fallback;
}

function mergePolicy(existingRaw, overrideObj) {
  const def = defaultPolicy();
  const existing = typeof existingRaw === "string" ? safeJsonParse(existingRaw, {}) : (existingRaw && typeof existingRaw === "object" ? existingRaw : {});
  const ov = overrideObj && typeof overrideObj === "object" ? overrideObj : {};
  const merged = {
    ...def,
    ...existing,
    ...ov,
    kidsTools: {
      ...def.kidsTools,
      ...(existing.kidsTools && typeof existing.kidsTools === "object" ? existing.kidsTools : {}),
      ...(ov.kidsTools && typeof ov.kidsTools === "object" ? ov.kidsTools : {})
    }
  };
  merged.parentPhone = String(merged.parentPhone || "").trim().slice(0, 30);
  merged.parentPhone2 = String(merged.parentPhone2 || "").trim().slice(0, 30);
  merged.parentPhoneLabel1 = String(merged.parentPhoneLabel1 || "Bố").trim().slice(0, 20) || "Bố";
  merged.parentPhoneLabel2 = String(merged.parentPhoneLabel2 || "Mẹ").trim().slice(0, 20) || "Mẹ";
  merged.allowZaloCalls = merged.allowZaloCalls !== false;
  const rawFreeMin = parseInt(String(merged.zaloFreeCallMin ?? 10), 10);
  merged.zaloFreeCallMin = Number.isNaN(rawFreeMin) ? 10 : Math.max(0, Math.min(60, rawFreeMin));
  merged.zaloCallClasses = sanitizeZaloCallClasses(merged.zaloCallClasses, def.zaloCallClasses);
  const rawGrade = parseInt(String(merged.childGrade ?? 3), 10);
  merged.childGrade = Number.isNaN(rawGrade) ? 3 : Math.max(1, Math.min(9, rawGrade));
  merged.quizEnabled = merged.quizEnabled !== false;
  merged.quizAutoGrant = merged.quizAutoGrant !== false;
  const rawQuizBonus = parseInt(String(merged.quizBonusMinutes ?? 5), 10);
  merged.quizBonusMinutes = Number.isNaN(rawQuizBonus) ? 5 : Math.max(1, Math.min(30, rawQuizBonus));
  const rawQuizCap = parseInt(String(merged.quizDailyCapMinutes ?? 25), 10);
  merged.quizDailyCapMinutes = Number.isNaN(rawQuizCap) ? 25 : Math.max(0, Math.min(120, rawQuizCap));
  const rawCooldown = parseInt(String(merged.quizFailCooldownMin ?? 5), 10);
  merged.quizFailCooldownMin = Number.isNaN(rawCooldown) ? 5 : Math.max(1, Math.min(30, rawCooldown));
  merged.proofCameraEnabled = merged.proofCameraEnabled !== false;
  // Keep legacy system camera tool disabled to prevent OEM Gallery/Settings escape
  merged.kidsTools.camera = false;
  return merged;
}

function computeSubscription(userRow, now = Date.now()) {
  if (!userRow) {
    return { status: "expired", active: false, lifetime: false, daysLeft: 0, hoursLeft: 0, maxDevices: 0, label: "Chưa đăng nhập" };
  }
  if (userRow.role === "admin") {
    return {
      status: "admin",
      active: true,
      lifetime: true,
      expiresAt: -1,
      daysLeft: 9999,
      hoursLeft: 99999,
      maxDevices: 50,
      activeKey: userRow.active_license_key || "ADMIN",
      label: "Quản trị viên (Vĩnh viễn)"
    };
  }
  const licExp = Number(userRow.license_expires_at || 0);
  const trialExp = Number(userRow.trial_ends_at || 0);
  if (licExp === -1) {
    return {
      status: "active",
      active: true,
      lifetime: true,
      expiresAt: -1,
      daysLeft: 9999,
      hoursLeft: 99999,
      maxDevices: 15,
      activeKey: userRow.active_license_key || "",
      label: "Bản quyền Vĩnh viễn"
    };
  }
  if (licExp > now) {
    const rem = licExp - now;
    return {
      status: "active",
      active: true,
      lifetime: false,
      expiresAt: licExp,
      daysLeft: Math.max(1, Math.ceil(rem / DAY_MS)),
      hoursLeft: Math.max(1, Math.ceil(rem / 3600000)),
      maxDevices: 10,
      activeKey: userRow.active_license_key || "",
      label: "Bản quyền đang hoạt động"
    };
  }
  if (trialExp > now) {
    const rem = trialExp - now;
    return {
      status: "trial",
      active: true,
      lifetime: false,
      expiresAt: trialExp,
      daysLeft: Math.max(1, Math.ceil(rem / DAY_MS)),
      hoursLeft: Math.max(1, Math.ceil(rem / 3600000)),
      maxDevices: 3,
      activeKey: "",
      label: "Dùng thử miễn phí 7 ngày"
    };
  }
  return {
    status: "expired",
    active: false,
    lifetime: false,
    expiresAt: Math.max(trialExp, licExp),
    daysLeft: 0,
    hoursLeft: 0,
    maxDevices: 0,
    activeKey: userRow.active_license_key || "",
    label: "Hết hạn dùng thử 7 ngày"
  };
}

function sanitizeUser(row) {
  return {
    id: row.id,
    username: row.username,
    displayName: row.display_name || "Bố Mẹ",
    avatar: row.avatar || "",
    defaultPin: row.default_pin || "1601",
    email: row.email || "",
    phone: row.phone || "",
    role: row.role || "user",
    hasTelegram: !!(row.telegram_bot_token && row.telegram_chat_id),
    telegramChatId: row.telegram_chat_id || "",
    createdAt: Number(row.created_at || 0)
  };
}

function formatDayKey(ts = Date.now()) {
  // Vietnam timezone UTC+7
  const d = new Date(ts + 7 * 3600 * 1000);
  return d.toISOString().slice(0, 10);
}

let dbInitialized = false;
async function ensureDb(db) {
  if (!db || dbInitialized) return;
  await db.batch([
    db.prepare(`CREATE TABLE IF NOT EXISTS users (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      username TEXT NOT NULL UNIQUE COLLATE NOCASE,
      password_hash TEXT NOT NULL,
      display_name TEXT NOT NULL DEFAULT 'Bố Mẹ',
      avatar TEXT NOT NULL DEFAULT '',
      default_pin TEXT NOT NULL DEFAULT '1601',
      email TEXT NOT NULL DEFAULT '',
      phone TEXT NOT NULL DEFAULT '',
      role TEXT NOT NULL DEFAULT 'user',
      plan_status TEXT NOT NULL DEFAULT 'trial',
      trial_started_at INTEGER NOT NULL DEFAULT 0,
      trial_ends_at INTEGER NOT NULL DEFAULT 0,
      license_expires_at INTEGER NOT NULL DEFAULT 0,
      active_license_key TEXT NOT NULL DEFAULT '',
      telegram_bot_token TEXT NOT NULL DEFAULT '',
      telegram_chat_id TEXT NOT NULL DEFAULT '',
      created_at INTEGER NOT NULL
    )`),
    db.prepare(`CREATE TABLE IF NOT EXISTS sessions (
      token TEXT PRIMARY KEY,
      user_id INTEGER NOT NULL,
      created_at INTEGER NOT NULL,
      expires_at INTEGER NOT NULL
    )`),
    db.prepare(`CREATE TABLE IF NOT EXISTS devices (
      device_id TEXT PRIMARY KEY,
      pairing_code TEXT NOT NULL UNIQUE,
      owner_user_id INTEGER,
      device_name TEXT NOT NULL,
      child_name TEXT NOT NULL DEFAULT '',
      child_avatar TEXT NOT NULL DEFAULT '',
      device_type TEXT NOT NULL DEFAULT 'tablet',
      app_flavor TEXT NOT NULL DEFAULT 'guard',
      model TEXT NOT NULL DEFAULT '',
      pin_code TEXT NOT NULL DEFAULT '1601',
      device_token TEXT NOT NULL DEFAULT '',
      battery_level INTEGER NOT NULL DEFAULT -1,
      is_locked INTEGER NOT NULL DEFAULT 0,
      daily_limit_min INTEGER NOT NULL DEFAULT 120,
      used_today_min INTEGER NOT NULL DEFAULT 0,
      policy_json TEXT NOT NULL DEFAULT '{}',
      runtime_json TEXT NOT NULL DEFAULT '{}',
      last_seen_at INTEGER NOT NULL DEFAULT 0,
      created_at INTEGER NOT NULL DEFAULT 0
    )`),
    db.prepare(`CREATE TABLE IF NOT EXISTS license_keys (
      license_key TEXT PRIMARY KEY,
      plan_type TEXT NOT NULL DEFAULT '30d',
      duration_days INTEGER NOT NULL DEFAULT 30,
      max_devices INTEGER NOT NULL DEFAULT 5,
      status TEXT NOT NULL DEFAULT 'unused',
      used_by_user_id INTEGER,
      used_at INTEGER NOT NULL DEFAULT 0,
      created_by TEXT NOT NULL DEFAULT 'admin',
      note TEXT NOT NULL DEFAULT '',
      created_at INTEGER NOT NULL
    )`),
    db.prepare(`CREATE TABLE IF NOT EXISTS access_requests (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      device_id TEXT NOT NULL,
      owner_user_id INTEGER NOT NULL,
      request_type TEXT NOT NULL DEFAULT 'more_time',
      package_name TEXT NOT NULL DEFAULT '',
      app_label TEXT NOT NULL DEFAULT '',
      requested_minutes INTEGER NOT NULL DEFAULT 15,
      reason TEXT NOT NULL DEFAULT '',
      status TEXT NOT NULL DEFAULT 'pending',
      granted_minutes INTEGER NOT NULL DEFAULT 0,
      parent_note TEXT NOT NULL DEFAULT '',
      attempt_count INTEGER NOT NULL DEFAULT 1,
      last_attempt_at INTEGER NOT NULL DEFAULT 0,
      created_at INTEGER NOT NULL,
      resolved_at INTEGER NOT NULL DEFAULT 0
    )`),
    db.prepare(`CREATE TABLE IF NOT EXISTS device_commands (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      device_id TEXT NOT NULL,
      command_type TEXT NOT NULL,
      payload_json TEXT NOT NULL DEFAULT '{}',
      status TEXT NOT NULL DEFAULT 'pending',
      created_at INTEGER NOT NULL,
      delivered_at INTEGER NOT NULL DEFAULT 0
    )`),
    db.prepare(`CREATE TABLE IF NOT EXISTS usage_daily (
      device_id TEXT NOT NULL,
      day_key TEXT NOT NULL,
      package_name TEXT NOT NULL,
      app_label TEXT NOT NULL DEFAULT '',
      minutes INTEGER NOT NULL DEFAULT 0,
      updated_at INTEGER NOT NULL DEFAULT 0,
      PRIMARY KEY (device_id, day_key, package_name)
    )`),
    db.prepare(`CREATE TABLE IF NOT EXISTS rewards (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      owner_user_id INTEGER NOT NULL,
      device_id TEXT NOT NULL,
      title TEXT NOT NULL,
      bonus_minutes INTEGER NOT NULL DEFAULT 15,
      status TEXT NOT NULL DEFAULT 'open',
      created_at INTEGER NOT NULL,
      completed_at INTEGER NOT NULL DEFAULT 0
    )`),
    db.prepare(`CREATE TABLE IF NOT EXISTS proof_submissions (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      device_id TEXT NOT NULL,
      owner_user_id INTEGER NOT NULL,
      reward_id INTEGER NOT NULL DEFAULT 0,
      title TEXT NOT NULL DEFAULT '',
      note TEXT NOT NULL DEFAULT '',
      status TEXT NOT NULL DEFAULT 'pending',
      granted_minutes INTEGER NOT NULL DEFAULT 0,
      parent_note TEXT NOT NULL DEFAULT '',
      mime_type TEXT NOT NULL DEFAULT 'image/jpeg',
      size_bytes INTEGER NOT NULL DEFAULT 0,
      created_at INTEGER NOT NULL,
      resolved_at INTEGER NOT NULL DEFAULT 0
    )`),
    db.prepare(`CREATE TABLE IF NOT EXISTS proof_blobs (
      proof_id INTEGER PRIMARY KEY,
      mime_type TEXT NOT NULL DEFAULT 'image/jpeg',
      photo_base64 TEXT NOT NULL,
      created_at INTEGER NOT NULL
    )`),
    db.prepare(`CREATE TABLE IF NOT EXISTS quiz_attempts (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      device_id TEXT NOT NULL,
      owner_user_id INTEGER NOT NULL,
      day_key TEXT NOT NULL,
      subject TEXT NOT NULL DEFAULT 'math',
      grade INTEGER NOT NULL DEFAULT 3,
      total_questions INTEGER NOT NULL DEFAULT 5,
      correct_count INTEGER NOT NULL DEFAULT 0,
      passed INTEGER NOT NULL DEFAULT 0,
      bonus_minutes INTEGER NOT NULL DEFAULT 0,
      stars_earned INTEGER NOT NULL DEFAULT 0,
      created_at INTEGER NOT NULL
    )`)
  ]);

  const migrations = [
    "ALTER TABLE users ADD COLUMN email TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE users ADD COLUMN phone TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE users ADD COLUMN role TEXT NOT NULL DEFAULT 'user'",
    "ALTER TABLE users ADD COLUMN plan_status TEXT NOT NULL DEFAULT 'trial'",
    "ALTER TABLE users ADD COLUMN trial_started_at INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE users ADD COLUMN trial_ends_at INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE users ADD COLUMN license_expires_at INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE users ADD COLUMN active_license_key TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE users ADD COLUMN telegram_bot_token TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE users ADD COLUMN telegram_chat_id TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE users ADD COLUMN avatar TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE devices ADD COLUMN child_name TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE devices ADD COLUMN child_avatar TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE devices ADD COLUMN device_token TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE devices ADD COLUMN battery_level INTEGER NOT NULL DEFAULT -1",
    "ALTER TABLE devices ADD COLUMN is_locked INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE devices ADD COLUMN daily_limit_min INTEGER NOT NULL DEFAULT 120",
    "ALTER TABLE devices ADD COLUMN used_today_min INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE devices ADD COLUMN policy_json TEXT NOT NULL DEFAULT '{}'",
    "ALTER TABLE devices ADD COLUMN runtime_json TEXT NOT NULL DEFAULT '{}'",
    "ALTER TABLE access_requests ADD COLUMN attempt_count INTEGER NOT NULL DEFAULT 1",
    "ALTER TABLE access_requests ADD COLUMN last_attempt_at INTEGER NOT NULL DEFAULT 0"
  ];
  for (const sql of migrations) {
    try { await db.prepare(sql).run(); } catch (_) {}
  }

  const now = Date.now();
  await db.batch([
    db.prepare("CREATE INDEX IF NOT EXISTS idx_devices_owner ON devices(owner_user_id)"),
    db.prepare("CREATE INDEX IF NOT EXISTS idx_devices_pairing ON devices(pairing_code)"),
    db.prepare("CREATE INDEX IF NOT EXISTS idx_sessions_user ON sessions(user_id)"),
    db.prepare("CREATE INDEX IF NOT EXISTS idx_requests_owner_status ON access_requests(owner_user_id, status, created_at)"),
    db.prepare("CREATE INDEX IF NOT EXISTS idx_requests_dev ON access_requests(device_id, created_at)"),
    db.prepare("CREATE INDEX IF NOT EXISTS idx_commands_dev_status ON device_commands(device_id, status, id)"),
    db.prepare("CREATE INDEX IF NOT EXISTS idx_usage_dev_day ON usage_daily(device_id, day_key)"),
    db.prepare("CREATE INDEX IF NOT EXISTS idx_rewards_owner ON rewards(owner_user_id, device_id)"),
    db.prepare("CREATE INDEX IF NOT EXISTS idx_proofs_owner_status ON proof_submissions(owner_user_id, status, created_at)"),
    db.prepare("CREATE INDEX IF NOT EXISTS idx_proofs_dev ON proof_submissions(device_id, created_at)"),
    db.prepare("CREATE INDEX IF NOT EXISTS idx_proof_blobs_created ON proof_blobs(created_at)"),
    db.prepare("CREATE INDEX IF NOT EXISTS idx_quiz_dev_day ON quiz_attempts(device_id, day_key, created_at)"),
    db.prepare("UPDATE users SET trial_started_at = ?1, trial_ends_at = ?2, plan_status = 'trial' WHERE trial_ends_at = 0 AND license_expires_at = 0").bind(now, now + TRIAL_DAYS * DAY_MS),
    db.prepare("UPDATE users SET role = 'admin', plan_status = 'admin' WHERE username IN ('dungtq', 'admin') AND role = 'user'"),
    db.prepare(`INSERT OR IGNORE INTO devices (device_id, pairing_code, owner_user_id, device_name, device_type, app_flavor, model, pin_code, last_seen_at, created_at)
      VALUES ('50a009620752', '500962', NULL, 'Tivi Mi TV 4A', 'tv', 'launcher', 'Mi TV 4A', '1601', ?1, ?1)`).bind(now),
    db.prepare(`INSERT OR IGNORE INTO devices (device_id, pairing_code, owner_user_id, device_name, device_type, app_flavor, model, pin_code, last_seen_at, created_at)
      VALUES ('tablet01', '160101', NULL, 'Máy Tính Bảng Fire HD 10', 'tablet', 'guard', 'Fire HD 10', '1601', ?1, ?1)`).bind(now)
  ]);

  dbInitialized = true;
}

async function listDevicesForUser(db, userId) {
  const { results } = await db.prepare(
    `SELECT device_id AS deviceId, pairing_code AS pairingCode, device_name AS deviceName,
            child_name AS childName, child_avatar AS childAvatar,
            device_type AS deviceType, app_flavor AS appFlavor, model, pin_code AS pinCode,
            battery_level AS batteryLevel, is_locked AS isLocked,
            daily_limit_min AS dailyLimitMin, used_today_min AS usedTodayMin,
            policy_json AS policyJson, runtime_json AS runtimeJson,
            last_seen_at AS lastSeenAt, created_at AS createdAt
     FROM devices WHERE owner_user_id = ?1 ORDER BY created_at ASC`
  ).bind(userId).all();
  return (results || []).map(d => ({
    deviceId: d.deviceId,
    pairingCode: d.pairingCode,
    deviceName: d.deviceName,
    childName: d.childName || "",
    childAvatar: d.childAvatar || "",
    deviceType: d.deviceType,
    appFlavor: d.appFlavor,
    model: d.model,
    pinCode: d.pinCode,
    batteryLevel: Number(d.batteryLevel ?? -1),
    isLocked: !!d.isLocked,
    dailyLimitMin: Number(d.dailyLimitMin ?? 120),
    usedTodayMin: Number(d.usedTodayMin ?? 0),
    policy: mergePolicy(d.policyJson),
    runtime: safeJsonParse(d.runtimeJson, {}),
    lastSeenAt: Number(d.lastSeenAt || 0),
    createdAt: Number(d.createdAt || 0)
  }));
}

async function getAuthenticatedSession(request, db) {
  const auth = request.headers.get("Authorization") || "";
  let token = "";
  if (auth.startsWith("Bearer ")) {
    token = auth.slice(7).trim();
  } else {
    const u = new URL(request.url);
    token = (u.searchParams.get("token") || "").trim();
  }
  if (!token) return null;
  const row = await db.prepare(
    `SELECT u.*, s.expires_at AS session_expires_at
     FROM sessions s JOIN users u ON s.user_id = u.id
     WHERE s.token = ?1`
  ).bind(token).first();
  if (!row || Number(row.session_expires_at) < Date.now()) return null;
  return { row, token };
}

async function verifyDeviceAuth(db, deviceId, deviceToken) {
  const row = await db.prepare("SELECT * FROM devices WHERE device_id = ?1").bind(deviceId).first();
  if (!row) return { ok: false, status: 404, error: "device_not_found" };
  if (row.device_token && !timingSafeEqualStr(row.device_token, deviceToken)) {
    return { ok: false, status: 401, error: "invalid_device_token" };
  }
  return { ok: true, row };
}

async function enqueueCommand(db, deviceId, commandType, payloadObj) {
  const now = Date.now();
  const res = await db.prepare(
    "INSERT INTO device_commands (device_id, command_type, payload_json, status, created_at) VALUES (?1, ?2, ?3, 'pending', ?4)"
  ).bind(deviceId, commandType, JSON.stringify(payloadObj || {}), now).run();
  return res.meta.last_row_id;
}

async function sendTelegramAlert(botToken, chatId, text) {
  if (!botToken || !chatId) return { ok: false, error: "missing_config" };
  try {
    const ctrl = new AbortController();
    const t = setTimeout(() => ctrl.abort(), 3500);
    const resp = await fetch(`https://api.telegram.org/bot${botToken}/sendMessage`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        chat_id: chatId,
        text,
        parse_mode: "HTML",
        disable_web_page_preview: true
      }),
      signal: ctrl.signal
    });
    clearTimeout(t);
    const data = await resp.json();
    return { ok: !!data.ok, description: data.description || "" };
  } catch (err) {
    return { ok: false, error: String(err && err.message ? err.message : err) };
  }
}

function decodeBase64Bytes(b64) {
  const bin = atob(b64);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) {
    bytes[i] = bin.charCodeAt(i);
  }
  return bytes;
}

async function purgeExpiredProofBlobs(db, now = Date.now()) {
  const cutoff = now - 7 * DAY_MS;
  await db.prepare("DELETE FROM proof_blobs WHERE created_at < ?1").bind(cutoff).run();
}

async function sendTelegramPhotoWithButtons(botToken, chatId, jpegBytes, caption, proofId) {
  if (!botToken || !chatId || !jpegBytes || !jpegBytes.length) return { ok: false, error: "missing_config" };
  try {
    const ctrl = new AbortController();
    const t = setTimeout(() => ctrl.abort(), 6000);
    const fd = new FormData();
    fd.append("chat_id", String(chatId));
    fd.append("caption", caption);
    fd.append("parse_mode", "HTML");
    fd.append("reply_markup", JSON.stringify({
      inline_keyboard: [[
        { text: "✅ +15 phút", callback_data: `proof:approve:${proofId}:15` },
        { text: "✅ +30 phút", callback_data: `proof:approve:${proofId}:30` },
        { text: "❌ Chụp lại", callback_data: `proof:reject:${proofId}:0` }
      ]]
    }));
    fd.append("photo", new Blob([jpegBytes], { type: "image/jpeg" }), `proof_${proofId}.jpg`);
    const resp = await fetch(`https://api.telegram.org/bot${botToken}/sendPhoto`, {
      method: "POST",
      body: fd,
      signal: ctrl.signal
    });
    clearTimeout(t);
    const data = await resp.json();
    return { ok: !!data.ok, description: data.description || "" };
  } catch (err) {
    return { ok: false, error: String(err && err.message ? err.message : err) };
  }
}

async function resolveProofCore(db, ownerUserId, proofId, action, grantedMinutes, parentNote, now = Date.now()) {
  const proofRow = await db.prepare(
    "SELECT * FROM proof_submissions WHERE id = ?1 AND owner_user_id = ?2"
  ).bind(proofId, ownerUserId).first();
  if (!proofRow) return { ok: false, status: 404, error: "Không tìm thấy bài nộp!" };
  if (proofRow.status !== "pending") return { ok: false, status: 409, error: "Bài nộp này đã được duyệt trước đó!" };

  const finalAction = action === "reject" ? "rejected" : "approved";
  const finalMinutes = finalAction === "approved"
    ? Math.max(5, Math.min(180, parseInt(String(grantedMinutes || "15"), 10) || 15))
    : 0;
  const cleanNote = String(parentNote || "").trim().slice(0, 200);

  const upd = await db.prepare(
    "UPDATE proof_submissions SET status = ?1, granted_minutes = ?2, parent_note = ?3, resolved_at = ?4 WHERE id = ?5 AND status = 'pending'"
  ).bind(finalAction, finalMinutes, cleanNote, now, proofId).run();
  if (!upd.meta || Number(upd.meta.changes || 0) !== 1) {
    return { ok: false, status: 409, error: "Bài nộp này đã được xử lý trước đó!" };
  }

  let nextRemainingSec = null;
  if (finalAction === "approved") {
    if (Number(proofRow.reward_id || 0) > 0) {
      await db.prepare(
        "UPDATE rewards SET status = 'completed', completed_at = ?1 WHERE id = ?2 AND owner_user_id = ?3"
      ).bind(now, proofRow.reward_id, ownerUserId).run();
    }
    const devRow = await db.prepare("SELECT runtime_json FROM devices WHERE device_id = ?1").bind(proofRow.device_id).first();
    const rt = safeJsonParse(devRow && devRow.runtime_json, {});
    const curRem = typeof rt.remainingSec === "number" ? Math.max(0, rt.remainingSec) : 0;
    nextRemainingSec = curRem + finalMinutes * 60;
    rt.remainingSec = nextRemainingSec;
    await db.prepare(
      "UPDATE devices SET is_locked = 0, runtime_json = ?1 WHERE device_id = ?2"
    ).bind(JSON.stringify(rt), proofRow.device_id).run();

    await enqueueCommand(db, proofRow.device_id, "reward_time", {
      minutes: finalMinutes,
      proofId,
      title: proofRow.title || "Bài tập đã hoàn thành",
      message: cleanNote || `🎉 Bố mẹ đã duyệt "${proofRow.title || "bài làm"}"! Thưởng +${finalMinutes} phút.`
    });
  } else {
    await enqueueCommand(db, proofRow.device_id, "message", {
      proofId,
      rejected: true,
      message: cleanNote || `📸 Bố mẹ nhờ con chụp lại "${proofRow.title || "bài làm"}" rõ hơn nhé!`
    });
  }

  return {
    ok: true,
    status: finalAction,
    grantedMinutes: finalMinutes,
    remainingSec: nextRemainingSec,
    proof: proofRow
  };
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname;
    const publicBaseUrl = String((env && env.PUBLIC_BASE_URL) || "https://tv.tqd.me").replace(/\/+$/, "");
    const publicHost = publicBaseUrl.replace(/^https?:\/\//i, "");
    const githubRawBase = String((env && env.GITHUB_RAW_BASE) || "https://raw.githubusercontent.com/abm-dungtq/tqd-tv/main/releases").replace(/\/+$/, "");
    const phoneReleaseInfo = buildPublicReleaseInfo(PHONE_RELEASE_INFO, "phone.apk", publicBaseUrl);
    const tabletReleaseInfo = buildPublicReleaseInfo(TABLET_RELEASE_INFO, "tablet.apk", publicBaseUrl);
    const releaseInfoForType = (deviceType) => deviceType === "tablet" ? tabletReleaseInfo : phoneReleaseInfo;

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    if (path === "/manifest.json") {
      return new Response(MANIFEST_JSON, {
        headers: { "Content-Type": "application/manifest+json; charset=utf-8", "Cache-Control": "public, max-age=3600" }
      });
    }
    if (path === "/icon.svg") {
      return new Response(ICON_SVG, {
        headers: { "Content-Type": "image/svg+xml; charset=utf-8", "Cache-Control": "public, max-age=86400" }
      });
    }
    if (path === "/phone.apk" || path === "/tqd-kids-phone.apk" || path === "/download/phone-kids.apk") {
      return new Response(null, {
        status: 302,
        headers: {
          "Location": `${githubRawBase}/tqd-kids-phone.apk`,
          "Cache-Control": "no-store"
        }
      });
    }
    if (path === "/api/app/latest") {
      return jsonResp({ ok: true, release: phoneReleaseInfo, phone: phoneReleaseInfo, tablet: tabletReleaseInfo });
    }
    if (path === "/tablet.apk" || path === "/apk" || path === "/tqd-tablet-guard.apk" || path === "/download/guard.apk") {
      return new Response(null, {
        status: 302,
        headers: {
          "Location": `${githubRawBase}/tqd-tablet-guard.apk`,
          "Cache-Control": "no-store"
        }
      });
    }
    if (path === "/tv.apk" || path === "/tqd-tv-launcher.apk" || path === "/download/tv-launcher.apk") {
      return Response.redirect(`${githubRawBase}/tqd-tv-launcher-android6.apk`, 302);
    }
    if (path === "/huongdan.html" || path === "/huongdan" || path === "/guide") {
      return new Response(HUONGDAN_PAGE, {
        headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "public, max-age=300" }
      });
    }

    const db = env && env.tqd_parental_db;
    if (path.startsWith("/api/") && db) {
      try {
        await ensureDb(db);
        const now = Date.now();

        // 1. POST /api/auth/register
        if (path === "/api/auth/register" && request.method === "POST") {
          const body = await request.json();
          const username = String(body.username || "").trim().toLowerCase();
          const password = String(body.password || "").trim();
          const displayName = String(body.displayName || "Bố Mẹ").trim() || "Bố Mẹ";
          const defaultPin = /^\d{4,6}$/.test(String(body.defaultPin || "").trim()) ? String(body.defaultPin).trim() : "1601";
          const email = String(body.email || "").trim().slice(0, 120);
          const phone = String(body.phone || "").trim().slice(0, 30);
          const pairingCode = String(body.pairingCode || "").replace(/\D/g, "");

          if (username.length < 3 || !/^[a-z0-9._-]+$/.test(username)) {
            return jsonResp({ ok: false, error: "Tên đăng nhập tối thiểu 3 ký tự (chữ cái không dấu, số, ., _, -)" }, 400);
          }
          if (password.length < 4) {
            return jsonResp({ ok: false, error: "Mật khẩu phải có ít nhất 4 ký tự" }, 400);
          }

          const existing = await db.prepare("SELECT id FROM users WHERE username = ?1").bind(username).first();
          if (existing) {
            return jsonResp({ ok: false, error: "Tên tài khoản này đã tồn tại, vui lòng đăng nhập hoặc chọn tên khác!" }, 409);
          }

          const countRow = await db.prepare("SELECT COUNT(*) AS cnt FROM users").first();
          const isFirstUser = !countRow || Number(countRow.cnt) === 0;
          const role = (isFirstUser || username === "dungtq" || username === "admin") ? "admin" : "user";
          const trialEnd = now + TRIAL_DAYS * DAY_MS;
          const planStatus = role === "admin" ? "admin" : "trial";
          const passHash = await hashPassword(password);

          const ins = await db.prepare(
            `INSERT INTO users (username, password_hash, display_name, default_pin, email, phone, role, plan_status, trial_started_at, trial_ends_at, license_expires_at, created_at)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, 0, ?9)`
          ).bind(username, passHash, displayName, defaultPin, email, phone, role, planStatus, now, trialEnd).run();
          const userId = ins.meta.last_row_id;

          if (role === "admin") {
            await db.prepare(
              "UPDATE devices SET owner_user_id = ?1, pin_code = ?2 WHERE owner_user_id IS NULL AND device_id IN ('50a009620752', 'tablet01')"
            ).bind(userId, defaultPin).run();
          }

          let pairedDevice = null;
          if (pairingCode.length === 6) {
            const devRow = await db.prepare("SELECT * FROM devices WHERE pairing_code = ?1").bind(pairingCode).first();
            if (!devRow && body.fallbackDeviceId) {
              const fbId = String(body.fallbackDeviceId).trim();
              const fbType = ["tv", "tablet", "phone"].includes(body.fallbackDeviceType) ? body.fallbackDeviceType : "tablet";
              const fbModel = String(body.fallbackModel || (fbType === "tv" ? "Android TV" : "Thiết bị Android")).trim();
              const devTok = randomToken();
              await db.prepare(
                `INSERT OR IGNORE INTO devices (device_id, pairing_code, owner_user_id, device_name, device_type, app_flavor, model, pin_code, device_token, last_seen_at, created_at)
                 VALUES (?1, ?2, ?3, ?4, ?5, 'guard', ?6, ?7, ?8, ?9, ?9)`
              ).bind(fbId, pairingCode, userId, fbModel, fbType, fbModel, defaultPin, devTok, now).run();
            } else if (devRow) {
              await db.prepare(
                "UPDATE devices SET owner_user_id = ?1, pin_code = ?2, last_seen_at = ?3 WHERE pairing_code = ?4"
              ).bind(userId, defaultPin, now, pairingCode).run();
            }
            pairedDevice = await db.prepare(
              "SELECT device_id AS deviceId, pairing_code AS pairingCode, device_name AS deviceName, device_type AS deviceType, app_flavor AS appFlavor, model FROM devices WHERE pairing_code = ?1"
            ).bind(pairingCode).first();
          }

          const token = randomToken();
          await db.prepare(
            "INSERT INTO sessions (token, user_id, created_at, expires_at) VALUES (?1, ?2, ?3, ?4)"
          ).bind(token, userId, now, now + 90 * DAY_MS).run();

          const userRow = await db.prepare("SELECT * FROM users WHERE id = ?1").bind(userId).first();
          const devices = await listDevicesForUser(db, userId);
          return jsonResp({
            ok: true,
            token,
            user: sanitizeUser(userRow),
            subscription: computeSubscription(userRow, now),
            pairedDevice,
            devices
          });
        }

        // 2. POST /api/auth/login
        if (path === "/api/auth/login" && request.method === "POST") {
          const body = await request.json();
          const username = String(body.username || "").trim().toLowerCase();
          const password = String(body.password || "").trim();

          const userRow = await db.prepare("SELECT * FROM users WHERE username = ?1").bind(username).first();
          if (!userRow) {
            return jsonResp({ ok: false, error: "Sai tên đăng nhập hoặc mật khẩu!" }, 401);
          }
          const check = await verifyPassword(username, password, userRow.password_hash);
          if (!check.ok) {
            return jsonResp({ ok: false, error: "Sai tên đăng nhập hoặc mật khẩu!" }, 401);
          }

          const subscription = computeSubscription(userRow, now);
          if (check.upgradeHash) {
            await db.prepare("UPDATE users SET password_hash = ?1, plan_status = ?2 WHERE id = ?3")
              .bind(check.upgradeHash, subscription.status, userRow.id).run();
          } else if (userRow.plan_status !== subscription.status) {
            await db.prepare("UPDATE users SET plan_status = ?1 WHERE id = ?2")
              .bind(subscription.status, userRow.id).run();
          }

          const token = randomToken();
          await db.prepare(
            "INSERT INTO sessions (token, user_id, created_at, expires_at) VALUES (?1, ?2, ?3, ?4)"
          ).bind(token, userRow.id, now, now + 90 * DAY_MS).run();

          const devices = await listDevicesForUser(db, userRow.id);
          return jsonResp({
            ok: true,
            token,
            user: sanitizeUser(userRow),
            subscription,
            devices
          });
        }

        // 3. POST /api/auth/logout
        if (path === "/api/auth/logout" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (sess) {
            await db.prepare("DELETE FROM sessions WHERE token = ?1").bind(sess.token).run();
          }
          return jsonResp({ ok: true });
        }

        // 4. GET /api/me
        if (path === "/api/me" && request.method === "GET") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const devices = await listDevicesForUser(db, sess.row.id);
          return jsonResp({
            ok: true,
            user: sanitizeUser(sess.row),
            subscription: computeSubscription(sess.row, now),
            devices,
            latestRelease: phoneReleaseInfo,
            latestReleases: {
              phone: phoneReleaseInfo,
              tablet: tabletReleaseInfo
            }
          });
        }

        // 5. POST /api/auth/change-password
        if (path === "/api/auth/change-password" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const body = await request.json();
          const currentPassword = String(body.currentPassword || "").trim();
          const newPassword = String(body.newPassword || "").trim();
          if (newPassword.length < 4) {
            return jsonResp({ ok: false, error: "Mật khẩu mới phải có ít nhất 4 ký tự" }, 400);
          }
          const check = await verifyPassword(sess.row.username, currentPassword, sess.row.password_hash);
          if (!check.ok) {
            return jsonResp({ ok: false, error: "Mật khẩu hiện tại không đúng!" }, 400);
          }
          const newHash = await hashPassword(newPassword);
          await db.prepare("UPDATE users SET password_hash = ?1 WHERE id = ?2").bind(newHash, sess.row.id).run();
          return jsonResp({ ok: true });
        }

        // 5b. POST /api/profile/update
        if (path === "/api/profile/update" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const body = await request.json();
          const displayName = body.displayName !== undefined
            ? (String(body.displayName || "").trim().slice(0, 60) || "Bố Mẹ")
            : sess.row.display_name;
          const avatar = body.avatar !== undefined ? sanitizeAvatar(body.avatar) : (sess.row.avatar || "");
          const email = body.email !== undefined ? String(body.email || "").trim().slice(0, 120) : (sess.row.email || "");
          const phone = body.phone !== undefined ? String(body.phone || "").trim().slice(0, 30) : (sess.row.phone || "");

          await db.prepare(
            "UPDATE users SET display_name = ?1, avatar = ?2, email = ?3, phone = ?4 WHERE id = ?5"
          ).bind(displayName, avatar, email, phone, sess.row.id).run();

          const updated = await db.prepare("SELECT * FROM users WHERE id = ?1").bind(sess.row.id).first();
          return jsonResp({ ok: true, user: sanitizeUser(updated) });
        }

        // 6. GET /api/license/status
        if (path === "/api/license/status" && request.method === "GET") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          return jsonResp({ ok: true, subscription: computeSubscription(sess.row, now) });
        }

        // 7. POST /api/license/activate
        if (path === "/api/license/activate" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "Vui lòng đăng nhập lại!" }, 401);
          const body = await request.json();
          const key = String(body.licenseKey || "").trim().toUpperCase();
          if (!key || key.length < 8) {
            return jsonResp({ ok: false, error: "Vui lòng nhập mã Key kích hoạt hợp lệ!" }, 400);
          }
          if (Number(sess.row.license_expires_at) === -1 || sess.row.role === "admin") {
            return jsonResp({ ok: false, error: "Tài khoản của bạn đã có bản quyền Vĩnh viễn!" }, 400);
          }
          const keyRow = await db.prepare("SELECT * FROM license_keys WHERE license_key = ?1").bind(key).first();
          if (!keyRow) {
            return jsonResp({ ok: false, error: "Mã Key không tồn tại. Vui lòng kiểm tra lại từng ký tự!" }, 404);
          }
          if (keyRow.status === "revoked") {
            return jsonResp({ ok: false, error: "Mã Key này đã bị thu hồi!" }, 403);
          }
          if (keyRow.status !== "unused") {
            return jsonResp({ ok: false, error: "Mã Key này đã được sử dụng!" }, 409);
          }

          const claim = await db.prepare(
            "UPDATE license_keys SET status = 'used', used_by_user_id = ?1, used_at = ?2 WHERE license_key = ?3 AND status = 'unused'"
          ).bind(sess.row.id, now, key).run();
          if (!claim.meta || Number(claim.meta.changes || 0) !== 1) {
            return jsonResp({ ok: false, error: "Mã Key này vừa được sử dụng!" }, 409);
          }

          const days = Number(keyRow.duration_days);
          let newExpiry = -1;
          if (days !== -1) {
            const curLic = Number(sess.row.license_expires_at || 0);
            const curTrial = Number(sess.row.trial_ends_at || 0);
            const base = Math.max(now, curLic > now ? curLic : 0, curTrial > now ? curTrial : 0);
            newExpiry = base + days * DAY_MS;
          }
          await db.prepare(
            "UPDATE users SET plan_status = 'active', license_expires_at = ?1, active_license_key = ?2 WHERE id = ?3"
          ).bind(newExpiry, key, sess.row.id).run();

          const updatedUser = await db.prepare("SELECT * FROM users WHERE id = ?1").bind(sess.row.id).first();
          return jsonResp({
            ok: true,
            planType: keyRow.plan_type,
            subscription: computeSubscription(updatedUser, now)
          });
        }

        // 8. Admin Key & User Management
        if (path.startsWith("/api/admin/")) {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          if (sess.row.role !== "admin") {
            return jsonResp({ ok: false, error: "Chỉ tài khoản Quản trị viên mới có quyền thao tác mục này!" }, 403);
          }

          if (path === "/api/admin/keys" && request.method === "GET") {
            const { results } = await db.prepare(
              `SELECT k.license_key AS licenseKey, k.plan_type AS planType, k.duration_days AS durationDays,
                      k.max_devices AS maxDevices, k.status, k.used_at AS usedAt, k.note, k.created_at AS createdAt,
                      u.username AS usedByUsername
               FROM license_keys k LEFT JOIN users u ON k.used_by_user_id = u.id
               ORDER BY k.created_at DESC LIMIT 100`
            ).all();
            return jsonResp({ ok: true, keys: results || [] });
          }

          if (path === "/api/admin/keys/generate" && request.method === "POST") {
            const body = await request.json();
            const planType = PLAN_META[body.planType] ? body.planType : "30d";
            const count = Math.min(20, Math.max(1, parseInt(body.count || "1", 10) || 1));
            const note = String(body.note || "").trim().slice(0, 120);
            const meta = PLAN_META[planType];
            const created = [];
            for (let i = 0; i < count; i++) {
              const lk = generateLicenseKeyString();
              await db.prepare(
                `INSERT INTO license_keys (license_key, plan_type, duration_days, max_devices, status, created_by, note, created_at)
                 VALUES (?1, ?2, ?3, ?4, 'unused', ?5, ?6, ?7)`
              ).bind(lk, planType, meta.days, meta.maxDevices, sess.row.username, note, now + i).run();
              created.push({
                licenseKey: lk,
                planType,
                durationDays: meta.days,
                maxDevices: meta.maxDevices,
                status: "unused",
                note
              });
            }
            return jsonResp({ ok: true, keys: created });
          }

          if (path === "/api/admin/keys/revoke" && request.method === "POST") {
            const body = await request.json();
            const lk = String(body.licenseKey || "").trim().toUpperCase();
            if (!lk) return jsonResp({ ok: false, error: "missing_license_key" }, 400);
            await db.prepare("UPDATE license_keys SET status = 'revoked' WHERE license_key = ?1").bind(lk).run();
            await db.prepare("UPDATE users SET license_expires_at = 0, plan_status = 'expired' WHERE active_license_key = ?1").bind(lk).run();
            return jsonResp({ ok: true });
          }

          if (path === "/api/admin/users" && request.method === "GET") {
            const { results } = await db.prepare(
              `SELECT u.id, u.username, u.display_name AS displayName, u.avatar, u.email, u.phone, u.default_pin AS defaultPin,
                      u.role, u.plan_status AS planStatus,
                      u.trial_ends_at AS trialEndsAt, u.license_expires_at AS licenseExpiresAt,
                      u.active_license_key AS activeLicenseKey, u.created_at AS createdAt,
                      (SELECT COUNT(*) FROM devices d WHERE d.owner_user_id = u.id) AS deviceCount
               FROM users u ORDER BY u.created_at DESC LIMIT 100`
            ).all();
            return jsonResp({ ok: true, users: results || [] });
          }

          if (path === "/api/admin/users/grant" && request.method === "POST") {
            const body = await request.json();
            const targetId = parseInt(body.userId || "0", 10);
            const days = parseInt(body.days || "7", 10);
            const target = await db.prepare("SELECT * FROM users WHERE id = ?1").bind(targetId).first();
            if (!target) return jsonResp({ ok: false, error: "user_not_found" }, 404);
            if (days === -1) {
              await db.prepare("UPDATE users SET license_expires_at = -1, plan_status = 'active', active_license_key = 'ADMIN-GRANT' WHERE id = ?1").bind(targetId).run();
            } else {
              const cur = Math.max(now, Number(target.license_expires_at || 0) > now ? Number(target.license_expires_at) : 0, Number(target.trial_ends_at || 0) > now ? Number(target.trial_ends_at) : 0);
              const nextExp = cur + Math.max(1, days) * DAY_MS;
              await db.prepare("UPDATE users SET license_expires_at = ?1, plan_status = 'active' WHERE id = ?2").bind(nextExp, targetId).run();
            }
            return jsonResp({ ok: true });
          }

          if (path === "/api/admin/users/update" && request.method === "POST") {
            const body = await request.json();
            const targetId = parseInt(body.userId || "0", 10);
            const target = await db.prepare("SELECT * FROM users WHERE id = ?1").bind(targetId).first();
            if (!target) return jsonResp({ ok: false, error: "user_not_found" }, 404);

            const displayName = body.displayName !== undefined
              ? (String(body.displayName || "").trim().slice(0, 60) || "Bố Mẹ")
              : target.display_name;
            const avatar = body.avatar !== undefined ? sanitizeAvatar(body.avatar) : (target.avatar || "");
            const email = body.email !== undefined ? String(body.email || "").trim().slice(0, 120) : (target.email || "");
            const phone = body.phone !== undefined ? String(body.phone || "").trim().slice(0, 30) : (target.phone || "");
            let role = target.role || "user";
            if (body.role === "admin" || body.role === "user") {
              if (Number(targetId) !== Number(sess.row.id) || body.role === "admin") {
                role = body.role;
              }
            }
            let defaultPin = target.default_pin || "1601";
            let pinChanged = false;
            if (body.defaultPin !== undefined && /^\d{4,6}$/.test(String(body.defaultPin).trim())) {
              const cleanPin = String(body.defaultPin).trim();
              if (cleanPin !== defaultPin) {
                defaultPin = cleanPin;
                pinChanged = true;
              }
            }

            await db.prepare(
              "UPDATE users SET display_name = ?1, avatar = ?2, email = ?3, phone = ?4, role = ?5, default_pin = ?6 WHERE id = ?7"
            ).bind(displayName, avatar, email, phone, role, defaultPin, targetId).run();

            if (pinChanged) {
              await db.prepare("UPDATE devices SET pin_code = ?1 WHERE owner_user_id = ?2").bind(defaultPin, targetId).run();
              const targetDevs = await listDevicesForUser(db, targetId);
              for (const d of targetDevs) {
                await enqueueCommand(db, d.deviceId, "update_pin", { newPin: defaultPin });
              }
            }

            const updated = await db.prepare("SELECT * FROM users WHERE id = ?1").bind(targetId).first();
            return jsonResp({ ok: true, user: sanitizeUser(updated) });
          }
        }

        // 9. POST /api/device/register-code (Called by TV / Tablet / Phone APK)
        if (path === "/api/device/register-code" && request.method === "POST") {
          const body = await request.json();
          const deviceId = String(body.deviceId || "").trim();
          if (!deviceId) {
            return jsonResp({ ok: false, error: "missing_deviceId" }, 400);
          }
          let reqCode = String(body.pairingCode || "").replace(/\D/g, "");
          if (reqCode.length !== 6) {
            reqCode = deterministicCode(deviceId);
          }
          const devType = ["tv", "tablet", "phone"].includes(body.deviceType) ? body.deviceType : "tablet";
          const appFlavor = ["launcher", "guard", "phone-kids"].includes(body.appFlavor) ? body.appFlavor : "guard";
          const defaultLabel = devType === "tv" ? "Android TV" : (devType === "phone" ? "Điện thoại" : "Máy tính bảng");
          const model = String(body.model || defaultLabel).trim();
          const legacyId = String(body.legacyId || "").trim();

          let row = await db.prepare("SELECT * FROM devices WHERE device_id = ?1").bind(deviceId).first();
          let devToken = "";
          if (!row) {
            let inheritedOwner = null;
            let inheritedPin = "1601";
            if (legacyId) {
              const legRow = await db.prepare("SELECT * FROM devices WHERE device_id = ?1").bind(legacyId).first();
              if (legRow && legRow.owner_user_id) {
                inheritedOwner = legRow.owner_user_id;
                inheritedPin = legRow.pin_code || "1601";
              }
            }
            const codeConflict = await db.prepare("SELECT device_id FROM devices WHERE pairing_code = ?1").bind(reqCode).first();
            if (codeConflict && codeConflict.device_id !== deviceId) {
              reqCode = String(100000 + Math.floor(Math.random() * 899999)).padStart(6, "0");
            }
            devToken = randomToken();
            const prefix = devType === "tv" ? "Tivi " : (devType === "phone" ? "Điện thoại " : "MTB ");
            const defaultName = model.startsWith("Tivi") || model.startsWith("Điện") ? model : (prefix + model);
            await db.prepare(
              `INSERT INTO devices (device_id, pairing_code, owner_user_id, device_name, device_type, app_flavor, model, pin_code, device_token, last_seen_at, created_at)
               VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?10)`
            ).bind(deviceId, reqCode, inheritedOwner, defaultName, devType, appFlavor, model, inheritedPin, devToken, now).run();
            row = await db.prepare("SELECT * FROM devices WHERE device_id = ?1").bind(deviceId).first();
          } else {
            devToken = row.device_token || randomToken();
            await db.prepare(
              "UPDATE devices SET device_type = ?1, app_flavor = ?2, model = ?3, device_token = ?4, last_seen_at = ?5 WHERE device_id = ?6"
            ).bind(devType, appFlavor, model, devToken, now, deviceId).run();
          }

          let ownerName = "";
          let ownerAvatar = "";
          if (row && row.owner_user_id) {
            const ownerRow = await db.prepare("SELECT display_name, avatar FROM users WHERE id = ?1").bind(row.owner_user_id).first();
            if (ownerRow) {
              ownerName = ownerRow.display_name || "Bố Mẹ";
              ownerAvatar = ownerRow.avatar || "";
            }
          }

          return jsonResp({
            ok: true,
            deviceId: row.device_id,
            pairingCode: row.pairing_code,
            deviceToken: devToken,
            paired: !!(row && row.owner_user_id),
            ownerName,
            ownerAvatar,
            deviceName: row ? row.device_name : model,
            childName: row ? (row.child_name || "") : "",
            childAvatar: row ? (row.child_avatar || "") : "",
            pinCode: row ? row.pin_code : "1601"
          });
        }

        // 10. GET /api/device/pair-status
        if (path === "/api/device/pair-status" && request.method === "GET") {
          const deviceId = (url.searchParams.get("deviceId") || "").trim();
          const code = (url.searchParams.get("pairingCode") || "").trim();
          const row = deviceId
            ? await db.prepare("SELECT * FROM devices WHERE device_id = ?1").bind(deviceId).first()
            : await db.prepare("SELECT * FROM devices WHERE pairing_code = ?1").bind(code).first();
          if (!row) return jsonResp({ ok: false, paired: false });

          let ownerName = "";
          let ownerAvatar = "";
          if (row.owner_user_id) {
            const ownerRow = await db.prepare("SELECT display_name, avatar FROM users WHERE id = ?1").bind(row.owner_user_id).first();
            if (ownerRow) {
              ownerName = ownerRow.display_name || "Bố Mẹ";
              ownerAvatar = ownerRow.avatar || "";
            }
          }
          return jsonResp({
            ok: true,
            deviceId: row.device_id,
            pairingCode: row.pairing_code,
            paired: !!row.owner_user_id,
            ownerName,
            ownerAvatar,
            deviceName: row.device_name,
            childName: row.child_name || "",
            childAvatar: row.child_avatar || "",
            pinCode: row.pin_code
          });
        }

        // 11. POST /api/devices/pair
        if (path === "/api/devices/pair" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "Vui lòng đăng nhập lại!" }, 401);
          const sub = computeSubscription(sess.row, now);
          if (!sub.active) {
            return jsonResp({ ok: false, code: "subscription_expired", error: "Tài khoản đã hết hạn dùng thử 7 ngày. Vui lòng nhập Key kích hoạt để ghép thiết bị!" }, 402);
          }

          const body = await request.json();
          const code = String(body.pairingCode || "").replace(/\D/g, "");
          if (code.length !== 6) {
            return jsonResp({ ok: false, error: "Mã ghép nối phải gồm đúng 6 chữ số!" }, 400);
          }
          const customName = String(body.deviceName || "").trim();
          const customType = ["tv", "tablet", "phone"].includes(body.deviceType) ? body.deviceType : "";

          const existingOwned = await listDevicesForUser(db, sess.row.id);
          let row = await db.prepare("SELECT * FROM devices WHERE pairing_code = ?1").bind(code).first();
          if (row && Number(row.owner_user_id) !== Number(sess.row.id) && existingOwned.length >= sub.maxDevices) {
            return jsonResp({ ok: false, error: `Gói hiện tại hỗ trợ tối đa ${sub.maxDevices} thiết bị. Vui lòng nâng cấp hoặc gỡ bớt thiết bị cũ!` }, 403);
          }
          if (!row && !body.fallbackDeviceId && existingOwned.length >= sub.maxDevices) {
            return jsonResp({ ok: false, error: `Gói hiện tại hỗ trợ tối đa ${sub.maxDevices} thiết bị!` }, 403);
          }

          if (!row && body.fallbackDeviceId) {
            const fbId = String(body.fallbackDeviceId).trim();
            const fbType = ["tv", "tablet", "phone"].includes(body.fallbackDeviceType) ? body.fallbackDeviceType : (customType || "tablet");
            const fbModel = String(body.fallbackModel || (fbType === "tv" ? "Android TV" : "Thiết bị Android")).trim();
            const fbFlavor = ["launcher", "guard", "phone-kids"].includes(body.fallbackAppFlavor) ? body.fallbackAppFlavor : "guard";
            const finalName = customName || fbModel;
            const devTok = randomToken();
            await db.prepare(
              `INSERT OR REPLACE INTO devices (device_id, pairing_code, owner_user_id, device_name, device_type, app_flavor, model, pin_code, device_token, last_seen_at, created_at)
               VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?10)`
            ).bind(fbId, code, sess.row.id, finalName, fbType, fbFlavor, fbModel, sess.row.default_pin, devTok, now).run();
          } else if (row) {
            const newName = customName || row.device_name;
            const newType = customType || row.device_type;
            await db.prepare(
              "UPDATE devices SET owner_user_id = ?1, device_name = ?2, device_type = ?3, pin_code = ?4, last_seen_at = ?5 WHERE pairing_code = ?6"
            ).bind(sess.row.id, newName, newType, sess.row.default_pin, now, code).run();
          } else {
            return jsonResp({
              ok: false,
              error: `Không tìm thấy thiết bị có mã ${code}. Hãy đảm bảo ứng dụng TQD KidGuard đang mở và có kết nối Internet!`
            }, 404);
          }

          const pairedDevice = await db.prepare(
            "SELECT device_id AS deviceId, pairing_code AS pairingCode, device_name AS deviceName, device_type AS deviceType, app_flavor AS appFlavor, model FROM devices WHERE pairing_code = ?1"
          ).bind(code).first();
          const devices = await listDevicesForUser(db, sess.row.id);
          return jsonResp({ ok: true, pairedDevice, devices });
        }

        // 12. POST /api/devices/update
        if (path === "/api/devices/update" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const body = await request.json();

          if (body.defaultPin && /^\d{4,6}$/.test(String(body.defaultPin).trim())) {
            const cleanPin = String(body.defaultPin).trim();
            await db.batch([
              db.prepare("UPDATE users SET default_pin = ?1 WHERE id = ?2").bind(cleanPin, sess.row.id),
              db.prepare("UPDATE devices SET pin_code = ?1 WHERE owner_user_id = ?2").bind(cleanPin, sess.row.id)
            ]);
            const owned = await listDevicesForUser(db, sess.row.id);
            for (const d of owned) {
              await enqueueCommand(db, d.deviceId, "update_pin", { newPin: cleanPin });
            }
          }

          if (body.deviceId) {
            const devId = String(body.deviceId).trim();
            const devRow = await db.prepare("SELECT * FROM devices WHERE device_id = ?1 AND owner_user_id = ?2").bind(devId, sess.row.id).first();
            if (devRow) {
              const nm = body.deviceName !== undefined ? (String(body.deviceName || "").trim().slice(0, 60) || devRow.device_name) : devRow.device_name;
              const fl = ["launcher", "guard", "phone-kids"].includes(body.appFlavor) ? body.appFlavor : devRow.app_flavor;
              const cName = body.childName !== undefined ? String(body.childName || "").trim().slice(0, 60) : (devRow.child_name || "");
              const cAvatar = body.childAvatar !== undefined ? sanitizeAvatar(body.childAvatar) : (devRow.child_avatar || "");
              await db.prepare(
                "UPDATE devices SET device_name = ?1, app_flavor = ?2, child_name = ?3, child_avatar = ?4 WHERE device_id = ?5"
              ).bind(nm, fl, cName, cAvatar, devId).run();
            }
          }

          const devices = await listDevicesForUser(db, sess.row.id);
          return jsonResp({ ok: true, devices });
        }

        // 13. POST /api/devices/unpair
        if (path === "/api/devices/unpair" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const body = await request.json();
          const devId = String(body.deviceId || "").trim();
          if (devId) {
            await db.prepare("UPDATE devices SET owner_user_id = NULL WHERE device_id = ?1 AND owner_user_id = ?2").bind(devId, sess.row.id).run();
          }
          const devices = await listDevicesForUser(db, sess.row.id);
          return jsonResp({ ok: true, devices });
        }

        // 14. POST /api/device/sync (Android Phone / Tablet Telemetry & Command Pull)
        if (path === "/api/device/sync" && request.method === "POST") {
          const body = await request.json();
          const deviceId = String(body.deviceId || "").trim();
          const deviceToken = String(body.deviceToken || request.headers.get("X-Device-Token") || "").trim();
          if (!deviceId) return jsonResp({ ok: false, error: "missing_deviceId" }, 400);

          const authRes = await verifyDeviceAuth(db, deviceId, deviceToken);
          if (!authRes.ok) return jsonResp({ ok: false, error: authRes.error }, authRes.status);
          const row = authRes.row;

          const cmdRes = await db.prepare(
            "SELECT id, command_type AS commandType, payload_json AS payloadJson, created_at AS createdAt FROM device_commands WHERE device_id = ?1 AND status = 'pending' ORDER BY id ASC LIMIT 20"
          ).bind(deviceId).all();
          const pendingCmds = cmdRes.results || [];
          const hasPendingQuotaCmd = pendingCmds.some(c =>
            c.commandType === "set_remaining_time" || c.commandType === "grant_time" || c.commandType === "reward_time"
          );

          const battery = typeof body.batteryLevel === "number" ? Math.max(-1, Math.min(100, Math.round(body.batteryLevel))) : Number(row.battery_level ?? -1);
          const isLocked = hasPendingQuotaCmd
            ? Number(row.is_locked || 0)
            : (typeof body.isLocked === "boolean" ? (body.isLocked ? 1 : 0) : Number(row.is_locked || 0));
          const usedTodayMin = typeof body.usedTodayMin === "number" ? Math.max(0, Math.round(body.usedTodayMin)) : Number(row.used_today_min || 0);
          const prevRuntime = safeJsonParse(row.runtime_json, {});

          let nextRemainingSec;
          if (hasPendingQuotaCmd && typeof prevRuntime.remainingSec === "number") {
            nextRemainingSec = Math.max(0, Math.round(prevRuntime.remainingSec));
          } else if (typeof body.remainingSec === "number") {
            nextRemainingSec = Math.max(0, Math.min(86400, Math.round(body.remainingSec)));
          } else if (typeof prevRuntime.remainingSec === "number") {
            nextRemainingSec = Math.max(0, Math.round(prevRuntime.remainingSec));
          } else {
            nextRemainingSec = Math.max(0, (Number(row.daily_limit_min ?? 120) - usedTodayMin) * 60);
          }

          let ownerRow = null;
          let ownerName = "";
          let ownerAvatar = "";
          let subscriptionActive = false;
          let subscriptionStatus = "unpaired";
          if (row.owner_user_id) {
            ownerRow = await db.prepare("SELECT * FROM users WHERE id = ?1").bind(row.owner_user_id).first();
            if (ownerRow) {
              ownerName = ownerRow.display_name || "Bố Mẹ";
              ownerAvatar = ownerRow.avatar || "";
              const sub = computeSubscription(ownerRow, now);
              subscriptionActive = sub.active;
              subscriptionStatus = sub.status;
            }
          }

          const nextKioskHealth = sanitizeKioskHealth(
            body.kioskHealth,
            prevRuntime.kioskHealth,
            body.canInstallUpdates,
            prevRuntime.canInstallUpdates
          );
          let lastTamperAlertAt = Number(prevRuntime.lastTamperAlertAt || 0);
          let lastTamperAlertCount = Number(prevRuntime.lastTamperAlertCount || 0);
          if (nextKioskHealth && ownerRow && ownerRow.telegram_bot_token && ownerRow.telegram_chat_id) {
            const curEscapes = Number(nextKioskHealth.escapeAttemptsToday || 0);
            const prevEscapes = Number((prevRuntime.kioskHealth && prevRuntime.kioskHealth.escapeAttemptsToday) || 0);
            const baseline = (curEscapes < prevEscapes || curEscapes < lastTamperAlertCount) ? 0 : lastTamperAlertCount;
            if (curEscapes > 0 && (curEscapes - baseline) >= 3 && (now - lastTamperAlertAt) >= 600000) {
              const devTitle = escapeHtml(row.child_name ? `${row.child_name} (${row.device_name})` : row.device_name);
              const attemptLine = nextKioskHealth.lastEscapeAttempt
                ? `• Thao tác gần nhất: <code>${escapeHtml(nextKioskHealth.lastEscapeAttempt)}</code>`
                : "";
              const tamperMsg = [
                `🚨 <b>Cảnh báo vượt rào Kiosk trên ${devTitle}</b>`,
                `• Số lần thử thoát hôm nay: <b>${curEscapes}</b> lần`,
                attemptLine,
                `👉 Kiểm tra trạng thái Khiên Chống Thoát tại <a href="${publicBaseUrl}">${escapeHtml(publicHost)}</a>.`
              ].filter(Boolean).join("\n");
              await sendTelegramAlert(ownerRow.telegram_bot_token, ownerRow.telegram_chat_id, tamperMsg);
              lastTamperAlertAt = now;
              lastTamperAlertCount = curEscapes;
            }
          }

          const nextRuntime = {
            remainingSec: nextRemainingSec,
            usedActiveMin: typeof body.usedActiveMin === "number" ? Math.max(0, Math.round(body.usedActiveMin)) : Number(prevRuntime.usedActiveMin || 0),
            screenOn: typeof body.screenOn === "boolean" ? body.screenOn : (prevRuntime.screenOn !== undefined ? !!prevRuntime.screenOn : true),
            currentApp: String(body.currentApp ?? prevRuntime.currentApp ?? "").slice(0, 140),
            currentAppLabel: String(body.currentAppLabel ?? prevRuntime.currentAppLabel ?? "").slice(0, 80),
            currentAppCategory: String(body.currentAppCategory ?? prevRuntime.currentAppCategory ?? "").slice(0, 30),
            currentAppSessionSec: typeof body.currentAppSessionSec === "number" ? Math.max(0, Math.round(body.currentAppSessionSec)) : Number(prevRuntime.currentAppSessionSec || 0),
            recentActivity: Array.isArray(body.recentActivity) ? sanitizeRecentActivity(body.recentActivity) : (prevRuntime.recentActivity || []),
            appVersionCode: typeof body.appVersionCode === "number" ? Math.max(0, Math.round(body.appVersionCode)) : Number(prevRuntime.appVersionCode || 0),
            appVersionName: String(body.appVersionName ?? prevRuntime.appVersionName ?? "").slice(0, 24),
            canInstallUpdates: typeof body.canInstallUpdates === "boolean" ? body.canInstallUpdates : !!prevRuntime.canInstallUpdates,
            updateStatus: String(body.updateStatus ?? prevRuntime.updateStatus ?? "").slice(0, 80),
            bonusTodayMin: typeof body.bonusTodayMin === "number" ? body.bonusTodayMin : Number(prevRuntime.bonusTodayMin || 0),
            parentMode: typeof body.parentMode === "boolean" ? body.parentMode : !!prevRuntime.parentMode,
            installedApps: Array.isArray(body.installedApps) ? body.installedApps.slice(0, 80) : (prevRuntime.installedApps || []),
            ...(nextKioskHealth ? { kioskHealth: nextKioskHealth } : {}),
            ...(lastTamperAlertAt > 0 ? { lastTamperAlertAt, lastTamperAlertCount } : {}),
            syncedAt: now
          };

          await db.prepare(
            "UPDATE devices SET battery_level = ?1, is_locked = ?2, used_today_min = ?3, runtime_json = ?4, last_seen_at = ?5 WHERE device_id = ?6"
          ).bind(battery, isLocked, usedTodayMin, JSON.stringify(nextRuntime), now, deviceId).run();

          const dayKey = /^\d{4}-\d{2}-\d{2}$/.test(String(body.dayKey || "")) ? String(body.dayKey) : formatDayKey(now);
          if (Array.isArray(body.apps)) {
            const stmts = [];
            for (const a of body.apps.slice(0, 50)) {
              const pkg = String(a && a.pkg ? a.pkg : "").trim();
              if (!pkg) continue;
              const label = String(a.label || pkg).trim().slice(0, 80);
              const mins = Math.max(0, Math.round(Number(a.minutes || 0)));
              stmts.push(
                db.prepare(
                  `INSERT INTO usage_daily (device_id, day_key, package_name, app_label, minutes, updated_at)
                   VALUES (?1, ?2, ?3, ?4, ?5, ?6)
                   ON CONFLICT(device_id, day_key, package_name) DO UPDATE SET app_label = excluded.app_label, minutes = excluded.minutes, updated_at = excluded.updated_at`
                ).bind(deviceId, dayKey, pkg, label, mins, now)
              );
            }
            if (stmts.length > 0) await db.batch(stmts);
          }

          if (pendingCmds.length > 0) {
            const markStmts = pendingCmds.map(c =>
              db.prepare("UPDATE device_commands SET status = 'delivered', delivered_at = ?1 WHERE id = ?2").bind(now, c.id)
            );
            await db.batch(markStmts);
          }

          await purgeExpiredPendingRequests(db, now);

          const latestReq = await db.prepare(
            "SELECT id, request_type AS requestType, requested_minutes AS requestedMinutes, status, granted_minutes AS grantedMinutes, parent_note AS parentNote, created_at AS createdAt, resolved_at AS resolvedAt FROM access_requests WHERE device_id = ?1 ORDER BY id DESC LIMIT 1"
          ).bind(deviceId).first();

          const rwRes = await db.prepare(
            `SELECT r.id, r.title, r.bonus_minutes AS bonusMinutes,
                    EXISTS(SELECT 1 FROM proof_submissions p WHERE p.reward_id = r.id AND p.device_id = r.device_id AND p.status = 'pending') AS hasPendingProof
             FROM rewards r WHERE r.device_id = ?1 AND r.status = 'open' ORDER BY r.id DESC LIMIT 10`
          ).bind(deviceId).all();

          const pol = mergePolicy(row.policy_json);
          const quizAgg = await db.prepare(
            `SELECT COALESCE(SUM(bonus_minutes), 0) AS earnedMin,
                    COUNT(*) AS attemptsToday
             FROM quiz_attempts WHERE device_id = ?1 AND day_key = ?2`
          ).bind(deviceId, dayKey).first();
          const starsAgg = await db.prepare(
            "SELECT COALESCE(SUM(stars_earned), 0) AS starsTotal FROM quiz_attempts WHERE device_id = ?1"
          ).bind(deviceId).first();
          const lastAttempt = await db.prepare(
            "SELECT passed, created_at AS createdAt FROM quiz_attempts WHERE device_id = ?1 ORDER BY id DESC LIMIT 1"
          ).bind(deviceId).first();
          const cooldownUntilMs = (lastAttempt && Number(lastAttempt.passed) === 0)
            ? Math.max(0, Number(lastAttempt.createdAt || 0) + pol.quizFailCooldownMin * 60000)
            : 0;
          const pendingProofRow = await db.prepare(
            "SELECT COUNT(*) AS cnt FROM proof_submissions WHERE device_id = ?1 AND status = 'pending'"
          ).bind(deviceId).first();

          return jsonResp({
            ok: true,
            paired: !!row.owner_user_id,
            ownerName,
            ownerAvatar,
            deviceName: row.device_name,
            childName: row.child_name || "",
            childAvatar: row.child_avatar || "",
            pinCode: row.pin_code || "1601",
            dailyLimitMin: Number(row.daily_limit_min ?? 120),
            policy: pol,
            subscriptionActive,
            subscriptionStatus,
            latestRelease: releaseInfoForType(row.device_type),
            commands: pendingCmds.map(c => ({
              id: c.id,
              commandType: c.commandType,
              payload: safeJsonParse(c.payloadJson, {}),
              createdAt: c.createdAt
            })),
            latestRequest: latestReq || null,
            openRewards: (rwRes.results || []).map(rw => ({
              id: rw.id,
              title: rw.title,
              bonusMinutes: Number(rw.bonusMinutes || 15),
              hasPendingProof: !!rw.hasPendingProof
            })),
            quizToday: {
              earnedMin: Number(quizAgg ? quizAgg.earnedMin : 0),
              capMin: pol.quizDailyCapMinutes,
              attemptsToday: Number(quizAgg ? quizAgg.attemptsToday : 0),
              starsTotal: Number(starsAgg ? starsAgg.starsTotal : 0),
              cooldownUntilMs: cooldownUntilMs > now ? cooldownUntilMs : 0
            },
            pendingProofsCount: Number(pendingProofRow ? pendingProofRow.cnt : 0)
          });
        }

        // 15. POST /api/device/request-access (Child requests more time / unlock)
        if (path === "/api/device/request-access" && request.method === "POST") {
          const body = await request.json();
          const deviceId = String(body.deviceId || "").trim();
          const deviceToken = String(body.deviceToken || request.headers.get("X-Device-Token") || "").trim();
          if (!deviceId) return jsonResp({ ok: false, error: "missing_deviceId" }, 400);

          const authRes = await verifyDeviceAuth(db, deviceId, deviceToken);
          if (!authRes.ok) return jsonResp({ ok: false, error: authRes.error }, authRes.status);
          const dev = authRes.row;
          if (!dev.owner_user_id) {
            return jsonResp({ ok: false, error: "device_not_paired" }, 400);
          }

          const requestType = ["more_time", "unlock", "open_app"].includes(body.requestType) ? body.requestType : "more_time";
          const packageName = String(body.packageName || "").trim().slice(0, 120);
          const appLabel = String(body.appLabel || "").trim().slice(0, 80);
          const requestedMinutes = Math.min(180, Math.max(5, parseInt(body.requestedMinutes || "15", 10) || 15));
          const reason = String(body.reason || "Xin bố mẹ cho thêm thời gian").trim().slice(0, 200);

          await purgeExpiredPendingRequests(db, now);

          const existing = await db.prepare(
            "SELECT * FROM access_requests WHERE device_id = ?1 AND status = 'pending' ORDER BY id DESC LIMIT 1"
          ).bind(deviceId).first();

          const ownerRow = await db.prepare("SELECT telegram_bot_token, telegram_chat_id FROM users WHERE id = ?1").bind(dev.owner_user_id).first();
          const devTitle = dev.child_name ? `${dev.child_name} (${dev.device_name})` : dev.device_name;
          let telegramSent = false;

          if (existing) {
            const nextAttempts = Number(existing.attempt_count || 1) + 1;
            const lastNotifiedAt = Number(existing.last_attempt_at || existing.created_at || 0);
            await db.prepare(
              `UPDATE access_requests
               SET request_type = ?1, package_name = ?2, app_label = ?3, requested_minutes = ?4,
                   reason = ?5, attempt_count = ?6, last_attempt_at = ?7
               WHERE id = ?8`
            ).bind(requestType, packageName, appLabel, requestedMinutes, reason, nextAttempts, now, existing.id).run();

            if (ownerRow && ownerRow.telegram_bot_token && ownerRow.telegram_chat_id && (now - lastNotifiedAt >= 180000)) {
              const msg = [
                `🔔 <b>${devTitle} vẫn đang chờ duyệt (bấm ${nextAttempts} lần)</b>`,
                `• Yêu cầu: ${requestType === "unlock" ? "Xin mở khóa máy" : ("Xin thêm " + requestedMinutes + " phút")}`,
                appLabel ? `• Ứng dụng: ${appLabel}` : "",
                `• Lý do: ${reason}`,
                `👉 Mở <a href="${publicBaseUrl}">${escapeHtml(publicHost)}</a> để Duyệt hoặc Từ chối.`
              ].filter(Boolean).join("\n");
              const tg = await sendTelegramAlert(ownerRow.telegram_bot_token, ownerRow.telegram_chat_id, msg);
              telegramSent = tg.ok;
            }

            return jsonResp({
              ok: true,
              requestId: existing.id,
              deduplicated: true,
              attemptCount: nextAttempts,
              expiresAt: Number(existing.created_at) + REQUEST_TTL_MS,
              status: "pending",
              telegramSent
            });
          }

          const ins = await db.prepare(
            `INSERT INTO access_requests (device_id, owner_user_id, request_type, package_name, app_label, requested_minutes, reason, status, attempt_count, last_attempt_at, created_at)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, 'pending', 1, ?8, ?8)`
          ).bind(deviceId, dev.owner_user_id, requestType, packageName, appLabel, requestedMinutes, reason, now).run();

          if (ownerRow && ownerRow.telegram_bot_token && ownerRow.telegram_chat_id) {
            const msg = [
              `🔔 <b>Yêu cầu mới từ ${devTitle}</b>`,
              `• Loại: ${requestType === "unlock" ? "Xin mở khóa máy" : ("Xin thêm " + requestedMinutes + " phút")}`,
              appLabel ? `• Ứng dụng: ${appLabel}` : "",
              `• Lý do: ${reason}`,
              `👉 Mở <a href="${publicBaseUrl}">${escapeHtml(publicHost)}</a> để Duyệt hoặc Từ chối ngay.`
            ].filter(Boolean).join("\n");
            const tg = await sendTelegramAlert(ownerRow.telegram_bot_token, ownerRow.telegram_chat_id, msg);
            telegramSent = tg.ok;
          }

          return jsonResp({
            ok: true,
            requestId: ins.meta.last_row_id,
            deduplicated: false,
            attemptCount: 1,
            expiresAt: now + REQUEST_TTL_MS,
            status: "pending",
            telegramSent
          });
        }

        // 16. GET /api/requests, POST /api/requests/clear-pending & POST /api/requests/resolve
        if (path === "/api/requests" && request.method === "GET") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          await purgeExpiredPendingRequests(db, now);
          const { results } = await db.prepare(
            `SELECT r.id, r.device_id AS deviceId, d.device_name AS deviceName, d.device_type AS deviceType,
                    d.child_name AS childName, d.child_avatar AS childAvatar,
                    r.request_type AS requestType, r.package_name AS packageName, r.app_label AS appLabel,
                    r.requested_minutes AS requestedMinutes, r.reason, r.status,
                    r.granted_minutes AS grantedMinutes, r.parent_note AS parentNote,
                    r.attempt_count AS attemptCount, r.last_attempt_at AS lastAttemptAt,
                    r.created_at AS createdAt, r.resolved_at AS resolvedAt
             FROM access_requests r
             LEFT JOIN devices d ON r.device_id = d.device_id
             WHERE r.owner_user_id = ?1
             ORDER BY CASE WHEN r.status = 'pending' THEN 0 ELSE 1 END, r.created_at DESC
             LIMIT 30`
          ).bind(sess.row.id).all();
          const mapped = (results || []).map(r => ({
            ...r,
            attemptCount: Number(r.attemptCount || 1),
            expiresAt: r.status === "pending" ? (Number(r.createdAt || 0) + REQUEST_TTL_MS) : 0
          }));
          return jsonResp({ ok: true, requests: mapped });
        }

        if (path === "/api/requests/clear-pending" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          await purgeExpiredPendingRequests(db, now);
          const pendingRes = await db.prepare(
            "SELECT DISTINCT device_id AS deviceId FROM access_requests WHERE owner_user_id = ?1 AND status = 'pending'"
          ).bind(sess.row.id).all();
          const upd = await db.prepare(
            "UPDATE access_requests SET status = 'rejected', parent_note = 'Đã đóng nhanh tất cả yêu cầu', resolved_at = ?1 WHERE owner_user_id = ?2 AND status = 'pending'"
          ).bind(now, sess.row.id).run();
          const clearedCount = (upd.meta && Number(upd.meta.changes || 0)) || 0;
          for (const rowDev of (pendingRes.results || [])) {
            await enqueueCommand(db, rowDev.deviceId, "message", {
              rejected: true,
              message: "Bố mẹ chưa mở thêm giờ lúc này nhé!"
            });
          }
          return jsonResp({ ok: true, clearedCount });
        }

        if (path === "/api/requests/resolve" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const sub = computeSubscription(sess.row, now);
          if (!sub.active) {
            return jsonResp({ ok: false, code: "subscription_expired", error: "Tài khoản đã hết hạn dùng thử 7 ngày. Vui lòng nhập Key kích hoạt để duyệt yêu cầu!" }, 402);
          }

          await purgeExpiredPendingRequests(db, now);

          const body = await request.json();
          const reqId = parseInt(body.requestId || "0", 10);
          const action = body.action === "reject" ? "rejected" : "approved";
          const mode = body.mode === "set" ? "set" : "add";
          const parentNote = String(body.parentNote || "").trim().slice(0, 200);

          const reqRow = await db.prepare("SELECT * FROM access_requests WHERE id = ?1 AND owner_user_id = ?2").bind(reqId, sess.row.id).first();
          if (!reqRow) {
            return jsonResp({ ok: false, error: "Yêu cầu không tồn tại hoặc đã hết hạn quá 15 phút và tự động ẩn!" }, 404);
          }
          if (reqRow.status !== "pending") {
            return jsonResp({ ok: false, error: "Yêu cầu này đã được xử lý trước đó!" }, 409);
          }

          let grantedMinutes = 0;
          if (action === "approved") {
            const rawMin = body.grantedMinutes;
            const hasExplicitMin = rawMin !== undefined && rawMin !== null && String(rawMin).trim() !== "";
            const fallbackMin = Number(reqRow.requested_minutes || 15);
            const parsedMin = hasExplicitMin ? parseInt(String(rawMin), 10) : fallbackMin;
            const cleanMin = Number.isNaN(parsedMin) ? fallbackMin : parsedMin;
            grantedMinutes = Math.max(0, Math.min(360, cleanMin));
          }

          const upd = await db.prepare(
            "UPDATE access_requests SET status = ?1, granted_minutes = ?2, parent_note = ?3, resolved_at = ?4 WHERE id = ?5 AND status = 'pending'"
          ).bind(action, grantedMinutes, parentNote, now, reqId).run();
          if (!upd.meta || Number(upd.meta.changes || 0) !== 1) {
            return jsonResp({ ok: false, error: "Yêu cầu này đã được xử lý trước đó!" }, 409);
          }

          let nextRemainingSec = null;
          if (action === "approved") {
            const devRow = await db.prepare("SELECT runtime_json FROM devices WHERE device_id = ?1").bind(reqRow.device_id).first();
            const rt = safeJsonParse(devRow && devRow.runtime_json, {});
            const curRem = typeof rt.remainingSec === "number" ? Math.max(0, rt.remainingSec) : 0;

            if (grantedMinutes > 0) {
              nextRemainingSec = mode === "set" ? (grantedMinutes * 60) : (curRem + grantedMinutes * 60);
              rt.remainingSec = nextRemainingSec;
              await enqueueCommand(db, reqRow.device_id, "grant_time", {
                minutes: grantedMinutes,
                mode,
                requestId: reqId,
                packageName: reqRow.package_name || "",
                message: parentNote || (mode === "set"
                  ? `Bố mẹ đã đặt lại thời gian sử dụng: ${grantedMinutes} phút!`
                  : `Bố mẹ đã duyệt thêm ${grantedMinutes} phút!`)
              });
            } else {
              nextRemainingSec = curRem;
              await enqueueCommand(db, reqRow.device_id, "unlock", {
                requestId: reqId,
                message: parentNote || "Bố mẹ đã mở khóa máy!"
              });
            }
            await db.prepare(
              "UPDATE devices SET is_locked = 0, runtime_json = ?1 WHERE device_id = ?2"
            ).bind(JSON.stringify(rt), reqRow.device_id).run();
          } else {
            await enqueueCommand(db, reqRow.device_id, "message", {
              requestId: reqId,
              rejected: true,
              message: parentNote || "Bố mẹ chưa đồng ý mở thêm giờ lúc này nhé!"
            });
          }

          return jsonResp({ ok: true, status: action, grantedMinutes, mode, remainingSec: nextRemainingSec });
        }

        // 17. POST /api/devices/command (Parent remote command queued for device)
        if (path === "/api/devices/command" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const sub = computeSubscription(sess.row, now);
          if (!sub.active) {
            return jsonResp({ ok: false, code: "subscription_expired", error: "Tài khoản đã hết hạn dùng thử 7 ngày. Vui lòng nhập Key kích hoạt!" }, 402);
          }

          const body = await request.json();
          const deviceId = String(body.deviceId || "").trim();
          const commandType = String(body.commandType || "").trim();
          const rawPayload = body.payload && typeof body.payload === "object" ? body.payload : {};

          const devRow = await db.prepare("SELECT * FROM devices WHERE device_id = ?1 AND owner_user_id = ?2").bind(deviceId, sess.row.id).first();
          if (!devRow) return jsonResp({ ok: false, error: "device_not_found" }, 404);

          const allowed = ["lock", "unlock", "grant_time", "set_remaining_time", "update_app", "message", "timer", "update_pin", "enter_kids_mode", "enter_parent_mode"];
          if (!allowed.includes(commandType)) {
            return jsonResp({ ok: false, error: "invalid_command_type" }, 400);
          }

          let payloadToQueue = rawPayload;
          const rt = safeJsonParse(devRow.runtime_json, {});
          const curRem = typeof rt.remainingSec === "number" ? Math.max(0, rt.remainingSec) : 0;
          let updatedLock = Number(devRow.is_locked || 0);
          let updatedRemainingSec = curRem;

          if (commandType === "update_app") {
            const targetRelease = releaseInfoForType(devRow.device_type);
            payloadToQueue = {
              versionCode: targetRelease.versionCode,
              versionName: targetRelease.versionName,
              apkUrl: targetRelease.apkUrl,
              sha256: targetRelease.sha256,
              forcePrompt: true
            };
            rt.updateStatus = "queued";
            await db.prepare("UPDATE devices SET runtime_json = ?1 WHERE device_id = ?2")
              .bind(JSON.stringify(rt), deviceId).run();
            const cmdId = await enqueueCommand(db, deviceId, commandType, payloadToQueue);
            return jsonResp({ ok: true, commandId: cmdId, latestRelease: targetRelease });
          } else if (commandType === "set_remaining_time") {
            const mins = Math.max(0, Math.min(720, parseInt(String(rawPayload.minutes ?? "0"), 10) || 0));
            updatedRemainingSec = mins * 60;
            rt.remainingSec = updatedRemainingSec;
            updatedLock = mins === 0 ? 1 : 0;
            payloadToQueue = {
              minutes: mins,
              message: String(rawPayload.message || "").trim().slice(0, 160)
            };
            await db.prepare("UPDATE devices SET is_locked = ?1, runtime_json = ?2 WHERE device_id = ?3")
              .bind(updatedLock, JSON.stringify(rt), deviceId).run();
          } else if (commandType === "grant_time") {
            const mins = Math.max(5, Math.min(360, parseInt(String(rawPayload.minutes ?? "15"), 10) || 15));
            const mode = rawPayload.mode === "set" ? "set" : "add";
            updatedRemainingSec = mode === "set" ? (mins * 60) : (curRem + mins * 60);
            rt.remainingSec = updatedRemainingSec;
            updatedLock = 0;
            payloadToQueue = {
              minutes: mins,
              mode,
              message: String(rawPayload.message || "").trim().slice(0, 160)
            };
            await db.prepare("UPDATE devices SET is_locked = 0, runtime_json = ?1 WHERE device_id = ?2")
              .bind(JSON.stringify(rt), deviceId).run();
          } else if (commandType === "lock") {
            updatedLock = 1;
            await db.prepare("UPDATE devices SET is_locked = 1 WHERE device_id = ?1").bind(deviceId).run();
          } else if (commandType === "unlock") {
            updatedLock = 0;
            await db.prepare("UPDATE devices SET is_locked = 0 WHERE device_id = ?1").bind(deviceId).run();
          }

          const cmdId = await enqueueCommand(db, deviceId, commandType, payloadToQueue);
          return jsonResp({ ok: true, commandId: cmdId, remainingSec: updatedRemainingSec, isLocked: updatedLock === 1 });
        }

        // 18. POST /api/devices/policy
        if (path === "/api/devices/policy" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const sub = computeSubscription(sess.row, now);
          if (!sub.active) {
            return jsonResp({ ok: false, code: "subscription_expired", error: "Tài khoản đã hết hạn dùng thử 7 ngày. Vui lòng nhập Key kích hoạt!" }, 402);
          }

          const body = await request.json();
          const deviceId = String(body.deviceId || "").trim();
          const devRow = await db.prepare("SELECT * FROM devices WHERE device_id = ?1 AND owner_user_id = ?2").bind(deviceId, sess.row.id).first();
          if (!devRow) return jsonResp({ ok: false, error: "device_not_found" }, 404);

          const dailyLimitMin = Math.max(10, Math.min(720, parseInt(body.dailyLimitMin ?? devRow.daily_limit_min ?? "120", 10) || 120));
          const mergedPolicy = mergePolicy(devRow.policy_json, body.policy);

          await db.prepare(
            "UPDATE devices SET daily_limit_min = ?1, policy_json = ?2 WHERE device_id = ?3"
          ).bind(dailyLimitMin, JSON.stringify(mergedPolicy), deviceId).run();

          await enqueueCommand(db, deviceId, "update_policy", { dailyLimitMin, policy: mergedPolicy });
          const devices = await listDevicesForUser(db, sess.row.id);
          return jsonResp({ ok: true, devices });
        }

        // 19. GET /api/devices/usage
        if (path === "/api/devices/usage" && request.method === "GET") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const deviceId = String(url.searchParams.get("deviceId") || "").trim();
          const dayKey = /^\d{4}-\d{2}-\d{2}$/.test(String(url.searchParams.get("day") || "")) ? String(url.searchParams.get("day")) : formatDayKey(now);

          const devRow = await db.prepare("SELECT device_id, used_today_min, daily_limit_min FROM devices WHERE device_id = ?1 AND owner_user_id = ?2").bind(deviceId, sess.row.id).first();
          if (!devRow) return jsonResp({ ok: false, error: "device_not_found" }, 404);

          const appsRes = await db.prepare(
            "SELECT package_name AS pkg, app_label AS label, minutes FROM usage_daily WHERE device_id = ?1 AND day_key = ?2 ORDER BY minutes DESC LIMIT 30"
          ).bind(deviceId, dayKey).all();

          const daysRes = await db.prepare(
            "SELECT day_key AS dayKey, SUM(minutes) AS totalMinutes FROM usage_daily WHERE device_id = ?1 GROUP BY day_key ORDER BY day_key DESC LIMIT 7"
          ).bind(deviceId).all();

          return jsonResp({
            ok: true,
            dayKey,
            usedTodayMin: Number(devRow.used_today_min || 0),
            dailyLimitMin: Number(devRow.daily_limit_min || 120),
            apps: appsRes.results || [],
            weekly: (daysRes.results || []).reverse()
          });
        }

        // 20. Rewards / Tasks API
        if (path === "/api/rewards" && request.method === "GET") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const deviceId = String(url.searchParams.get("deviceId") || "").trim();
          const query = deviceId
            ? db.prepare("SELECT * FROM rewards WHERE owner_user_id = ?1 AND device_id = ?2 ORDER BY CASE WHEN status='open' THEN 0 ELSE 1 END, created_at DESC LIMIT 30").bind(sess.row.id, deviceId)
            : db.prepare("SELECT * FROM rewards WHERE owner_user_id = ?1 ORDER BY CASE WHEN status='open' THEN 0 ELSE 1 END, created_at DESC LIMIT 30").bind(sess.row.id);
          const { results } = await query.all();
          return jsonResp({ ok: true, rewards: results || [] });
        }

        if (path === "/api/rewards" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const sub = computeSubscription(sess.row, now);
          if (!sub.active) return jsonResp({ ok: false, code: "subscription_expired", error: "Vui lòng kích hoạt bản quyền để tạo nhiệm vụ!" }, 402);

          const body = await request.json();
          const deviceId = String(body.deviceId || "").trim();
          const title = String(body.title || "").trim().slice(0, 120);
          const bonusMinutes = Math.max(5, Math.min(180, parseInt(body.bonusMinutes || "15", 10) || 15));
          if (!deviceId || !title) return jsonResp({ ok: false, error: "Thiếu thiết bị hoặc tên nhiệm vụ!" }, 400);

          const devRow = await db.prepare("SELECT device_id FROM devices WHERE device_id = ?1 AND owner_user_id = ?2").bind(deviceId, sess.row.id).first();
          if (!devRow) return jsonResp({ ok: false, error: "device_not_found" }, 404);

          const ins = await db.prepare(
            "INSERT INTO rewards (owner_user_id, device_id, title, bonus_minutes, status, created_at) VALUES (?1, ?2, ?3, ?4, 'open', ?5)"
          ).bind(sess.row.id, deviceId, title, bonusMinutes, now).run();
          return jsonResp({ ok: true, id: ins.meta.last_row_id });
        }

        if (path === "/api/rewards/complete" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const sub = computeSubscription(sess.row, now);
          if (!sub.active) return jsonResp({ ok: false, code: "subscription_expired", error: "Vui lòng kích hoạt bản quyền!" }, 402);

          const body = await request.json();
          const rewardId = parseInt(body.rewardId || "0", 10);
          const rw = await db.prepare("SELECT * FROM rewards WHERE id = ?1 AND owner_user_id = ?2").bind(rewardId, sess.row.id).first();
          if (!rw) return jsonResp({ ok: false, error: "reward_not_found" }, 404);

          await db.prepare("UPDATE rewards SET status = 'completed', completed_at = ?1 WHERE id = ?2").bind(now, rewardId).run();
          await enqueueCommand(db, rw.device_id, "reward_time", {
            minutes: Number(rw.bonus_minutes || 15),
            title: rw.title,
            message: `🎉 Chúc mừng con hoàn thành "${rw.title}"! Thưởng +${rw.bonus_minutes} phút.`
          });
          return jsonResp({ ok: true, bonusMinutes: Number(rw.bonus_minutes || 15) });
        }

        if (path === "/api/rewards/delete" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const body = await request.json();
          const rewardId = parseInt(body.rewardId || "0", 10);
          await db.prepare("DELETE FROM rewards WHERE id = ?1 AND owner_user_id = ?2").bind(rewardId, sess.row.id).run();
          return jsonResp({ ok: true });
        }

        // 21. POST /api/settings/telegram
        if (path === "/api/settings/telegram" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const body = await request.json();
          const botToken = body.clear ? "" : (String(body.botToken || "").trim() || sess.row.telegram_bot_token || "");
          const chatId = body.clear ? "" : String(body.chatId || "").trim();

          await db.prepare(
            "UPDATE users SET telegram_bot_token = ?1, telegram_chat_id = ?2 WHERE id = ?3"
          ).bind(botToken, chatId, sess.row.id).run();

          let testResult = null;
          if (botToken && chatId) {
            try {
              const whSecret = (await sha256Hex(botToken)).slice(0, 24);
              await fetch(`https://api.telegram.org/bot${botToken}/setWebhook`, {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ url: `${publicBaseUrl}/api/telegram/webhook/${whSecret}` })
              });
            } catch (_) {}
          }
          if (body.test && botToken && chatId) {
            testResult = await sendTelegramAlert(botToken, chatId, "✅ <b>TQD KidGuard</b>: Kết nối thông báo Telegram thành công! Khi con xin thêm giờ hoặc chụp bài tập, thông báo sẽ gửi về đây.");
          }
          return jsonResp({ ok: true, hasTelegram: !!(botToken && chatId), telegramChatId: chatId, testResult });
        }

        // 22. POST /api/device/submit-proof (Child submits Homework / Chore Photo)
        if (path === "/api/device/submit-proof" && request.method === "POST") {
          const body = await request.json();
          const deviceId = String(body.deviceId || "").trim();
          const deviceToken = String(body.deviceToken || request.headers.get("X-Device-Token") || "").trim();
          if (!deviceId) return jsonResp({ ok: false, error: "missing_deviceId" }, 400);

          const authRes = await verifyDeviceAuth(db, deviceId, deviceToken);
          if (!authRes.ok) return jsonResp({ ok: false, error: authRes.error }, authRes.status);
          const dev = authRes.row;
          if (!dev.owner_user_id) return jsonResp({ ok: false, error: "device_not_paired" }, 400);

          const pol = mergePolicy(dev.policy_json);
          if (!pol.proofCameraEnabled) {
            return jsonResp({ ok: false, error: "proof_camera_disabled" }, 403);
          }

          let b64 = String(body.photoBase64 || "").trim();
          if (b64.startsWith("data:")) {
            const comma = b64.indexOf(",");
            if (comma >= 0) b64 = b64.slice(comma + 1);
          }
          b64 = b64.replace(/\s+/g, "");
          if (!b64 || !/^[A-Za-z0-9+/=]+$/.test(b64)) {
            return jsonResp({ ok: false, error: "invalid_photo_base64" }, 400);
          }
          if (b64.length > 205000) {
            return jsonResp({ ok: false, error: "Ảnh quá lớn (> 150 KB)" }, 413);
          }
          const sizeBytes = Math.floor((b64.length * 3) / 4);
          if (sizeBytes > 153600) {
            return jsonResp({ ok: false, error: "Ảnh quá lớn (> 150 KB)" }, 413);
          }

          const recentRow = await db.prepare(
            "SELECT COUNT(*) AS cnt FROM proof_submissions WHERE device_id = ?1 AND created_at >= ?2"
          ).bind(deviceId, now - 10 * 60 * 1000).first();
          if (recentRow && Number(recentRow.cnt || 0) >= 3) {
            return jsonResp({ ok: false, error: "Con vừa gửi 3 ảnh liên tiếp, hãy chờ bố mẹ duyệt nhé!" }, 429);
          }

          await purgeExpiredProofBlobs(db, now);

          const rewardId = Math.max(0, parseInt(String(body.rewardId || "0"), 10) || 0);
          const title = String(body.title || "Bài tập / Việc đã làm").trim().slice(0, 120) || "Bài tập / Việc đã làm";
          const note = String(body.note || "").trim().slice(0, 200);

          let proofId = 0;
          if (rewardId > 0) {
            const existing = await db.prepare(
              "SELECT id FROM proof_submissions WHERE device_id = ?1 AND reward_id = ?2 AND status = 'pending' ORDER BY id DESC LIMIT 1"
            ).bind(deviceId, rewardId).first();
            if (existing) {
              proofId = existing.id;
              await db.batch([
                db.prepare(
                  "UPDATE proof_submissions SET title = ?1, note = ?2, size_bytes = ?3, created_at = ?4 WHERE id = ?5"
                ).bind(title, note, sizeBytes, now, proofId),
                db.prepare(
                  "INSERT OR REPLACE INTO proof_blobs (proof_id, mime_type, photo_base64, created_at) VALUES (?1, 'image/jpeg', ?2, ?3)"
                ).bind(proofId, b64, now)
              ]);
            }
          }

          if (!proofId) {
            const ins = await db.prepare(
              `INSERT INTO proof_submissions (device_id, owner_user_id, reward_id, title, note, status, mime_type, size_bytes, created_at)
               VALUES (?1, ?2, ?3, ?4, ?5, 'pending', 'image/jpeg', ?6, ?7)`
            ).bind(deviceId, dev.owner_user_id, rewardId, title, note, sizeBytes, now).run();
            proofId = ins.meta.last_row_id;
            await db.prepare(
              "INSERT OR REPLACE INTO proof_blobs (proof_id, mime_type, photo_base64, created_at) VALUES (?1, 'image/jpeg', ?2, ?3)"
            ).bind(proofId, b64, now).run();
          }

          let telegramSent = false;
          const ownerRow = await db.prepare("SELECT telegram_bot_token, telegram_chat_id FROM users WHERE id = ?1").bind(dev.owner_user_id).first();
          if (ownerRow && ownerRow.telegram_bot_token && ownerRow.telegram_chat_id) {
            const devTitle = escapeHtml(dev.child_name ? `${dev.child_name} (${dev.device_name})` : dev.device_name);
            const cap = [
              `📸 <b>${devTitle} vừa chụp bài nộp!</b>`,
              `• Nội dung: <b>${escapeHtml(title)}</b>`,
              note ? `• Ghi chú: ${escapeHtml(note)}` : "",
              `👉 Bấm nút bên dưới để duyệt nhanh hoặc mở <a href="${publicBaseUrl}">${escapeHtml(publicHost)}</a>.`
            ].filter(Boolean).join("\n");
            const tg = await sendTelegramPhotoWithButtons(
              ownerRow.telegram_bot_token,
              ownerRow.telegram_chat_id,
              decodeBase64Bytes(b64),
              cap,
              proofId
            );
            telegramSent = tg.ok;
          }

          return jsonResp({ ok: true, proofId, sizeBytes, telegramSent });
        }

        // 23. GET /api/proofs (Parent list metadata only — never returns photo_base64)
        if (path === "/api/proofs" && request.method === "GET") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const deviceId = String(url.searchParams.get("deviceId") || "").trim();
          const sql = deviceId
            ? `SELECT p.id, p.device_id AS deviceId, p.reward_id AS rewardId, p.title, p.note, p.status,
                      p.granted_minutes AS grantedMinutes, p.parent_note AS parentNote, p.size_bytes AS sizeBytes,
                      p.created_at AS createdAt, p.resolved_at AS resolvedAt,
                      d.device_name AS deviceName, d.child_name AS childName, d.child_avatar AS childAvatar,
                      EXISTS(SELECT 1 FROM proof_blobs b WHERE b.proof_id = p.id) AS hasImage
               FROM proof_submissions p LEFT JOIN devices d ON p.device_id = d.device_id
               WHERE p.owner_user_id = ?1 AND p.device_id = ?2
               ORDER BY CASE WHEN p.status='pending' THEN 0 ELSE 1 END, p.created_at DESC LIMIT 30`
            : `SELECT p.id, p.device_id AS deviceId, p.reward_id AS rewardId, p.title, p.note, p.status,
                      p.granted_minutes AS grantedMinutes, p.parent_note AS parentNote, p.size_bytes AS sizeBytes,
                      p.created_at AS createdAt, p.resolved_at AS resolvedAt,
                      d.device_name AS deviceName, d.child_name AS childName, d.child_avatar AS childAvatar,
                      EXISTS(SELECT 1 FROM proof_blobs b WHERE b.proof_id = p.id) AS hasImage
               FROM proof_submissions p LEFT JOIN devices d ON p.device_id = d.device_id
               WHERE p.owner_user_id = ?1
               ORDER BY CASE WHEN p.status='pending' THEN 0 ELSE 1 END, p.created_at DESC LIMIT 30`;
          const stmt = deviceId ? db.prepare(sql).bind(sess.row.id, deviceId) : db.prepare(sql).bind(sess.row.id);
          const { results } = await stmt.all();
          const proofs = (results || []).map(r => ({
            ...r,
            hasImage: !!r.hasImage,
            photoUrl: r.hasImage ? `/api/proofs/${r.id}/image` : ""
          }));
          return jsonResp({ ok: true, proofs });
        }

        // 24. GET /api/proofs/:id/image (Strict parent-authenticated JPEG stream)
        const proofImgMatch = path.match(/^\/api\/proofs\/(\d+)\/image$/);
        if (proofImgMatch && request.method === "GET") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const proofId = parseInt(proofImgMatch[1], 10);
          const row = await db.prepare(
            `SELECT b.mime_type AS mimeType, b.photo_base64 AS photoBase64
             FROM proof_submissions p JOIN proof_blobs b ON p.id = b.proof_id
             WHERE p.id = ?1 AND p.owner_user_id = ?2`
          ).bind(proofId, sess.row.id).first();
          if (!row || !row.photoBase64) {
            return jsonResp({ ok: false, error: "proof_image_not_found" }, 404);
          }
          const bytes = decodeBase64Bytes(row.photoBase64);
          return new Response(bytes, {
            status: 200,
            headers: {
              "Content-Type": row.mimeType || "image/jpeg",
              "Cache-Control": "private, max-age=3600",
              ...CORS_HEADERS
            }
          });
        }

        // 25. POST /api/proofs/resolve (Parent approves/rejects proof)
        if (path === "/api/proofs/resolve" && request.method === "POST") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const sub = computeSubscription(sess.row, now);
          if (!sub.active) {
            return jsonResp({ ok: false, code: "subscription_expired", error: "Tài khoản đã hết hạn. Vui lòng kích hoạt bản quyền!" }, 402);
          }
          const body = await request.json();
          const proofId = parseInt(String(body.proofId || "0"), 10);
          const action = body.action === "reject" ? "reject" : "approve";
          const grantedMinutes = parseInt(String(body.grantedMinutes || "15"), 10);
          const parentNote = String(body.parentNote || "").trim();
          const res = await resolveProofCore(db, sess.row.id, proofId, action, grantedMinutes, parentNote, now);
          if (!res.ok) return jsonResp({ ok: false, error: res.error }, res.status || 400);
          return jsonResp({
            ok: true,
            status: res.status,
            grantedMinutes: res.grantedMinutes,
            remainingSec: res.remainingSec
          });
        }

        // 26. POST /api/device/quiz-submit (Server-capped Grade-3 Quiz Bonus & Cooldown)
        if (path === "/api/device/quiz-submit" && request.method === "POST") {
          const body = await request.json();
          const deviceId = String(body.deviceId || "").trim();
          const deviceToken = String(body.deviceToken || request.headers.get("X-Device-Token") || "").trim();
          if (!deviceId) return jsonResp({ ok: false, error: "missing_deviceId" }, 400);

          const authRes = await verifyDeviceAuth(db, deviceId, deviceToken);
          if (!authRes.ok) return jsonResp({ ok: false, error: authRes.error }, authRes.status);
          const dev = authRes.row;
          if (!dev.owner_user_id) return jsonResp({ ok: false, error: "device_not_paired" }, 400);

          const pol = mergePolicy(dev.policy_json);
          if (!pol.quizEnabled) {
            return jsonResp({ ok: false, error: "quiz_disabled" }, 403);
          }

          const lastAttempt = await db.prepare(
            "SELECT passed, created_at AS createdAt FROM quiz_attempts WHERE device_id = ?1 ORDER BY id DESC LIMIT 1"
          ).bind(deviceId).first();
          if (lastAttempt && Number(lastAttempt.passed) === 0) {
            const cooldownEnd = Number(lastAttempt.createdAt || 0) + pol.quizFailCooldownMin * 60000;
            if (now < cooldownEnd) {
              return jsonResp({
                ok: false,
                error: "cooldown",
                waitSec: Math.ceil((cooldownEnd - now) / 1000),
                cooldownUntilMs: cooldownEnd
              }, 429);
            }
          }

          const dayKey = /^\d{4}-\d{2}-\d{2}$/.test(String(body.dayKey || "")) ? String(body.dayKey) : formatDayKey(now);
          const subject = ["math", "english", "vietnamese", "science"].includes(body.subject) ? body.subject : "math";
          const grade = Math.max(1, Math.min(9, parseInt(String(body.grade || pol.childGrade || 3), 10) || 3));
          const totalQuestions = Math.max(3, Math.min(20, parseInt(String(body.totalQuestions || 5), 10) || 5));
          const correctCount = Math.max(0, Math.min(totalQuestions, parseInt(String(body.correctCount || 0), 10) || 0));
          const passed = correctCount * 5 >= totalQuestions * 4;

          const todayAgg = await db.prepare(
            "SELECT COALESCE(SUM(bonus_minutes), 0) AS earnedMin FROM quiz_attempts WHERE device_id = ?1 AND day_key = ?2"
          ).bind(deviceId, dayKey).first();
          const earnedBefore = Number(todayAgg ? todayAgg.earnedMin : 0);

          let grantedMinutes = 0;
          let starsEarned = 0;
          let pendingApproval = false;
          let cooldownUntilMs = 0;

          if (passed) {
            starsEarned = correctCount === totalQuestions ? 2 : 1;
            const headroom = Math.max(0, pol.quizDailyCapMinutes - earnedBefore);
            if (pol.quizAutoGrant) {
              grantedMinutes = Math.min(pol.quizBonusMinutes, headroom);
              if (grantedMinutes > 0) {
                const rt = safeJsonParse(dev.runtime_json, {});
                const curRem = typeof rt.remainingSec === "number" ? Math.max(0, rt.remainingSec) : 0;
                rt.remainingSec = curRem + grantedMinutes * 60;
                await db.prepare(
                  "UPDATE devices SET is_locked = 0, runtime_json = ?1 WHERE device_id = ?2"
                ).bind(JSON.stringify(rt), deviceId).run();
              }
            } else if (headroom > 0) {
              const reqMins = Math.min(pol.quizBonusMinutes, headroom);
              pendingApproval = true;
              await db.prepare(
                `INSERT INTO access_requests (device_id, owner_user_id, request_type, package_name, app_label, requested_minutes, reason, status, attempt_count, last_attempt_at, created_at)
                 VALUES (?1, ?2, 'more_time', 'quiz', 'Trắc nghiệm Lớp 3', ?3, ?4, 'pending', 1, ?5, ?5)`
              ).bind(
                deviceId,
                dev.owner_user_id,
                reqMins,
                `Hoàn thành ${correctCount}/${totalQuestions} câu (${subject}) xin +${reqMins}p`,
                now
              ).run();
            }
          } else {
            cooldownUntilMs = now + pol.quizFailCooldownMin * 60000;
          }

          await db.prepare(
            `INSERT INTO quiz_attempts (device_id, owner_user_id, day_key, subject, grade, total_questions, correct_count, passed, bonus_minutes, stars_earned, created_at)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11)`
          ).bind(
            deviceId,
            dev.owner_user_id,
            dayKey,
            subject,
            grade,
            totalQuestions,
            correctCount,
            passed ? 1 : 0,
            grantedMinutes,
            starsEarned,
            now
          ).run();

          const starsRow = await db.prepare(
            "SELECT COALESCE(SUM(stars_earned), 0) AS starsTotal FROM quiz_attempts WHERE device_id = ?1"
          ).bind(deviceId).first();
          const starsTotal = Number(starsRow ? starsRow.starsTotal : starsEarned);

          if (passed) {
            const ownerRow = await db.prepare("SELECT telegram_bot_token, telegram_chat_id FROM users WHERE id = ?1").bind(dev.owner_user_id).first();
            if (ownerRow && ownerRow.telegram_bot_token && ownerRow.telegram_chat_id) {
              const devTitle = escapeHtml(dev.child_name ? `${dev.child_name} (${dev.device_name})` : dev.device_name);
              const subjNames = { math: "Toán", english: "Tiếng Anh", vietnamese: "Tiếng Việt", science: "Khoa học" };
              const msg = [
                `🧠 <b>${devTitle} vừa vượt qua bài ${subjNames[subject] || subject} Lớp ${grade}!</b>`,
                `• Kết quả: <b>${correctCount}/${totalQuestions}</b> câu đúng (+${starsEarned} ⭐)`,
                grantedMinutes > 0
                  ? `• Thưởng tự động: <b>+${grantedMinutes} phút</b> (Tổng hôm nay: ${earnedBefore + grantedMinutes}/${pol.quizDailyCapMinutes}p)`
                  : (pendingApproval ? "• Đã gửi yêu cầu chờ bố mẹ duyệt giờ." : "• Đã đạt trần thưởng phút hôm nay — tích thêm ⭐ Sao thưởng!")
              ].join("\n");
              await sendTelegramAlert(ownerRow.telegram_bot_token, ownerRow.telegram_chat_id, msg);
            }
          }

          return jsonResp({
            ok: true,
            passed,
            correctCount,
            totalQuestions,
            grantedMinutes,
            pendingApproval,
            starsEarned,
            starsTotal,
            earnedTodayMin: earnedBefore + grantedMinutes,
            dailyCapMin: pol.quizDailyCapMinutes,
            cooldownUntilMs
          });
        }

        // 27. GET /api/quiz/stats
        if (path === "/api/quiz/stats" && request.method === "GET") {
          const sess = await getAuthenticatedSession(request, db);
          if (!sess) return jsonResp({ ok: false, error: "unauthorized" }, 401);
          const deviceId = String(url.searchParams.get("deviceId") || "").trim();
          const dayKey = /^\d{4}-\d{2}-\d{2}$/.test(String(url.searchParams.get("day") || "")) ? String(url.searchParams.get("day")) : formatDayKey(now);
          if (!deviceId) return jsonResp({ ok: false, error: "missing_deviceId" }, 400);

          const devRow = await db.prepare(
            "SELECT device_id, policy_json FROM devices WHERE device_id = ?1 AND owner_user_id = ?2"
          ).bind(deviceId, sess.row.id).first();
          if (!devRow) return jsonResp({ ok: false, error: "device_not_found" }, 404);
          const pol = mergePolicy(devRow.policy_json);

          const todayAgg = await db.prepare(
            "SELECT COALESCE(SUM(bonus_minutes), 0) AS earnedTodayMin, COUNT(*) AS attemptsToday FROM quiz_attempts WHERE device_id = ?1 AND day_key = ?2"
          ).bind(deviceId, dayKey).first();
          const starsAgg = await db.prepare(
            "SELECT COALESCE(SUM(stars_earned), 0) AS starsTotal FROM quiz_attempts WHERE device_id = ?1"
          ).bind(deviceId).first();
          const { results } = await db.prepare(
            `SELECT id, day_key AS dayKey, subject, grade, total_questions AS totalQuestions,
                    correct_count AS correctCount, passed, bonus_minutes AS bonusMinutes,
                    stars_earned AS starsEarned, created_at AS createdAt
             FROM quiz_attempts WHERE device_id = ?1 ORDER BY id DESC LIMIT 20`
          ).bind(deviceId).all();

          return jsonResp({
            ok: true,
            dayKey,
            earnedTodayMin: Number(todayAgg ? todayAgg.earnedTodayMin : 0),
            attemptsToday: Number(todayAgg ? todayAgg.attemptsToday : 0),
            dailyCapMin: pol.quizDailyCapMinutes,
            starsTotal: Number(starsAgg ? starsAgg.starsTotal : 0),
            attempts: (results || []).map(a => ({ ...a, passed: !!a.passed }))
          });
        }

        // 28. POST /api/telegram/webhook/:secret (Inline Approve/Reject for Homework Proofs)
        const tgWhMatch = path.match(/^\/api\/telegram\/webhook\/([A-Za-z0-9_-]{12,64})$/);
        if (tgWhMatch && request.method === "POST") {
          const secret = tgWhMatch[1];
          const update = await request.json();
          const cb = update && update.callback_query;
          if (!cb || !cb.data) {
            return jsonResp({ ok: true, ignored: true });
          }
          const parts = String(cb.data).split(":");
          if (parts.length !== 4 || parts[0] !== "proof") {
            return jsonResp({ ok: true, ignored: true });
          }
          const action = parts[1] === "reject" ? "reject" : "approve";
          const proofId = parseInt(parts[2], 10);
          const mins = parseInt(parts[3], 10) || 15;

          const proofRow = await db.prepare(
            "SELECT id, owner_user_id, title FROM proof_submissions WHERE id = ?1"
          ).bind(proofId).first();
          if (!proofRow) return jsonResp({ ok: false, error: "proof_not_found" }, 404);

          const ownerRow = await db.prepare(
            "SELECT id, telegram_bot_token FROM users WHERE id = ?1"
          ).bind(proofRow.owner_user_id).first();
          if (!ownerRow || !ownerRow.telegram_bot_token) {
            return jsonResp({ ok: false, error: "unauthorized" }, 403);
          }
          const expectedSecret = (await sha256Hex(ownerRow.telegram_bot_token)).slice(0, 24);
          if (!timingSafeEqualStr(secret, expectedSecret)) {
            return jsonResp({ ok: false, error: "invalid_webhook_secret" }, 403);
          }

          const res = await resolveProofCore(db, ownerRow.id, proofId, action, mins, "", now);
          const cbAnswerText = res.ok
            ? (res.status === "approved" ? `✅ Đã duyệt +${res.grantedMinutes} phút!` : "❌ Đã yêu cầu con chụp lại!")
            : (res.error || "Đã xử lý trước đó");
          try {
            await fetch(`https://api.telegram.org/bot${ownerRow.telegram_bot_token}/answerCallbackQuery`, {
              method: "POST",
              headers: { "Content-Type": "application/json" },
              body: JSON.stringify({ callback_query_id: cb.id, text: cbAnswerText })
            });
            if (res.ok && cb.message && cb.message.chat && cb.message.message_id) {
              const statusTag = res.status === "approved"
                ? `✅ ĐÃ DUYỆT (+${res.grantedMinutes} phút)`
                : `❌ YÊU CẦU CHỤP LẠI`;
              await fetch(`https://api.telegram.org/bot${ownerRow.telegram_bot_token}/editMessageCaption`, {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({
                  chat_id: cb.message.chat.id,
                  message_id: cb.message.message_id,
                  caption: `${statusTag}\nNội dung: ${proofRow.title || "Bài nộp"}`
                })
              });
            }
          } catch (_) {}

          return jsonResp({ ok: res.ok, status: res.status || "error", grantedMinutes: res.grantedMinutes || 0 });
        }

        return jsonResp({ ok: false, error: "endpoint_not_found" }, 404);
      } catch (err) {
        return jsonResp({ ok: false, error: String(err && err.message ? err.message : err) }, 500);
      }
    }

    return new Response(HTML_PAGE, {
      headers: {
        "Content-Type": "text/html; charset=utf-8",
        "Cache-Control": "no-store, max-age=0"
      }
    });
  }
};
