#!/usr/bin/env bash
# TQD KidGuard Phone — Install, grant permissions, enable Accessibility & print protection status via ADB
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
APK_PATH="${ROOT_DIR}/releases/tqd-kids-phone.apk"
PKG="com.tqd.kidsphone"
ACC_SVC="${PKG}/${PKG}.KioskAccessibilityService"
ADMIN_COMP="${PKG}/.KidDeviceAdminReceiver"

if [ ! -f "$APK_PATH" ]; then
  echo "❌ Không tìm thấy file APK tại: $APK_PATH"
  exit 1
fi

SERIAL="${1:-}"
if [ -z "$SERIAL" ]; then
  SERIAL="$(adb devices | awk 'NR>1 && $2=="device" {print $1; exit}')"
fi

if [ -z "$SERIAL" ]; then
  echo "⚠️ Chưa thấy điện thoại kết nối qua ADB."
  echo "👉 Kiểm tra cáp USB + bật Gỡ lỗi USB, hoặc mở https://tv.tqd.me/phone.apk trực tiếp trên điện thoại."
  exit 1
fi

echo "✅ Thiết bị ADB: $SERIAL"
echo "📦 Đang cài đặt TQD KidGuard Phone..."
adb -s "$SERIAL" install -r "$APK_PATH"

echo "🔐 Đang cấp quyền Thống kê sử dụng (GET_USAGE_STATS), Hiển thị nổi, Cuộc gọi, Camera & Tự động cập nhật..."
adb -s "$SERIAL" shell appops set "$PKG" GET_USAGE_STATS allow || true
adb -s "$SERIAL" shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow || true
adb -s "$SERIAL" shell appops set "$PKG" REQUEST_INSTALL_PACKAGES allow || true
adb -s "$SERIAL" shell pm grant "$PKG" android.permission.CALL_PHONE || true
adb -s "$SERIAL" shell pm grant "$PKG" android.permission.CAMERA || true
adb -s "$SERIAL" shell cmd notification allow_listener "${PKG}/${PKG}.CallNotificationListenerService" || true

echo "🏠 Đặt TQD KidGuard làm Màn hình chính mặc định..."
adb -s "$SERIAL" shell cmd package set-home-activity "${PKG}/.MainActivity" || true

echo "🛡️ Kích hoạt Chặn thoát tức thì (KioskAccessibilityService)..."
CUR_ACC="$(adb -s "$SERIAL" shell settings get secure enabled_accessibility_services 2>/dev/null | tr -d '\r' || true)"
if [ -z "$CUR_ACC" ] || [ "$CUR_ACC" = "null" ]; then
  NEW_ACC="$ACC_SVC"
elif echo "$CUR_ACC" | grep -q "${PKG}"; then
  NEW_ACC="$CUR_ACC"
else
  NEW_ACC="${CUR_ACC}:${ACC_SVC}"
fi
adb -s "$SERIAL" shell settings put secure enabled_accessibility_services "$NEW_ACC" || true
adb -s "$SERIAL" shell settings put secure accessibility_enabled 1 || true

echo "🔒 Thử kích hoạt Chống gỡ ứng dụng (Device Admin)..."
adb -s "$SERIAL" shell dpm set-active-admin "$ADMIN_COMP" >/dev/null 2>&1 || true

echo "🚀 Đang mở ứng dụng TQD KidGuard..."
adb -s "$SERIAL" shell am start -n "${PKG}/.MainActivity" --ez enter_kids_mode true

echo ""
echo "📊 Trạng thái TQD KidGuard trên ${SERIAL}:"
adb -s "$SERIAL" shell dumpsys package "$PKG" 2>/dev/null | grep -E "versionCode=|versionName=" | head -n 4 || true
echo "  • UsageStats : $(adb -s "$SERIAL" shell appops get "$PKG" GET_USAGE_STATS 2>/dev/null | tr '\n' ' ' || echo unknown)"
echo "  • Overlay    : $(adb -s "$SERIAL" shell appops get "$PKG" SYSTEM_ALERT_WINDOW 2>/dev/null | tr '\n' ' ' || echo unknown)"
echo "  • InstallPkg : $(adb -s "$SERIAL" shell appops get "$PKG" REQUEST_INSTALL_PACKAGES 2>/dev/null | tr '\n' ' ' || echo unknown)"
echo "  • Accessibility : $(adb -s "$SERIAL" shell settings get secure enabled_accessibility_services 2>/dev/null | tr -d '\r' || echo unknown)"
echo "  • NotifListener : $(adb -s "$SERIAL" shell settings get secure enabled_notification_listeners 2>/dev/null | tr -d '\r' || echo unknown)"
if adb -s "$SERIAL" shell dumpsys device_policy 2>/dev/null | grep -q "Device Owner"; then
  adb -s "$SERIAL" shell dumpsys device_policy 2>/dev/null | grep -A 2 -E "Device Owner|Admin" | head -n 6 || true
else
  adb -s "$SERIAL" shell dumpsys device_policy 2>/dev/null | grep -i "${PKG}" | head -n 4 || echo "  • Device Admin/Owner: kiểm tra trong mục ⚙️ Bảo trì trên app"
fi
echo ""
echo "✅ Hoàn tất! Nhập mã 6 số hiển thị trên màn hình vào https://tv.tqd.me để kết nối."
echo "💡 Muốn bật khóa cứng tuyệt đối (Cấp 3 Device Owner): chạy ./scripts/enable-device-owner.sh ${SERIAL}"
