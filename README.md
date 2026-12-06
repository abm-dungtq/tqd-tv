# TQD-TV & TQD KidGuard — Hệ Sinh Thái Quản Lý Gia Đình (Phone • Tablet • Smart TV • Cloud)

**`TQD-TV`** là hệ sinh thái mã nguồn mở quản lý thiết bị gia đình gồm **Android Phone Kiosk cho trẻ em (`phone-kids`)**, **Tablet KidGuard (`launcher/tablet`)**, **Android TV Launcher (`launcher`)** và **Cloudflare Worker + D1 Parent PWA (`cloudflare-worker`)**.

> [!IMPORTANT]
> Tài liệu này được viết theo chuẩn **Agent-Ready**: bất kỳ AI Agent hoặc kỹ sư nào đọc xong đều có thể tự build, kiểm thử, kiểm tra bảo mật key, deploy lên Cloudflare và cài đặt lên thiết bị Android/TV mà không cần hỏi lại ngữ cảnh.

---

## 1. Kiến Trúc Tổng Thể 4 Module

| Module | Package / App Name | Phiên bản | Vai trò chính |
| :--- | :--- | :--- | :--- |
| **`phone-kids/`** | `com.tqd.kidsphone` | `v4.0` (`versionCode 9`) | Màn hình trẻ em tự giác cho điện thoại Android 6+ (`minSdk 23`, pure Android SDK Java, ~88 KB). Gồm **Call-Aware Kiosk** (nghe gọi GSM & Zalo VoIP mọi lúc, chặn tuyệt đối `com.android.contacts`), **Lock + Earn Hub** (hết giờ vẫn làm Quiz/chụp bài tập để kiếm giờ), **Toán & Trắc nghiệm Lớp 3 (GDPT 2018)**, **Camera chụp bài tập nội bộ** (`≤ 110 KB`, không ghi DCIM/Thư viện), và giao diện 3 tab cho bé. |
| **`launcher/tablet/`** | `com.tqd.tabletguard` | `v3.8` (`versionCode 8`) | Phiên bản KidGuard tối ưu cho máy tính bảng Fire OS 7 / Android Tablet, kèm khiên chuyển Home 5 giây (`stopAppSwitches`) và OTA an toàn. |
| **`launcher/`** | `com.gathin.tvhome` | TV `Android 6+` | Smart TV Launcher 5 icon tối giản cho Xiaomi Mi TV 4A (Android 6.0.1 / API 23) + hình nền danh thắng thế giới + Web Remote nội bộ (`:8686`) + Cloud MQTT tunnel + phím Mic BLE (`scanCode=63`). |
| **`cloudflare-worker/`** | `mitv-cloud-remote` | Production (`tv.tqd.me`) | Single-file bundled Cloudflare Worker + **Cloudflare D1 (`tqd-parental-db`)** + **Parent PWA 4 tab di động** (`🎛️ Tổng quan`, `🔔 Duyệt & Học`, `📱 Ứng dụng`, `📊 Thống kê`) + duyệt ảnh bài tập 1 chạm qua Web & **Telegram Bot Webhook** + proxy OTA `/phone.apk`, `/tablet.apk`, `/tv.apk`. |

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
├── phone-kids/                                # Android KidGuard Phone (pure Java, minSdk 23, targetSdk 34)
│   └── app/
│       ├── build.gradle                       # versionCode 9, versionName '4.0', release minifyEnabled
│       └── src/main/
│           ├── AndroidManifest.xml            # CALL_PHONE, CAMERA, CallNotificationListenerService, Activities
│           └── java/com/tqd/kidsphone/
│               ├── MainActivity.java          # Kids Home 3 tab + Lock & Earn Hub + Dual Parent Call + PIN Menu
│               ├── KidsGuardService.java      # Foreground watchdog, trừ giờ/nghỉ trưa/ngủ, Call-Aware lock hide
│               ├── KioskAccessibilityService.java # Chặn thoát Kiosk tức thì, chặn com.android.contacts
│               ├── CallNotificationListenerService.java # Bắt thông báo cuộc gọi đến GSM & Zalo VoIP
│               ├── CallStateTracker.java      # Allowlist thành phần cuộc gọi GSM/Zalo an toàn
│               ├── LockOverlayManager.java    # Lớp khóa + banner cuộc gọi đến dưới statusShieldView
│               ├── Grade3QuizEngine.java      # Toán Lớp 3 sinh đề vô hạn + Tiếng Anh/Việt/Tự nhiên
│               ├── QuizActivity.java          # Giao diện làm bài bàn phím số & thẻ chọn 4 đáp án
│               ├── HomeworkCameraActivity.java # Camera1 dọc chụp bài tập nội bộ, nén ≤110 KB trong RAM
│               ├── ApiClient.java             # Sync `/api/device/sync`, upload proof, submit quiz
│               ├── DeviceStore.java           # Lưu trạng thái cục bộ & sinh device_id theo ANDROID_ID
│               ├── UsageTracker.java          # UsageStats & đếm thời gian sử dụng
│               ├── AppUpdater.java            # OTA check SHA-256 & tải APK
│               ├── UpdateReceiver.java        # Nhận kết quả cài OTA
│               ├── BootReceiver.java          # Tự khởi động lại dịch vụ sau reboot
│               ├── AvatarHelper.java          # Tiện ích avatar cho hồ sơ bé
│               └── KidDeviceAdminReceiver.java # Device Admin / Device Owner receiver
├── launcher/                                  # Android TV Launcher & Tablet KidGuard
│   ├── app/                                   # Smart TV Launcher (com.gathin.tvhome)
│   └── tablet/                                # Tablet KidGuard (com.tqd.tabletguard)
├── cloudflare-worker/                         # Backend Worker + D1 + Parent Web PWA
│   ├── src/api.js                             # toàn bộ API Worker, D1 auto-migration, Auth, Proof, Quiz, Telegram
│   ├── ui/                                    # Parent PWA (index.html, styles.css, app.js) — 4 tab di động
│   ├── schema.sql                             # Lược đồ Cloudflare D1 (bao gồm proof_submissions, proof_blobs, quiz_attempts)
│   ├── build-worker.mjs                       # Đóng gói ui/* + src/api.js + SHA-256 releases -> worker.js & version.json
│   ├── test-api.mjs                           # 17 nhóm kiểm thử E2E chạy với local D1 qua Wrangler
│   ├── wrangler.toml                          # Cấu hình Worker name, custom domain & D1 binding
│   └── worker.js                              # File build đầu ra cho `wrangler deploy` (không sửa tay trực tiếp)
├── releases/                                  # Binary APK đã ký & metadata OTA
│   ├── tqd-kids-phone.apk                     # APK Phone v4.0#9
│   ├── tqd-tablet-guard.apk                   # APK Tablet v3.8#8
│   ├── tqd-tv-launcher-android6.apk           # APK Smart TV Launcher
│   └── version.json                           # Version & SHA-256 tự sinh bởi build-worker.mjs
├── scripts/                                   # Script tự động build/install/deploy
│   ├── install-phone-kids.sh                  # Cài APK phone-kids qua ADB + cấp toàn bộ quyền v4.0
│   ├── deploy-cloudflare.sh                   # Build worker.js & chạy wrangler deploy
│   ├── enable-device-owner.sh                 # Bật Device Owner (Cấp 3) trên thiết bị sạch tài khoản
│   ├── build-and-install.sh                   # Build & cài TV Launcher
│   ├── fix-voice-remote.sh                    # Kích hoạt mic giọng nói Xiaomi BLE
│   ├── install-movie-apks.sh                  # Tải & cài APK phụ trợ TV (cache trong apks/)
│   └── restore-my-tv.sh                       # Khôi phục launcher gốc TV
└── docs/                                      # Tài liệu hướng dẫn & playbook chi tiết
```

---

## 4. Bảo Mật Key & Secrets (BẮT BUỘC CHO MỌI AGENT)

> [!CAUTION]
> **Không bao giờ commit, in ra log, hoặc ghi vào tài liệu/PR bất kỳ secret hoặc thông tin nhạy cảm thật nào.**

1. **Danh sách tuyệt đối KHÔNG đưa vào Git / log / README:**
   - `.env`, `.env.*`, `.dev.vars`, `wrangler.local.toml`
   - Keystore & private keys: `*.keystore`, `*.jks`, `*.p12`, `*.key`, `*.pem` *(ngoại trừ hai chứng chỉ gốc công khai Let's Encrypt `launcher/app/src/main/assets/isrgrootx1.pem` và `isrg-root-x2.pem` đã được track sẵn)*.
   - Cloudflare OAuth tokens / `CLOUDFLARE_API_TOKEN` / Account ID cá nhân.
   - Telegram Bot Token, Telegram Chat ID, mật khẩu tài khoản, session token, `device_token`, số điện thoại cá nhân, mã PIN phụ huynh.

2. **Nơi lưu trữ an toàn cho từng loại credential:**
   - **Cloudflare Auth:** Dùng `npx wrangler login` (lưu OAuth token ở thư mục config ngoài repo) hoặc biến môi trường CI `CLOUDFLARE_API_TOKEN` + `CLOUDFLARE_ACCOUNT_ID`.
   - **D1 & Custom Domain (`cloudflare-worker/wrangler.toml`):** Nếu bạn fork sang tài khoản Cloudflare khác, tạo D1 riêng bằng `npx wrangler d1 create tqd-parental-db`, thay `database_id` và `routes.pattern` cục bộ rồi không dùng chung credential của tài khoản khác.
   - **Telegram Bot Token & Chat ID:** Nhập theo từng tài khoản phụ huynh ngay trong giao diện Web (`📊 Thống kê` / `Cài đặt → Telegram`, gọi `POST /api/settings/telegram`). Backend lưu vào D1 và tự đăng ký webhook theo secret dẫn xuất `sha256(botToken).slice(0, 24)` — **không cấu hình bot token trong mã nguồn hay `wrangler.toml`**.
   - **Android Signing Keystore:** `phone-kids/app/build.gradle` ưu tiên đọc `phone-kids/keystore.properties` (đã gitignore) hoặc các biến môi trường `TQD_KEYSTORE_PATH`, `TQD_KEYSTORE_PASSWORD`, `TQD_KEY_ALIAS`, `TQD_KEY_PASSWORD` để ký `release` bằng keystore cố định ngoài Git (giúp OTA tự cập nhật xuyên suốt nhiều máy build). Khi không có cấu hình release cục bộ, Gradle tự fallback về `signingConfigs.debug`. Nếu đổi từ bản cài cũ khác chữ ký sang keystore mới, cần gỡ bản cũ 1 lần (`adb uninstall com.tqd.kidsphone`) rồi cài sạch bản mới (`device_id` và mã ghép 6 số vẫn giữ nguyên theo `ANDROID_ID`).

3. **Lệnh quét secret trước khi `git commit`:**
   ```bash
   git diff --cached --name-only -z --diff-filter=ACMR \
     | xargs -0 git grep --cached -nE '(AKIA[0-9A-Z]{16}|-----BEGIN [A-Z ]*PRIVATE KEY-----|gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{20,}|xox[baprs]-[A-Za-z0-9-]{10,}|(^|[^A-Za-z0-9])sk-(proj-|live_|test_)?[A-Za-z0-9]{20,}|AIza[0-9A-Za-z_-]{35}|[0-9]{8,10}:[A-Za-z0-9_-]{35}|[a-z][a-z0-9+.-]*://[^/[:space:]:@]+:[^/[:space:]@]+@)' -- \
     | cut -d: -f1,2
   ```

---

## 5. Runbook Triển Khai Dành Cho AI Agent

### Yêu cầu môi trường
- **Node.js 20+** & **Wrangler CLI** (`npm i -g wrangler` hoặc local `wrangler`)
- **JDK 17** (`JAVA_HOME`) & **Android SDK** (Build-Tools / Platform `android-34` + `adb`)
- **Lưu ý Windows PowerShell 5.1:**
  - Không dùng `&&` hoặc `||`; dùng `;` và kiểm tra `$LASTEXITCODE`.
  - Khi chạy `adb` từ shell ngắn hạn trên Windows, tiến trình con `adb.exe` có thể bị kill khi command kết thúc làm mất hộp thoại RSA trên điện thoại. Hãy chạy daemon bền vững ở nền trước: `adb.exe nodaemon server`.

### Quy tắc thứ tự phát hành OTA (QUAN TRỌNG)
Worker phục vụ `/phone.apk` và `/tablet.apk` proxy trực tiếp từ GitHub Raw của repo và đối chiếu SHA-256 với `LATEST_PHONE_RELEASE` / `LATEST_TABLET_RELEASE` nhúng trong `cloudflare-worker/worker.js`. Vì vậy:
1. Build APK → copy vào `releases/`
2. Chạy `node cloudflare-worker/build-worker.mjs` (cập nhật `releases/version.json` và `cloudflare-worker/worker.js`)
3. Chạy `node cloudflare-worker/test-api.mjs` (đảm bảo **17/17** nhóm test PASS)
4. **Commit & Push lên GitHub trước** (để file APK mới có trên `origin/main`)
5. **Deploy Cloudflare Worker** (`wrangler deploy`) và kiểm tra health live.

---

### A. Build, Test & Deploy Cloudflare Worker + D1 (`cloudflare-worker/`)

```bash
# 1. Đóng gói UI + API + SHA-256 releases thành worker.js & releases/version.json
node cloudflare-worker/build-worker.mjs

# 2. Chạy toàn bộ 17 nhóm kiểm thử E2E trên D1 cục bộ
node cloudflare-worker/test-api.mjs

# 3. (Chỉ khi khởi tạo D1 mới lần đầu; DB đang chạy đã tự migrate qua ensureDb())
cd cloudflare-worker
npx wrangler d1 execute tqd-parental-db --remote --file=schema.sql

# 4. Xem deployment trước đó (để sẵn lệnh rollback) và deploy production
npx wrangler deployments list
npx wrangler deploy
```

#### Kiểm tra Health sau Deploy (BẮT BUỘC)
Kiểm tra cả 4 endpoint trước khi kết luận `healthy`:
1. `GET https://tv.tqd.me/` → HTTP `200`, nội dung có `tabRewards` và `Duyệt & Học`.
2. `GET https://tv.tqd.me/api/app/latest` → HTTP `200`, `phone.versionCode`, `phone.versionName`, `phone.sizeBytes`, `phone.sha256` khớp `releases/version.json`.
3. `GET https://tv.tqd.me/phone.apk` → HTTP `200`, dung lượng khớp chính xác `phone.sizeBytes`.
4. `GET https://tv.tqd.me/api/proofs/healthcheck/image` (không token) → HTTP `401` (xác nhận bảo vệ ảnh bài tập đang hoạt động).

#### Rollback khi có sự cố
```bash
cd cloudflare-worker
npx wrangler deployments list
npx wrangler rollback <previous-deployment-id>
```

---

### B. Build & Cài Đặt Android `phone-kids` (`phone-kids/`)

#### 1. Biên dịch Release APK
- **Linux / macOS / Git Bash:**
  ```bash
  cd phone-kids
  ./gradlew assembleRelease
  cp app/build/outputs/apk/release/app-release.apk ../releases/tqd-kids-phone.apk
  ```
- **Windows PowerShell 5.1** (trường hợp thư mục `phone-kids/` không có `gradlew.bat`):
  ```powershell
  cd C:\TQD\TQD-TV\phone-kids
  & "$env:JAVA_HOME\bin\java.exe" -Xmx1536m "-Dorg.gradle.appname=gradlew" -classpath "gradle\wrapper\gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain assembleRelease
  Copy-Item "app\build\outputs\apk\release\app-release.apk" "..\releases\tqd-kids-phone.apk" -Force
  ```
Sau đó luôn chạy lại `node cloudflare-worker/build-worker.mjs` để đồng bộ `releases/version.json` và `worker.js`.

#### 2. Cài đặt qua ADB & Cấp Quyền Đầy Đủ (v4.0)
Có thể chạy nhanh bằng `./scripts/install-phone-kids.sh <SERIAL>` trên bash, hoặc chạy trực tiếp từng lệnh:

```bash
SERIAL="<ADB_SERIAL>"
PKG="com.tqd.kidsphone"

# (Nếu gặp INSTALL_FAILED_UPDATE_INCOMPATIBLE do khác keystore với bản cũ)
# adb -s "$SERIAL" uninstall "$PKG"

adb -s "$SERIAL" install -r releases/tqd-kids-phone.apk
adb -s "$SERIAL" shell pm grant "$PKG" android.permission.CALL_PHONE
adb -s "$SERIAL" shell pm grant "$PKG" android.permission.CAMERA
adb -s "$SERIAL" shell appops set "$PKG" GET_USAGE_STATS allow
adb -s "$SERIAL" shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow
adb -s "$SERIAL" shell appops set "$PKG" REQUEST_INSTALL_PACKAGES allow
adb -s "$SERIAL" shell cmd notification allow_listener "${PKG}/${PKG}.CallNotificationListenerService"
adb -s "$SERIAL" shell cmd package set-home-activity "${PKG}/.MainActivity"

# Bật Accessibility (nối vào danh sách hiện có, không ghi đè dịch vụ khác)
adb -s "$SERIAL" shell settings put secure accessibility_enabled 1

# Mở Kids Mode & kiểm tra log
adb -s "$SERIAL" logcat -c
adb -s "$SERIAL" shell am start -n "${PKG}/.MainActivity" --ez enter_kids_mode true
```

#### 3. Bất biến bảo mật Kiosk (Agents tuyệt đối KHÔNG phá vỡ khi sửa `phone-kids`)
- **Chặn tuyệt đối `com.android.contacts`:** ứng dụng Danh bạ/Dialer OEM là cửa thoát vào Settings/Tài khoản/SMS; gọi bố mẹ dùng `Intent.ACTION_CALL` đi thẳng tới `com.android.incallui`.
- **Không dùng `AudioManager.MODE_IN_COMMUNICATION` để tạm dừng khóa hay trừ giờ:** dễ bị lợi dụng qua voice chat game (Roblox/Free Fire) để chơi vô hạn; chỉ dùng `CallStateTracker` + `CallNotificationListenerService` + allowlist đúng class cuộc gọi GSM/Zalo.
- **Không mở lại Camera hệ thống (`INTENT_ACTION_STILL_IMAGE_CAMERA`) trong Kids Mode:** mọi thao tác chụp bài tập phải đi qua `HomeworkCameraActivity` (Camera1 dọc trong app, nén JPEG `≤ 110 KB` trên RAM, không lưu ra DCIM/Gallery).
- **`/api/proofs/:id/image` phải luôn xác thực phiên phụ huynh:** chỉ trả `200` khi đúng chủ sở hữu thiết bị, trả `401` khi thiếu token và `404` khi khác tài khoản.

---

### C. Triển Khai Smart TV Launcher (`launcher/`)

```bash
# Cài nhanh file APK TV đã build sẵn
adb connect <TV_IP>:5555
adb -s <TV_IP>:5555 install -r releases/tqd-tv-launcher-android6.apk
adb -s <TV_IP>:5555 shell "am start -n com.gathin.tvhome/.MainActivity"

# Hoặc build lại từ mã nguồn TV
./scripts/build-and-install.sh <TV_IP>:5555
```

---

## 6. Tài Liệu Tham Khảo Nội Bộ

- Hướng dẫn sử dụng KidGuard: [`docs/HUONG-DAN-SU-DUNG-TQD-KIDGUARD.md`](docs/HUONG-DAN-SU-DUNG-TQD-KIDGUARD.md)
- Tài liệu Kiosk theo hãng OEM (Huawei EMUI, Fire OS, Xiaomi): [`docs/OEM-KIOSK-GUIDE.md`](docs/OEM-KIOSK-GUIDE.md)
- Playbook cho AI Agent xử lý Smart TV: [`docs/SMART_TV_AGENT_WORKFLOW.md`](docs/SMART_TV_AGENT_WORKFLOW.md)
- Nhật ký triển khai Smart TV gốc: [`docs/STEP_BY_STEP_GUIDE.md`](docs/STEP_BY_STEP_GUIDE.md)
