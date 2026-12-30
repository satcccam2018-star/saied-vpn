#!/bin/bash
# Dựng CarHome.apk bằng công cụ có sẵn trong Android SDK, không cần Gradle và không tải thư viện nào.
set -euo pipefail
cd "$(dirname "$0")"

SDK="$HOME/Library/Android/sdk"
BT="$SDK/build-tools/36.0.0"
JAR="$SDK/platforms/android-37.0/android.jar"
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export PATH="$JAVA_HOME/bin:$PATH"

rm -rf build && mkdir -p build/res build/gen build/classes build/dex

"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$JAR" --min-sdk-version 26 --target-sdk-version 27 --manifest AndroidManifest.xml --java build/gen build/res.zip

javac -nowarn -source 11 -target 11 -classpath "$JAR" -d build/classes \
  $(find src build/gen -name '*.java') 2>&1 | grep -v "^warning: \[options\]" | grep -v "^[0-9]* warning" || true
test -f build/classes/vn/carhome/launcher/MainActivity.class

"$BT/d8" --release --min-api 26 --lib "$JAR" --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -q -j ../base.apk classes.dex)
"$BT/zipalign" -f 4 build/base.apk build/aligned.apk

# Ký bằng khoá "platform" công khai của AOSP, trùng khoá hệ thống của xe (bản dựng test-keys), để được cấp
# quyền MEDIA_CONTENT_CONTROL (đọc bài đang phát). App vẫn cài ở /data/app, chạy tiến trình và mã người dùng
# riêng (không dùng sharedUserId). Chạy "SIGN=own ./build.sh" để ký bằng khoá riêng như trước.
# Khoá platform của bản dựng xe (test-keys AOSP): đặt PLATFORM_KEY_DIR trỏ tới thư mục chứa platform.pk8 + platform.x509.pem
PK="${PLATFORM_KEY_DIR:-../car-ui-tools/aosp-platform-key}"
if [ "${SIGN:-platform}" = platform ] && [ -f "$PK/platform.pk8" ]; then
  "$BT/apksigner" sign --key "$PK/platform.pk8" --cert "$PK/platform.x509.pem" --out CarHome.apk build/aligned.apk
  rm -f CarHome.apk.idsig
  ls -l CarHome.apk | awk '{printf "CarHome.apk: %d KB (khoá platform)\n", $5/1024}'
  exit 0
fi

# Khoá ký riêng (không có trong kho mã): CARHOME_KEYSTORE, CARHOME_KEYSTORE_PASS, CARHOME_KEY_ALIAS.
# Không có khoá platform thì app chạy với quyền của app thường (thiếu nhiều tính năng).
KS="${CARHOME_KEYSTORE:-}"
if [ -z "$KS" ] || [ ! -f "$KS" ]; then
  echo "Chưa có khoá ký: đặt PLATFORM_KEY_DIR (khuyên dùng) hoặc CARHOME_KEYSTORE + CARHOME_KEYSTORE_PASS"; exit 1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass env:CARHOME_KEYSTORE_PASS --ks-key-alias "${CARHOME_KEY_ALIAS:-carhome}" --out CarHome.apk build/aligned.apk
rm -f CarHome.apk.idsig
ls -l CarHome.apk | awk '{printf "CarHome.apk: %d KB\n", $5/1024}'
