#!/usr/bin/env bash
# ==============================================================================
# TQD KidGuard Tablet — Cài đặt & Cấu hình Chống Thoát qua ADB (Linux & macOS)
# Hỗ trợ: Mọi máy tính bảng Android 6.0 -> 14+ (Samsung Tab, Xiaomi Pad, Lenovo, Fire HD, Huawei)
# ==============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
APK_PATH="${SCRIPT_DIR}/releases/tqd-tablet-guard.apk"
PKG="com.gathin.tabletguard"
MAIN_ACT="${PKG}/.MainActivity"
ACC_SVC="${PKG}/${PKG}.TabletAccessibilityService"
ADMIN_COMP="${PKG}/.TabletDeviceAdminReceiver"

ENABLE_DEVICE_OWNER=0
REMOVE_DEVICE_OWNER=0
TARGET_SERIAL=""

print_usage() {
  cat <<EOF
Cách dùng: $0 [TÙY CHỌN] [ADB_SERIAL hoặc IP[:PORT]]

Tùy chọn:
  --device-owner         Kích hoạt Device Owner (Cấp 3 — Khóa cứng tuyệt đối Lock Task Mode)
                         Lưu ý: Phải đăng xuất tạm toàn bộ tài khoản Google/Hãng trước khi chạy!
  --remove-device-owner  Gỡ quyền Device Owner / Device Admin để bảo trì
  -h, --help             Hiển thị hướng dẫn này

Ví dụ:
  $0                           # Tự động tìm máy tính bảng qua USB/Wi-Fi
  $0 192.168.1.55:5555         # Kết nối ADB Wi-Fi và cài đặt
  $0 --device-owner R52X...    # Cài đặt + bật Device Owner Cấp 3
EOF
}

for arg in "$@"; do
  case "$arg" in
    --device-owner)
      ENABLE_DEVICE_OWNER=1
      ;;
    --remove-device-owner)
      REMOVE_DEVICE_OWNER=1
      ;;
    -h|--help)
      print_usage
      exit 0
      ;;
    -*)
      echo "❌ Tham số không hợp lệ: $arg"
      print_usage
      exit 1
      ;;
    *)
      if [ -z "$TARGET_SERIAL" ]; then
        TARGET_SERIAL="$arg"
      else
        echo "❌ Chỉ chấp nhận tối đa 1 serial/IP thiết bị: $arg"
        exit 1
      fi
      ;;
  esac
done

find_adb() {
  if command -v adb >/dev/null 2>&1; then
    command -v adb
    return 0
  fi
  local candidates=(
    "${HOME}/.local/bin/adb"
    "${ANDROID_HOME:-}/platform-tools/adb"
    "${ANDROID_SDK_ROOT:-}/platform-tools/adb"
    "/opt/homebrew/bin/adb"
    "/usr/local/bin/adb"
  )
  for c in "${candidates[@]}"; do
    if [ -n "$c" ] && [ -x "$c" ]; then
      echo "$c"
      return 0
    fi
  done
  return 1
}

ADB_BIN="$(find_adb || true)"
if [ -z "$ADB_BIN" ]; then
  echo "❌ Không tìm thấy công cụ adb. Hãy cài Android Platform Tools hoặc thêm vào PATH."
  exit 1
fi

if [ "$REMOVE_DEVICE_OWNER" -eq 0 ] && [ ! -f "$APK_PATH" ]; then
  echo "❌ Không tìm thấy file APK tại: $APK_PATH"
  exit 1
fi

# Kết nối ADB Wi-Fi nếu truyền vào IPv4 hợp lệ chưa có trong `adb devices`
if [ -n "$TARGET_SERIAL" ] && [[ "$TARGET_SERIAL" =~ ^[0-9]{1,3}(\.[0-9]{1,3}){3}(:[0-9]{1,5})?$ ]]; then
  if [[ "$TARGET_SERIAL" != *:* ]]; then
    TARGET_SERIAL="${TARGET_SERIAL}:5555"
  fi
  if ! "$ADB_BIN" devices | awk 'NR>1 {print $1}' | grep -Fxq "$TARGET_SERIAL"; then
    echo "🔌 Đang kết nối ADB Wi-Fi tới ${TARGET_SERIAL}..."
    "$ADB_BIN" connect "$TARGET_SERIAL" >/dev/null || true
  fi
fi

if [ -z "$TARGET_SERIAL" ]; then
  # Tự động tìm máy tính bảng Android đang ở trạng thái 'device' (loại trừ Tivi 192.168.100.4:5555)
  TARGET_SERIAL="$("$ADB_BIN" devices | awk 'NR>1 && $2=="device" && $1!="192.168.100.4:5555" {print $1; exit}')"
fi

if [ -z "$TARGET_SERIAL" ]; then
  UNAUTH="$("$ADB_BIN" devices | awk 'NR>1 && ($2=="unauthorized" || $2=="offline") {print $1 " (" $2 ")"; exit}')"
  if [ -n "$UNAUTH" ]; then
    echo "⚠️ Phát hiện thiết bị ADB nhưng chưa sẵn sàng: ${UNAUTH}"
    echo "👉 Hãy mở khóa màn hình máy tính bảng và bấm 'Cho phép gỡ lỗi USB' (Allow USB debugging)."
    exit 1
  fi
  echo "⚠️ Chưa phát hiện Máy Tính Bảng qua ADB."
  echo "👉 Cách 1 (Không cần cáp USB): Mở trình duyệt trên Máy Tính Bảng và tải:"
  echo "   https://tv.tqd.me/tablet.apk"
  echo ""
  echo "👉 Cách 2 (Qua cáp USB hoặc ADB Wi-Fi):"
  echo "   1. Cài đặt -> Giới thiệu máy tính bảng -> chạm 7 lần vào 'Số bản dựng' (Build number)."
  echo "   2. Tùy chọn nhà phát triển -> Bật 'Gỡ lỗi USB' (USB Debugging)."
  echo "   3. Cắm cáp USB hoặc chạy: $0 <IP_TABLET>:5555"
  exit 1
fi

# Xác nhận thiết bị mục tiêu đang ở trạng thái 'device'
DEV_STATE="$("$ADB_BIN" devices | awk -v s="$TARGET_SERIAL" 'NR>1 && $1==s {print $2; exit}')"
if [ "$DEV_STATE" != "device" ]; then
  echo "❌ Thiết bị '${TARGET_SERIAL}' hiện không sẵn sàng (trạng thái: ${DEV_STATE:-không tìm thấy})."
  exit 1
fi

MODEL="$("$ADB_BIN" -s "$TARGET_SERIAL" shell getprop ro.product.model 2>/dev/null | tr -d '\r' || true)"
ANDROID_VER="$("$ADB_BIN" -s "$TARGET_SERIAL" shell getprop ro.build.version.release 2>/dev/null | tr -d '\r' || true)"
echo "✅ Đã kết nối Máy Tính Bảng: ${TARGET_SERIAL} (${MODEL:-Android}, Android ${ANDROID_VER:-?})"

if [ "$REMOVE_DEVICE_OWNER" -eq 1 ]; then
  echo "🔓 Đang thử gỡ quyền Device Owner / Device Admin cho ${ADMIN_COMP}..."
  if "$ADB_BIN" -s "$TARGET_SERIAL" shell dpm remove-active-admin "$ADMIN_COMP"; then
    echo "✅ Đã gỡ quyền quản trị thành công qua ADB."
    exit 0
  else
    echo "⚠️ Android chặn gỡ trực tiếp qua ADB với bản phát hành (non-testOnly)."
    echo "👉 Mở TQD KidGuard trên máy tính bảng -> '🔐 Màn Bố Mẹ' -> nhập PIN -> '🛡️ Tắt bảo vệ chống gỡ'."
    exit 1
  fi
fi

echo "📦 Đang cài đặt TQD KidGuard Tablet (${APK_PATH})..."
if ! INSTALL_OUT="$("$ADB_BIN" -s "$TARGET_SERIAL" install -r "$APK_PATH" 2>&1)"; then
  echo "$INSTALL_OUT"
  if echo "$INSTALL_OUT" | grep -q "INSTALL_FAILED_UPDATE_INCOMPATIBLE"; then
    echo "⚠️ Bản cài cũ trên máy được ký bằng keystore khác."
    echo "👉 Hãy gỡ bản cũ 1 lần rồi chạy lại: $ADB_BIN -s $TARGET_SERIAL uninstall $PKG && $0 $TARGET_SERIAL"
  fi
  exit 1
fi
echo "$INSTALL_OUT"

echo "🔑 Đang cấp quyền giám sát, hiển thị nổi & tự động cập nhật OTA..."
"$ADB_BIN" -s "$TARGET_SERIAL" shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
"$ADB_BIN" -s "$TARGET_SERIAL" shell appops set "$PKG" GET_USAGE_STATS allow || true
"$ADB_BIN" -s "$TARGET_SERIAL" shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow || true
"$ADB_BIN" -s "$TARGET_SERIAL" shell appops set "$PKG" REQUEST_INSTALL_PACKAGES allow || true
"$ADB_BIN" -s "$TARGET_SERIAL" shell appops set "$PKG" RUN_IN_BACKGROUND allow >/dev/null 2>&1 || true
"$ADB_BIN" -s "$TARGET_SERIAL" shell appops set "$PKG" RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1 || true
"$ADB_BIN" -s "$TARGET_SERIAL" shell appops set "$PKG" START_FOREGROUND allow >/dev/null 2>&1 || true
"$ADB_BIN" -s "$TARGET_SERIAL" shell am set-standby-bucket "$PKG" active >/dev/null 2>&1 || true

echo "🏠 Đặt TQD KidGuard làm Màn hình chính mặc định (Default Home)..."
"$ADB_BIN" -s "$TARGET_SERIAL" shell cmd package set-home-activity "$MAIN_ACT" || true

echo "🛡️ Kích hoạt dịch vụ Chặn thoát tức thì (<50ms Accessibility)..."
CUR_ACC="$("$ADB_BIN" -s "$TARGET_SERIAL" shell settings get secure enabled_accessibility_services 2>/dev/null | tr -d '\r' || true)"
if [ -z "$CUR_ACC" ] || [ "$CUR_ACC" = "null" ]; then
  NEW_ACC="$ACC_SVC"
elif echo "$CUR_ACC" | grep -Fq "$PKG"; then
  NEW_ACC="$CUR_ACC"
else
  NEW_ACC="${CUR_ACC}:${ACC_SVC}"
fi
"$ADB_BIN" -s "$TARGET_SERIAL" shell settings put secure enabled_accessibility_services "$NEW_ACC" >/dev/null 2>&1 || true
"$ADB_BIN" -s "$TARGET_SERIAL" shell settings put secure accessibility_enabled 1 >/dev/null 2>&1 || true

echo "🔒 Kích hoạt bảo vệ chống gỡ (Device Admin)..."
"$ADB_BIN" -s "$TARGET_SERIAL" shell dpm set-active-admin "$ADMIN_COMP" >/dev/null 2>&1 || true

echo "🔋 Bỏ giới hạn tối ưu hóa pin để giữ kết nối ổn định..."
"$ADB_BIN" -s "$TARGET_SERIAL" shell dumpsys deviceidle whitelist "+${PKG}" >/dev/null 2>&1 || true

if [ "$ENABLE_DEVICE_OWNER" -eq 1 ]; then
  echo ""
  echo "========================================================================"
  echo "⚠️  ĐANG KÍCH HOẠT DEVICE OWNER (CẤP 3 — KHÓA CỨNG TUYỆT ĐỐI)"
  echo "========================================================================"
  echo "Lưu ý: Android yêu cầu máy tính bảng CHƯA đăng nhập tài khoản Google/Hãng"
  echo "và không có người dùng phụ/Work Profile khi cấp quyền Device Owner."
  echo "Sau khi kích hoạt xong, bạn có thể đăng nhập lại tài khoản bình thường."
  echo "========================================================================"
  ACCOUNTS="$("$ADB_BIN" -s "$TARGET_SERIAL" shell dumpsys account 2>/dev/null | grep -c 'Account {' || true)"
  if [ "${ACCOUNTS:-0}" -gt 0 ]; then
    echo "⚠️ Phát hiện hiện có ${ACCOUNTS} tài khoản trên máy tính bảng:"
    "$ADB_BIN" -s "$TARGET_SERIAL" shell dumpsys account 2>/dev/null | grep 'Account {' | head -n 10 || true
  fi
  if "$ADB_BIN" -s "$TARGET_SERIAL" shell dpm set-device-owner "$ADMIN_COMP"; then
    echo "✅ ĐÃ KÍCH HOẠT DEVICE OWNER (CẤP 3) THÀNH CÔNG!"
  else
    echo "❌ Không thể đặt Device Owner. Hãy vào Cài đặt -> Tài khoản để xóa hết tài khoản tạm thời rồi chạy lại:"
    echo "   $0 --device-owner ${TARGET_SERIAL}"
    exit 1
  fi
fi

echo "🚀 Đang mở TQD KidGuard Tablet ở Chế độ Trẻ em..."
"$ADB_BIN" -s "$TARGET_SERIAL" shell am start -n "${PKG}/${PKG}.MainActivity" --ez enter_kids_mode true >/dev/null 2>&1 || true

echo ""
echo "📊 Trạng thái cài đặt trên ${TARGET_SERIAL}:"
"$ADB_BIN" -s "$TARGET_SERIAL" shell dumpsys package "$PKG" 2>/dev/null | grep -E "versionCode=|versionName=" | head -n 4 || true
echo "  • UsageStats    : $("$ADB_BIN" -s "$TARGET_SERIAL" shell appops get "$PKG" GET_USAGE_STATS 2>/dev/null | tr '\n' ' ' || echo unknown)"
echo "  • Overlay       : $("$ADB_BIN" -s "$TARGET_SERIAL" shell appops get "$PKG" SYSTEM_ALERT_WINDOW 2>/dev/null | tr '\n' ' ' || echo unknown)"
echo "  • InstallPkg    : $("$ADB_BIN" -s "$TARGET_SERIAL" shell appops get "$PKG" REQUEST_INSTALL_PACKAGES 2>/dev/null | tr '\n' ' ' || echo unknown)"
echo "  • Accessibility : $("$ADB_BIN" -s "$TARGET_SERIAL" shell settings get secure enabled_accessibility_services 2>/dev/null | tr -d '\r' || echo unknown)"
echo "  • DevicePolicy  : $("$ADB_BIN" -s "$TARGET_SERIAL" shell dumpsys device_policy 2>/dev/null | grep -i -E "Device Owner|${PKG}" | head -n 4 | tr '\n' ' ' || echo none)"
echo ""
echo "🎉 HOÀN TẤT! Nhập mã 6 số trên màn hình máy tính bảng vào https://tv.tqd.me để quản lý từ xa."
