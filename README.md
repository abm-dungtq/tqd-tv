<div align="center">

# TQD-TV & TQD KidGuard v4.0

**Hệ sinh thái Quản lý Thiết bị Gia đình (Điện thoại • Máy tính bảng • Smart TV)**  
*Không cấm đoán cực đoan — Rèn con tự giác học & kiếm giờ, luôn nghe gọi Bố Mẹ 24/7 và hoàn toàn tự chủ dữ liệu.*

[![GitHub Public](https://img.shields.io/badge/GitHub-Open_Source-2563EB?style=flat-square&logo=github)](https://github.com/abm-dungtq/tqd-tv)
[![Phone Kids v4.0](https://img.shields.io/badge/Phone_Kids-v4.0_%E2%80%A2_90_KB-10B981?style=flat-square&logo=android)](releases/tqd-kids-phone.apk)
[![Self-Host Docker/Node](https://img.shields.io/badge/Self_Host-Docker_%7C_Node.js_22%2B_SQLite-2496ED?style=flat-square&logo=docker)](server/node-server.mjs)
[![Cloudflare D1](https://img.shields.io/badge/Serverless-Cloudflare_Workers_%2B_D1-F38020?style=flat-square&logo=cloudflare)](cloudflare-worker/)
[![Agent Ready](https://img.shields.io/badge/AI_Agent-Self_Host_Ready-8B5CF6?style=flat-square)](AGENTS.md)

[✨ Tính năng nổi bật](#-tính-năng-nổi-bật) · [🗺️ Sơ đồ hoạt động](#%EF%B8%8F-sơ-đồ-kiến-trúc--luồng-hoạt-động) · [📖 Hướng dẫn sử dụng](#-hướng-dẫn-sử-dụng-nhanh-trong-4-bước) · [🌐 Tự triển khai](#-tự-triển-khai-riêng-tự-chọn-hạ-tầng) · [📚 Tài liệu chi tiết](#-tài-liệu-chuyên-sâu)

</div>

---

## 💡 Câu chuyện dự án: Vì sao không chỉ "khóa cứng" máy của con?

Hầu hết app kiểm soát trẻ em ngoài thị trường rơi vào 2 thái cực: **quá lỏng** (trẻ vuốt thanh thông báo, mở Cài đặt hoặc vào Danh bạ để thoát) hoặc **khóa thành cục gạch** (hết giờ là phụ huynh không gọi được cho con, còn con chỉ biết ngồi xin xỏ thêm phút).

**TQD-TV & TQD KidGuard** được xây dựng cho nhu cầu thực tế trong gia đình Việt có con **8 tuổi (Lớp 3)** dùng chung điện thoại, máy tính bảng và Smart TV:

1. **Tự giác kiếm thêm giờ (Earn-Time):** Khi hết giờ chơi, thay vì đứng trước màn hình khóa vô hồn, bé có thể **làm Toán tư duy Lớp 3 / Trắc nghiệm** để máy tự thưởng `+5 phút`, hoặc **chụp ảnh bài tập / việc nhà đã làm** gửi ngay cho bố mẹ duyệt thưởng thêm giờ.
2. **An toàn liên lạc 24/7:** Dù đang khóa máy hay trong giờ đi ngủ, con **vẫn bấm 1 chạm gọi thẳng Bố hoặc Mẹ**, và **luôn nhận được cuộc gọi GSM lẫn Zalo VoIP** của bố mẹ mà không cần mở ứng dụng Danh bạ hay Zalo Chat.
3. **Không lệ thuộc đám mây bên thứ ba:** Toàn bộ backend gọn nhẹ đến mức bạn có thể **tự host trên Docker / Node.js 22+ + SQLite tại nhà, VPS, NAS, Railway, Render** *hoặc* đưa lên **Cloudflare Workers + D1 miễn phí** — dữ liệu gia đình và ảnh bài tập nằm hoàn toàn trong quyền kiểm soát của bạn.

---

## ✨ Tính Năng Nổi Bật

### 📱 1. Điện Thoại Trẻ Em Tự Giác (`phone-kids` v4.0 — chuẩn 8 tuổi / Lớp 3)

Chỉ gói gọn trong **~88 KB** (thuần Android SDK Java, không thư viện nặng), biến chiếc smartphone Android cũ hoặc máy đang dùng của con thành thiết bị học & liên lạc an toàn:

- **🎯 Lock + Earn Hub (Hết giờ vẫn hữu ích):** Khi hết hạn mức ngày hoặc vào giờ ngủ, game và mạng xã hội bị khóa tức thì, nhưng màn hình chính vẫn giữ 3 quyền tự giác cho bé: **Làm bài kiếm giờ**, **Chụp bài tập gửi bố mẹ**, và **Gọi / Nghe Bố Mẹ**.
- **🧠 Toán tư duy & Trắc nghiệm Lớp 3 (chương trình GDPT 2018):**
  - *Toán sinh đề vô hạn* (nhân/chia mở rộng, tìm `x`, quy đổi `m/dm/cm`, `kg/g`, chu vi, toán đố 2 bước) bắt buộc **nhập đáp án qua bàn phím số riêng** — loại bỏ hoàn toàn thói quen đoán mò 1/4 đáp án.
  - *Ngân hàng Trắc nghiệm* Tiếng Anh, Tiếng Việt, Tự nhiên - Xã hội & Logic tự động xáo trộn câu hỏi và đáp án.
  - Đạt **`≥ 4/5` câu** tự động cộng **`+5 phút`** + **`⭐`** (`5/5` nhận `2⭐`), giới hạn tối đa **`+25 phút/ngày`**, làm chưa đạt chờ `5 phút` để tránh bấm thử liên tục.
- **📸 Camera chụp bài tập & việc nhà nội bộ (không thoát ra Thư viện):**
  - Mở camera dọc ngay trong app (`HomeworkCameraActivity`), nén ảnh JPEG trong RAM xuống **`≤ 110 KB`** (`≤ 960px`) rồi gửi thẳng cho bố mẹ.
  - **Không ghi ảnh ra DCIM / Thư viện** và không gọi app Camera hệ thống để tránh lỗ hổng thoát Kiosk. Bé có thể gắn thẳng vào nhiệm vụ bố mẹ giao hoặc chọn thẻ nhanh (*Bài tập Toán*, *Tiếng Việt*, *Dọn phòng*).
- **📞 Nghe gọi Bố/Mẹ 24/7 (GSM & Zalo VoIP an toàn):**
  - Hai nút gọi nhanh **Bố** & **Mẹ** dùng `ACTION_CALL` đi thẳng tới màn hình cuộc gọi `com.android.incallui`. **Chặn tuyệt đối `com.android.contacts`** (ứng dụng Danh bạ OEM rất dễ lách vào Cài đặt/SMS/Tài khoản).
  - Bắt thông báo cuộc gọi đến GSM & Zalo VoIP qua `CallNotificationListenerService`, tự hiện banner **`✅ Trả lời` | `❌ Từ chối`** ngay dưới thanh trạng thái kể cả khi máy đang khóa, và tự ẩn lớp khóa trong lúc nghe gọi.
  - Cuộc gọi **GSM tạm dừng đồng hồ đếm ngược**; cuộc gọi **Zalo miễn phí mặc định `10 phút/cuộc`** rồi mới tính giờ — tuyệt đối không dùng `AudioManager` để tránh trẻ lách luật bằng voice chat trong Roblox/Free Fire.
- **🎨 Giao diện 3 Tab sạch cho Lớp 3 (`🏠 Ứng dụng` · `🎯 Kiếm giờ` · `🧰 Tiện ích`):**
  - Ẩn toàn bộ thông số kỹ thuật Kiosk và mã ghép vào **Menu PIN Bố Mẹ**; hiển thị lời nhắc dịu dàng khi còn **`5 phút`** và **`1 phút`**, kèm nhắc nghỉ mắt **20-20-20**.

---

### 🎛️ 2. Bảng Điều Khiển Phụ Huynh 4 Tab & Duyệt Ảnh Telegram 1 Chạm

Giao diện Web PWA mobile-first đồng bộ thời gian thực qua mạng nhà lẫn 4G/5G:

| Tab | Quản lý & Tương tác |
| :--- | :--- |
| **🎛️ Tổng quan** | Xem tức thì **con đang mở app / video nào**; chỉnh trực tiếp số phút còn lại; hẹn giờ đếm ngược (`3p–30p`); **🔒 Khóa ngay / 🔓 Mở khóa**; gửi lời nhắn nổi lên màn hình con. |
| **🔔 Duyệt & Học** | **Hộp duyệt ảnh bài tập:** xem ảnh thu nhỏ, bấm phóng to toàn màn hình (Lightbox), duyệt thưởng **`+10p / +15p / +20p / +30p`** kèm lời khen hoặc **`❌ Chụp lại`**. Quản lý hộp xin thêm giờ, tạo nhiệm vụ thưởng, xem điểm & cài đặt luật Quiz Lớp 3. |
| **📱 Ứng dụng** | Đặt giới hạn phút/ngày, lịch giờ ngủ (`21:30–06:30`), **2 SĐT Bố & Mẹ**, bật/tắt **Nghe gọi Zalo** & số phút miễn phí, chặn từng app hoặc bấm 1 chạm **🚫 Khóa toàn bộ Game & TikTok**. |
| **📊 Thống kê** | Biểu đồ sử dụng theo ngày, kiểm tra **Khiên Kiosk (Cấp 1/2/3)** & quyền còn thiếu, hồ sơ gia đình, đổi PIN, gắn **Telegram Bot duyệt 1 chạm** (`[✅ +15p]`, `[✅ +30p]`, `[❌ Chụp lại]`), và đẩy **OTA cập nhật từ xa**. |

---

### 🛡️ 3. Khiên Chống Thoát Kiosk 3 Cấp & OTA Khóa Cứng Chữ Ký

- **Vá toàn diện các lỗ hổng thoát Kiosk trên Android:** Chống cờ `HIDE_NON_SYSTEM_OVERLAY_WINDOWS` (đá văng Settings/Uninstaller trong `<50ms`), khóa vuốt thanh Thông báo/Control Center, chặn Đa nhiệm & chia đôi màn hình trên **8 hãng OEM** (Huawei EMUI, Samsung One UI, Xiaomi MIUI/HyperOS, OPPO/Realme ColorOS, Vivo, Amazon Fire OS, Lenovo, Google Pixel/AOSP).
- **OTA không văng giữa chừng & Keystore cố định:** Kiểm tra mã băm **SHA-256** trước khi cài qua `PackageInstaller`, tự ẩn màn khóa trong cửa sổ `update_bypass_until_ms` để quá trình cập nhật hoàn tất trơn tru ngay cả khi máy đang hết giờ. Hỗ trợ `keystore.properties` ngoài Git để các bản nâng cấp sau cài đè mượt mà.

---

### 📱 4. Tablet Guard (`v3.8`) & 📺 Smart TV Launcher 5 Icon

- **Máy tính bảng (`launcher/tablet/`):** Bảo vệ Android Tablet và **Amazon Fire OS 7**, chặn mở FireLauncher trong 5 giây `stopAppSwitches` khi nhấn nút Home, quản lý tập trung chung bảng điều khiển với điện thoại.
- **Smart TV (`launcher/app/`):** Thiết kế tối ưu cho **Xiaomi Mi TV 4A (Android 6.0.1+)** với thanh Dock 5 ứng dụng lớn, 8 ảnh nền danh thắng thế giới tự đổi (Vịnh Hạ Long, Núi Phú Sĩ, Moraine, Yosemite...), tải ảnh gia đình từ điện thoại làm hình nền TV, mở nhanh kênh YouTube cho bé qua SmartTube, điều khiển qua Web Remote LAN (`:8686`) và bắt phím Mic giọng nói Bluetooth (`scanCode=63`).

| Vịnh Hạ Long (Phong cảnh thế giới tự đổi) | Núi Phú Sĩ (Chú thích địa danh góc phải dưới) |
| :---: | :---: |
| ![Vịnh Hạ Long](docs/screenshots/01-world-halong-bay.png) | ![Núi Phú Sĩ](docs/screenshots/02-world-mount-fuji.png) |

| Ảnh tải lên từ Điện thoại | Bấm phím Xuống (`▼`) mở Ngăn kéo Ứng dụng |
| :---: | :---: |
| ![Ảnh tải từ điện thoại](docs/screenshots/04-phone-uploaded-wallpaper.png) | ![Ngăn kéo ứng dụng](docs/screenshots/05-app-drawer-down.png) |

---

## 🗺️ Sơ Đồ Kiến Trúc & Luồng Hoạt Động

### Kiến trúc tổng thể & Tự chọn hạ tầng Backend

> 💡 Bấm vào link mở bản tương tác ([architecture.html](docs/diagrams/architecture.html)) để tìm kiếm node, lọc theo vai trò và xem thuyết minh từng bước.

![Sơ đồ kiến trúc TQD-TV & TQD KidGuard v4.0](docs/diagrams/architecture.svg)

### Luồng Tự Giác Kiếm Giờ (Quiz Lớp 3 + Camera Bài Tập) & Nghe Gọi Bố Mẹ 24/7

> 💡 Bản tương tác nhiều góc nhìn: [earn-and-call-workflow.html](docs/diagrams/earn-and-call-workflow.html)

![Luồng Tự Giác Kiếm Giờ & Nghe Gọi 24/7](docs/diagrams/earn-and-call-workflow.svg)

---

## 📖 Hướng Dẫn Sử Dụng Nhanh Trong 4 Bước

1. **Tạo tài khoản Phụ huynh:** Mở địa chỉ Web bảng điều khiển của bạn → chọn **✨ Đăng Ký Tài Khoản** (tài khoản đầu tiên trên database mới tự động có quyền `admin`), đặt tên Bố/Mẹ và mã PIN (`4–6` số). Trên iPhone/Android, thêm trang web ra **Màn hình chính** để dùng như app riêng.
2. **Cài đặt APK lên máy con & Ghép đôi:** Tải và cài gói phù hợp từ `/phone.apk` (`~88 KB`), `/tablet.apk`, hoặc `/tv.apk`. Mở app lấy **Mã 6 số**, sau đó bấm **➕ Ghép máy** trên Web để liên kết.
3. **Cấp quyền bảo vệ 1 lần trên máy con:**
   - Bật **Usage Access** (đọc app đang chạy), **Overlay** (hiển thị khóa/thông báo), **Trợ năng** (`KioskAccessibilityService`), **Quyền Thông báo** (`CallNotificationListenerService` để bắt cuộc gọi GSM/Zalo đến), **Điện thoại (`CALL_PHONE`)**, **Máy ảnh (`CAMERA`)**, **Cài ứng dụng không xác định** (tự OTA) và đặt `TQD KidGuard` làm **Màn hình chính mặc định**.
   - *Mẹo quan trọng với Huawei / Xiaomi:* vào phần **Pin** tắt *Quản lý tự động* và bật **Tự khởi chạy / Chạy nền** để hệ điều hành không đóng dịch vụ bảo vệ.
4. **Cấu hình liên lạc & Telegram duyệt 1 chạm:**
   - Trong Tab **📱 Ứng dụng**, điền SĐT Bố & Mẹ, giờ giới hạn ngày, khung giờ đi ngủ và số phút gọi Zalo miễn phí.
   - *(Tùy chọn)* Trong Tab **📊 Thống kê → Cài đặt Telegram**, dán Bot Token từ `@BotFather` và Chat ID của gia đình để nhận ảnh bài tập và bấm duyệt **`[✅ +15p]` / `[✅ +30p]`** ngay trên Telegram.

---

## 🌐 Tự Triển Khai Riêng (Tự Chọn Hạ Tầng)

Bạn toàn quyền chọn nơi đặt máy chủ cho gia đình mình — **không bắt buộc Cloudflare**:

| Phương án | Hạ tầng chạy | CSDL & Lưu trữ OTA | Lệnh khởi chạy nhanh |
| :--- | :--- | :--- | :--- |
| **1. Docker / Node.js 22+ *(Khuyên dùng để tự chủ)*** | VPS, Mini PC, Synology/TrueNAS NAS, Raspberry Pi, **Railway, Render, Fly.io, Coolify, Dokploy, Cloud Run** | **SQLite cục bộ** (`./data/tqd-parental.db`, 0 dependency), phát APK trực tiếp từ `releases/` | `PUBLIC_BASE_URL=https://<DOMAIN> docker compose up -d --build` hoặc `node server/node-server.mjs` |
| **2. Cloudflare Workers + D1** | Cloudflare Serverless (Free tier) | Cloudflare **D1** + redirect OTA từ GitHub fork | `cd cloudflare-worker && npx wrangler d1 create tqd-parental-db && npx wrangler deploy` |
| **3. LAN Smart TV thuần** | Mạng Wi-Fi trong nhà | Điều khiển TV qua `http://<IP-TV>:8686` | `adb -s <TV_IP>:5555 install -r releases/tqd-tv-launcher-android6.apk` |

<details>
<summary>🤖 Bấm để mở Prompt mẫu cho AI Agent của bạn tự setup từ A→Z (Antigravity, Claude Code, Cursor, Codex...)</summary>

Fork repo [`abm-dungtq/tqd-tv`](https://github.com/abm-dungtq/tqd-tv), sau đó dán đoạn prompt sau cho AI Agent của bạn:

```text
Đọc kỹ AGENTS.md, README.md và docs/HUONG-DAN-SU-DUNG-TQD-KIDGUARD.md rồi tự triển khai hệ thống TQD KidGuard cho riêng tôi theo lựa chọn hạ tầng bên dưới:
1. KHÔNG ép dùng Cloudflare nếu tôi chọn Docker / Node.js 22+ / VPS / PaaS (dùng server/node-server.mjs hoặc docker-compose.yml với SQLite cục bộ). Nếu tôi chọn Cloudflare, tạo D1 mới theo cloudflare-worker/wrangler.example.toml và đặt [vars] PUBLIC_BASE_URL + GITHUB_RAW_BASE.
2. Cập nhật BASE_URL trong phone-kids/.../ApiClient.java (và launcher/tablet nếu dùng) về tên miền HTTPS của tôi.
3. Tạo release keystore Android 25 năm Ở THƯ MỤC NGOÀI REPO, ghi vào phone-kids/keystore.properties (đã gitignore) — tuyệt đối không commit và không in mật khẩu ra màn hình/log.
4. Build release APK phone-kids, copy vào releases/tqd-kids-phone.apk, chạy build-worker.mjs, server/test-node-server.mjs và cloudflare-worker/test-api.mjs (tất cả phải PASS).
5. Quét secret trước khi commit, triển khai backend theo lựa chọn của tôi, kiểm tra 4 endpoint health, rồi cài APK qua ADB + cấp đủ quyền v4.0 (gồm Notification Access, CALL_PHONE, CAMERA). Hướng dẫn tôi tạo tài khoản Admin đầu tiên trên web và nhập Telegram Bot Token trong Web UI.

Lựa chọn của tôi:
- Hạ tầng triển khai: <Docker / VPS / Railway / Render / Fly.io / Máy nhà / Cloudflare>
- Tên miền HTTPS của tôi: <VD: https://kids.tenmien.com hoặc https://my-app.up.railway.app>
- GitHub fork của tôi (nếu có): <OWNER/REPO>
```

</details>

### 🔐 Bảo mật Key & Dữ liệu khi vận hành / fork
- **Không bao giờ đưa lên Git hoặc log:** `.env*`, `keystore.properties`, `*.jks`/`*.keystore`, `data/*.db*`, Cloudflare OAuth/API tokens, Telegram Bot Token & Chat ID, mật khẩu hay mã PIN.
- Repo đã cung cấp sẵn mẫu an toàn [`cloudflare-worker/wrangler.example.toml`](cloudflare-worker/wrangler.example.toml) và [`phone-kids/keystore.properties.example`](phone-kids/keystore.properties.example), đồng thời chặn sẵn các tệp nhạy cảm trong [`.gitignore`](.gitignore).
- Telegram Bot Token được phụ huynh nhập trực tiếp trong giao diện Web sau khi đăng nhập và lưu riêng theo tài khoản trên D1/SQLite với secret webhook dẫn xuất `sha256(botToken)`.

---

## 📚 Tài Liệu Chuyên Sâu

- **[`AGENTS.md`](AGENTS.md)** — Playbook kỹ thuật đầy đủ cho AI Agent tự triển khai đa nền tảng (Docker/Node.js/PaaS hoặc Cloudflare) + các bất biến bảo mật Kiosk.
- **[`docs/HUONG-DAN-SU-DUNG-TQD-KIDGUARD.md`](docs/HUONG-DAN-SU-DUNG-TQD-KIDGUARD.md)** — Cẩm nang hướng dẫn chi tiết cho phụ huynh & bé (bản web interactive: [`docs/huongdan.html`](docs/huongdan.html)).
- **[`docs/OEM-KIOSK-GUIDE.md`](docs/OEM-KIOSK-GUIDE.md)** — Bảng xử lý Kiosk theo 8 hãng Android (Huawei PowerGenie, Samsung, Xiaomi, OPPO, Fire OS, Android TV).
- **[`docs/SMART_TV_AGENT_WORKFLOW.md`](docs/SMART_TV_AGENT_WORKFLOW.md)** · **[`docs/STEP_BY_STEP_GUIDE.md`](docs/STEP_BY_STEP_GUIDE.md)** — Quy trình & nhật ký phát triển bản Smart TV.
