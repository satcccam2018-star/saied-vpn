#!/bin/bash
# Dựng CarHome.apk bằng Gradle (có MapLibre), rồi ký khoá platform của AOSP như build.sh cũ.
#   ./build-gradle.sh          → có cả x86 (thử máy ảo)
#   CAR=1 ./build-gradle.sh    → chỉ armeabi-v7a (bản cài lên xe, nhẹ hơn)
#   LITE=1 CAR=1 ./build-gradle.sh → BẢN CHIA SẺ (không Bản đồ, không MinAI) → CarHome-chia-se.apk
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export PATH="$JAVA_HOME/bin:$PATH"
G="${GRADLE:-gradle}"   # Gradle 9.x (đặt GRADLE nếu không có trong PATH)
EXTRA=""; [ "${CAR:-0}" = 1 ] && EXTRA="-PcarOnly"
FL=full; OUT=CarHome.apk
[ "${LITE:-0}" = 1 ] && { FL=lite; OUT=CarHome-chia-se.apk; }
FLC="$(echo ${FL:0:1} | tr a-z A-Z)${FL:1}"
U=build-gradle/outputs/apk/$FL/release/car-home-$FL-release-unsigned.apk
mkdir -p build-gradle; rm -f "$U"
set +e
"$G" -q assemble${FLC}Release $EXTRA --console=plain > build-gradle/log.txt 2>&1
rc=$?
set -e
grep -E "error:|FAILURE|BUILD FAILED" build-gradle/log.txt | head -20 || true
[ $rc = 0 ] && test -f "$U" || { echo "BUILD LỖI (xem build-gradle/log.txt)"; exit 1; }
BT="$HOME/Library/Android/sdk/build-tools/36.0.0"
"$BT/zipalign" -f -p 4 "$U" build-gradle/aligned.apk
PK="${PLATFORM_KEY_DIR:-../car-ui-tools/aosp-platform-key}"   # khoá platform của bản dựng xe (không có trong kho mã)
"$BT/apksigner" sign --key "$PK/platform.pk8" --cert "$PK/platform.x509.pem" --out "$OUT" build-gradle/aligned.apk
rm -f "$OUT.idsig"
ls -l "$OUT" | awk -v n="$OUT" '{printf "%s: %d KB (Gradle, khoá platform)\n", n, $5/1024}'
