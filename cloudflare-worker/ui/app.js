// TQD KidGuard v3.0 — Web PWA Client

const WS_BROKERS = ["wss://broker.emqx.io:8084/mqtt"];
let authToken = localStorage.getItem("tqd_auth_token") || "";
let currentUser = null;
let currentSub = null;
let userDevices = [];
let activeDeviceId = new URLSearchParams(location.search).get("device") || localStorage.getItem("tqd_active_device") || "";
let activeTab = "control";
let usageData = null;
let requestsList = [];
let proofsList = [];
let rewardsList = [];
let pendingConfirmAction = null;
let lastPendingCount = 0;
let lastSeenReqSig = "";
let floatingHideTimer = null;
let latestReleases = { phone: null, tablet: null };
let activeOemGuideId = "samsung";

const OWN_KIOSK_PACKAGES = new Set(["com.tqd.kidsphone", "com.gathin.tabletguard"]);

function getReleaseKeyForDevice(dev) {
  return dev && dev.deviceType === "tablet" ? "tablet" : "phone";
}

function getLatestReleaseForDevice(dev) {
  return latestReleases[getReleaseKeyForDevice(dev)] || null;
}

function applyReleaseBundle(data) {
  if (!data || typeof data !== "object") return;
  if (data.latestReleases && typeof data.latestReleases === "object") {
    if (data.latestReleases.phone) latestReleases.phone = data.latestReleases.phone;
    if (data.latestReleases.tablet) latestReleases.tablet = data.latestReleases.tablet;
  }
  if (data.phone) latestReleases.phone = data.phone;
  if (data.tablet) latestReleases.tablet = data.tablet;
  if (data.release && !data.phone) latestReleases.phone = data.release;
  if (data.latestRelease && !data.latestReleases) latestReleases.phone = data.latestRelease;
}

const OEM_KIOSK_GUIDES = [
  {
    id: "samsung",
    label: "Samsung",
    title: "Samsung Galaxy / Tab (One UI)",
    steps: [
      "Đặt TQD KidGuard làm Màn hình chính mặc định (Cài đặt → Ứng dụng → Ứng dụng mặc định → Màn hình chính).",
      "Pin & Chạy nền: Cài đặt → Chăm sóc pin & thiết bị → Pin → Giới hạn sử dụng nền → Thêm TQD KidGuard vào 'Ứng dụng không bao giờ ngủ'.",
      "Android 13+ cài file APK ngoài: mở Cài đặt → Ứng dụng → TQD KidGuard → bấm nút 3 chấm góc trên → 'Cho phép cài đặt bị hạn chế' trước khi bật Trợ năng (Cài đặt → Hỗ trợ → Ứng dụng đã cài đặt).",
      "Tắt Edge Panel / Taskbar & DeX (Tính năng nâng cao → Bảng cạnh / Phòng thí nghiệm) hoặc bật Device Owner (Cấp 3) để khóa cứng toàn bộ."
    ],
    packages: "Gói hệ thống chặn: com.samsung.android.lool, com.samsung.android.forest, com.samsung.android.packageinstaller, com.sec.android.app.launcher, com.sec.android.app.desktoplauncher, com.samsung.android.app.appsedge, com.samsung.android.app.cocktailbarservice, com.sec.android.app.myfiles"
  },
  {
    id: "xiaomi",
    label: "Xiaomi",
    title: "Xiaomi / Redmi / POCO (MIUI & HyperOS)",
    steps: [
      "Bắt buộc bật Tự khởi chạy (Autostart): Bảo mật (Security) → Quản lý ứng dụng → TQD KidGuard → Tự khởi chạy = BẬT.",
      "Tắt tiết kiệm pin: Thông tin ứng dụng → Tiết kiệm pin → Chọn 'Không hạn chế' (No restrictions), và khóa app trong màn Đa nhiệm (nhấn giữ thẻ → biểu tượng Ổ khóa).",
      "Bật thêm quyền 'Hiển thị cửa sổ bật lên khi chạy trong nền' và 'Cửa sổ nổi' để màn khóa hiện lên ngay lập tức.",
      "ADB Device Owner trên MIUI/HyperOS: bật cả 'Gỡ lỗi USB (Cài đặt bảo mật)' trong Tùy chọn nhà phát triển và tạm đăng xuất Mi Account / Google."
    ],
    packages: "Gói hệ thống chặn: com.miui.securitycenter, com.lbe.security.miui, com.miui.powerkeeper, com.miui.cleanmaster, com.xiaomi.misettings, com.miui.securitycore, com.miui.home, com.mi.android.globallauncher, com.miui.packageinstaller, com.xiaomi.market"
  },
  {
    id: "oppo",
    label: "OPPO / Realme",
    title: "OPPO / Realme / OnePlus (ColorOS)",
    steps: [
      "Bật Tự khởi chạy & Chạy nền: Cài đặt → Quản lý ứng dụng → TQD KidGuard → Mức sử dụng pin → Cho phép hoạt động nền & Cho phép tự khởi chạy.",
      "Khóa ứng dụng trong Đa nhiệm (kéo nhẹ thẻ ứng dụng xuống hoặc bấm menu 3 chấm → Khóa) và tắt Thanh bên thông minh (Smart Sidebar).",
      "Đặt Home mặc định & bật Trợ năng: Cài đặt bổ sung → Trợ năng → Ứng dụng đã tải xuống → TQD KidGuard (Android 13+ bật 'Cho phép cài đặt bị hạn chế' nếu bị mờ).",
      "ADB Device Owner trên ColorOS: bật 'Tắt giám sát quyền' (Disable permission monitoring) ở cuối Tùy chọn nhà phát triển."
    ],
    packages: "Gói hệ thống chặn: com.coloros.safecenter, com.oplus.safecenter, com.coloros.securitypermission, com.oplus.securitypermission, com.oppo.launcher, com.coloros.smartsidebar, com.oplus.smartsidebar, com.oplus.appdetail, com.coloros.packageinstaller, com.heytap.market"
  },
  {
    id: "vivo",
    label: "Vivo",
    title: "Vivo / iQOO (FuntouchOS / OriginOS)",
    steps: [
      "Cấp quyền Tự khởi chạy: iManager → Quản lý ứng dụng → Tự khởi chạy → Bật TQD KidGuard.",
      "Cài đặt → Pin → Mức tiêu thụ năng lượng nền → TQD KidGuard → Chọn 'Cho phép mức tiêu thụ nền cao' + bật Hiển thị khi chạy nền.",
      "Đặt Home mặc định trong iManager / Cài đặt → Ứng dụng → Ứng dụng mặc định (Vivo có thể yêu cầu xác nhận PIN hệ thống khi đổi Home).",
      "Bật Trợ năng + Quản trị thiết bị; với máy dùng cố định cho con nên chạy ADB Device Owner để khóa luôn Safe Mode."
    ],
    packages: "Gói hệ thống chặn: com.iqoo.secure, com.vivo.permissionmanager, com.bbk.launcher2, com.android.launcher3, com.vivo.appstore, com.android.packageinstaller"
  },
  {
    id: "huawei",
    label: "Huawei",
    title: "Huawei / Honor (EMUI / HarmonyOS)",
    steps: [
      "Chống PowerGenie giết ngầm (bắt buộc): Cài đặt → Pin → Khởi chạy ứng dụng (App launch) → TQD KidGuard → Tắt 'Quản lý tự động', bật thủ công cả 3 (Tự khởi chạy, Khởi chạy liên kết, Chạy nền).",
      "Đặt Màn hình chính mặc định: Cài đặt → Ứng dụng → Ứng dụng mặc định → Trình khởi chạy → TQD KidGuard.",
      "Bật Trợ năng (Cài đặt → Tính năng hỗ trợ → Trợ năng → Dịch vụ đã cài đặt → TQD KidGuard) để chặn tức thì <50ms bảng Điều khiển/Cài đặt (vốn ẩn được lớp phủ thường).",
      "ADB Device Owner: đăng xuất tạm Huawei ID & tài khoản Google trước khi chạy dpm set-device-owner."
    ],
    packages: "Gói hệ thống chặn: com.huawei.systemmanager, com.huawei.android.launcher, com.huawei.controlcenter, com.huawei.hwdockbar, com.huawei.ohos.hiwindow, com.huawei.ohos.famanager, com.huawei.android.internal.app, com.huawei.filemanager, com.huawei.privatespace, com.huawei.parentcontrol, com.huawei.appmarket"
  },
  {
    id: "fire",
    label: "Fire HD",
    title: "Amazon Fire HD Tablet (Fire OS)",
    steps: [
      "FireLauncher thường chặn đổi Home mặc định theo cách thông thường — bắt buộc bật Trợ năng (<50ms) + Hiển thị nổi hoặc chạy ADB Device Owner.",
      "Cài APK qua trình duyệt Silk / Files (bật 'Apps from Unknown Sources' trong Cài đặt → Security & Privacy).",
      "Chạy lệnh ./install-tablet.sh --device-owner để bật Lock Task Mode, vô hiệu hóa FireLauncher và chặn Amazon Appstore / Cài đặt."
    ],
    packages: "Gói hệ thống chặn: com.amazon.firelauncher, com.amazon.settings, com.amazon.venezia, com.amazon.cloud9, com.amazon.tahoe, com.amazon.dee.app"
  },
  {
    id: "lenovo",
    label: "Lenovo",
    title: "Lenovo Tab (Android / ZUI)",
    steps: [
      "Đặt TQD Tablet Guard làm Màn hình chính mặc định trong Cài đặt → Ứng dụng → Ứng dụng mặc định → Ứng dụng màn hình chính.",
      "Tắt Tối ưu hóa pin (Battery Optimization → Don't optimize) cho TQD Tablet Guard để dịch vụ bảo vệ chạy ổn định.",
      "Với dòng có Thanh tác vụ / Chế độ năng suất (Productivity Mode): tắt Taskbar hoặc bật Device Owner Lock Task để ẩn hoàn toàn nút thoát và cửa sổ nổi."
    ],
    packages: "Gói hệ thống chặn: com.tblenovo.launcher, com.zui.launcher, com.zui.safecenter, com.android.settings, com.google.android.packageinstaller, com.google.android.permissioncontroller"
  },
  {
    id: "pixel",
    label: "Pixel / Stock",
    title: "Google Pixel / Android Thuần (AOSP)",
    steps: [
      "Đặt Màn hình chính mặc định, cấp Usage Access, Overlay và Trợ năng + Device Admin trực tiếp từ giao diện TQD KidGuard.",
      "Trên Android 13+: nếu nút Trợ năng bị mờ 'Cài đặt bị hạn chế', mở Cài đặt → Ứng dụng → TQD KidGuard → menu 3 chấm góc phải → 'Cho phép cài đặt bị hạn chế'.",
      "Chạy ADB Device Owner để bật Lock Task Mode (khóa cứng thanh thông báo, Đa nhiệm và chặn Safe Mode)."
    ],
    packages: "Gói hệ thống chặn: com.google.android.apps.nexuslauncher, com.android.launcher3, com.android.settings, com.google.android.packageinstaller, com.google.android.permissioncontroller, com.google.android.apps.wellbeing"
  }
];

const CAT_META = {
  game: { icon: "🎮", label: "Game" },
  video: { icon: "🎬", label: "Video / Phim" },
  study: { icon: "📚", label: "Học tập" },
  social: { icon: "💬", label: "Mạng xã hội" },
  browser: { icon: "🌐", label: "Trình duyệt" },
  app: { icon: "📱", label: "Ứng dụng" }
};

function classifyAppCategory(pkg, label, knownCat) {
  if (knownCat && CAT_META[knownCat] && knownCat !== "app") return knownCat;
  const hay = (String(pkg || "") + " " + String(label || "")).toLowerCase();
  if (/youtube|tiktok|musically|netflix|vieon|fptplay|vtv|tv360|zingtv|smarttube|video/.test(hay)) return "video";
  if (/freefire|roblox|minecraft|pubg|garena|lienquan|brawl|game|chess|craft/.test(hay)) return "game";
  if (/duolingo|vioedu|azota|olm|classroom|monkey|elsa|translate|khan|docs|pdf|dictionary/.test(hay)) return "study";
  if (/facebook|orca|messenger|zalo|instagram|discord|telegram|snapchat|threads|viber/.test(hay)) return "social";
  if (/chrome|browser|firefox|opera|edge|coccoc/.test(hay)) return "browser";
  return knownCat && CAT_META[knownCat] ? knownCat : "app";
}

function fmtDurVi(sec) {
  const s = Math.max(0, Math.round(Number(sec || 0)));
  if (s < 60) return s + " giây";
  const m = Math.floor(s / 60);
  if (m < 60) return m + " phút";
  const h = Math.floor(m / 60);
  const rem = m % 60;
  return h + "g " + (rem ? (rem + "p") : "");
}

function fmtHourMin(ts) {
  if (!ts) return "--:--";
  try {
    const d = new Date(Number(ts));
    return String(d.getHours()).padStart(2, "0") + ":" + String(d.getMinutes()).padStart(2, "0");
  } catch (_) {
    return "--:--";
  }
}

function getDeviceRemainingSec(dev) {
  if (!dev) return 0;
  const rt = dev.runtime || {};
  if (typeof rt.remainingSec === "number") return Math.max(0, Math.round(rt.remainingSec));
  return Math.max(0, (Number(dev.dailyLimitMin || 120) - Number(dev.usedTodayMin || 0)) * 60);
}

// MQTT state (for Android TV & legacy Tablet live control)
let wsMqtt = null;
let wsConnecting = false;
let cloudConnected = false;
const deviceMqttStates = {};
const discoveredPairBeacons = {};
const pendingCloudQueue = [];

let toastTimer = null;
function showToast(msg) {
  const el = document.getElementById("toast");
  if (!el) return;
  el.textContent = msg;
  el.className = "toast show";
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { el.className = "toast"; }, 3000);
}

function renderAvatarEl(el, avatarStr, fallbackEmoji) {
  if (!el) return;
  el.innerHTML = "";
  const val = String(avatarStr || "").trim();
  if (val && val.startsWith("data:image/")) {
    const img = document.createElement("img");
    img.src = val;
    img.alt = "avatar";
    el.appendChild(img);
  } else {
    el.textContent = val || fallbackEmoji || "👤";
  }
}

function compressAvatarFile(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onerror = () => reject(new Error("read_error"));
    reader.onload = () => {
      const img = new Image();
      img.onerror = () => reject(new Error("img_error"));
      img.onload = () => {
        const attempts = [
          [128, 0.78],
          [128, 0.6],
          [96, 0.55],
          [72, 0.45]
        ];
        const side = Math.min(img.width, img.height);
        const sx = Math.max(0, Math.floor((img.width - side) / 2));
        const sy = Math.max(0, Math.floor((img.height - side) / 2));
        for (const [dim, q] of attempts) {
          const canvas = document.createElement("canvas");
          canvas.width = dim;
          canvas.height = dim;
          const ctx = canvas.getContext("2d");
          ctx.drawImage(img, sx, sy, side, side, 0, 0, dim, dim);
          const out = canvas.toDataURL("image/jpeg", q);
          if (out.length <= 29000) {
            resolve(out);
            return;
          }
        }
        reject(new Error("too_large"));
      };
      img.src = String(reader.result || "");
    };
    reader.readAsDataURL(file);
  });
}

function pickAvatarEmoji(inputId, previewId, emoji) {
  const inp = document.getElementById(inputId);
  const prev = document.getElementById(previewId);
  if (inp) inp.value = emoji;
  if (prev) renderAvatarEl(prev, emoji, emoji);
}

function clearAvatarField(inputId, previewId, fallback) {
  const inp = document.getElementById(inputId);
  const prev = document.getElementById(previewId);
  if (inp) inp.value = "";
  if (prev) renderAvatarEl(prev, "", fallback);
}

async function onAvatarFilePick(fileInp, inputId, previewId, fallback) {
  const file = fileInp && fileInp.files && fileInp.files[0];
  if (!file) return;
  try {
    const dataUrl = await compressAvatarFile(file);
    const inp = document.getElementById(inputId);
    const prev = document.getElementById(previewId);
    if (inp) inp.value = dataUrl;
    if (prev) renderAvatarEl(prev, dataUrl, fallback);
    showToast("✅ Đã chọn ảnh đại diện (bấm Lưu để đồng bộ)");
  } catch (_) {
    showToast("⚠️ Ảnh quá lớn hoặc không hợp lệ, vui lòng chọn ảnh khác!");
  }
  fileInp.value = "";
}

function renderHeaderUser() {
  const av = document.getElementById("headerAvatar");
  if (av) renderAvatarEl(av, currentUser ? currentUser.avatar : "", "👨‍👩‍👧");
}

function hap(ms) {
  try { if (navigator.vibrate) navigator.vibrate(ms || 14); } catch (_) {}
}

function fmtTimeAgo(ts) {
  if (!ts) return "Chưa đồng bộ";
  const sec = Math.max(0, Math.floor((Date.now() - ts) / 1000));
  if (sec < 60) return "Vừa xong";
  if (sec < 3600) return Math.floor(sec / 60) + " phút trước";
  if (sec < 86400) return Math.floor(sec / 3600) + " giờ trước";
  return Math.floor(sec / 86400) + " ngày trước";
}

function fmtDateTime(ts) {
  if (!ts || ts < 0) return "Vĩnh viễn";
  return new Date(ts).toLocaleString("vi-VN", {
    day: "2-digit", month: "2-digit", year: "numeric", hour: "2-digit", minute: "2-digit"
  });
}

async function copyText(str) {
  try {
    await navigator.clipboard.writeText(str);
    showToast("📋 Đã sao chép: " + str);
  } catch (_) {
    showToast("Mã: " + str);
  }
}

async function apiFetch(path, opts = {}) {
  const headers = { "Content-Type": "application/json", ...(opts.headers || {}) };
  if (authToken) headers["Authorization"] = "Bearer " + authToken;
  const resp = await fetch(path, {
    method: opts.method || "GET",
    headers,
    body: opts.body ? JSON.stringify(opts.body) : undefined
  });
  let data = null;
  try { data = await resp.json(); } catch (_) { data = { ok: false, error: "Lỗi phản hồi máy chủ" }; }
  if (resp.status === 401 && path !== "/api/auth/login" && path !== "/api/auth/register") {
    authToken = "";
    localStorage.removeItem("tqd_auth_token");
    showAuthView();
  }
  return { status: resp.status, data };
}

function togglePass(id) {
  const inp = document.getElementById(id);
  if (!inp) return;
  inp.type = inp.type === "password" ? "text" : "password";
}

function switchAuthTab(tab) {
  const isLogin = tab === "login";
  document.getElementById("tabAuthLogin").className = "seg-tab" + (isLogin ? " active" : "");
  document.getElementById("tabAuthReg").className = "seg-tab" + (!isLogin ? " active" : "");
  document.getElementById("loginForm").classList.toggle("hidden", !isLogin);
  document.getElementById("regForm").classList.toggle("hidden", isLogin);
}

function showAuthView() {
  document.getElementById("authView").classList.remove("hidden");
  document.getElementById("mainView").classList.add("hidden");
}

function showMainView() {
  document.getElementById("authView").classList.add("hidden");
  document.getElementById("mainView").classList.remove("hidden");
}

async function submitLogin() {
  const username = (document.getElementById("loginUser").value || "").trim();
  const password = (document.getElementById("loginPass").value || "").trim();
  if (!username || !password) {
    showToast("⚠️ Vui lòng nhập tên đăng nhập và mật khẩu");
    return;
  }
  const { data } = await apiFetch("/api/auth/login", { method: "POST", body: { username, password } });
  if (!data || !data.ok) {
    showToast("⚠️ " + (data && data.error ? data.error : "Đăng nhập thất bại"));
    return;
  }
  authToken = data.token;
  localStorage.setItem("tqd_auth_token", authToken);
  currentUser = data.user;
  currentSub = data.subscription;
  userDevices = data.devices || [];
  if (currentUser && currentUser.defaultPin) localStorage.setItem("mitv_pin", currentUser.defaultPin);
  showToast("✅ Đăng nhập thành công!");
  enterApp();
}

async function submitRegister() {
  const username = (document.getElementById("regUser").value || "").trim();
  const password = (document.getElementById("regPass").value || "").trim();
  const displayName = (document.getElementById("regName").value || "Bố Mẹ").trim();
  const defaultPin = (document.getElementById("regPin").value || "1601").trim();
  const phone = (document.getElementById("regPhone").value || "").trim();
  const pairingCode = (document.getElementById("regPairCode").value || "").replace(/\D/g, "");
  const beacon = pairingCode ? discoveredPairBeacons[pairingCode] : null;

  const { data } = await apiFetch("/api/auth/register", {
    method: "POST",
    body: {
      username, password, displayName, defaultPin, phone, pairingCode,
      fallbackDeviceId: beacon ? beacon.deviceId : "",
      fallbackModel: beacon ? beacon.model : "",
      fallbackDeviceType: beacon ? beacon.deviceType : ""
    }
  });
  if (!data || !data.ok) {
    showToast("⚠️ " + (data && data.error ? data.error : "Không thể đăng ký tài khoản"));
    return;
  }
  authToken = data.token;
  localStorage.setItem("tqd_auth_token", authToken);
  currentUser = data.user;
  currentSub = data.subscription;
  userDevices = data.devices || [];
  localStorage.setItem("mitv_pin", defaultPin);
  showToast("🎉 Tạo tài khoản thành công! Đã kích hoạt 7 ngày dùng thử miễn phí.");
  enterApp();
  if (data.pairedDevice) notifyMqttPaired(data.pairedDevice, pairingCode);
}

async function logoutAccount() {
  try { await apiFetch("/api/auth/logout", { method: "POST" }); } catch (_) {}
  authToken = "";
  currentUser = null;
  currentSub = null;
  userDevices = [];
  localStorage.removeItem("tqd_auth_token");
  showAuthView();
  showToast("Đã đăng xuất");
}

function getActiveDevice() {
  if (!userDevices.length) return null;
  return userDevices.find(d => d.deviceId === activeDeviceId) || userDevices[0];
}

function getPin() {
  const dev = getActiveDevice();
  return (dev && dev.pinCode) || (currentUser && currentUser.defaultPin) || localStorage.getItem("mitv_pin") || "1601";
}

function switchMainTab(tab) {
  activeTab = tab;
  const tabs = { control: ["navControl", "tabControl"], rules: ["navRules", "tabRules"], rewards: ["navRewards", "tabRewards"], account: ["navAccount", "tabAccount"] };
  Object.keys(tabs).forEach(k => {
    const [navId, paneId] = tabs[k];
    document.getElementById(navId).classList.toggle("active", k === tab);
    document.getElementById(paneId).classList.toggle("hidden", k !== tab);
  });
  if (tab === "rewards") { refreshRewards(); refreshRequests(); refreshProofs(); refreshQuizStats(); }
  if (tab === "account") {
    refreshUsageData();
    populateProfileForms();
    if (currentUser && currentUser.role === "admin") loadAdminData();
  }
}

function renderSubscriptionUi() {
  const pill = document.getElementById("subPill");
  const banner = document.getElementById("expiredBanner");
  const accBadge = document.getElementById("accPlanBadge");
  const accDetails = document.getElementById("accPlanDetails");
  if (!currentSub) return;

  let pillClass = "sub-pill " + currentSub.status;
  let pillText = "";
  if (currentSub.status === "admin") pillText = "👑 Admin";
  else if (currentSub.status === "active") pillText = currentSub.lifetime ? "⭐ Vĩnh viễn" : ("⭐ Pro (" + currentSub.daysLeft + " ngày)");
  else if (currentSub.status === "trial") pillText = "🎁 Dùng thử: " + currentSub.daysLeft + " ngày";
  else pillText = "⚠️ Hết hạn";

  pill.className = pillClass;
  pill.textContent = pillText;
  banner.classList.toggle("hidden", currentSub.active);

  accBadge.className = "pill " + (currentSub.active ? "ok" : "danger");
  accBadge.textContent = currentSub.label;
  let detailHtml = "";
  if (currentSub.lifetime) {
    detailHtml = "Tài khoản đang hoạt động <b>Vĩnh viễn</b> • Hỗ trợ tối đa <b>" + currentSub.maxDevices + " thiết bị</b>.";
  } else if (currentSub.active) {
    detailHtml = "Còn lại <b>" + currentSub.daysLeft + " ngày</b> (hết hạn lúc <b>" + fmtDateTime(currentSub.expiresAt) + "</b>) • Tối đa <b>" + currentSub.maxDevices + " thiết bị</b>.";
  } else {
    detailHtml = "Gói dùng thử 7 ngày đã kết thúc vào <b>" + fmtDateTime(currentSub.expiresAt) + "</b>. Nhập mã Key bên dưới để kích hoạt lại.";
  }
  if (currentSub.activeKey) detailHtml += "<br>Key hiện tại: <code>" + currentSub.activeKey + "</code>";
  accDetails.innerHTML = detailHtml;
}

function renderDeviceStrip() {
  const strip = document.getElementById("devStrip");
  const noDev = document.getElementById("noDeviceCard");
  const box = document.getElementById("activeDeviceBox");
  strip.innerHTML = "";

  if (!userDevices.length) {
    noDev.classList.remove("hidden");
    box.classList.add("hidden");
    return;
  }
  noDev.classList.add("hidden");
  box.classList.remove("hidden");

  if (!userDevices.some(d => d.deviceId === activeDeviceId)) {
    activeDeviceId = userDevices[0].deviceId;
    localStorage.setItem("tqd_active_device", activeDeviceId);
  }

  userDevices.forEach(d => {
    const chip = document.createElement("div");
    const isAct = d.deviceId === activeDeviceId;
    chip.className = "dev-chip" + (isAct ? " active" : "");
    const ico = d.deviceType === "tv" ? "📺" : (d.deviceType === "phone" ? "📲" : "📱");
    const online = (Date.now() - (d.lastSeenAt || 0)) < 90000 || !!deviceMqttStates[d.deviceId];

    const icoEl = document.createElement("div");
    icoEl.className = "avatar-circle md";
    renderAvatarEl(icoEl, d.childAvatar, ico);

    const meta = document.createElement("div");
    meta.className = "dev-meta";

    const nm = document.createElement("div");
    nm.className = "dev-name";
    nm.textContent = d.childName ? (d.childName + " • " + (d.deviceName || d.model)) : (d.deviceName || d.model || d.deviceId);

    const sub = document.createElement("div");
    sub.className = "dev-sub";
    const parts = [online ? "🟢 Online" : "⚪ Chờ"];
    if (d.batteryLevel >= 0) parts.push("🔋" + d.batteryLevel + "%");
    if (d.isLocked) parts.push("🔒");
    sub.textContent = parts.join(" • ");

    meta.appendChild(nm);
    meta.appendChild(sub);
    chip.appendChild(icoEl);
    chip.appendChild(meta);
    chip.onclick = () => selectDevice(d.deviceId);
    strip.appendChild(chip);
  });
}

function selectDevice(devId) {
  hap(14);
  activeDeviceId = devId;
  localStorage.setItem("tqd_active_device", devId);
  renderDeviceStrip();
  renderActiveDeviceState();
  populatePolicyForm();
  refreshUsageData();
  refreshRewards();
  refreshProofs();
  refreshQuizStats();
  if (cloudConnected) sendCloudCmd({ type: "ping" });
}

function renderActiveDeviceState() {
  const dev = getActiveDevice();
  if (!dev) return;
  const st = deviceMqttStates[dev.deviceId] || {};
  const isTv = dev.deviceType === "tv" || dev.appFlavor === "launcher";

  renderHeaderUser();
  document.getElementById("headerTitle").textContent = (dev.childName ? (dev.childName + " — ") : "") + (dev.deviceName || dev.model || "TQD KidGuard");
  const online = (Date.now() - (dev.lastSeenAt || 0)) < 90000 || !!deviceMqttStates[dev.deviceId];
  document.getElementById("headerSub").textContent = (currentUser ? currentUser.displayName + " • " : "") + (online ? "Đang kết nối" : "Đồng bộ: " + fmtTimeAgo(dev.lastSeenAt));
  document.getElementById("connDot").className = "brand-dot" + (online ? "" : " off");

  const defDevIco = dev.deviceType === "tv" ? "📺" : (dev.deviceType === "phone" ? "📲" : "📱");
  renderAvatarEl(document.getElementById("devStatusAvatar"), dev.childAvatar, defDevIco);
  document.getElementById("devStatusHeading").textContent = dev.childName ? (dev.childName + " (" + (dev.deviceName || dev.model) + ")") : (dev.deviceName || dev.model);

  const rt = dev.runtime || {};
  const locked = st.parental ? !!st.parental.locked : !!dev.isLocked;
  const inParentMode = !!rt.parentMode;
  const badge = document.getElementById("devStateBadge");
  if (locked) {
    badge.className = "pill danger";
    badge.textContent = "🔒 Đang khóa";
  } else if (inParentMode) {
    badge.className = "pill warn";
    badge.textContent = "👨‍👩‍👧 Màn hình Bố Mẹ";
  } else if (online) {
    badge.className = "pill ok";
    badge.textContent = "🛡️ Màn hình Trẻ em";
  } else {
    badge.className = "pill warn";
    badge.textContent = "⚪ Chờ đồng bộ";
  }

  const modeRow = document.getElementById("phoneModeRow");
  if (modeRow) modeRow.classList.toggle("hidden", isTv);

  const np = st.nowPlaying || {};
  const curTitle = np.title || rt.currentAppLabel || rt.currentApp || (locked ? "Máy đang ở màn hình khóa" : (inParentMode ? "Đang dùng giao diện Bố Mẹ" : "Đang ở Màn hình Trẻ em"));
  document.getElementById("nowPlayingTitle").textContent = curTitle;
  document.getElementById("nowPlayingSub").textContent = "Mã ghép: " + (dev.pairingCode || "--") + " • PIN: " + (dev.pinCode || "1601") + (np.appLabel ? (" • App: " + np.appLabel) : "");

  const batPill = document.getElementById("batteryPill");
  if (dev.batteryLevel >= 0) {
    batPill.textContent = "🔋 " + dev.batteryLevel + "%";
    batPill.className = "pill " + (dev.batteryLevel <= 20 ? "danger" : "ok");
  } else {
    batPill.textContent = isTv ? "🔌 Cắm điện TV" : "🔋 --";
    batPill.className = "pill";
  }

  const screenOnPill = document.getElementById("screenOnPill");
  const isScreenOn = rt.screenOn !== false;
  if (screenOnPill) {
    if (!online) {
      screenOnPill.textContent = "⚪ Chờ đồng bộ";
      screenOnPill.className = "pill";
    } else if (isScreenOn) {
      screenOnPill.textContent = "🟢 Màn hình sáng";
      screenOnPill.className = "pill ok";
    } else {
      screenOnPill.textContent = "🌙 Tắt màn hình";
      screenOnPill.className = "pill warn";
    }
  }

  const remSec = getDeviceRemainingSec(dev);
  const remMinExact = Math.floor(remSec / 60);
  const remMinCeil = remSec > 0 ? Math.max(1, Math.ceil(remSec / 60)) : 0;
  const usedMin = typeof rt.usedActiveMin === "number" ? Number(rt.usedActiveMin) : Number(dev.usedTodayMin || 0);
  const limitMin = Number(dev.dailyLimitMin || 120);
  const denomMin = Math.max(1, limitMin, usedMin + remMinCeil);

  // Update SVG Countdown Ring (r=46 -> C=289.03)
  const ringArc = document.getElementById("timeRingArc");
  const ringVal = document.getElementById("timeRingValue");
  const ringSub = document.getElementById("timeRingSub");
  if (ringArc && ringVal && ringSub) {
    const circ = 289.03;
    const ratio = locked || remSec <= 0 ? 0 : Math.min(1, remSec / (denomMin * 60));
    ringArc.style.strokeDashoffset = String((circ * (1 - ratio)).toFixed(2));
    if (locked || remSec <= 0) {
      ringArc.style.stroke = "#ef4444";
      ringVal.textContent = locked ? "🔒 Khóa" : "0p";
      ringSub.textContent = remSec <= 0 ? "Hết giờ" : (remMinExact + "p còn");
    } else {
      ringArc.style.stroke = remMinCeil <= 10 ? "#ef4444" : (remMinCeil <= 30 ? "#f59e0b" : "#22c55e");
      ringVal.textContent = remSec < 60 ? (remSec + "s") : (remMinExact + "p");
      ringSub.textContent = "Còn lại";
    }
  }

  document.getElementById("screenTimeText").textContent = "Còn lại: " + fmtDurVi(remSec) + " • Đã dùng: " + usedMin + " / " + limitMin + "p";
  const pct = Math.min(100, Math.round((remSec * 100) / Math.max(1, denomMin * 60)));
  const bar = document.getElementById("screenTimeBar");
  bar.style.width = pct + "%";
  bar.className = "progress-fill" + (remMinCeil <= 10 ? " danger" : (remMinCeil <= 30 ? " warn" : ""));

  const tb = document.getElementById("timerStatusBanner");
  if (locked) {
    tb.classList.remove("hidden");
    tb.textContent = remSec <= 0
      ? "⛔ Đã hết thời gian — máy tự khóa. Đặt thêm phút (+15p hoặc số phút mong muốn) để mở lại."
      : "🔒 Thiết bị đang khóa. Con có thể bấm xin thêm giờ hoặc bố mẹ bấm Mở khóa tại đây.";
  } else if (st.parental && st.parental.remainingSec > 0) {
    tb.classList.remove("hidden");
    tb.textContent = "⏳ Đang đếm ngược khóa sau " + Math.ceil(st.parental.remainingSec / 60) + " phút";
  } else {
    tb.classList.add("hidden");
  }

  // App OTA Version & Update Banner
  const verPill = document.getElementById("appVersionPill");
  const updBanner = document.getElementById("appUpdateBanner");
  const updText = document.getElementById("appUpdateText");
  const updBtn = document.getElementById("appUpdateBtn");
  const dlPhoneTag = document.getElementById("dlPhoneVerTag");
  if (dlPhoneTag && latestReleases.phone && latestReleases.phone.versionName) {
    dlPhoneTag.textContent = "v" + latestReleases.phone.versionName;
  }
  const dlTabletTag = document.getElementById("dlTabletVerTag");
  if (dlTabletTag && latestReleases.tablet && latestReleases.tablet.versionName) {
    dlTabletTag.textContent = "v" + latestReleases.tablet.versionName;
  }
  if (verPill && updBanner && updText && updBtn) {
    const rel = getLatestReleaseForDevice(dev);
    const apkShortUrl = dev.deviceType === "tablet" ? "https://tv.tqd.me/tablet.apk" : "https://tv.tqd.me/phone.apk";
    const devVerCode = Number(rt.appVersionCode || 0);
    const devVerName = rt.appVersionName || (devVerCode ? ("#" + devVerCode) : "");
    const relCode = rel ? Number(rel.versionCode || 0) : 0;
    const relName = rel ? (rel.versionName || "") : "";
    const updSt = rt.updateStatus || "";

    if (isTv) {
      verPill.className = "pill";
      verPill.textContent = "📺 TV";
      updBanner.classList.add("hidden");
    } else if (!relCode) {
      verPill.className = "pill";
      verPill.textContent = devVerName ? ("✅ v" + devVerName) : "📦 APK";
      updBanner.classList.add("hidden");
    } else if (devVerCode >= relCode) {
      verPill.className = "pill ok";
      verPill.textContent = "✅ v" + (devVerName || relName);
      updBanner.classList.add("hidden");
    } else if (devVerCode > 0) {
      verPill.className = "pill warn";
      verPill.textContent = "⬆️ v" + devVerName + " → v" + relName;
      updBanner.classList.remove("hidden");
      updBtn.className = "btn primary sm";
      updBtn.textContent = updSt === "downloading" ? "⏳ Đang tải..." : "⬆️ Cập nhật máy con ngay";
      updBtn.disabled = updSt === "downloading";
      updBtn.onclick = () => triggerRemoteAppUpdate();
      if (updSt === "downloading") {
        updText.textContent = "⬇️ Máy con đang tải v" + relName + " và xác thực SHA-256...";
      } else if (updSt === "ready") {
        updText.textContent = "📦 Máy con đã tải sẵn v" + relName + " — bấm để mở cài đặt ngay!";
      } else if (updSt === "queued" || updSt === "installing") {
        updText.textContent = "⚙️ Đã gửi lệnh cập nhật v" + relName + " xuống máy con...";
      } else if (updSt === "need_permission") {
        updText.textContent = "🔐 Máy con chưa bật quyền cài đặt bản cập nhật — mở app trên máy con bấm mục 4!";
      } else {
        updText.textContent = "🚀 Có bản mới v" + relName + " (máy đang chạy v" + devVerName + ")";
      }
    } else {
      verPill.className = "pill warn";
      verPill.textContent = "📦 Bản cũ (< v" + relName + ")";
      updBanner.classList.remove("hidden");
      updText.textContent = "Bản trên máy con chưa hỗ trợ tự cập nhật. Cài đè 1 lần cuối v" + relName + " để bật Auto-Update vĩnh viễn:";
      updBtn.className = "btn ghost sm";
      updBtn.disabled = false;
      updBtn.textContent = "📋 Copy link v" + relName;
      updBtn.onclick = () => copyText(apkShortUrl);
    }
  }

  // Live Activity Monitor & Recent App Timeline
  const liveBadge = document.getElementById("liveActivityBadge");
  const liveEmoji = document.getElementById("liveAppEmoji");
  const liveName = document.getElementById("liveAppName");
  const liveMeta = document.getElementById("liveAppMeta");
  const liveBlkBtn = document.getElementById("liveBlockAppBtn");
  if (liveBadge && liveEmoji && liveName && liveMeta) {
    const curPkg = rt.currentApp || "";
    const curLbl = rt.currentAppLabel || curPkg;
    const catKey = classifyAppCategory(curPkg, curLbl, rt.currentAppCategory);
    const cat = CAT_META[catKey] || CAT_META.app;
    if (!online) {
      liveBadge.className = "pill";
      liveBadge.textContent = "⚪ Ngoại tuyến";
      liveEmoji.textContent = "📡";
      liveName.textContent = curLbl || "Đang chờ kết nối lại";
      liveMeta.textContent = "Đồng bộ gần nhất: " + fmtTimeAgo(dev.lastSeenAt);
      if (liveBlkBtn) liveBlkBtn.classList.add("hidden");
    } else if (!isScreenOn) {
      liveBadge.className = "pill warn";
      liveBadge.textContent = "🌙 Tắt màn hình";
      liveEmoji.textContent = "🌙";
      liveName.textContent = "Bé đang tắt màn hình điện thoại";
      liveMeta.textContent = "Thời gian còn lại tạm dừng đếm cho đến khi bật màn hình";
      if (liveBlkBtn) liveBlkBtn.classList.add("hidden");
    } else if (locked) {
      liveBadge.className = "pill danger";
      liveBadge.textContent = "🔒 Đang ở màn khóa";
      liveEmoji.textContent = "🔒";
      liveName.textContent = "Màn hình khóa phụ huynh";
      liveMeta.textContent = "Thiết bị đang bị khóa — chờ mở khóa hoặc duyệt giờ";
      if (liveBlkBtn) liveBlkBtn.classList.add("hidden");
    } else if (inParentMode) {
      liveBadge.className = "pill warn";
      liveBadge.textContent = "👨‍👩‍👧 Màn Bố Mẹ";
      liveEmoji.textContent = "👨‍👩‍👧";
      liveName.textContent = curLbl || "Giao diện Bố Mẹ";
      liveMeta.textContent = "Đang tạm thoát Chế độ Trẻ em";
      if (liveBlkBtn) liveBlkBtn.classList.add("hidden");
    } else if (curPkg && !OWN_KIOSK_PACKAGES.has(curPkg)) {
      liveBadge.className = "pill ok";
      liveBadge.innerHTML = '<span class="live-pulse"></span>Đang dùng';
      liveEmoji.textContent = cat.icon;
      liveName.textContent = curLbl;
      liveMeta.textContent = cat.label + " • Mở liên tục " + fmtDurVi(rt.currentAppSessionSec || 0);
      if (liveBlkBtn) {
        const isBlk = isAppBlockedForDevice(dev, curPkg);
        liveBlkBtn.classList.remove("hidden");
        liveBlkBtn.textContent = isBlk ? "✅ Đã chặn" : "🚫 Chặn ngay";
        liveBlkBtn.className = isBlk ? "btn ghost sm" : "btn danger sm";
      }
    } else {
      liveBadge.className = "pill ok";
      liveBadge.innerHTML = '<span class="live-pulse"></span>Trực tuyến';
      liveEmoji.textContent = "🛡️";
      liveName.textContent = "Màn hình chính Trẻ em";
      liveMeta.textContent = "Bé đang ở trang chủ chọn công cụ / app";
      if (liveBlkBtn) liveBlkBtn.classList.add("hidden");
    }
  }

  const tlWrap = document.getElementById("recentActivityList");
  if (tlWrap) {
    tlWrap.innerHTML = "";
    const rec = Array.isArray(rt.recentActivity) ? rt.recentActivity : [];
    if (!rec.length) {
      tlWrap.innerHTML = '<div class="muted">Chưa có phiên dùng app nào hôm nay (đảm bảo đã cấp quyền Thống kê sử dụng trên máy con).</div>';
    } else {
      rec.slice(0, 10).forEach(s => {
        const catKey = classifyAppCategory(s.pkg, s.label, s.category);
        const cat = CAT_META[catKey] || CAT_META.app;
        const item = document.createElement("div");
        item.className = "timeline-item";
        const left = document.createElement("div");
        left.style.cssText = "display:flex;align-items:center;gap:8px;min-width:0;flex:1";
        const ico = document.createElement("span");
        ico.style.fontSize = "19px";
        ico.textContent = cat.icon;
        const txt = document.createElement("div");
        txt.style.minWidth = "0";
        const nm = document.createElement("div");
        nm.style.cssText = "font-weight:700;font-size:13px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis";
        nm.textContent = s.label || s.pkg;
        const sub = document.createElement("div");
        sub.className = "muted";
        sub.textContent = fmtHourMin(s.startedAt) + " • " + cat.label + " • " + fmtDurVi(s.durationSec);
        txt.appendChild(nm);
        txt.appendChild(sub);
        left.appendChild(ico);
        left.appendChild(txt);

        const blk = isAppBlockedForDevice(dev, s.pkg);
        const btn = document.createElement("button");
        btn.type = "button";
        btn.className = blk ? "btn ghost sm" : "btn danger sm";
        btn.textContent = blk ? "✅ Bỏ chặn" : "🚫 Chặn";
        btn.onclick = () => quickToggleBlockApp(s.pkg, s.label || s.pkg);

        item.appendChild(left);
        item.appendChild(btn);
        tlWrap.appendChild(item);
      });
    }
  }

  document.getElementById("tvControlsWrap").classList.toggle("hidden", !isTv);
  renderKioskShield(dev, isTv);
  if (typeof st.vol === "number") {
    document.getElementById("tvVolBadge").textContent = st.muted ? "🔇 Tắt tiếng" : ("🔊 " + st.vol + "/" + (st.max || 50));
    const sl = document.getElementById("tvVolSlider");
    if (sl) { sl.max = st.max || 50; sl.value = st.vol; }
  }
}

function setKioskPillState(elId, active, label) {
  const el = document.getElementById(elId);
  if (!el) return;
  el.className = active ? "pill ok" : "pill";
  el.textContent = (active ? "✅ " : "⚪ ") + label;
}

function renderKioskShield(dev, isTv) {
  const card = document.getElementById("kioskShieldCard");
  if (!card) return;
  card.classList.toggle("hidden", !!isTv);
  if (isTv) return;

  const rt = (dev && dev.runtime) || {};
  const kh = rt.kioskHealth && typeof rt.kioskHealth === "object" ? rt.kioskHealth : null;
  const isDefaultHome = !!(kh && kh.isDefaultHome);
  const hasAccessibility = !!(kh && kh.hasAccessibility);
  const isDeviceAdmin = !!(kh && (kh.isDeviceAdmin || kh.isDeviceOwner));
  const isDeviceOwner = !!(kh && kh.isDeviceOwner);
  const hasUsageAccess = !!(kh && kh.hasUsageAccess);
  const hasOverlay = !!(kh && kh.hasOverlay);

  const layers = [isDefaultHome, hasAccessibility, isDeviceAdmin, isDeviceOwner, hasUsageAccess, hasOverlay];
  const score = layers.filter(Boolean).length;

  const tierBadge = document.getElementById("kioskTierBadge");
  const scoreText = document.getElementById("kioskScoreText");
  const scoreHint = document.getElementById("kioskScoreHint");
  const scoreBar = document.getElementById("kioskScoreBar");

  if (tierBadge) {
    if (!kh) {
      tierBadge.className = "pill warn";
      tierBadge.textContent = "⏳ Chờ đồng bộ v3.6+";
    } else if (Number(kh.kioskTier) === 3 || isDeviceOwner) {
      tierBadge.className = "pill ok";
      tierBadge.textContent = "🔒 Cấp 3 — Tuyệt đối (Device Owner)";
    } else if (Number(kh.kioskTier) === 2 || (hasAccessibility && (isDeviceAdmin || isDefaultHome))) {
      tierBadge.className = "pill info";
      tierBadge.textContent = "🛡️ Cấp 2 — Nâng cao";
    } else {
      tierBadge.className = "pill warn";
      tierBadge.textContent = "⚠️ Cấp 1 — Cơ bản";
    }
  }

  if (scoreText) scoreText.textContent = score + "/6 lớp";
  if (scoreHint) {
    if (!kh) {
      scoreHint.textContent = "Cập nhật máy con lên v3.6 để báo cáo 6 lớp khiên chống thoát.";
    } else if (score === 6) {
      scoreHint.textContent = "Tất cả 6 lớp khiên bảo vệ đã bật tối đa!";
    } else if (isDeviceOwner) {
      scoreHint.textContent = "Device Owner đang khóa cứng (" + score + "/6 lớp).";
    } else if (hasAccessibility && isDeviceAdmin) {
      scoreHint.textContent = "Đang chặn thoát <50ms. Có thể bật thêm Device Owner qua ADB.";
    } else {
      scoreHint.textContent = "Nên bật Trợ năng + Chống gỡ (hoặc Device Owner) trên máy con.";
    }
  }
  if (scoreBar) {
    scoreBar.style.width = Math.round((score / 6) * 100) + "%";
    scoreBar.className = "progress-fill" + (score >= 5 ? "" : (score >= 3 ? " warn" : " danger"));
  }

  setKioskPillState("kioskPillHome", isDefaultHome, "Home mặc định");
  setKioskPillState("kioskPillA11y", hasAccessibility, "Chặn tức thì");
  setKioskPillState("kioskPillAdmin", isDeviceAdmin, "Chống gỡ app");
  setKioskPillState("kioskPillOwner", isDeviceOwner, "Device Owner");
  setKioskPillState("kioskPillUsage", hasUsageAccess, "Thống kê app");
  setKioskPillState("kioskPillOverlay", hasOverlay, "Hiển thị nổi");

  const tamperAlert = document.getElementById("kioskTamperAlert");
  const tamperTitle = document.getElementById("kioskTamperTitle");
  const tamperSub = document.getElementById("kioskTamperSub");
  const escapes = kh ? Number(kh.escapeAttemptsToday || 0) : 0;
  if (tamperAlert && tamperTitle && tamperSub) {
    if (escapes > 0) {
      tamperAlert.classList.remove("hidden");
      tamperTitle.textContent = "🚨 Phát hiện " + escapes + " lần thử thoát Kiosk hôm nay!";
      const attemptName = kh.lastEscapeAttempt ? ("Gần nhất: " + kh.lastEscapeAttempt) : "Đã chặn quay lại Màn hình Trẻ em";
      const timeStr = kh.lastEscapeAt ? (" • Lúc " + fmtHourMin(kh.lastEscapeAt)) : "";
      tamperSub.textContent = attemptName + timeStr;
    } else {
      tamperAlert.classList.add("hidden");
    }
  }
}

function detectOemFromModel(model) {
  const m = String(model || "").toLowerCase();
  if (/samsung|sm-/.test(m)) return "samsung";
  if (/xiaomi|redmi|poco|mi /.test(m)) return "xiaomi";
  if (/oppo|realme|oneplus|cph|rmx/.test(m)) return "oppo";
  if (/vivo|iqoo/.test(m)) return "vivo";
  if (/huawei|honor|clt-|emui/.test(m)) return "huawei";
  if (/amazon|kindle|kf/.test(m)) return "fire";
  if (/lenovo|tb-/.test(m)) return "lenovo";
  return "samsung";
}

function renderOemGuideModal() {
  const strip = document.getElementById("oemTabStrip");
  const detail = document.getElementById("oemDetailBox");
  if (!strip || !detail) return;
  strip.innerHTML = "";
  let selected = OEM_KIOSK_GUIDES.find(o => o.id === activeOemGuideId) || OEM_KIOSK_GUIDES[0];

  OEM_KIOSK_GUIDES.forEach(o => {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "oem-chip" + (o.id === selected.id ? " active" : "");
    btn.textContent = o.label;
    btn.onclick = () => selectOemGuide(o.id);
    strip.appendChild(btn);
  });

  detail.innerHTML = "";
  const titleEl = document.createElement("div");
  titleEl.className = "oem-detail-title";
  titleEl.textContent = selected.title;
  detail.appendChild(titleEl);

  const ol = document.createElement("ol");
  ol.className = "oem-step-list";
  selected.steps.forEach(s => {
    const li = document.createElement("li");
    li.textContent = s;
    ol.appendChild(li);
  });
  detail.appendChild(ol);

  const pkgEl = document.createElement("div");
  pkgEl.className = "oem-pkg-note";
  pkgEl.textContent = selected.packages;
  detail.appendChild(pkgEl);

  const dev = getActiveDevice();
  const scriptEl = document.getElementById("adbCmdScript");
  if (scriptEl) {
    scriptEl.textContent = (dev && dev.deviceType === "tablet")
      ? "./install-tablet.sh --device-owner"
      : "./scripts/enable-device-owner.sh";
  }
}

function selectOemGuide(oemId) {
  activeOemGuideId = oemId;
  renderOemGuideModal();
}

function openKioskOemModal() {
  const dev = getActiveDevice();
  if (dev && dev.model) {
    activeOemGuideId = detectOemFromModel(dev.model);
  }
  renderOemGuideModal();
  const modal = document.getElementById("kioskOemModal");
  if (modal) modal.classList.add("open");
}

function closeKioskOemModal() {
  const modal = document.getElementById("kioskOemModal");
  if (modal) modal.classList.remove("open");
}

function isAppBlockedForDevice(dev, pkg) {
  if (!dev || !pkg) return false;
  const pol = dev.policy || {};
  if (pol.strictWhitelist) {
    return !(pol.allowedPackages || []).includes(pkg);
  }
  return (pol.blockedPackages || []).includes(pkg);
}

async function adjustRemainingTime(deltaMin) {
  const dev = getActiveDevice();
  if (!dev) return;
  const curMin = Math.round(getDeviceRemainingSec(dev) / 60);
  const nextMin = Math.max(0, Math.min(720, curMin + deltaMin));
  await sendSetRemainingTime(nextMin);
}

async function setExactRemainingTime(forcedMin) {
  const inp = document.getElementById("exactRemainingInput");
  const raw = forcedMin !== undefined ? forcedMin : parseInt(inp ? inp.value : "", 10);
  if (Number.isNaN(raw) || raw < 0 || raw > 720) {
    showToast("⚠️ Nhập số phút hợp lệ từ 0 đến 720!");
    return;
  }
  if (inp && forcedMin === undefined) inp.value = "";
  await sendSetRemainingTime(Math.round(raw));
}

async function sendSetRemainingTime(mins) {
  const dev = getActiveDevice();
  if (!dev) return;
  hap(18);
  const { data } = await apiFetch("/api/devices/command", {
    method: "POST",
    body: {
      deviceId: dev.deviceId,
      commandType: "set_remaining_time",
      payload: {
        minutes: mins,
        message: mins === 0 ? "Đã hết thời gian sử dụng hôm nay" : ("Bố mẹ đã đặt lại thời gian còn lại: " + mins + " phút")
      }
    }
  });
  if (!data || !data.ok) {
    showToast("⚠️ " + (data && data.error ? data.error : "Không thể cập nhật thời gian"));
    if (data && data.code === "subscription_expired") switchMainTab("account");
    return;
  }
  dev.runtime = { ...(dev.runtime || {}), remainingSec: mins * 60 };
  dev.isLocked = mins === 0;
  renderDeviceStrip();
  renderActiveDeviceState();
  showToast(mins === 0 ? "⛔ Đã đặt 0 phút và khóa máy ngay!" : ("⏱️ Thời gian còn lại của bé hiện là: " + mins + " phút!"));
}

async function smartUnlockPrompt() {
  const dev = getActiveDevice();
  if (!dev) return;
  const remSec = getDeviceRemainingSec(dev);
  if (remSec <= 0) {
    const inp = document.getElementById("exactRemainingInput");
    if (inp) {
      inp.value = "15";
      inp.focus();
      inp.select();
    }
    showToast("⚠️ Thời gian còn lại đang là 0 phút! Bấm +15p hoặc ✅ Đặt phút để mở khóa.");
    return;
  }
  await quickCommand("unlock", 0);
}

async function triggerRemoteAppUpdate() {
  const dev = getActiveDevice();
  if (!dev) return;
  hap(18);
  const { data } = await apiFetch("/api/devices/command", {
    method: "POST",
    body: { deviceId: dev.deviceId, commandType: "update_app", payload: {} }
  });
  if (!data || !data.ok) {
    showToast("⚠️ " + (data && data.error ? data.error : "Không thể gửi lệnh cập nhật"));
    return;
  }
  if (data.latestRelease) latestReleases[getReleaseKeyForDevice(dev)] = data.latestRelease;
  dev.runtime = { ...(dev.runtime || {}), updateStatus: "queued" };
  renderActiveDeviceState();
  showToast("⬆️ Đã gửi lệnh tự động cập nhật xuống máy con!");
}

async function quickBlockCurrentApp() {
  const dev = getActiveDevice();
  if (!dev || !dev.runtime || !dev.runtime.currentApp) return;
  await quickToggleBlockApp(dev.runtime.currentApp, dev.runtime.currentAppLabel || dev.runtime.currentApp);
}

async function quickToggleBlockApp(pkg, label) {
  const dev = getActiveDevice();
  if (!dev || !pkg || OWN_KIOSK_PACKAGES.has(pkg)) return;
  hap(18);
  const pol = { ...(dev.policy || {}) };
  const blocked = new Set(pol.blockedPackages || []);
  const allowed = new Set(pol.allowedPackages || []);
  let nowBlocked = false;
  if (pol.strictWhitelist) {
    if (allowed.has(pkg)) {
      allowed.delete(pkg);
      blocked.add(pkg);
      nowBlocked = true;
    } else {
      allowed.add(pkg);
      blocked.delete(pkg);
      nowBlocked = false;
    }
  } else {
    if (blocked.has(pkg)) {
      blocked.delete(pkg);
      allowed.add(pkg);
      nowBlocked = false;
    } else {
      blocked.add(pkg);
      allowed.delete(pkg);
      nowBlocked = true;
    }
  }
  pol.blockedPackages = Array.from(blocked);
  pol.allowedPackages = Array.from(allowed);

  const { data } = await apiFetch("/api/devices/policy", {
    method: "POST",
    body: { deviceId: dev.deviceId, dailyLimitMin: Number(dev.dailyLimitMin || 120), policy: pol }
  });
  if (!data || !data.ok) {
    showToast("⚠️ Không thể cập nhật chặn ứng dụng");
    return;
  }
  userDevices = data.devices || userDevices;
  policyDraftDeviceId = "";
  populatePolicyForm();
  renderActiveDeviceState();
  refreshUsageData();
  showToast(nowBlocked ? ("🚫 Đã chặn " + (label || pkg) + "!") : ("✅ Đã mở lại " + (label || pkg) + "!"));
}

async function quickCommand(commandType, minutes) {
  const dev = getActiveDevice();
  if (!dev) return;
  hap(18);
  const msg = (document.getElementById("parentMsgInput").value || "").trim();
  const payload = { minutes: minutes || 0, message: msg };

  // Also emit MQTT for TV / legacy tablets
  if (commandType === "lock") sendCloudCmd({ type: "parental", action: "lock_now", minutes: 0, message: msg });
  else if (commandType === "unlock") sendCloudCmd({ type: "parental", action: "unlock", minutes: 0, message: msg });
  else if (commandType === "grant_time") sendCloudCmd({ type: "parental", action: "add", minutes: minutes, message: msg });

  const { data } = await apiFetch("/api/devices/command", {
    method: "POST",
    body: { deviceId: dev.deviceId, commandType, payload }
  });
  if (!data || !data.ok) {
    showToast("⚠️ " + (data && data.error ? data.error : "Không thể gửi lệnh"));
    if (data && data.code === "subscription_expired") switchMainTab("account");
    return;
  }
  if (commandType === "lock") { dev.isLocked = true; showToast("🔒 Đã gửi lệnh khóa màn hình!"); }
  else if (commandType === "unlock") { dev.isLocked = false; showToast("🔓 Đã gửi lệnh mở khóa!"); }
  else if (commandType === "grant_time") { dev.isLocked = false; showToast("➕ Đã thưởng thêm +" + minutes + " phút!"); }
  else if (commandType === "enter_kids_mode") { dev.runtime = { ...(dev.runtime || {}), parentMode: false }; showToast("🛡️ Đã gửi lệnh bật Màn hình Trẻ em!"); }
  else if (commandType === "enter_parent_mode") { dev.runtime = { ...(dev.runtime || {}), parentMode: true }; dev.isLocked = false; showToast("👨‍👩‍👧 Đã gửi lệnh chuyển về Màn hình Bố Mẹ!"); }
  renderActiveDeviceState();
}

function setQuickMsg(txt) {
  document.getElementById("parentMsgInput").value = txt;
}

async function sendCountdownTimer(mins) {
  const dev = getActiveDevice();
  if (!dev) return;
  hap(18);
  const msg = (document.getElementById("parentMsgInput").value || "").trim() || ("Còn " + mins + " phút nữa máy sẽ tự nghỉ con nhé!");
  sendCloudCmd({ type: "parental", action: "timer", minutes: mins, message: msg });
  const { data } = await apiFetch("/api/devices/command", {
    method: "POST",
    body: { deviceId: dev.deviceId, commandType: "timer", payload: { minutes: mins, message: msg } }
  });
  if (!data || !data.ok) {
    showToast("⚠️ " + (data && data.error ? data.error : "Lỗi gửi hẹn giờ"));
    return;
  }
  showToast("⏱️ Đã hẹn giờ khóa sau " + mins + " phút!");
}

async function sendParentMessageOnly() {
  const dev = getActiveDevice();
  if (!dev) return;
  const msg = (document.getElementById("parentMsgInput").value || "").trim();
  if (!msg) { showToast("⚠️ Hãy nhập lời nhắn trước!"); return; }
  sendCloudCmd({ type: "parental", action: "message", minutes: 0, message: msg });
  const { data } = await apiFetch("/api/devices/command", {
    method: "POST",
    body: { deviceId: dev.deviceId, commandType: "message", payload: { message: msg } }
  });
  if (!data || !data.ok) { showToast("⚠️ " + (data && data.error ? data.error : "Lỗi gửi lời nhắn")); return; }
  showToast("📢 Đã gửi lời nhắn lên màn hình của con!");
}

// Usage & Policy
let policyDraftAllowed = new Set();
let policyDraftBlocked = new Set();
let policyDraftDeviceId = "";

function openKidsCustomizer() {
  switchMainTab("rules");
  setTimeout(() => {
    const el = document.getElementById("kidsCustomizerCard");
    if (el) el.scrollIntoView({ behavior: "smooth", block: "start" });
  }, 60);
}

function getAllKnownDeviceApps(dev) {
  const map = new Map();
  const rtApps = (dev && dev.runtime && Array.isArray(dev.runtime.installedApps)) ? dev.runtime.installedApps : [];
  rtApps.forEach(a => { if (a.pkg) map.set(a.pkg, a.label || a.pkg); });
  if (usageData && Array.isArray(usageData.apps)) {
    usageData.apps.forEach(a => { if (a.pkg && !map.has(a.pkg)) map.set(a.pkg, a.label || a.pkg); });
  }
  const st = dev ? deviceMqttStates[dev.deviceId] : null;
  if (st && Array.isArray(st.tabletApps)) {
    st.tabletApps.forEach(a => { if (a.pkg) map.set(a.pkg, a.label || a.pkg); });
  }
  return Array.from(map.entries()).map(([pkg, label]) => ({ pkg, label }));
}

function populatePolicyForm() {
  const dev = getActiveDevice();
  if (!dev) return;
  const pol = dev.policy || {};
  const tools = pol.kidsTools || {};
  const lim = Number(dev.dailyLimitMin || 120);
  document.getElementById("polDailyLimit").value = lim;
  document.getElementById("polDailyLimitVal").textContent = lim + " phút";
  document.getElementById("polWdEnable").checked = !!pol.bedtimeWeekdayEnabled;
  document.getElementById("polWdStart").value = pol.bedtimeWeekdayStart || "21:30";
  document.getElementById("polWdEnd").value = pol.bedtimeWeekdayEnd || "06:30";
  document.getElementById("polWeEnable").checked = !!pol.bedtimeWeekendEnabled;
  document.getElementById("polWeStart").value = pol.bedtimeWeekendStart || "22:30";
  document.getElementById("polWeEnd").value = pol.bedtimeWeekendEnd || "07:00";
  document.getElementById("polEyeCare").checked = pol.eyeCareEnabled !== false;
  document.getElementById("polStrictWhitelist").checked = !!pol.strictWhitelist;

  document.getElementById("polParentPhone").value = pol.parentPhone || "";
  const phone2El = document.getElementById("polParentPhone2");
  if (phone2El) phone2El.value = pol.parentPhone2 || "";
  const zaloAllowEl = document.getElementById("polAllowZaloCalls");
  if (zaloAllowEl) zaloAllowEl.checked = pol.allowZaloCalls !== false;
  const zaloFreeEl = document.getElementById("polZaloFreeCallMin");
  if (zaloFreeEl) zaloFreeEl.value = String(pol.zaloFreeCallMin !== undefined ? pol.zaloFreeCallMin : 10);
  document.getElementById("toolCallParent").checked = tools.callParent !== false;
  document.getElementById("toolPomodoro").checked = tools.pomodoro !== false;
  document.getElementById("toolCalculator").checked = tools.calculator !== false;
  document.getElementById("toolClock").checked = tools.clock !== false;
  document.getElementById("toolCamera").checked = false;
  document.getElementById("toolAskTime").checked = tools.askTime !== false;
  document.getElementById("toolRewards").checked = tools.rewards !== false;
  const toolQuizEl = document.getElementById("toolQuiz");
  if (toolQuizEl) toolQuizEl.checked = tools.quiz !== false;
  const toolHwCamEl = document.getElementById("toolHomeworkCamera");
  if (toolHwCamEl) toolHwCamEl.checked = tools.homeworkCamera !== false;
  const gradeEl = document.getElementById("polChildGrade");
  if (gradeEl) gradeEl.value = String(pol.childGrade || 3);
  const capEl = document.getElementById("polQuizDailyCap");
  if (capEl) capEl.value = String(pol.quizDailyCapMinutes !== undefined ? pol.quizDailyCapMinutes : 25);
  const qEnEl = document.getElementById("polQuizEnabled");
  if (qEnEl) qEnEl.checked = pol.quizEnabled !== false;
  const qAutoEl = document.getElementById("polQuizAutoGrant");
  if (qAutoEl) qAutoEl.checked = pol.quizAutoGrant !== false;
  const pCamEl = document.getElementById("polProofCamera");
  if (pCamEl) pCamEl.checked = pol.proofCameraEnabled !== false;

  policyDraftDeviceId = dev.deviceId;
  policyDraftAllowed = new Set(pol.allowedPackages || []);
  policyDraftBlocked = new Set(pol.blockedPackages || []);
  renderPolicyApps();
}

function presetPolicyApps(mode) {
  const dev = getActiveDevice();
  if (!dev) return;
  hap(16);
  const all = getAllKnownDeviceApps(dev);
  const gameRe = /roblox|freefire|trill|musically|tiktok|facebook|katana|orca|lazada|blockblast|stickwar|game/i;
  const studyRe = /duolingo|chess|docs|editors|chatgpt|calculator|calendar|notepad|clock|deskclock|translate|dictionary/i;

  policyDraftAllowed = new Set();
  policyDraftBlocked = new Set();

  if (mode === "all") {
    document.getElementById("polStrictWhitelist").checked = false;
    all.forEach(a => policyDraftAllowed.add(a.pkg));
    showToast("✅ Đã chọn cho phép tất cả ứng dụng");
  } else if (mode === "study") {
    document.getElementById("polStrictWhitelist").checked = true;
    all.forEach(a => {
      if (studyRe.test(a.pkg) || studyRe.test(a.label)) policyDraftAllowed.add(a.pkg);
      else policyDraftBlocked.add(a.pkg);
    });
    showToast("📚 Đã bật Chế độ Trẻ em — chỉ cho mở app học tập & công cụ");
  } else if (mode === "nogames") {
    document.getElementById("polStrictWhitelist").checked = false;
    all.forEach(a => {
      if (gameRe.test(a.pkg) || gameRe.test(a.label)) policyDraftBlocked.add(a.pkg);
      else policyDraftAllowed.add(a.pkg);
    });
    showToast("🚫 Đã đánh dấu chặn Game & Mạng xã hội");
  }
  renderPolicyApps();
}

function renderPolicyApps() {
  const dev = getActiveDevice();
  const wrap = document.getElementById("policyAppsList");
  if (!dev || !wrap) return;
  if (policyDraftDeviceId !== dev.deviceId) {
    const pol = dev.policy || {};
    policyDraftDeviceId = dev.deviceId;
    policyDraftAllowed = new Set(pol.allowedPackages || []);
    policyDraftBlocked = new Set(pol.blockedPackages || []);
  }
  const strict = document.getElementById("polStrictWhitelist").checked;
  const filter = (document.getElementById("appSearchInput").value || "").trim().toLowerCase();

  const list = getAllKnownDeviceApps(dev)
    .filter(x => !filter || x.label.toLowerCase().includes(filter) || x.pkg.toLowerCase().includes(filter));

  wrap.innerHTML = "";
  if (!list.length) {
    wrap.innerHTML = '<div class="muted">Chờ thiết bị đồng bộ danh sách ứng dụng (khoảng 10 giây sau khi mở app trên máy của con).</div>';
    return;
  }

  list.forEach(a => {
    const row = document.createElement("div");
    row.className = "app-row";
    const left = document.createElement("div");
    const nm = document.createElement("div");
    nm.className = "app-row-name";
    nm.textContent = a.label;
    const pk = document.createElement("div");
    pk.className = "app-row-pkg";
    pk.textContent = a.pkg;
    left.appendChild(nm);
    left.appendChild(pk);

    const chk = document.createElement("input");
    chk.type = "checkbox";
    chk.style.width = "19px";
    chk.style.height = "19px";
    chk.style.accentColor = "#22c55e";
    chk.checked = strict ? policyDraftAllowed.has(a.pkg) : !policyDraftBlocked.has(a.pkg);
    chk.onchange = () => {
      if (chk.checked) {
        policyDraftAllowed.add(a.pkg);
        policyDraftBlocked.delete(a.pkg);
      } else {
        policyDraftAllowed.delete(a.pkg);
        policyDraftBlocked.add(a.pkg);
      }
    };

    row.appendChild(left);
    row.appendChild(chk);
    wrap.appendChild(row);
  });
}

async function saveDevicePolicy() {
  const dev = getActiveDevice();
  if (!dev) return;
  hap(18);
  const dailyLimitMin = parseInt(document.getElementById("polDailyLimit").value || "120", 10);
  const strictWhitelist = document.getElementById("polStrictWhitelist").checked;
  const allApps = getAllKnownDeviceApps(dev);

  // Sync draft sets for apps that haven't been explicitly checked yet when not strict
  const allowedPackages = [];
  const blockedPackages = [];
  if (allApps.length > 0) {
    allApps.forEach(a => {
      const isAllowed = strictWhitelist ? policyDraftAllowed.has(a.pkg) : !policyDraftBlocked.has(a.pkg);
      if (isAllowed) allowedPackages.push(a.pkg);
      else blockedPackages.push(a.pkg);
    });
  } else {
    policyDraftAllowed.forEach(p => allowedPackages.push(p));
    policyDraftBlocked.forEach(p => blockedPackages.push(p));
  }

  const policy = {
    bedtimeWeekdayEnabled: document.getElementById("polWdEnable").checked,
    bedtimeWeekdayStart: document.getElementById("polWdStart").value || "21:30",
    bedtimeWeekdayEnd: document.getElementById("polWdEnd").value || "06:30",
    bedtimeWeekendEnabled: document.getElementById("polWeEnable").checked,
    bedtimeWeekendStart: document.getElementById("polWeStart").value || "22:30",
    bedtimeWeekendEnd: document.getElementById("polWeEnd").value || "07:00",
    eyeCareEnabled: document.getElementById("polEyeCare").checked,
    eyeCareIntervalMin: 20,
    strictWhitelist,
    parentPhone: (document.getElementById("polParentPhone").value || "").trim(),
    parentPhone2: (document.getElementById("polParentPhone2") ? document.getElementById("polParentPhone2").value : "").trim(),
    allowZaloCalls: document.getElementById("polAllowZaloCalls") ? document.getElementById("polAllowZaloCalls").checked : true,
    zaloFreeCallMin: parseInt((document.getElementById("polZaloFreeCallMin") ? document.getElementById("polZaloFreeCallMin").value : "10") || "10", 10),
    childGrade: parseInt((document.getElementById("polChildGrade") ? document.getElementById("polChildGrade").value : "3") || "3", 10),
    quizDailyCapMinutes: parseInt((document.getElementById("polQuizDailyCap") ? document.getElementById("polQuizDailyCap").value : "25") || "25", 10),
    quizEnabled: document.getElementById("polQuizEnabled") ? document.getElementById("polQuizEnabled").checked : true,
    quizAutoGrant: document.getElementById("polQuizAutoGrant") ? document.getElementById("polQuizAutoGrant").checked : true,
    proofCameraEnabled: document.getElementById("polProofCamera") ? document.getElementById("polProofCamera").checked : true,
    kidsTools: {
      callParent: document.getElementById("toolCallParent").checked,
      pomodoro: document.getElementById("toolPomodoro").checked,
      calculator: document.getElementById("toolCalculator").checked,
      camera: false,
      clock: document.getElementById("toolClock").checked,
      askTime: document.getElementById("toolAskTime").checked,
      rewards: document.getElementById("toolRewards").checked,
      quiz: document.getElementById("toolQuiz") ? document.getElementById("toolQuiz").checked : true,
      homeworkCamera: document.getElementById("toolHomeworkCamera") ? document.getElementById("toolHomeworkCamera").checked : true
    },
    allowedPackages,
    blockedPackages
  };

  sendCloudCmd({ type: "schedule", enabled: policy.bedtimeWeekdayEnabled, start: policy.bedtimeWeekdayStart, end: policy.bedtimeWeekdayEnd });

  const { data } = await apiFetch("/api/devices/policy", {
    method: "POST",
    body: { deviceId: dev.deviceId, dailyLimitMin, policy }
  });
  if (!data || !data.ok) {
    showToast("⚠️ " + (data && data.error ? data.error : "Lỗi lưu quy tắc"));
    return;
  }
  userDevices = data.devices || userDevices;
  renderActiveDeviceState();
  showToast("✅ Đã lưu Màn hình Trẻ em & đồng bộ xuống máy của con!");
}

async function refreshUsageData() {
  const dev = getActiveDevice();
  if (!dev) return;
  const { data } = await apiFetch("/api/devices/usage?deviceId=" + encodeURIComponent(dev.deviceId));
  if (!data || !data.ok) return;
  usageData = data;
  document.getElementById("usageDayBadge").textContent = data.dayKey;

  const catWrap = document.getElementById("usageCatBreakdown");
  if (catWrap) catWrap.innerHTML = "";
  const appsWrap = document.getElementById("todayAppsChart");
  appsWrap.innerHTML = "";
  const apps = data.apps || [];
  if (!apps.length) {
    appsWrap.innerHTML = '<div class="muted">Hôm nay thiết bị chưa gửi thống kê sử dụng.</div>';
  } else {
    const catTotals = {};
    const maxMin = Math.max(1, ...apps.map(a => a.minutes));
    apps.forEach(a => {
      const catKey = classifyAppCategory(a.pkg, a.label, a.category);
      const cat = CAT_META[catKey] || CAT_META.app;
      catTotals[catKey] = (catTotals[catKey] || 0) + Number(a.minutes || 0);

      const row = document.createElement("div");
      row.className = "usage-row";
      const hd = document.createElement("div");
      hd.className = "usage-head";
      const nm = document.createElement("span");
      nm.textContent = cat.icon + " " + (a.label || a.pkg);

      const rightWrap = document.createElement("span");
      rightWrap.style.cssText = "display:inline-flex;align-items:center;gap:6px";
      const mn = document.createElement("span");
      mn.style.color = "#38bdf8";
      mn.textContent = a.minutes + " phút";
      const blk = isAppBlockedForDevice(dev, a.pkg);
      const blkBtn = document.createElement("button");
      blkBtn.type = "button";
      blkBtn.className = blk ? "btn ghost sm" : "btn danger sm";
      blkBtn.style.padding = "2px 7px";
      blkBtn.textContent = blk ? "✅ Bỏ chặn" : "🚫 Chặn";
      blkBtn.onclick = () => quickToggleBlockApp(a.pkg, a.label || a.pkg);
      rightWrap.appendChild(mn);
      rightWrap.appendChild(blkBtn);

      hd.appendChild(nm);
      hd.appendChild(rightWrap);
      const tr = document.createElement("div");
      tr.className = "progress-track";
      const fl = document.createElement("div");
      fl.className = "progress-fill";
      fl.style.width = Math.max(6, Math.round((a.minutes * 100) / maxMin)) + "%";
      tr.appendChild(fl);
      row.appendChild(hd);
      row.appendChild(tr);
      appsWrap.appendChild(row);
    });

    if (catWrap) {
      Object.entries(catTotals)
        .sort((a, b) => b[1] - a[1])
        .forEach(([k, total]) => {
          const cat = CAT_META[k] || CAT_META.app;
          const chip = document.createElement("span");
          chip.className = "pill " + (k === "study" ? "ok" : (k === "game" ? "danger" : "warn"));
          chip.textContent = cat.icon + " " + cat.label + ": " + total + "p";
          catWrap.appendChild(chip);
        });
    }
  }

  const wkWrap = document.getElementById("weeklyChart");
  wkWrap.innerHTML = "";
  const weekly = data.weekly || [];
  if (!weekly.length) {
    wkWrap.innerHTML = '<div class="muted">Chưa có dữ liệu 7 ngày.</div>';
  } else {
    const maxW = Math.max(1, ...weekly.map(w => w.totalMinutes || 0));
    weekly.forEach(w => {
      const col = document.createElement("div");
      col.className = "w-col";
      const val = document.createElement("div");
      val.className = "w-val";
      val.textContent = (w.totalMinutes || 0) + "p";
      const bw = document.createElement("div");
      bw.className = "w-bar-wrap";
      const bar = document.createElement("div");
      bar.className = "w-bar";
      bar.style.height = Math.max(8, Math.round(((w.totalMinutes || 0) * 100) / maxW)) + "%";
      bw.appendChild(bar);
      const lbl = document.createElement("div");
      lbl.className = "w-lbl";
      lbl.textContent = (w.dayKey || "").slice(5);
      col.appendChild(val);
      col.appendChild(bw);
      col.appendChild(lbl);
      wkWrap.appendChild(col);
    });
  }
  renderPolicyApps();
}

// Requests & Approval Flow
function getPendingRequestsFiltered() {
  const nowMs = Date.now();
  return requestsList.filter(r => r.status === "pending" && (!r.expiresAt || r.expiresAt > nowMs));
}

function fmtTtlClock(expiresAt) {
  const remSec = Math.max(0, Math.floor((Number(expiresAt || 0) - Date.now()) / 1000));
  const m = Math.floor(remSec / 60);
  const s = remSec % 60;
  return String(m).padStart(2, "0") + ":" + String(s).padStart(2, "0");
}

function renderPendingRequestList(container, pendingList) {
  if (!container) return;
  container.innerHTML = "";
  if (!pendingList.length) {
    container.innerHTML = '<div class="muted">Hiện không có yêu cầu nào đang chờ duyệt.</div>';
    return;
  }

  pendingList.forEach(r => {
    const reqMin = Math.max(5, Number(r.requestedMinutes || 15));
    const childLabel = r.childName ? (r.childName + " (" + (r.deviceName || r.deviceId) + ")") : (r.deviceName || r.deviceId);
    const devMatch = userDevices.find(d => d.deviceId === r.deviceId);
    const attempts = Math.max(1, Number(r.attemptCount || 1));

    const item = document.createElement("div");
    item.className = "req-item";

    const head = document.createElement("div");
    head.style.cssText = "display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap";
    const whoWrap = document.createElement("div");
    whoWrap.style.cssText = "display:flex;align-items:center;gap:8px;min-width:0";
    const av = document.createElement("div");
    av.className = "avatar-circle sm";
    renderAvatarEl(av, r.childAvatar, "🧒");
    const title = document.createElement("b");
    title.style.color = "#fef08a";
    title.textContent = childLabel;
    whoWrap.appendChild(av);
    whoWrap.appendChild(title);
    if (attempts > 1) {
      const attPill = document.createElement("span");
      attPill.className = "pill warn";
      attPill.textContent = "🔁 Bấm " + attempts + " lần";
      whoWrap.appendChild(attPill);
    }

    const ttlSpan = document.createElement("span");
    ttlSpan.className = "pill req-ttl";
    if (r.expiresAt) {
      ttlSpan.setAttribute("data-expires", String(r.expiresAt));
      ttlSpan.textContent = "⏳ Tự xóa sau " + fmtTtlClock(r.expiresAt);
    } else {
      ttlSpan.textContent = fmtTimeAgo(r.createdAt);
    }
    head.appendChild(whoWrap);
    head.appendChild(ttlSpan);

    const sumBox = document.createElement("div");
    sumBox.className = "req-summary-box";
    const askLine = document.createElement("div");
    askLine.style.fontWeight = "800";
    askLine.textContent = (r.requestType === "unlock" ? "🔓 Con xin mở khóa: +" : "🙋 Con xin thêm: +") + reqMin + " phút";
    const reasonLine = document.createElement("div");
    reasonLine.style.fontSize = "12.5px";
    reasonLine.textContent = (r.appLabel ? ("Ứng dụng: " + r.appLabel + " — ") : "Lý do: ") + (r.reason || "Xin bố mẹ mở khóa");
    sumBox.appendChild(askLine);
    sumBox.appendChild(reasonLine);
    if (devMatch) {
      const remSecDev = getDeviceRemainingSec(devMatch);
      const usageLine = document.createElement("div");
      usageLine.className = "muted";
      usageLine.style.marginTop = "2px";
      usageLine.textContent = "Hiện máy còn: " + fmtDurVi(remSecDev) + " • Đã dùng: " + Number(devMatch.usedTodayMin || 0) + "p";
      sumBox.appendChild(usageLine);
    }

    const btns = document.createElement("div");
    btns.className = "grid-3";
    [
      ["✅ Duyệt +" + reqMin + "p", "approve", reqMin, false, "btn ok sm"],
      ["⏱️ Đổi phút", "approve", reqMin, true, "btn primary sm"],
      ["❌ Từ chối", "reject", 0, false, "btn danger sm"]
    ].forEach(([lbl, mode, mins, focusCustom, cls]) => {
      const b = document.createElement("button");
      b.type = "button";
      b.className = cls;
      b.textContent = lbl;
      b.onclick = () => openResolveReqModal(r, mode, mins, focusCustom);
      btns.appendChild(b);
    });

    item.appendChild(head);
    item.appendChild(sumBox);
    item.appendChild(btns);
    container.appendChild(item);
  });
}

function triggerFloatingReqNotif(reqObj) {
  const el = document.getElementById("floatingReqNotif");
  if (!el || !reqObj) return;
  const childLabel = reqObj.childName
    ? (reqObj.childName + " (" + (reqObj.deviceName || reqObj.deviceId) + ")")
    : (reqObj.deviceName || "Con");
  const reqMin = Math.max(5, Number(reqObj.requestedMinutes || 15));
  const attempts = Math.max(1, Number(reqObj.attemptCount || 1));

  renderAvatarEl(document.getElementById("fltReqAvatar"), reqObj.childAvatar, "🧒");
  document.getElementById("fltReqTitle").textContent = "🔔 " + childLabel + " xin +" + reqMin + " phút" + (attempts > 1 ? (" (bấm " + attempts + " lần)") : "");
  document.getElementById("fltReqSub").textContent = reqObj.reason || "Chạm Xem để duyệt hoặc từ chối (tự ẩn sau 15p)";

  // Reset CSS animation cleanly
  const bar = document.getElementById("fltReqProgress");
  if (bar) {
    bar.style.animation = "none";
    void bar.offsetWidth;
    bar.style.animation = "";
  }
  el.classList.add("show");
  clearTimeout(floatingHideTimer);
  floatingHideTimer = setTimeout(() => hideFloatingReqNotif(), 8000);
}

function hideFloatingReqNotif() {
  clearTimeout(floatingHideTimer);
  const el = document.getElementById("floatingReqNotif");
  if (el) el.classList.remove("show");
}

function openReqInboxModal() {
  hideFloatingReqNotif();
  document.getElementById("reqInboxModal").classList.add("open");
}

function closeReqInboxModal() {
  document.getElementById("reqInboxModal").classList.remove("open");
}

function openReqInboxFromFloating() {
  hideFloatingReqNotif();
  const pending = getPendingRequestsFiltered();
  if (pending.length === 1) {
    openResolveReqModal(pending[0], "approve", Math.max(5, Number(pending[0].requestedMinutes || 15)), false);
  } else {
    openReqInboxModal();
  }
}

async function clearAllPendingRequests() {
  const { data } = await apiFetch("/api/requests/clear-pending", { method: "POST", body: {} });
  if (!data || !data.ok) {
    showToast("⚠️ Không thể dọn các yêu cầu đang chờ");
    return;
  }
  hideFloatingReqNotif();
  showToast("🧹 Đã đóng " + Number(data.clearedCount || 0) + " yêu cầu chờ duyệt!");
  await refreshRequests();
}

function tickRequestCountdowns() {
  const els = document.querySelectorAll(".req-ttl[data-expires]");
  let expiredAny = false;
  els.forEach(el => {
    const exp = Number(el.getAttribute("data-expires") || 0);
    if (!exp) return;
    if (exp <= Date.now()) {
      expiredAny = true;
      el.textContent = "⏳ Đã hết hạn";
    } else {
      el.textContent = "⏳ Tự xóa sau " + fmtTtlClock(exp);
    }
  });
  if (expiredAny) {
    refreshRequests();
  }
}

async function refreshRequests() {
  if (!authToken) return;
  const { data } = await apiFetch("/api/requests");
  if (!data || !data.ok) return;
  requestsList = data.requests || [];
  const pending = getPendingRequestsFiltered();

  if (pending.length > lastPendingCount && "Notification" in window && Notification.permission === "granted") {
    try {
      const r0 = pending[0];
      const lbl = r0.childName || r0.deviceName || "Con";
      new Notification("🔔 " + lbl + " xin +" + (r0.requestedMinutes || 15) + " phút", {
        body: r0.reason || "Mở tv.tqd.me để xem (tự xóa sau 15 phút)"
      });
    } catch (_) {}
  }
  lastPendingCount = pending.length;

  const pendingProofCnt = proofsList.filter(p => p.status === "pending").length;
  const totalPendingBadge = pending.length + pendingProofCnt;
  const bellBadge = document.getElementById("notifBellBadge");
  if (bellBadge) {
    bellBadge.textContent = String(totalPendingBadge);
    bellBadge.classList.toggle("hidden", totalPendingBadge === 0);
  }
  const navBadge = document.getElementById("navReqBadge");
  if (navBadge) {
    navBadge.textContent = String(totalPendingBadge);
    navBadge.classList.toggle("hidden", totalPendingBadge === 0);
  }
  const tabCount = document.getElementById("tabPendingCountPill");
  if (tabCount) tabCount.textContent = String(pending.length);
  const tabClr = document.getElementById("tabClearPendingBtn");
  if (tabClr) tabClr.classList.toggle("hidden", pending.length === 0);
  const modClr = document.getElementById("modalClearPendingBtn");
  if (modClr) modClr.classList.toggle("hidden", pending.length === 0);

  if (pending.length > 0) {
    const r0 = pending[0];
    const sig = String(r0.id) + ":" + String(r0.attemptCount || 1);
    if (sig !== lastSeenReqSig) {
      lastSeenReqSig = sig;
      triggerFloatingReqNotif(r0);
    }
  } else {
    lastSeenReqSig = "";
    hideFloatingReqNotif();
  }

  renderPendingRequestList(document.getElementById("tabPendingRequestsList"), pending);
  renderPendingRequestList(document.getElementById("inboxModalList"), pending);

  const hist = document.getElementById("requestHistoryList");
  if (hist) {
    hist.innerHTML = "";
    if (!requestsList.length) {
      hist.innerHTML = '<div class="muted">Chưa có lịch sử yêu cầu nào.</div>';
    } else {
      requestsList.slice(0, 15).forEach(r => {
        const row = document.createElement("div");
        row.className = "admin-row";
        const left = document.createElement("div");
        const t = document.createElement("div");
        t.style.fontWeight = "700";
        const label = r.childName ? (r.childName + " (" + (r.deviceName || "Thiết bị") + ")") : (r.deviceName || "Thiết bị");
        const reqMin = Math.max(5, Number(r.requestedMinutes || 15));
        t.textContent = label + " (xin +" + reqMin + "p) — " + (r.reason || r.requestType);
        const s = document.createElement("div");
        s.className = "muted";
        s.textContent = fmtDateTime(r.createdAt) + (r.parentNote ? (" • Lời nhắn: " + r.parentNote) : "");
        left.appendChild(t);
        left.appendChild(s);

        const st = document.createElement("span");
        st.className = "pill " + (r.status === "approved" ? "ok" : (r.status === "rejected" ? "danger" : "warn"));
        st.textContent = r.status === "approved" ? ("✅ Duyệt +" + r.grantedMinutes + "p") : (r.status === "rejected" ? "❌ Từ chối" : "⏳ Chờ duyệt");
        row.appendChild(left);
        row.appendChild(st);
        hist.appendChild(row);
      });
    }
  }
}

let activeResolveReq = null;
let resolveReqMode = "set";

function setResolveReqMode(mode) {
  resolveReqMode = mode === "add" ? "add" : "set";
  const setBtn = document.getElementById("resReqModeSetBtn");
  const addBtn = document.getElementById("resReqModeAddBtn");
  if (setBtn) setBtn.className = "btn sm " + (resolveReqMode === "set" ? "primary" : "ghost");
  if (addBtn) addBtn.className = "btn sm " + (resolveReqMode === "add" ? "primary" : "ghost");
  updateResolveReqPreview();
}

function openResolveReqModal(reqObj, mode, initialMins, focusCustom) {
  hideFloatingReqNotif();
  closeReqInboxModal();
  activeResolveReq = reqObj;
  const reqMin = Math.max(5, Number((reqObj && reqObj.requestedMinutes) || 15));
  const childLabel = reqObj
    ? (reqObj.childName ? (reqObj.childName + " (" + (reqObj.deviceName || reqObj.deviceId) + ")") : (reqObj.deviceName || reqObj.deviceId))
    : "Con";
  const act = mode === "reject" ? "reject" : "approve";

  document.getElementById("resReqId").value = reqObj ? String(reqObj.id) : "";
  document.getElementById("resReqAction").value = act;
  document.getElementById("resReqChildLabel").value = childLabel;
  document.getElementById("resReqModalTitle").textContent = act === "approve"
    ? "✅ Xác Nhận Duyệt Yêu Cầu"
    : "❌ Xác Nhận Từ Chối Yêu Cầu";

  renderAvatarEl(document.getElementById("resReqAvatar"), reqObj ? reqObj.childAvatar : "", "🧒");
  document.getElementById("resReqChildName").textContent = childLabel;
  const appText = reqObj && reqObj.appLabel ? (" • App: " + reqObj.appLabel) : "";
  const reasonText = reqObj && reqObj.reason ? reqObj.reason : "Xin bố mẹ mở khóa";
  document.getElementById("resReqOriginalText").textContent = "Con đang xin: +" + reqMin + " phút" + appText + " — " + reasonText;

  const devMatch = reqObj ? userDevices.find(d => d.deviceId === reqObj.deviceId) : getActiveDevice();
  const curRemMin = devMatch ? Math.round(getDeviceRemainingSec(devMatch) / 60) : 0;
  const curInfoEl = document.getElementById("resReqCurrentRemInfo");
  const modeWrap = document.getElementById("resReqModeWrap");
  if (curInfoEl) {
    curInfoEl.textContent = "⏱️ Thời gian hiện còn trên máy: " + curRemMin + " phút";
  }
  if (modeWrap) {
    modeWrap.classList.toggle("hidden", curRemMin <= 0);
  }
  resolveReqMode = "set";
  const setBtn = document.getElementById("resReqModeSetBtn");
  const addBtn = document.getElementById("resReqModeAddBtn");
  if (setBtn) setBtn.className = "btn sm primary";
  if (addBtn) addBtn.className = "btn sm ghost";

  document.getElementById("resReqApproveBox").classList.toggle("hidden", act !== "approve");
  document.getElementById("resReqRejectChips").classList.toggle("hidden", act !== "reject");
  document.getElementById("resReqMinutes").value = String(initialMins || reqMin);
  document.getElementById("resReqNote").value = "";

  updateResolveReqPreview();
  document.getElementById("resolveReqModal").classList.add("open");
  if (focusCustom && act === "approve") {
    const inp = document.getElementById("resReqMinutes");
    if (inp) { inp.focus(); inp.select(); }
  }
}

function closeResolveReqModal() {
  activeResolveReq = null;
  document.getElementById("resolveReqModal").classList.remove("open");
}

function setResolveReqMinutes(m) {
  const inp = document.getElementById("resReqMinutes");
  if (inp) inp.value = String(m);
  updateResolveReqPreview();
}

function resetResolveReqToRequested() {
  const reqMin = Math.max(5, Number((activeResolveReq && activeResolveReq.requestedMinutes) || 15));
  setResolveReqMinutes(reqMin);
}

function setResolveReqNote(txt) {
  const inp = document.getElementById("resReqNote");
  if (inp) inp.value = txt;
}

function updateResolveReqPreview() {
  const act = document.getElementById("resReqAction").value;
  const childLabel = document.getElementById("resReqChildLabel").value || "con";
  const box = document.getElementById("resReqPreviewBox");
  const btn = document.getElementById("resReqSubmitBtn");

  if (act === "reject") {
    box.className = "req-summary-box reject";
    box.textContent = "👉 Xác nhận: Từ chối yêu cầu của " + childLabel + " (máy vẫn khóa và hiển thị lời nhắn của Bố/Mẹ).";
    btn.className = "btn danger-solid";
    btn.textContent = "❌ Xác nhận từ chối";
    return;
  }

  let mins = parseInt(document.getElementById("resReqMinutes").value || "15", 10);
  if (Number.isNaN(mins)) mins = 15;
  const chips = document.querySelectorAll("#resReqDurChips .dur-chip");
  chips.forEach(ch => {
    const val = parseInt(ch.getAttribute("data-mins") || "0", 10);
    ch.classList.toggle("active", val === mins);
  });

  const devMatch = activeResolveReq ? userDevices.find(d => d.deviceId === activeResolveReq.deviceId) : getActiveDevice();
  const curRemMin = devMatch ? Math.round(getDeviceRemainingSec(devMatch) / 60) : 0;
  const safeMins = Math.max(5, Math.min(180, mins));
  const afterMin = resolveReqMode === "set" ? safeMins : (curRemMin + safeMins);

  box.className = "req-summary-box";
  if (mins < 5 || mins > 180) {
    box.textContent = "⚠️ Vui lòng nhập số phút từ 5 đến 180 phút.";
  } else if (curRemMin > 0 && resolveReqMode === "add") {
    box.textContent = "👉 Xác nhận: Cộng thêm +" + mins + "p vào " + curRemMin + "p đang có → Tổng thời gian còn lại của " + childLabel + " sẽ là " + afterMin + " phút.";
  } else {
    box.textContent = "👉 Xác nhận: Mở khóa máy " + childLabel + " — Thời gian còn lại sẽ là đúng " + mins + " phút (hết giờ tự động khóa).";
  }
  btn.className = "btn ok";
  btn.textContent = "✅ Xác nhận (" + (curRemMin > 0 && resolveReqMode === "add" ? ("tổng " + afterMin + "p") : ("còn " + safeMins + "p")) + ")";
}

async function confirmResolveRequest() {
  const reqId = parseInt(document.getElementById("resReqId").value || "0", 10);
  const act = document.getElementById("resReqAction").value === "reject" ? "reject" : "approve";
  const childLabel = document.getElementById("resReqChildLabel").value || "con";
  const note = (document.getElementById("resReqNote").value || "").trim();
  let mins = 0;
  if (act === "approve") {
    mins = parseInt(document.getElementById("resReqMinutes").value || "15", 10);
    if (Number.isNaN(mins) || mins < 5 || mins > 180) {
      showToast("⚠️ Số phút cấp thêm phải từ 5 đến 180 phút!");
      return;
    }
  }

  const btn = document.getElementById("resReqSubmitBtn");
  if (btn) btn.disabled = true;
  try {
    const ok = await resolveRequest(reqId, act, mins, note, childLabel, resolveReqMode);
    if (ok) closeResolveReqModal();
  } finally {
    if (btn) btn.disabled = false;
  }
}

async function resolveRequest(requestId, action, grantedMinutes, parentNote, childLabel, mode) {
  hap(20);
  const reqMode = mode === "add" ? "add" : "set";
  const { data } = await apiFetch("/api/requests/resolve", {
    method: "POST",
    body: { requestId, action, grantedMinutes, mode: reqMode, parentNote: parentNote || "" }
  });
  if (!data || !data.ok) {
    showToast("⚠️ " + (data && data.error ? data.error : "Lỗi xử lý yêu cầu"));
    if (data && data.code === "subscription_expired") switchMainTab("account");
    return false;
  }
  const who = childLabel || "con";
  const finalMin = typeof data.remainingSec === "number" ? Math.round(data.remainingSec / 60) : data.grantedMinutes;
  showToast(data.status === "approved"
    ? ("✅ Đã mở khóa cho " + who + " — Hiện còn đúng " + finalMin + " phút!")
    : ("❌ Đã từ chối yêu cầu của " + who));
  await refreshRequests();
  await pollLoop();
  return true;
}

// Rewards / Tasks
async function refreshRewards() {
  const dev = getActiveDevice();
  const q = dev ? ("?deviceId=" + encodeURIComponent(dev.deviceId)) : "";
  const { data } = await apiFetch("/api/rewards" + q);
  if (!data || !data.ok) return;
  rewardsList = data.rewards || [];
  const wrap = document.getElementById("rewardsList");
  if (!wrap) return;
  wrap.innerHTML = "";
  if (!rewardsList.length) {
    wrap.innerHTML = '<div class="muted">Chưa có nhiệm vụ nào cho thiết bị này.</div>';
    return;
  }
  rewardsList.forEach(rw => {
    const row = document.createElement("div");
    row.className = "admin-row";
    const left = document.createElement("div");
    left.style.flex = "1";
    const t = document.createElement("div");
    t.style.fontWeight = "800";
    t.textContent = rw.title + " (+" + rw.bonus_minutes + "p)";
    const s = document.createElement("div");
    s.className = "muted";
    s.textContent = rw.status === "completed" ? ("✅ Đã thưởng lúc " + fmtDateTime(rw.completed_at)) : "⏳ Đang chờ con hoàn thành";
    left.appendChild(t);
    left.appendChild(s);

    const acts = document.createElement("div");
    acts.style.cssText = "display:flex;gap:6px";
    if (rw.status === "open") {
      const b1 = document.createElement("button");
      b1.type = "button";
      b1.className = "btn ok sm";
      b1.textContent = "✅ Thưởng";
      b1.onclick = () => completeReward(rw.id);
      acts.appendChild(b1);
    }
    const b2 = document.createElement("button");
    b2.type = "button";
    b2.className = "btn danger sm";
    b2.textContent = "🗑️";
    b2.onclick = () => deleteReward(rw.id);
    acts.appendChild(b2);

    row.appendChild(left);
    row.appendChild(acts);
    wrap.appendChild(row);
  });
}

async function createReward() {
  const dev = getActiveDevice();
  if (!dev) { showToast("⚠️ Hãy ghép thiết bị trước!"); return; }
  const title = (document.getElementById("rwTitle").value || "").trim();
  const bonusMinutes = parseInt(document.getElementById("rwMinutes").value || "15", 10);
  if (!title) { showToast("⚠️ Nhập tên nhiệm vụ!"); return; }
  const { data } = await apiFetch("/api/rewards", {
    method: "POST",
    body: { deviceId: dev.deviceId, title, bonusMinutes }
  });
  if (!data || !data.ok) {
    showToast("⚠️ " + (data && data.error ? data.error : "Lỗi tạo nhiệm vụ"));
    return;
  }
  document.getElementById("rwTitle").value = "";
  showToast("🏆 Đã giao nhiệm vụ cho con!");
  refreshRewards();
}

async function completeReward(rewardId) {
  hap(20);
  const { data } = await apiFetch("/api/rewards/complete", { method: "POST", body: { rewardId } });
  if (!data || !data.ok) { showToast("⚠️ " + (data && data.error ? data.error : "Lỗi duyệt thưởng")); return; }
  showToast("🎉 Đã cộng thưởng +" + data.bonusMinutes + " phút cho con!");
  refreshRewards();
}

async function deleteReward(rewardId) {
  await apiFetch("/api/rewards/delete", { method: "POST", body: { rewardId } });
  refreshRewards();
}

// Account, License & Admin
async function activateKeyFromInput(inputId) {
  const inp = document.getElementById(inputId);
  const licenseKey = (inp ? inp.value : "").trim().toUpperCase();
  if (!licenseKey) { showToast("⚠️ Nhập mã Key kích hoạt!"); return; }
  const { data } = await apiFetch("/api/license/activate", { method: "POST", body: { licenseKey } });
  if (!data || !data.ok) {
    showToast("⚠️ " + (data && data.error ? data.error : "Không thể kích hoạt Key"));
    return;
  }
  currentSub = data.subscription;
  if (inp) inp.value = "";
  renderSubscriptionUi();
  showToast("🎉 Kích hoạt bản quyền thành công!");
}

async function saveAccountPin() {
  const clean = (document.getElementById("accPinInput").value || "").trim();
  if (!/^\d{4,6}$/.test(clean)) { showToast("⚠️ PIN phải gồm 4-6 chữ số!"); return; }
  localStorage.setItem("mitv_pin", clean);
  if (currentUser) currentUser.defaultPin = clean;
  const { data } = await apiFetch("/api/devices/update", { method: "POST", body: { defaultPin: clean } });
  if (data && data.ok) userDevices = data.devices || userDevices;
  userDevices.forEach(d => sendCloudCmd({ type: "set_pin", newPin: clean, pin: clean }, d.deviceId));
  renderActiveDeviceState();
  showToast("🔑 Đã cập nhật mã PIN mới: " + clean);
}

async function changeAccountPassword() {
  const currentPassword = (document.getElementById("curPassInput").value || "").trim();
  const newPassword = (document.getElementById("newPassInput").value || "").trim();
  const { data } = await apiFetch("/api/auth/change-password", {
    method: "POST", body: { currentPassword, newPassword }
  });
  if (!data || !data.ok) { showToast("⚠️ " + (data && data.error ? data.error : "Lỗi đổi mật khẩu")); return; }
  document.getElementById("curPassInput").value = "";
  document.getElementById("newPassInput").value = "";
  showToast("✅ Đã đổi mật khẩu thành công!");
}

async function saveTelegramSettings(test) {
  const botToken = (document.getElementById("tgBotToken").value || "").trim();
  const chatId = (document.getElementById("tgChatId").value || "").trim();
  if (!chatId) { showToast("⚠️ Nhập Telegram Chat ID!"); return; }
  const { data } = await apiFetch("/api/settings/telegram", {
    method: "POST", body: { botToken, chatId, test }
  });
  if (!data || !data.ok) { showToast("⚠️ Không thể lưu Telegram"); return; }
  document.getElementById("tgStatusPill").textContent = data.hasTelegram ? "🟢 Đã kết nối" : "Chưa cấu hình";
  document.getElementById("tgStatusPill").className = "pill " + (data.hasTelegram ? "ok" : "");
  if (data.testResult) {
    showToast(data.testResult.ok ? "✅ Đã lưu & gửi thử tin nhắn Telegram thành công!" : ("⚠️ Lưu xong nhưng gửi thử lỗi: " + (data.testResult.description || data.testResult.error)));
  } else {
    showToast("✅ Đã lưu cấu hình Telegram!");
  }
}

async function clearTelegramSettings() {
  await apiFetch("/api/settings/telegram", { method: "POST", body: { clear: true } });
  document.getElementById("tgBotToken").value = "";
  document.getElementById("tgChatId").value = "";
  document.getElementById("tgStatusPill").textContent = "Chưa cấu hình";
  document.getElementById("tgStatusPill").className = "pill";
  showToast("🗑️ Đã xóa cấu hình Telegram");
}

// Profile Management (Parent & Child)
function populateProfileForms() {
  if (currentUser) {
    document.getElementById("profParentName").value = currentUser.displayName || "";
    document.getElementById("profParentPhone").value = currentUser.phone || "";
    document.getElementById("profParentEmail").value = currentUser.email || "";
    document.getElementById("profParentAvatar").value = currentUser.avatar || "";
    renderAvatarEl(document.getElementById("profParentAvatarPreview"), currentUser.avatar, "👨‍👩‍👧");
  }
  const sel = document.getElementById("profChildSelect");
  const wrap = document.getElementById("profChildWrap");
  const empty = document.getElementById("profChildEmpty");
  if (!sel || !wrap || !empty) return;
  sel.innerHTML = "";
  if (!userDevices.length) {
    wrap.classList.add("hidden");
    empty.classList.remove("hidden");
    return;
  }
  wrap.classList.remove("hidden");
  empty.classList.add("hidden");
  userDevices.forEach(d => {
    const opt = document.createElement("option");
    opt.value = d.deviceId;
    opt.textContent = (d.childName ? (d.childName + " — ") : "") + (d.deviceName || d.model || d.deviceId);
    sel.appendChild(opt);
  });
  if (activeDeviceId && userDevices.some(d => d.deviceId === activeDeviceId)) {
    sel.value = activeDeviceId;
  }
  loadChildProfileForm();
}

function loadChildProfileForm() {
  const sel = document.getElementById("profChildSelect");
  if (!sel) return;
  const dev = userDevices.find(d => d.deviceId === sel.value) || getActiveDevice();
  if (!dev) return;
  document.getElementById("profChildName").value = dev.childName || "";
  document.getElementById("profDevName").value = dev.deviceName || dev.model || "";
  document.getElementById("profChildAvatar").value = dev.childAvatar || "";
  renderAvatarEl(document.getElementById("profChildAvatarPreview"), dev.childAvatar, "🧒");
}

async function saveParentProfile() {
  const displayName = (document.getElementById("profParentName").value || "").trim();
  const phone = (document.getElementById("profParentPhone").value || "").trim();
  const email = (document.getElementById("profParentEmail").value || "").trim();
  const avatar = document.getElementById("profParentAvatar").value || "";
  if (!displayName) { showToast("⚠️ Nhập tên hiển thị của Bố/Mẹ!"); return; }
  const { data } = await apiFetch("/api/profile/update", {
    method: "POST", body: { displayName, phone, email, avatar }
  });
  if (!data || !data.ok) { showToast("⚠️ Không thể lưu hồ sơ Bố/Mẹ"); return; }
  currentUser = data.user;
  renderHeaderUser();
  renderActiveDeviceState();
  populateProfileForms();
  if (currentUser && currentUser.role === "admin") loadAdminData();
  showToast("✅ Đã cập nhật hồ sơ Bố/Mẹ!");
}

async function saveChildProfile() {
  const sel = document.getElementById("profChildSelect");
  const devId = sel ? sel.value : (getActiveDevice() ? getActiveDevice().deviceId : "");
  if (!devId) return;
  const childName = (document.getElementById("profChildName").value || "").trim();
  const deviceName = (document.getElementById("profDevName").value || "").trim();
  const childAvatar = document.getElementById("profChildAvatar").value || "";
  const { data } = await apiFetch("/api/devices/update", {
    method: "POST", body: { deviceId: devId, deviceName, childName, childAvatar }
  });
  if (!data || !data.ok) { showToast("⚠️ Không thể lưu thông tin bé"); return; }
  userDevices = data.devices || userDevices;
  renderDeviceStrip();
  renderActiveDeviceState();
  populateProfileForms();
  if (cloudConnected) sendCloudCmd({ type: "ping" }, devId);
  showToast("✅ Đã lưu thông tin bé & đồng bộ sang máy con!");
}

// Admin Panel
async function loadAdminData() {
  if (!currentUser || currentUser.role !== "admin") return;
  document.getElementById("adminPanelCard").classList.remove("hidden");
  const [keysRes, usersRes] = await Promise.all([apiFetch("/api/admin/keys"), apiFetch("/api/admin/users")]);

  const kl = document.getElementById("admKeysList");
  kl.innerHTML = "";
  if (keysRes.data && keysRes.data.ok) {
    (keysRes.data.keys || []).forEach(k => {
      const row = document.createElement("div");
      row.className = "admin-row";
      const left = document.createElement("div");
      const code = document.createElement("div");
      code.className = "key-code";
      code.textContent = k.licenseKey;
      const meta = document.createElement("div");
      meta.className = "muted";
      meta.textContent = k.planType + " • " + (k.status === "unused" ? "🟢 Chưa dùng" : (k.status === "used" ? ("👤 Đã dùng: " + (k.usedByUsername || "")) : "🚫 Đã thu hồi")) + (k.note ? (" • " + k.note) : "");
      left.appendChild(code);
      left.appendChild(meta);

      const acts = document.createElement("div");
      acts.style.cssText = "display:flex;gap:5px";
      const cp = document.createElement("button");
      cp.type = "button";
      cp.className = "btn sm ghost";
      cp.textContent = "📋";
      cp.onclick = () => copyText(k.licenseKey);
      acts.appendChild(cp);
      if (k.status !== "revoked") {
        const rv = document.createElement("button");
        rv.type = "button";
        rv.className = "btn sm danger";
        rv.textContent = "Thu hồi";
        rv.onclick = () => adminRevokeKey(k.licenseKey);
        acts.appendChild(rv);
      }
      row.appendChild(left);
      row.appendChild(acts);
      kl.appendChild(row);
    });
  }

  const ul = document.getElementById("admUsersList");
  ul.innerHTML = "";
  if (usersRes.data && usersRes.data.ok) {
    (usersRes.data.users || []).forEach(u => {
      const row = document.createElement("div");
      row.className = "admin-row";
      const left = document.createElement("div");
      left.style.cssText = "display:flex;align-items:center;gap:10px;min-width:0";
      const av = document.createElement("div");
      av.className = "avatar-circle md";
      renderAvatarEl(av, u.avatar, u.role === "admin" ? "👑" : "👤");
      const textWrap = document.createElement("div");
      const nm = document.createElement("div");
      nm.style.fontWeight = "800";
      nm.textContent = (u.displayName || "Bố Mẹ") + " (@" + u.username + ")" + (u.role === "admin" ? " 👑" : "");
      const inf = document.createElement("div");
      inf.className = "muted";
      const infoParts = [u.planStatus, u.deviceCount + " máy"];
      if (u.phone) infoParts.push(u.phone);
      if (u.email) infoParts.push(u.email);
      inf.textContent = infoParts.join(" • ");
      textWrap.appendChild(nm);
      textWrap.appendChild(inf);
      left.appendChild(av);
      left.appendChild(textWrap);

      const acts = document.createElement("div");
      acts.style.cssText = "display:flex;gap:5px;flex-wrap:wrap;justify-content:flex-end";
      const editBtn = document.createElement("button");
      editBtn.type = "button";
      editBtn.className = "btn sm primary";
      editBtn.textContent = "✏️ Sửa";
      editBtn.onclick = () => openAdminEditUser(u);
      acts.appendChild(editBtn);
      [["+7d", 7], ["+30d", 30], ["Vĩnh viễn", -1]].forEach(([lbl, d]) => {
        const b = document.createElement("button");
        b.type = "button";
        b.className = "btn sm ghost";
        b.textContent = lbl;
        b.onclick = () => adminGrantUser(u.id, d);
        acts.appendChild(b);
      });
      row.appendChild(left);
      row.appendChild(acts);
      ul.appendChild(row);
    });
  }
}

async function adminGenerateKeys() {
  const planType = document.getElementById("admPlanType").value;
  const count = parseInt(document.getElementById("admKeyCount").value || "1", 10);
  const note = (document.getElementById("admKeyNote").value || "").trim();
  const { data } = await apiFetch("/api/admin/keys/generate", {
    method: "POST", body: { planType, count, note }
  });
  if (!data || !data.ok) { showToast("⚠️ " + (data && data.error ? data.error : "Lỗi tạo Key")); return; }
  const box = document.getElementById("admGeneratedBox");
  box.classList.remove("hidden");
  box.innerHTML = "<div style='font-size:12px;font-weight:800;color:#86efac;margin-bottom:6px'>✅ Vừa tạo " + data.keys.length + " Key:</div>";
  data.keys.forEach(k => {
    const r = document.createElement("div");
    r.style.cssText = "display:flex;justify-content:space-between;align-items:center;margin-top:4px";
    const c = document.createElement("span");
    c.className = "key-code";
    c.textContent = k.licenseKey;
    const b = document.createElement("button");
    b.type = "button";
    b.className = "btn sm primary";
    b.textContent = "Copy";
    b.onclick = () => copyText(k.licenseKey);
    r.appendChild(c);
    r.appendChild(b);
    box.appendChild(r);
  });
  loadAdminData();
}

async function adminRevokeKey(licenseKey) {
  openConfirmModal("Thu hồi Key bản quyền?", "Bạn có chắc muốn thu hồi key " + licenseKey + "?", async () => {
    await apiFetch("/api/admin/keys/revoke", { method: "POST", body: { licenseKey } });
    showToast("Đã thu hồi Key");
    loadAdminData();
  });
}

async function adminGrantUser(userId, days) {
  await apiFetch("/api/admin/users/grant", { method: "POST", body: { userId, days } });
  showToast("✅ Đã cấp thêm quyền sử dụng cho tài khoản!");
  loadAdminData();
}

function openAdminEditUser(u) {
  document.getElementById("admEditUserId").value = u.id;
  document.getElementById("admEditMeta").textContent = "User #" + u.id + " • @" + u.username + " • " + u.deviceCount + " thiết bị";
  document.getElementById("admEditDisplayName").value = u.displayName || "";
  document.getElementById("admEditAvatar").value = u.avatar || "";
  renderAvatarEl(document.getElementById("admEditAvatarPreview"), u.avatar, u.role === "admin" ? "👑" : "👤");
  document.getElementById("admEditPhone").value = u.phone || "";
  document.getElementById("admEditEmail").value = u.email || "";
  document.getElementById("admEditPin").value = u.defaultPin || "1601";
  document.getElementById("admEditRole").value = u.role || "user";
  document.getElementById("adminUserModal").classList.add("open");
}

function closeAdminEditUser() {
  document.getElementById("adminUserModal").classList.remove("open");
}

async function saveAdminEditUser() {
  const userId = parseInt(document.getElementById("admEditUserId").value || "0", 10);
  const displayName = (document.getElementById("admEditDisplayName").value || "").trim();
  const avatar = document.getElementById("admEditAvatar").value || "";
  const phone = (document.getElementById("admEditPhone").value || "").trim();
  const email = (document.getElementById("admEditEmail").value || "").trim();
  const defaultPin = (document.getElementById("admEditPin").value || "").trim();
  const role = document.getElementById("admEditRole").value;
  const { data } = await apiFetch("/api/admin/users/update", {
    method: "POST", body: { userId, displayName, avatar, phone, email, defaultPin, role }
  });
  if (!data || !data.ok) {
    showToast("⚠️ " + (data && data.error ? data.error : "Lỗi cập nhật tài khoản"));
    return;
  }
  if (currentUser && Number(currentUser.id) === userId) {
    currentUser = data.user;
    renderHeaderUser();
    renderActiveDeviceState();
    populateProfileForms();
  }
  closeAdminEditUser();
  loadAdminData();
  showToast("✅ Đã cập nhật thông tin tài khoản!");
}

// Modals: Pair & Device Settings
function openPairModal() {
  document.getElementById("pairCodeInput").value = "";
  document.getElementById("pairNameInput").value = "";
  document.getElementById("pairModal").classList.add("open");
  subscribePairingBeacons();
}
function closePairModal() {
  document.getElementById("pairModal").classList.remove("open");
}

async function submitPairDevice() {
  const pairingCode = (document.getElementById("pairCodeInput").value || "").replace(/\D/g, "");
  const deviceName = (document.getElementById("pairNameInput").value || "").trim();
  const deviceType = document.getElementById("pairTypeSelect").value;
  if (pairingCode.length !== 6) { showToast("⚠️ Nhập đủ 6 chữ số!"); return; }
  const beacon = discoveredPairBeacons[pairingCode] || null;
  const { data } = await apiFetch("/api/devices/pair", {
    method: "POST",
    body: {
      pairingCode, deviceName, deviceType,
      fallbackDeviceId: beacon ? beacon.deviceId : "",
      fallbackModel: beacon ? beacon.model : "",
      fallbackAppFlavor: beacon ? beacon.appFlavor : "guard"
    }
  });
  if (!data || !data.ok) {
    showToast("⚠️ " + (data && data.error ? data.error : "Không tìm thấy thiết bị"));
    if (data && data.code === "subscription_expired") { closePairModal(); switchMainTab("account"); }
    return;
  }
  userDevices = data.devices || [];
  if (data.pairedDevice) {
    activeDeviceId = data.pairedDevice.deviceId;
    localStorage.setItem("tqd_active_device", activeDeviceId);
    notifyMqttPaired(data.pairedDevice, pairingCode);
  }
  closePairModal();
  renderDeviceStrip();
  renderActiveDeviceState();
  populatePolicyForm();
  showToast("🎉 Đã ghép nối thành công!");
}

function openDeviceSettingsModal() {
  const dev = getActiveDevice();
  if (!dev) return;
  document.getElementById("devModalMeta").textContent = "ID: " + dev.deviceId + " • Mã: " + dev.pairingCode;
  document.getElementById("editDevName").value = dev.deviceName || dev.model || "";
  document.getElementById("editChildName").value = dev.childName || "";
  document.getElementById("editDevFlavor").value = dev.appFlavor || "guard";
  document.getElementById("devModal").classList.add("open");
}
function closeDeviceSettingsModal() {
  document.getElementById("devModal").classList.remove("open");
}
async function saveDeviceSettings() {
  const dev = getActiveDevice();
  if (!dev) return;
  const deviceName = (document.getElementById("editDevName").value || "").trim() || dev.deviceName;
  const childName = (document.getElementById("editChildName").value || "").trim();
  const appFlavor = document.getElementById("editDevFlavor").value;
  const { data } = await apiFetch("/api/devices/update", {
    method: "POST", body: { deviceId: dev.deviceId, deviceName, childName, appFlavor }
  });
  if (data && data.ok) {
    userDevices = data.devices || userDevices;
    closeDeviceSettingsModal();
    renderDeviceStrip();
    renderActiveDeviceState();
    populateProfileForms();
    showToast("✅ Đã lưu cài đặt thiết bị!");
  }
}
async function unpairCurrentDevice() {
  const dev = getActiveDevice();
  if (!dev) return;
  openConfirmModal("Gỡ thiết bị?", "Gỡ thiết bị " + dev.deviceName + " khỏi tài khoản quản lý?", async () => {
    sendCloudCmd({ type: "unpair" }, dev.deviceId);
    const { data } = await apiFetch("/api/devices/unpair", { method: "POST", body: { deviceId: dev.deviceId } });
    if (data && data.ok) {
      userDevices = data.devices || [];
      closeDeviceSettingsModal();
      renderDeviceStrip();
      renderActiveDeviceState();
      showToast("🗑️ Đã gỡ thiết bị");
    }
  });
}

function confirmPowerOffTv() {
  openConfirmModal("Tắt nguồn Smart TV?", "Lệnh tắt nguồn sẽ được gửi tới Tivi ngay.", () => tvKey("power"));
}

function openConfirmModal(title, bodyText, onConfirm) {
  pendingConfirmAction = onConfirm;
  document.getElementById("confirmModalTitle").textContent = title || "⚠️ Xác nhận";
  document.getElementById("confirmModalBody").textContent = bodyText || "";
  document.getElementById("confirmModal").classList.add("open");
}

function closeConfirmModal() {
  pendingConfirmAction = null;
  document.getElementById("confirmModal").classList.remove("open");
}

async function runConfirmedAction() {
  const fn = pendingConfirmAction;
  closeConfirmModal();
  if (typeof fn === "function") await fn();
}

// Photo Homework Proofs & Grade-3 Quiz
async function refreshProofs() {
  if (!authToken) return;
  const { data } = await apiFetch("/api/proofs");
  if (!data || !data.ok) return;
  proofsList = data.proofs || [];
  const pending = proofsList.filter(p => p.status === "pending");
  const pill = document.getElementById("tabProofCountPill");
  if (pill) pill.textContent = String(pending.length);

  const pendingReqCount = getPendingRequestsFiltered().length;
  const totalBadge = pendingReqCount + pending.length;
  const bellBadge = document.getElementById("notifBellBadge");
  if (bellBadge) { bellBadge.textContent = String(totalBadge); bellBadge.classList.toggle("hidden", totalBadge === 0); }
  const navBadge = document.getElementById("navReqBadge");
  if (navBadge) { navBadge.textContent = String(totalBadge); navBadge.classList.toggle("hidden", totalBadge === 0); }

  const wrap = document.getElementById("proofsPendingList");
  if (wrap) {
    wrap.innerHTML = "";
    if (!pending.length) {
      wrap.innerHTML = '<div class="muted">Hiện chưa có ảnh bài tập nào chờ duyệt.</div>';
    } else {
      pending.forEach(p => {
        const card = document.createElement("div");
        card.className = "proof-card";
        const row = document.createElement("div");
        row.className = "proof-row";

        if (p.hasImage && p.photoUrl) {
          const img = document.createElement("img");
          img.className = "proof-thumb";
          img.src = p.photoUrl + "?token=" + encodeURIComponent(authToken);
          img.alt = p.title || "Bài nộp";
          img.onclick = () => openPhotoLightbox(p.title || "Ảnh bài tập", img.src);
          row.appendChild(img);
        }

        const meta = document.createElement("div");
        meta.style.cssText = "flex:1;min-width:0";
        const who = document.createElement("div");
        who.style.cssText = "font-weight:800;color:#ddd6fe";
        who.textContent = (p.childName ? (p.childName + " — ") : "") + (p.title || "Bài tập");
        const sub = document.createElement("div");
        sub.className = "muted";
        sub.textContent = fmtTimeAgo(p.createdAt) + (p.note ? (" • " + p.note) : "");
        meta.appendChild(who);
        meta.appendChild(sub);
        row.appendChild(meta);
        card.appendChild(row);

        const btns = document.createElement("div");
        btns.className = "grid-3";
        [
          ["✅ +15p", () => quickApproveProof(p.id, 15), "btn ok sm"],
          ["⏱️ Đổi phút", () => openResolveProofModal(p, "approve"), "btn primary sm"],
          ["❌ Chụp lại", () => openResolveProofModal(p, "reject"), "btn danger sm"]
        ].forEach(([lbl, fn, cls]) => {
          const b = document.createElement("button");
          b.type = "button";
          b.className = cls;
          b.textContent = lbl;
          b.onclick = fn;
          btns.appendChild(b);
        });
        card.appendChild(btns);
        wrap.appendChild(card);
      });
    }
  }

  const hist = document.getElementById("proofsHistoryList");
  if (hist) {
    hist.innerHTML = "";
    proofsList.filter(p => p.status !== "pending").slice(0, 8).forEach(p => {
      const row = document.createElement("div");
      row.className = "admin-row";
      const left = document.createElement("div");
      const t = document.createElement("div");
      t.style.fontWeight = "700";
      t.textContent = "📷 " + (p.childName ? (p.childName + ": ") : "") + (p.title || "Bài nộp");
      const s = document.createElement("div");
      s.className = "muted";
      s.textContent = fmtDateTime(p.createdAt) + (p.parentNote ? (" • " + p.parentNote) : "");
      left.appendChild(t);
      left.appendChild(s);
      const st = document.createElement("span");
      st.className = "pill " + (p.status === "approved" ? "ok" : "danger");
      st.textContent = p.status === "approved" ? ("✅ +" + p.grantedMinutes + "p") : "❌ Chụp lại";
      row.appendChild(left);
      row.appendChild(st);
      hist.appendChild(row);
    });
  }
}

function openPhotoLightbox(title, src) {
  document.getElementById("lightboxTitle").textContent = "📷 " + (title || "Ảnh bài tập");
  document.getElementById("lightboxImg").src = src;
  document.getElementById("photoLightboxModal").classList.add("open");
}

function closePhotoLightbox() {
  document.getElementById("photoLightboxModal").classList.remove("open");
}

async function quickApproveProof(proofId, mins) {
  hap(20);
  const { data } = await apiFetch("/api/proofs/resolve", {
    method: "POST",
    body: { proofId, action: "approve", grantedMinutes: mins, parentNote: "" }
  });
  if (!data || !data.ok) {
    showToast("⚠️ " + (data && data.error ? data.error : "Lỗi duyệt ảnh"));
    return;
  }
  showToast("✅ Đã duyệt ảnh bài tập & thưởng +" + data.grantedMinutes + " phút!");
  refreshProofs();
  refreshRewards();
  pollLoop();
}

function openResolveProofModal(p, act) {
  document.getElementById("resProofId").value = String(p.id);
  document.getElementById("resProofAction").value = act === "reject" ? "reject" : "approve";
  document.getElementById("resProofTitleText").textContent = (p.childName ? (p.childName + ": ") : "") + (p.title || "Bài tập");
  document.getElementById("resProofModalTitle").textContent = act === "reject" ? "❌ Nhờ Con Chụp Lại" : "✅ Duyệt Ảnh Bài Tập";
  document.getElementById("resProofMinutesBox").classList.toggle("hidden", act === "reject");
  document.getElementById("resProofMinutes").value = "15";
  document.getElementById("resProofNote").value = "";
  const btn = document.getElementById("resProofSubmitBtn");
  btn.className = act === "reject" ? "btn danger-solid" : "btn ok";
  btn.textContent = act === "reject" ? "❌ Gửi yêu cầu chụp lại" : "✅ Xác nhận thưởng giờ";
  document.getElementById("resolveProofModal").classList.add("open");
}

function closeResolveProofModal() {
  document.getElementById("resolveProofModal").classList.remove("open");
}

async function confirmResolveProof() {
  const proofId = parseInt(document.getElementById("resProofId").value || "0", 10);
  const action = document.getElementById("resProofAction").value === "reject" ? "reject" : "approve";
  const grantedMinutes = parseInt(document.getElementById("resProofMinutes").value || "15", 10);
  const parentNote = (document.getElementById("resProofNote").value || "").trim();
  const { data } = await apiFetch("/api/proofs/resolve", {
    method: "POST",
    body: { proofId, action, grantedMinutes, parentNote }
  });
  if (!data || !data.ok) {
    showToast("⚠️ " + (data && data.error ? data.error : "Không thể xử lý bài nộp"));
    return;
  }
  closeResolveProofModal();
  showToast(action === "approve" ? ("✅ Đã thưởng +" + data.grantedMinutes + " phút!") : "📸 Đã nhắn con chụp lại rõ hơn");
  refreshProofs();
  refreshRewards();
  pollLoop();
}

async function refreshQuizStats() {
  const dev = getActiveDevice();
  if (!dev || !authToken) return;
  const { data } = await apiFetch("/api/quiz/stats?deviceId=" + encodeURIComponent(dev.deviceId));
  if (!data || !data.ok) return;
  const pill = document.getElementById("quizStatsPill");
  if (pill) pill.textContent = "⭐ " + Number(data.starsTotal || 0) + " Sao";
  const sum = document.getElementById("quizStatsSummary");
  if (sum) {
    sum.textContent = "Hôm nay: +" + Number(data.earnedTodayMin || 0) + " / " + Number(data.dailyCapMin || 25)
      + " phút (" + Number(data.attemptsToday || 0) + " lượt làm bài).";
  }
  const list = document.getElementById("quizAttemptsList");
  if (list) {
    list.innerHTML = "";
    const subjLabels = { math: "🔢 Toán", english: "🇬🇧 Tiếng Anh", vietnamese: "📖 Tiếng Việt", science: "🌍 Khoa học" };
    (data.attempts || []).slice(0, 8).forEach(a => {
      const row = document.createElement("div");
      row.className = "timeline-item";
      const left = document.createElement("div");
      const subjBold = document.createElement("b");
      subjBold.textContent = subjLabels[a.subject] || a.subject;
      left.appendChild(subjBold);
      left.appendChild(document.createTextNode(" • " + a.correctCount + "/" + a.totalQuestions + " câu"));
      const right = document.createElement("span");
      right.className = "pill " + (a.passed ? "ok" : "warn");
      right.textContent = a.passed ? ("+" + a.bonusMinutes + "p • ⭐+" + a.starsEarned) : "Chưa đạt";
      row.appendChild(left);
      row.appendChild(right);
      list.appendChild(row);
    });
  }
}

async function saveQuizSettings() {
  await saveDevicePolicy();
  refreshQuizStats();
}

// TV Remote Helpers (MQTT WebSocket for TV)
function setTvRemoteMode(m) {
  document.getElementById("tvDpadBox").classList.toggle("hidden", m !== "dpad");
  document.getElementById("tvTouchBox").classList.toggle("hidden", m !== "touch");
}
function tvKey(code) { hap(12); sendCloudCmd({ type: "key", code }); showToast("Đã gửi phím " + code); }
function tvSetVol(level) { sendCloudCmd({ type: "volume", level: parseInt(level, 10) || 0 }); }
function tvCleanCache() { sendCloudCmd({ type: "clean" }); showToast("🧹 Đã gửi lệnh dọn RAM TV"); }
function tvSendYoutube() {
  const q = (document.getElementById("tvYtInput").value || "").trim();
  if (!q) return;
  sendCloudCmd({ type: "youtube", q });
  showToast("▶ Đã gửi phát trên SmartTube!");
}
function tvNextWallpaper() { sendCloudCmd({ type: "wp_next" }); showToast("⏭ Đang đổi cảnh TV..."); }
function tvHdmi(source) { sendCloudCmd({ type: "hdmi", source }); showToast("📺 Đang chuyển nguồn HDMI/AV"); }
function tvApp(pkg) { sendCloudCmd({ type: "app", pkg }); showToast("🚀 Đang mở ứng dụng trên TV"); }
function uploadTvWallpaper(inp) {
  const file = inp && inp.files && inp.files[0];
  if (!file) return;
  const img = new Image();
  const objUrl = URL.createObjectURL(file);
  img.onload = async () => {
    const cv = document.createElement("canvas");
    cv.width = 720; cv.height = 405;
    const ctx = cv.getContext("2d");
    const sc = Math.max(720 / img.width, 405 / img.height);
    ctx.drawImage(img, (720 - img.width * sc) / 2, (405 - img.height * sc) / 2, img.width * sc, img.height * sc);
    let b64 = cv.toDataURL("image/jpeg", 0.7).split(",")[1];
    if (b64.length > 44000) b64 = cv.toDataURL("image/jpeg", 0.54).split(",")[1];
    const total = Math.ceil(b64.length / 14000);
    const uid = "wp_" + Date.now();
    for (let i = 0; i < total; i++) {
      sendCloudCmd({ type: "wp_chunk", id: uid, idx: i, total, data: b64.slice(i * 14000, (i + 1) * 14000) });
      await new Promise(r => setTimeout(r, 280));
    }
    showToast("✅ Đã gửi ảnh làm hình nền TV!");
    inp.value = "";
  };
  img.src = objUrl;
}

// Zero-dependency MQTT 3.1.1 over WebSockets (TV & legacy Tablet bridge)
function encLen(x) { const out = []; do { let b = x % 128; x = Math.floor(x / 128); if (x > 0) b |= 128; out.push(b); } while (x > 0); return out; }
function encStr(s) { const b = new TextEncoder().encode(s); return [(b.length >> 8) & 255, b.length & 255, ...b]; }
function mqttConnectPkt(cid) { const rem = [...encStr("MQTT"), 4, 2, 0, 30, ...encStr(cid)]; return new Uint8Array([0x10, ...encLen(rem.length), ...rem]); }
function mqttSubPkt(id, top) { const rem = [(id >> 8) & 255, id & 255, ...encStr(top), 0]; return new Uint8Array([0x82, ...encLen(rem.length), ...rem]); }
function mqttPubPkt(top, str) { const pl = new TextEncoder().encode(str); const rem = [...encStr(top), ...pl]; return new Uint8Array([0x30, ...encLen(rem.length), ...rem]); }

function subscribePairingBeacons() {
  if (wsMqtt && wsMqtt.readyState === 1 && cloudConnected) {
    try { wsMqtt.send(mqttSubPkt(99, "agytv/pair/+")); } catch (_) {}
  }
}

function notifyMqttPaired(pairedDev, code) {
  if (!wsMqtt || wsMqtt.readyState !== 1 || !cloudConnected || !pairedDev) return;
  const msg = JSON.stringify({
    type: "pair_confirmed",
    ownerName: (currentUser && currentUser.displayName) || "Bố Mẹ",
    deviceName: pairedDev.deviceName || pairedDev.model || "Thiết bị của con",
    newPin: getPin()
  });
  try {
    wsMqtt.send(mqttPubPkt("agytv/" + pairedDev.deviceId + "/cmd", msg));
    if (code) wsMqtt.send(mqttPubPkt("agytv/pair/" + code + "/cmd", msg));
  } catch (_) {}
}

function sendCloudCmd(obj, targetDevId) {
  const devId = targetDevId || activeDeviceId;
  if (!devId) return false;
  const payload = { ...obj, pin: getPin() };
  if (wsMqtt && wsMqtt.readyState === 1 && cloudConnected) {
    try { wsMqtt.send(mqttPubPkt("agytv/" + devId + "/cmd", JSON.stringify(payload))); return true; } catch (_) {}
  }
  if (payload.type !== "ping") {
    if (pendingCloudQueue.length >= 16) pendingCloudQueue.shift();
    pendingCloudQueue.push({ devId, payload });
  }
  return false;
}

function connectCloudMqtt() {
  if (wsConnecting || (wsMqtt && (wsMqtt.readyState === 0 || wsMqtt.readyState === 1))) return;
  wsConnecting = true;
  try {
    const ws = new WebSocket(WS_BROKERS[0], "mqtt");
    ws.binaryType = "arraybuffer";
    wsMqtt = ws;
    ws.onopen = () => {
      wsConnecting = false;
      ws.send(mqttConnectPkt("web_" + Math.floor(Math.random() * 999999)));
    };
    ws.onmessage = ev => {
      const u = new Uint8Array(ev.data);
      if (u.length < 2) return;
      const type = (u[0] >> 4) & 15;
      if (type === 2) {
        cloudConnected = true;
        let id = 10;
        userDevices.forEach(d => { try { ws.send(mqttSubPkt(id++, "agytv/" + d.deviceId + "/state")); } catch (_) {} });
        subscribePairingBeacons();
        while (pendingCloudQueue.length > 0) {
          const item = pendingCloudQueue.shift();
          try { ws.send(mqttPubPkt("agytv/" + item.devId + "/cmd", JSON.stringify(item.payload))); } catch (_) {}
        }
        if (activeDeviceId) sendCloudCmd({ type: "ping" });
      } else if (type === 3) {
        let idx = 1;
        while (idx < u.length) { const d = u[idx++]; if ((d & 128) === 0) break; }
        if (idx + 2 > u.length) return;
        const tLen = (u[idx] << 8) | u[idx + 1];
        const topic = new TextDecoder().decode(u.slice(idx + 2, idx + 2 + tLen));
        let pos = idx + 2 + tLen;
        if (((u[0] >> 1) & 3) > 0) pos += 2;
        if (pos <= u.length) {
          try {
            const parsed = JSON.parse(new TextDecoder().decode(u.slice(pos)));
            if (topic.startsWith("agytv/pair/")) {
              const pCode = topic.split("/")[2];
              if (pCode && parsed.deviceId) discoveredPairBeacons[pCode] = parsed;
            }
            const parts = topic.split("/");
            const devId = (parts.length >= 3 && parts[0] === "agytv" && parts[1] !== "pair") ? parts[1] : (parsed.deviceId || "");
            if (devId) {
              deviceMqttStates[devId] = parsed;
              if (devId === activeDeviceId) renderActiveDeviceState();
            }
          } catch (_) {}
        }
      }
    };
    ws.onclose = () => { wsConnecting = false; cloudConnected = false; setTimeout(connectCloudMqtt, 3000); };
    ws.onerror = () => { wsConnecting = false; try { ws.close(); } catch (_) {} };
  } catch (_) { wsConnecting = false; }
}

async function enterApp() {
  showMainView();
  if ("Notification" in window && Notification.permission === "default") {
    try { Notification.requestPermission().catch(() => {}); } catch (_) {}
  }
  if (!latestReleases.phone || !latestReleases.tablet) {
    apiFetch("/api/app/latest").then(({ data }) => {
      if (data && data.ok) {
        applyReleaseBundle(data);
        renderActiveDeviceState();
      }
    });
  }
  renderHeaderUser();
  renderSubscriptionUi();
  renderDeviceStrip();
  renderActiveDeviceState();
  populatePolicyForm();
  populateProfileForms();

  if (currentUser) {
    document.getElementById("accPinInput").value = currentUser.defaultPin || "1601";
    document.getElementById("tgChatId").value = currentUser.telegramChatId || "";
    document.getElementById("tgStatusPill").textContent = currentUser.hasTelegram ? "🟢 Đã kết nối" : "Chưa cấu hình";
    document.getElementById("tgStatusPill").className = "pill " + (currentUser.hasTelegram ? "ok" : "");
    document.getElementById("adminPanelCard").classList.toggle("hidden", currentUser.role !== "admin");
  }

  connectCloudMqtt();
  refreshRequests();
  refreshProofs();
  refreshQuizStats();
  refreshUsageData();
  refreshRewards();
  if (currentUser && currentUser.role === "admin") loadAdminData();
}

async function pollLoop() {
  if (!authToken || document.hidden) return;
  const { data } = await apiFetch("/api/me");
  if (data && data.ok) {
    currentUser = data.user;
    currentSub = data.subscription;
    userDevices = data.devices || [];
    applyReleaseBundle(data);
    renderHeaderUser();
    renderSubscriptionUi();
    renderDeviceStrip();
    renderActiveDeviceState();
  }
  refreshRequests();
  refreshProofs();
}

async function init() {
  if (!authToken) {
    showAuthView();
    return;
  }
  const { data } = await apiFetch("/api/me");
  if (!data || !data.ok) {
    authToken = "";
    localStorage.removeItem("tqd_auth_token");
    showAuthView();
    return;
  }
  currentUser = data.user;
  currentSub = data.subscription;
  userDevices = data.devices || [];
  applyReleaseBundle(data);
  enterApp();
}

// Touchpad gesture support for TV mode
(function initTouchpad() {
  const tp = document.getElementById("tvTouchBox");
  if (!tp) return;
  let sx = 0, sy = 0, moved = false;
  tp.addEventListener("touchstart", e => { const t = e.touches[0]; sx = t.clientX; sy = t.clientY; moved = false; }, { passive: true });
  tp.addEventListener("touchend", e => {
    const t = e.changedTouches[0];
    const dx = t.clientX - sx, dy = t.clientY - sy;
    if (Math.abs(dx) < 18 && Math.abs(dy) < 18 && !moved) { tvKey("enter"); return; }
    if (Math.abs(dx) > Math.abs(dy)) tvKey(dx > 0 ? "right" : "left");
    else tvKey(dy > 0 ? "down" : "up");
  });
})();

init();
document.addEventListener("visibilitychange", () => {
  if (!document.hidden && authToken) pollLoop();
});
setInterval(pollLoop, 12000);
setInterval(tickRequestCountdowns, 1000);
