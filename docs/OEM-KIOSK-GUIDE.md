# Hướng Dẫn Khóa Cứng Kiosk Đa Hãng — TQD KidGuard v3.6

Tài liệu đối chiếu các lỗ hổng thoát Kiosk thực tế trên Android và hướng dẫn cấu hình **Khiên Chống Thoát (Kiosk Shield)** cho Điện thoại (`com.tqd.kidsphone`) và Máy tính bảng (`com.gathin.tabletguard`).

---

## 1. Các lỗ hổng thoát Kiosk thực tế đã kiểm chứng (Live Audit)

Kiểm thử trực tiếp trên thiết bị **Huawei P20 Pro (`CLT-L29`, Android 10 / EMUI 12.0.0)** với bản v3.5 trước khi nâng cấp cho thấy 4 nhóm lỗ hổng chính ở chế độ thông thường:

1. **Qua mặt lớp phủ bằng `HIDE_NON_SYSTEM_OVERLAY_WINDOWS` (Nghiêm trọng):**
   - Các màn hình hệ thống như `com.android.settings/.HWSettings`, `com.google.android.permissioncontroller`, `com.google.android.packageinstaller/.UninstallerActivity` và `com.huawei.android.internal.app/.HwResolverActivity` bật cờ `HIDE_NON_SYSTEM_OVERLAY_WINDOWS`, tự động ẩn hoàn toàn cửa sổ `TYPE_APPLICATION_OVERLAY` của `LockOverlayManager`.
   - **Khắc phục v3.6:** Khi phát hiện các gói hệ thống nhạy cảm ngoài cửa sổ bypass có PIN, app không chỉ vẽ overlay mà **đá văng Activity ngay lập tức** (`GLOBAL_ACTION_HOME` + đưa `MainActivity` lên đầu).
2. **Thanh Thông báo & Cài đặt nhanh (`StatusBar` / `ControlCenter`):**
   - Vuốt từ mép trên mở `Window StatusBar` (`com.android.systemui`) hoặc `com.huawei.controlcenter` đè lên trên `APPLICATION_OVERLAY` và không xuất hiện trong `UsageStatsManager`.
   - **Khắc phục v3.6:** Dịch vụ Trợ năng `<50ms` (`canRetrieveWindowContent="false"`, chỉ đọc tên gói) thu gọn thanh trạng thái (`GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE` trên API 31+ hoặc `BACK` + `HOME`), kết hợp dải chắn chạm mỏng đúng vùng `statusBarHeight` trên màn khóa.
3. **Đua polling (`700ms–1000ms`) với Đa nhiệm (Recents) & Launcher gốc:**
   - Phím Đa nhiệm (`KEYCODE_APP_SWITCH`) mở `RecentsActivity` / Launcher gốc trước khi vòng lặp `UsageStats` kịp phản ứng.
   - **Khắc phục v3.6:** Hạ chu kỳ guard xuống `350ms` kết hợp chặn tức thì `<50ms` qua `AccessibilityService` và khai báo `<queries>` cho `CATEGORY_HOME` trên Android 11+.
4. **Chia đôi màn hình / Hình trong hình (Split-Screen / PiP / Freeform):**
   - Cho phép kéo app khác mở song song cùng Kids Home.
   - **Khắc phục v3.6:** Đặt `resizeableActivity="false"`, `supportsPictureInPicture="false"`, khóa hướng + `onMultiWindowModeChanged` guard.

---

## 2. So sánh trung thực 3 cấp độ bảo vệ (Kiosk Shield Tiers)

| Cấp độ | Cơ chế kỹ thuật | Điểm mạnh | Giới hạn thực tế |
| :--- | :--- | :--- | :--- |
| **⚠️ Cấp 1 — Cơ bản** | Home mặc định + `UsageStats` + `Overlay` | Cài nhanh không cần cáp, tự động đếm giờ & khóa | Có thể bị qua mặt bởi màn hình có `HIDE_NON_SYSTEM_OVERLAY_WINDOWS`, kéo thanh thông báo, chia đôi màn hình hoặc gỡ app trực tiếp |
| **🛡️ Cấp 2 — Nâng cao** *(Khuyên dùng nếu không cắm ADB)* | Cấp 1 + **Trợ năng `<50ms`** (`canRetrieveWindowContent="false"`) + **Device Admin** (`DeviceAdminReceiver`) | Chặn thoát Settings/Installer/Recents/ControlCenter trong `<50ms`; chặn gỡ app bình thường; chặn đa cửa sổ | Còn nháy hình `<50ms` trước khi Trợ năng thu gọn thanh thông báo; **Safe Mode** (giữ phím nguồn + giảm âm lượng khi khởi động) tạm tắt dịch vụ Trợ năng bên thứ 3; Android 13+ yêu cầu bật *"Cho phép cài đặt bị hạn chế"* khi cài APK ngoài Play Store |
| **🔒 Cấp 3 — Tuyệt đối (Device Owner)** | `dpm set-device-owner` + **Lock Task Mode** (`LOCK_TASK_FEATURE_NONE`) + User Restrictions | SystemUI khóa cứng Home, Recents, thanh thông báo, nút nguồn/đa nhiệm (không nháy màn hình); cấm **Safe Mode** (`DISALLOW_SAFE_BOOT`), cấm gỡ app (`DISALLOW_UNINSTALL_APPS`), cấm thêm user phụ, cấm chỉnh giờ hệ thống & cài OTA im lặng | Bắt buộc gỡ hết tài khoản Google / tài khoản hãng trên máy **1 lần duy nhất** lúc chạy lệnh ADB ban đầu (đăng nhập lại bình thường sau khi bật xong) |

---

## 3. Ma trận chống thoát & tinh chỉnh theo 8 hãng OEM

| Hãng / ROM | Gói hệ thống, Bảo mật & Đa nhiệm cần chặn | Lưu ý bắt buộc khi cấu hình |
| :--- | :--- | :--- |
| **Huawei / Honor** *(EMUI / HarmonyOS)* | `com.android.settings`, `com.huawei.systemmanager`, `com.huawei.android.launcher`, `com.huawei.controlcenter`, `com.huawei.hwdockbar`, `com.huawei.ohos.hiwindow`, `com.huawei.ohos.famanager`, `com.huawei.android.internal.app`, `com.huawei.filemanager`, `com.huawei.privatespace`, `com.huawei.parentcontrol`, `com.huawei.hwstartupguide`, `com.huawei.appmarket`, `com.huawei.search`, `com.huawei.hiassistant`, `com.huawei.browser`, `com.google.android.packageinstaller`, `com.google.android.permissioncontroller`, `com.android.vending`, `com.android.documentsui` | **PowerGenie** sẽ giết dịch vụ chạy nền: vào *Cài đặt → Pin → Khởi chạy ứng dụng → TQD KidGuard* → Tắt *Quản lý tự động*, bật tay cả 3 công tắc (*Tự khởi chạy, Khởi chạy liên kết, Chạy nền*). Gỡ Huawei ID + Google trước khi chạy ADB `dpm`. |
| **Samsung** *(One UI)* | `com.android.settings`, `com.samsung.android.lool`, `com.samsung.android.forest`, `com.samsung.android.sm.devicesecurity`, `com.sec.android.app.launcher`, `com.sec.android.app.desktoplauncher` (DeX), `com.samsung.android.app.appsedge`, `com.samsung.android.app.cocktailbarservice` (Edge Panel), `com.samsung.android.packageinstaller`, `com.google.android.packageinstaller`, `com.google.android.permissioncontroller`, `com.sec.android.app.samsungapps`, `com.android.vending`, `com.sec.android.app.myfiles`, `com.google.android.documentsui`, `com.samsung.android.app.galaxyfinder`, `com.samsung.android.bixby.agent` | Thêm TQD KidGuard vào *Pin → Giới hạn sử dụng nền → Ứng dụng không bao giờ ngủ*. Tắt Edge Panel / Taskbar / cử chỉ vuốt chia đôi màn hình. Trên **Android 13+**: vào *Thông tin ứng dụng → menu 3 chấm góc phải → Cho phép cài đặt bị hạn chế* trước khi bật Trợ năng. |
| **Xiaomi / Redmi / POCO** *(MIUI / HyperOS)* | `com.android.settings`, `com.miui.securitycenter`, `com.lbe.security.miui`, `com.miui.powerkeeper`, `com.miui.cleanmaster`, `com.xiaomi.misettings`, `com.miui.securitycore` (Second Space), `com.miui.home`, `com.mi.android.globallauncher`, `com.miui.packageinstaller`, `com.google.android.packageinstaller`, `com.xiaomi.market`, `com.xiaomi.mipicks`, `com.android.vending`, `com.mi.android.globalFileexplorer`, `com.google.android.documentsui` | Bắt buộc bật **Tự khởi chạy (Autostart)**, **Tiết kiệm pin = Không hạn chế**, khóa app trong Đa nhiệm, và cấp quyền **Hiển thị cửa sổ bật lên khi chạy trong nền** trong Bảo mật. Khi chạy ADB Device Owner cần bật thêm *"Gỡ lỗi USB (Cài đặt bảo mật)"* và đăng xuất Mi Account. |
| **OPPO / Realme / OnePlus** *(ColorOS)* | `com.android.settings`, `com.coloros.safecenter`, `com.oplus.safecenter`, `com.coloros.securitypermission`, `com.oplus.securitypermission`, `com.oppo.launcher`, `com.android.launcher`, `com.coloros.smartsidebar`, `com.oplus.smartsidebar`, `com.oplus.appdetail`, `com.coloros.packageinstaller`, `com.google.android.packageinstaller`, `com.heytap.market`, `com.oppo.market`, `com.android.vending`, `com.coloros.filemanager`, `com.oneplus.filemanager`, `com.google.android.documentsui` | Bật *Cho phép hoạt động nền* & *Tự khởi chạy*, khóa app trong màn Đa nhiệm và tắt *Thanh bên thông minh (Smart Sidebar)*. Để chạy ADB `dpm`, bật *Tắt giám sát quyền (Disable permission monitoring)* ở cuối Tùy chọn nhà phát triển. |
| **Vivo / iQOO** *(FuntouchOS / OriginOS)* | `com.android.settings`, `com.iqoo.secure`, `com.vivo.permissionmanager`, `com.bbk.launcher2`, `com.android.launcher3`, `com.android.packageinstaller`, `com.google.android.packageinstaller`, `com.vivo.appstore`, `com.android.vending`, `com.android.filemanager` | Bật *Tự khởi chạy* trong iManager và cho phép *Mức tiêu thụ năng lượng nền cao*. Đặt Home mặc định trong *iManager / Cài đặt → Ứng dụng mặc định*. |
| **Amazon Fire HD** *(Fire OS)* | `com.android.settings`, `com.amazon.settings`, `com.amazon.device.settings`, `com.amazon.frameworksettings`, `com.amazon.h2settingsfortablet`, `com.amazon.settings.systemupdates`, `com.amazon.legalsettings`, `com.amazon.storagemanager`, `com.amazon.firelauncher`, `com.amazon.venezia`, `com.amazon.android.marketplace`, `com.amazon.parentalcontrols`, `com.amazon.tahoe`, `com.amazon.recess`, `com.amazon.dee.app`, `com.amazon.alexa.multimodal.gemini`, `com.amazon.kindle.unifiedSearch`, `com.amazon.kindle.kso`, `com.amazon.redstone`, `com.amazon.zico`, `com.amazon.csapp`, `com.amazon.firespotlight`, `com.amazon.kindle.otter.oobe`, `com.amazon.cloud9.kids`, `com.amazon.comms.kids`, `com.android.packageinstaller`, `com.google.android.packageinstaller`, `com.android.documentsui`, `com.android.providers.downloads.ui`, `com.android.quicksearchbox` | **FireLauncher** (`priority=50`) và **Profile Owner mặc định** (`com.amazon.parentalcontrols/.receivers.ParentalAdminReceiver`) từ chối đổi Home mặc định theo cách thường; trên **v3.7+**, **Trợ năng `<50ms`** tự chặn `FireLauncher` bằng `ACTION_CLOSE_SYSTEM_DIALOGS` + đưa `MainActivity` lên đầu mà không gọi `GLOBAL_ACTION_HOME` ngược lại FireLauncher. Muốn Cấp 3 (`--device-owner`) cần gỡ toàn bộ tài khoản + Profile Owner trước. |
| **Lenovo Tab** *(Android / ZUI)* | `com.android.settings`, `com.tblenovo.launcher`, `com.zui.launcher`, `com.android.launcher3`, `com.zui.safecenter`, `com.google.android.packageinstaller`, `com.android.packageinstaller`, `com.google.android.permissioncontroller`, `com.android.vending`, `com.google.android.documentsui` | Tắt tối ưu pin cho `com.gathin.tabletguard`; tắt *Productivity Mode / Taskbar* hoặc bật Device Owner Lock Task để ẩn thanh tác vụ dưới đáy màn hình. |
| **Pixel / Android thuần** *(AOSP / Google TV)* | `com.android.settings`, `com.google.android.apps.nexuslauncher`, `com.android.launcher3`, `com.google.android.tvlauncher`, `com.google.android.packageinstaller`, `com.android.packageinstaller`, `com.google.android.permissioncontroller`, `com.android.permissioncontroller`, `com.android.vending`, `com.google.android.documentsui`, `com.android.documentsui`, `com.google.android.googlequicksearchbox`, `com.google.android.apps.wellbeing`, `com.android.google.wellbeing`, `com.android.shell` | Android 13+ cài APK trực tiếp ngoài Play Store: mở *Cài đặt → Ứng dụng → TQD KidGuard → menu 3 chấm → Cho phép cài đặt bị hạn chế* trước khi bật Trợ năng. |

---

## 4. Hướng dẫn kích hoạt Cấp 3 (Device Owner) qua ADB

> ⚠️ **Điều kiện tiên quyết:** Trước khi chạy lệnh `dpm set-device-owner`, máy con **không được còn tài khoản Google / tài khoản hãng** (và không có Guest / Work Profile). Sau khi đặt Device Owner thành công, phụ huynh có thể đăng nhập lại tài khoản cho con bình thường.

### Điện thoại (`com.tqd.kidsphone`)
```bash
# Cài APK & cấp quyền chuẩn:
./scripts/install-phone-kids.sh

# Kích hoạt Device Owner (Cấp 3):
./scripts/enable-device-owner.sh
# Hoặc chạy trực tiếp:
adb shell dpm set-device-owner com.tqd.kidsphone/.KidDeviceAdminReceiver
```

### Máy tính bảng (`com.gathin.tabletguard`)
```bash
# Cài APK & cấp quyền chuẩn (hỗ trợ cả Linux và macOS):
./install-tablet.sh

# Kích hoạt Device Owner (Cấp 3):
./install-tablet.sh --device-owner
# Hoặc chạy trực tiếp:
adb shell dpm set-device-owner com.gathin.tabletguard/.TabletDeviceAdminReceiver
```

### Bảo trì hoặc gỡ quyền Device Admin / Device Owner an toàn
- Trên giao diện app máy con, vào mục **Bảo trì / Cài đặt (yêu cầu mã PIN Bố Mẹ)** để tạm thoát về Chế độ Bố Mẹ hoặc chọn **Tắt Chống gỡ (Bảo trì)** (app gọi `clearDeviceOwnerApp()` / gỡ active admin sạch sẽ trước khi nâng cấp thủ công hoặc gỡ cài đặt).
- Hoặc thử gỡ qua ADB: `./scripts/enable-device-owner.sh --remove` (với bản release non-testOnly, Android yêu cầu gỡ từ chính nút bảo trì có PIN trong app).
