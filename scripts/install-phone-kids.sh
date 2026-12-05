#!/usr/bin/env bash
# TQD KidGuard Phone — Install & grant Usage/Overlay permissions via ADB
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
APK_PATH="${ROOT_DIR}/releases/tqd-kids-phone.apk"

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

echo "🔐 Đang cấp quyền Thống kê sử dụng (GET_USAGE_STATS), Hiển thị nổi & Tự động cập nhật..."
adb -s "$SERIAL" shell appops set com.tqd.kidsphone GET_USAGE_STATS allow || true
adb -s "$SERIAL" shell appops set com.tqd.kidsphone SYSTEM_ALERT_WINDOW allow || true
adb -s "$SERIAL" shell appops set com.tqd.kidsphone REQUEST_INSTALL_PACKAGES allow || true

echo "🏠 Đặt TQD KidGuard làm Màn hình chính mặc định..."
adb -s "$SERIAL" shell cmd package set-home-activity com.tqd.kidsphone/.MainActivity || true

echo "🚀 Đang mở ứng dụng TQD KidGuard..."
adb -s "$SERIAL" shell am start -n com.tqd.kidsphone/.MainActivity --ez enter_kids_mode true
echo "✅ Hoàn tất! Nhập mã 6 số hiển thị trên màn hình vào https://tv.tqd.me để kết nối."
