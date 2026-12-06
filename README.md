# TQD-TV & TQD KidGuard v4.0 — Hệ Sinh Thái Quản Lý Thiết Bị Gia Đình (Phone • Tablet • Smart TV • Cloud)

[![GitHub Repo](https://img.shields.io/badge/GitHub-Public_Source-blue?logo=github)](https://github.com/abm-dungtq/tqd-tv)
[![Agent Ready](https://img.shields.io/badge/AI_Agent-Self_Host_Ready-success)](AGENTS.md)
[![Cloudflare Workers + D1](https://img.shields.io/badge/Backend-Cloudflare_Workers_%2B_D1-F38020?logo=cloudflare)](cloudflare-worker/)

**`TQD-TV & TQD KidGuard`** là bộ mã nguồn mở quản lý thiết bị gia đình toàn diện gồm **Điện thoại trẻ em tự giác (`phone-kids` v4.0)**, **Máy tính bảng (`launcher/tablet` v3.8)**, **Smart TV Launcher 5 icon (`launcher/app`)** và **Bảng điều khiển Phụ huynh 4 tab chạy trên Cloudflare Workers + D1 (`cloudflare-worker`)**.

> [!TIP]
> **Dùng chính AI Agent của bạn để tự cài đặt hệ thống riêng miễn phí!** Repo đã chuẩn bị sẵn [`AGENTS.md`](AGENTS.md) và các file cấu hình mẫu. Bạn chỉ cần fork repo và dán prompt bên dưới cho AI Agent (Antigravity, Claude Code, Cursor, Codex, Windsurf...) để nó tự tạo Cloudflare D1, tự build APK trỏ về tên miền của bạn, ký bằng keystore riêng và cài lên điện thoại của con.

---

## 🤖 Tự Setup Hệ Thống Riêng Bằng AI Agent Trong 5 Phút

### Bước 1: Fork repo này về GitHub của bạn
Bấm **Fork** [`abm-dungtq/tqd-tv`](https://github.com/abm-dungtq/tqd-tv) (hoặc `git clone`), đảm bảo máy tính đã cài **Node.js 20+**, **JDK 17**, **Android SDK + ADB** và đăng nhập tài khoản Cloudflare miễn phí qua `npx wrangler login`.

### Bước 2: Copy Prompt sau và dán cho AI Agent của bạn

```text
Đọc kỹ AGENTS.md, README.md và docs/HUONG-DAN-SU-DUNG-TQD-KIDGUARD.md rồi tự triển khai toàn bộ hệ thống TQD KidGuard cho riêng tôi:
1. Tạo Cloudflare D1 database mới (`tqd-parental-db`), cập nhật `cloudflare-worker/wrangler.toml`, `build-worker.mjs`, `src/api.js`, `phone-kids/.../ApiClient.java` (và `launcher/tablet/.../ApiClient.java` nếu cần) sang domain/workers.dev của tôi và GitHub fork của tôi.
2. Tạo một release keystore Android 25 năm ở THƯ MỤC NGOÀI REPO, ghi `phone-kids/keystore.properties` (đã gitignore) — tuyệt đối không commit và không in mật khẩu ra màn hình/log.
3. Build release APK `phone-kids`, copy vào `releases/tqd-kids-phone.apk`, chạy `build-worker.mjs` và `test-api.mjs` (đảm bảo 17/17 test PASS).
4. Quét secret trước khi commit, push code lên GitHub fork của tôi trước, rồi `wrangler deploy` và kiểm tra đủ 4 endpoint health.
5. Nếu điện thoại con đang cắm ADB, cài APK mới + cấp đầy đủ quyền v4.0 (kể cả Notification Access, CALL_PHONE, CAMERA) và hướng dẫn tôi tạo tài khoản Admin đầu tiên trên web + cấu hình Telegram duyệt ảnh trong phần Cài đặt Web.

Thông tin của tôi:
- Tên miền / URL Cloudflare Workers mong muốn: <NHẬP DOMAIN HOẶC ĐỂ TRỐNG ĐỂ DÙNG *.workers.dev>
- GitHub fork của tôi: <OWNER/REPO>
```

### Danh sách file Agent sẽ tùy biến khi Self-Host (Xem chi tiết trong [`AGENTS.md`](AGENTS.md))
- [`cloudflare-worker/wrangler.example.toml`](cloudflare-worker/wrangler.example.toml) → tạo `cloudflare-worker/wrangler.toml` với `database_id` và domain riêng.
- [`phone-kids/keystore.properties.example`](phone-kids/keystore.properties.example) → tạo `phone-kids/keystore.properties` (gitignored) trỏ tới `.jks` lưu ngoài repo.
- [`cloudflare-worker/build-worker.mjs`](cloudflare-worker/build-worker.mjs) & [`cloudflare-worker/src/api.js`](cloudflare-worker/src/api.js) → đổi link OTA GitHub Raw + webhook Telegram về domain của bạn.
- [`phone-kids/app/src/main/java/com/tqd/kidsphone/ApiClient.java`](phone-kids/app/src/main/java/com/tqd/kidsphone/ApiClient.java) → đổi `BASE_URL` sang backend của bạn.

---

## 1. Kiến Trúc 4 Module Trong Dự Án

| Module | Package / App Name | Phiên bản | Tính năng cốt lõi |
| :--- | :--- | :--- | :--- |
| **`phone-kids/`** | `com.tqd.kidsphone` | `v4.0` (`#9`) | **Điện thoại Trẻ em Tự Giác (chuẩn 8 tuổi — Lớp 3):** 3 tab (`🏠 Ứng dụng`, `🎯 Kiếm giờ`, `🧰 Tiện ích`), **Lock + Earn Hub** (hết giờ vẫn làm Toán/chụp bài tập kiếm giờ), Toán Lớp 3 sinh đề vô hạn bàn phím số + Trắc nghiệm đa môn, Camera chụp bài tập nội bộ (`≤ 110 KB`, không lưu DCIM), **Nghe gọi GSM & Zalo VoIP 24/7** (chặn `com.android.contacts`), OTA lock-safe. |
| **`launcher/tablet/`** | `com.gathin.tabletguard` | `v3.8` (`#8`) | **Máy tính bảng Android & Fire OS 7:** Chặn ứng dụng, khiên chuyển Home 5 giây (`stopAppSwitches`), khóa giờ ngủ và cập nhật OTA qua Cloud. |
| **`launcher/`** | `com.gathin.tvhome` | TV `Android 6+` | **Smart TV Launcher 5 Icon:** Thiết kế cho Xiaomi Mi TV 4A (API 23), hình nền danh thắng thế giới, gửi lời nhắn/YouTube từ điện thoại, Web Remote `:8686`, Cloud MQTT & phím Mic BLE (`scanCode=63`). |
| **`cloudflare-worker/`** | `mitv-cloud-remote` | Production | **Cloudflare Worker + D1 (`tqd-parental-db`):** Web PWA Phụ huynh **4 tab di động** (`🎛️ Tổng quan`, `🔔 Duyệt & Học`, `📱 Ứng dụng`, `📊 Thống kê`), duyệt ảnh bài tập kèm Lightbox + **Telegram Webhook duyệt 1 chạm**, thống kê Quiz, auto-prune blob 7 ngày. |

---

## 2. Hình Ảnh Thực Tế Trên Smart TV (Mi TV 4A)

| Vịnh Hạ Long (Phong cảnh thế giới tự đổi) | Núi Phú Sĩ (Chú thích địa danh góc phải dưới) |
| :---: | :---: |
| ![Vịnh Hạ Long](docs/screenshots/01-world-halong-bay.png) | ![Núi Phú Sĩ](docs/screenshots/02-world-mount-fuji.png) |

| Ảnh tải lên từ Điện thoại qua Web Remote | Bấm phím Xuống (`▼`) mở Ngăn kéo Ứng dụng |
| :---: | :---: |
| ![Ảnh tải từ điện thoại](docs/screenshots/04-phone-uploaded-wallpaper.png) | ![Ngăn kéo ứng dụng](docs/screenshots/05-app-drawer-down.png) |

---

## 3. Cấu Trúc Thư Mục Thực Tế

```text
TQD-TV/
├── AGENTS.md                                  # Playbook chuẩn cho AI Agent tự fork & deploy từ đầu
├── README.md                                  # Tài liệu tổng quan & prompt copy cho người dùng mới
├── .gitignore                                 # Chặn .env*, *.keystore, *.jks, keystore.properties, *.log
├── phone-kids/                                # Android KidGuard Phone v4.0 (pure Java, minSdk 23, targetSdk 34)
│   ├── keystore.properties.example            # Mẫu cấu hình keystore cố định (copy thành keystore.properties ngoài Git)
│   └── app/src/main/
│       ├── AndroidManifest.xml                # CALL_PHONE, CAMERA, CallNotificationListenerService, Activities
│       └── java/com/tqd/kidsphone/
│           ├── MainActivity.java              # Kids Home 3 tab + Lock & Earn Hub + Dual Parent Call + PIN Menu
│           ├── KidsGuardService.java          # Watchdog, trừ giờ/giờ ngủ, Call-Aware lock hide, Lock-Safe OTA bypass
│           ├── KioskAccessibilityService.java # Chặn thoát Kiosk <50ms, chặn tuyệt đối com.android.contacts
│           ├── CallNotificationListenerService.java # Bắt thông báo cuộc gọi đến GSM & Zalo VoIP
│           ├── CallStateTracker.java          # Allowlist thành phần cuộc gọi GSM/Zalo an toàn
│           ├── LockOverlayManager.java        # Lớp khóa + banner cuộc gọi đến dưới thanh trạng thái
│           ├── Grade3QuizEngine.java          # Toán Lớp 3 sinh đề vô hạn + Tiếng Anh/Việt/Tự nhiên
│           ├── QuizActivity.java              # Bàn phím số nhập đáp án Toán & trắc nghiệm 4 lựa chọn
│           ├── HomeworkCameraActivity.java    # Camera1 dọc nội bộ, nén JPEG ≤110 KB trên RAM
│           ├── ApiClient.java, DeviceStore.java, UsageTracker.java, AppUpdater.java, UpdateReceiver.java...
├── launcher/                                  # Smart TV Launcher (app/) & Tablet KidGuard (tablet/)
├── cloudflare-worker/                         # Backend Worker + D1 + Parent Web PWA
│   ├── wrangler.example.toml                  # Mẫu wrangler.toml cho người dùng tự deploy Cloudflare
│   ├── schema.sql                             # Lược đồ D1 (devices, policies, proof_submissions, proof_blobs, quiz_attempts...)
│   ├── src/api.js                             # Toàn bộ API Worker, auto-migration, Auth, Proof, Quiz, Telegram Webhook
│   ├── ui/                                    # Parent PWA (index.html, styles.css, app.js) — 4 tab di động
│   ├── build-worker.mjs                       # Đóng gói ui/* + src/api.js + SHA-256 releases -> worker.js & version.json
│   ├── test-api.mjs                           # 17 nhóm kiểm thử E2E chạy với local D1 qua Wrangler
│   └── worker.js                              # Bundle đầu ra cho `wrangler deploy`
├── releases/                                  # Binary APK đã ký & metadata OTA
│   ├── tqd-kids-phone.apk                     # Phone v4.0#9
│   ├── tqd-tablet-guard.apk                   # Tablet v3.8#8
│   ├── tqd-tv-launcher-android6.apk           # Smart TV Launcher
│   └── version.json                           # Metadata & SHA-256 sinh tự động bởi build-worker.mjs
├── scripts/                                   # Script cài nhanh Phone/TV/Device Owner & Deploy Cloudflare
└── docs/                                      # Hướng dẫn chi tiết v4.0 (Markdown + HTML live) & Kiosk OEM
```

---

## 4. Bảo Mật Key & Secrets (BẮT BUỘC KHI VẬN HÀNH HOẶC FORK)

> [!CAUTION]
> **Không bao giờ đưa key, mật khẩu, token hoặc thông tin cá nhân vào Git commit, log, README hay PR.**

1. **Tuyệt đối không commit:**
   - `.env`, `.env.*`, `.dev.vars`, `wrangler.local.toml`, `keystore.properties`, `**/keystore.properties`
   - Mọi file khóa/chứng chỉ: `*.keystore`, `*.jks`, `*.p12`, `*.key`, `*.pem` *(trừ 2 CA công khai Let's Encrypt `launcher/app/src/main/assets/isrgrootx1.pem` và `isrg-root-x2.pem` đã track sẵn)*.
   - Cloudflare OAuth/API tokens, Account ID cá nhân, Telegram Bot Token, Telegram Chat ID, mật khẩu tài khoản, session token, `device_token`, số điện thoại, mã PIN.
2. **Nơi lưu trữ đúng chuẩn:**
   - **Cloudflare:** Dùng `npx wrangler login` hoặc secret CI (`CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID`). File `cloudflare-worker/wrangler.toml` chỉ chứa Worker name & D1 `database_id` công khai của môi trường chạy, không chứa token.
   - **Telegram Bot Token & Chat ID:** Phụ huynh tự nhập ngay trong giao diện Web (`📊 Thống kê → Cài đặt Telegram`) sau khi đăng nhập. Server lưu riêng theo từng tài khoản trong D1 và tự đăng ký webhook qua secret băm `sha256(botToken).slice(0, 24)`.
   - **Android Release Keystore:** Tạo `.jks` lưu **ngoài thư mục Git** và khai báo qua `phone-kids/keystore.properties` (đã gitignore) hoặc biến môi trường `TQD_KEYSTORE_PATH`, `TQD_KEYSTORE_PASSWORD`, `TQD_KEY_ALIAS`, `TQD_KEY_PASSWORD`. Nhờ dùng chung keystore cố định, các bản OTA về sau cài đè trực tiếp không bị lỗi chữ ký.
3. **Lệnh quét secret trước khi commit:**
   ```bash
   git diff --cached --name-only -z --diff-filter=ACMR \
     | xargs -0 git grep --cached -nE '(AKIA[0-9A-Z]{16}|-----BEGIN [A-Z ]*PRIVATE KEY-----|gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{20,}|xox[baprs]-[A-Za-z0-9-]{10,}|(^|[^A-Za-z0-9])sk-(proj-|live_|test_)?[A-Za-z0-9]{20,}|AIza[0-9A-Za-z_-]{35}|[0-9]{8,10}:[A-Za-z0-9_-]{35}|[a-z][a-z0-9+.-]*://[^/[:space:]:@]+:[^/[:space:]@]+@)' -- \
     | cut -d: -f1,2
   ```

---

## 5. Tóm Tắt Lệnh Build, Test & Deploy Thủ Công

> Chi tiết từng bước cho cả Windows PowerShell 5.1 lẫn Linux/macOS xem trong [`AGENTS.md`](AGENTS.md).

### A. Backend Cloudflare Worker + D1 (`cloudflare-worker/`)
```bash
node cloudflare-worker/build-worker.mjs          # Đóng gói worker.js & releases/version.json
node cloudflare-worker/test-api.mjs              # Chạy 17 nhóm test E2E (phải PASS 17/17)
cd cloudflare-worker
npx wrangler d1 execute tqd-parental-db --remote --file=schema.sql  # Lần đầu tạo DB mới
npx wrangler deploy                              # Đẩy lên production
```
**Kiểm tra Health sau Deploy:** `GET /` (`200`), `GET /api/app/latest` (`200`), `GET /phone.apk` (`200`, đúng `sizeBytes`), `GET /api/proofs/1/image` không token (`401`).

### B. Android KidGuard Phone (`phone-kids/`)
```bash
cd phone-kids
./gradlew assembleRelease                        # Windows dùng GradleWrapperMain với JDK 17
cp app/build/outputs/apk/release/app-release.apk ../releases/tqd-kids-phone.apk
cd ..
node cloudflare-worker/build-worker.mjs          # Cập nhật SHA-256 mới vào version.json & worker.js
./scripts/install-phone-kids.sh <ADB_SERIAL>     # Cài APK + cấp đầy đủ quyền v4.0
```
**Lưu ý thứ tự phát hành OTA:** luôn `git push` file APK mới trong `releases/` lên GitHub **trước hoặc cùng lúc** với `wrangler deploy`.

---

## 6. Tài Liệu Hướng Dẫn Chi Tiết

- **Playbook cho AI Agent tự setup:** [`AGENTS.md`](AGENTS.md)
- **Hướng dẫn sử dụng đầy đủ v4.0 (Phụ huynh & Bé):** [`docs/HUONG-DAN-SU-DUNG-TQD-KIDGUARD.md`](docs/HUONG-DAN-SU-DUNG-TQD-KIDGUARD.md) (bản web live: [`docs/huongdan.html`](docs/huongdan.html))
- **Hướng dẫn Kiosk đa hãng (Huawei, Samsung, Xiaomi, OPPO, Fire OS, Android TV):** [`docs/OEM-KIOSK-GUIDE.md`](docs/OEM-KIOSK-GUIDE.md)
- **Playbook & Nhật ký Smart TV:** [`docs/SMART_TV_AGENT_WORKFLOW.md`](docs/SMART_TV_AGENT_WORKFLOW.md) · [`docs/STEP_BY_STEP_GUIDE.md`](docs/STEP_BY_STEP_GUIDE.md)
