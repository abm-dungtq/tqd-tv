#!/usr/bin/env bash
# TQD KidGuard Phone — Enable or remove Device Owner (Tier 3 Absolute Kiosk Lock) via ADB
set -euo pipefail

PKG="com.tqd.kidsphone"
ADMIN_COMPONENT="${PKG}/.KidDeviceAdminReceiver"
ACTION="enable"
SERIAL=""

for arg in "$@"; do
  case "$arg" in
    --remove|-r)
      ACTION="remove"
      ;;
    --help|-h)
      echo "Cách dùng: $0 [--remove] [ADB_SERIAL]"
      echo "  Mặc định : Kích hoạt Device Owner (Cấp 3 — Khóa cứng tuyệt đối) cho ${PKG}"
      echo "  --remove : Gỡ quyền Device Admin / Device Owner"
      exit 0
      ;;
    *)
      if [ -z "$SERIAL" ]; then
        SERIAL="$arg"
      fi
      ;;
  esac
done

if [ -z "$SERIAL" ]; then
  SERIAL="$(adb devices | awk 'NR>1 && $2=="device" {print $1; exit}')"
fi

if [ -z "$SERIAL" ]; then
  echo "⚠️ Chưa thấy điện thoại kết nối qua ADB."
  echo "👉 Bật Gỡ lỗi USB (USB Debugging) và cắm cáp USB rồi chạy lại."
  exit 1
fi

echo "✅ Thiết bị ADB: $SERIAL"

if [ "$ACTION" = "remove" ]; then
  echo "🔓 Đang thử gỡ quyền Device Owner / Device Admin cho ${ADMIN_COMPONENT}..."
  if adb -s "$SERIAL" shell dpm remove-active-admin "$ADMIN_COMPONENT"; then
    echo "✅ Đã gỡ thành công qua ADB."
  else
    echo "⚠️ Android chặn gỡ trực tiếp qua ADB với bản phát hành (non-testOnly)."
    echo "👉 Hãy mở TQD KidGuard trên điện thoại -> bấm '⚙️ Bảo trì' -> nhập PIN Bố Mẹ -> chọn '🔓 Tắt Chống gỡ (Bảo trì)' để app tự gọi clearDeviceOwnerApp() an toàn."
    exit 1
  fi
  exit 0
fi

if ! adb -s "$SERIAL" shell pm path "$PKG" >/dev/null 2>&1; then
  echo "❌ Máy chưa cài ${PKG}. Hãy chạy ./scripts/install-phone-kids.sh ${SERIAL} trước."
  exit 1
fi

echo ""
echo "========================================================================"
echo "⚠️  CẢNH BÁO QUAN TRỌNG TRƯỚC KHI BẬT DEVICE OWNER (CẤP 3)"
echo "========================================================================"
echo "Android CHỈ cho phép đặt Device Owner khi trên máy KHÔNG còn tài khoản nào"
echo "(Google, Huawei ID, Xiaomi Account, Samsung Account, Work Profile, User phụ)."
echo "Bạn có thể đăng nhập lại tài khoản Google/hãng SAU KHI đặt Device Owner xong."
echo "========================================================================"
echo ""

ACCOUNTS="$(adb -s "$SERIAL" shell dumpsys account 2>/dev/null | grep -c 'Account {' || true)"
if [ "${ACCOUNTS:-0}" -gt 0 ]; then
  echo "⚠️ Phát hiện hiện có ${ACCOUNTS} tài khoản đang đăng nhập trên máy:"
  adb -s "$SERIAL" shell dumpsys account 2>/dev/null | grep 'Account {' | head -n 10 || true
  echo ""
  echo "👉 Vui lòng vào Cài đặt -> Tài khoản (Accounts) để đăng xuất tạm các tài khoản trên rồi chạy lại lệnh này."
  echo "   (Đang thử chạy lệnh dpm set-device-owner...)"
fi

if adb -s "$SERIAL" shell dpm set-device-owner "$ADMIN_COMPONENT"; then
  echo "✅ ĐÃ KÍCH HOẠT DEVICE OWNER (CẤP 3) THÀNH CÔNG!"
  adb -s "$SERIAL" shell cmd package set-home-activity "${PKG}/.MainActivity" || true
  adb -s "$SERIAL" shell appops set "$PKG" GET_USAGE_STATS allow || true
  adb -s "$SERIAL" shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow || true
  adb -s "$SERIAL" shell appops set "$PKG" REQUEST_INSTALL_PACKAGES allow || true
  adb -s "$SERIAL" shell am start -n "${PKG}/.MainActivity" --ez enter_kids_mode true || true
  echo "🔒 Lock Task Mode & các hạn chế bảo vệ (chống Safe Boot, chống gỡ app, khóa giờ) sẽ tự kích hoạt khi thiết bị ở Chế độ Trẻ em."
  echo "💡 Giờ bạn có thể thêm lại tài khoản Google cho bé (nếu cần)."
else
  echo ""
  echo "❌ Không thể đặt Device Owner (xem lỗi phía trên)."
  echo "   Nguyên nhân phổ biến:"
  echo "   1) Vẫn còn tài khoản Google/Huawei/Xiaomi/Samsung hoặc nhiều người dùng (Guest/Work Profile) trên máy."
  echo "   2) Một số ROM Xiaomi yêu cầu bật thêm 'USB Debugging (Security settings)'."
  echo "   👉 Sau khi đăng xuất hết tài khoản trong Cài đặt -> Tài khoản, chạy lại: $0 $SERIAL"
  exit 1
fi
