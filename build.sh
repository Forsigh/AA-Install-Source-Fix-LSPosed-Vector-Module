#!/usr/bin/env bash
# Builds the AA Install Source Fix Xposed module APK without Gradle:
# javac -> jar -> d8 -> aapt2 -> zip (+ META-INF/xposed) -> zipalign -> apksigner.
#
# Needs: JDK 17+ (JAVA_HOME), Android SDK with build-tools and one platform (ANDROID_HOME),
# python3, libs/libxposed-api.jar (libxposed API), and AAHOOK_KS_PASS set to your keystore password.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
MODULE="$ROOT/module"
OUT="$ROOT/build"
KEYS="$ROOT/keys"
LIBS="$ROOT/libs"
KS="$KEYS/aahook.keystore"
KSPASS="${AAHOOK_KS_PASS:?set AAHOOK_KS_PASS to your keystore password}"

native_path() {
  if command -v cygpath >/dev/null 2>&1; then cygpath -m "$1"; else printf '%s\n' "$1"; fi
}
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) CPSEP=";" ;;
  *)                    CPSEP=":" ;;
esac
pick() {
  for candidate in "$1" "$1.exe" "$1.bat"; do
    if [ -x "$candidate" ] || [ -f "$candidate" ]; then printf '%s\n' "$candidate"; return 0; fi
  done
  printf '%s\n' "$1"
}

if [ -n "${JAVA_HOME:-}" ] && { [ -x "$JAVA_HOME/bin/javac" ] || [ -f "$JAVA_HOME/bin/javac.exe" ]; }; then
  JBIN="$JAVA_HOME/bin"
elif command -v javac >/dev/null 2>&1; then
  JBIN="$(dirname "$(command -v javac)")"
else
  echo "No JDK found. Set JAVA_HOME to a JDK 17 or newer." >&2
  exit 1
fi
JAVAC="$(pick "$JBIN/javac")"
JAR="$(pick "$JBIN/jar")"
KEYTOOL="$(pick "$JBIN/keytool")"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "No Android SDK found. Set ANDROID_HOME." >&2
  exit 1
fi
BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)"
AJAR="$(ls -d "$SDK"/platforms/android-36*/android.jar 2>/dev/null | sort -V | tail -1 || true)"
[ -n "$BT" ] || { echo "no build-tools" >&2; exit 1; }
[ -n "$AJAR" ] || { echo "no platform" >&2; exit 1; }
D8="$(pick "$BT/d8")"
AAPT2="$(pick "$BT/aapt2")"
ZIPALIGN="$(pick "$BT/zipalign")"
APKSIGNER="$(pick "$BT/apksigner")"

if command -v python3 >/dev/null 2>&1; then PY=python3; else PY=python; fi

[ -f "$LIBS/libxposed-api.jar" ] || { echo "libs/libxposed-api.jar missing" >&2; exit 1; }

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$KEYS"

echo "== 1/7 javac"
: > "$OUT/sources.txt"
while IFS= read -r f; do native_path "$f" >> "$OUT/sources.txt"; done < <(find "$MODULE/src" -name '*.java')
CP="$(native_path "$AJAR")${CPSEP}$(native_path "$LIBS/libxposed-api.jar")"
"$JAVAC" -source 8 -target 8 -nowarn -cp "$CP" -d "$(native_path "$OUT/classes")" \
  "@$(native_path "$OUT/sources.txt")" > "$OUT/javac.log" 2>&1 \
  || { cat "$OUT/javac.log"; echo "javac failed" >&2; exit 1; }
echo "   classes: $(find "$OUT/classes" -name '*.class' | wc -l | tr -d ' ')"

echo "== 2/7 jar"
"$JAR" --create --file "$(native_path "$OUT/classes.jar")" -C "$(native_path "$OUT/classes")" .

echo "== 3/7 d8"
"$D8" --lib "$(native_path "$AJAR")" --min-api 33 --output "$(native_path "$OUT/dex")" \
  "$(native_path "$OUT/classes.jar")" >/dev/null
test -f "$OUT/dex/classes.dex" || { echo "d8 produced no dex" >&2; exit 1; }

echo "== 4/7 aapt2 compile"
"$AAPT2" compile --dir "$(native_path "$MODULE/res")" -o "$(native_path "$OUT/res.zip")" >/dev/null

echo "== 5/7 aapt2 link"
"$AAPT2" link -o "$(native_path "$OUT/base.apk")" -I "$(native_path "$AJAR")" \
  --manifest "$(native_path "$MODULE/AndroidManifest.xml")" \
  "$(native_path "$OUT/res.zip")" >/dev/null

echo "== 6/7 add dex + xposed metadata"
"$PY" - "$(native_path "$OUT/base.apk")" "$(native_path "$OUT/dex/classes.dex")" "$(native_path "$MODULE")" <<'PY'
import os, shutil, sys, zipfile
apk, dex, module = sys.argv[1], sys.argv[2], sys.argv[3]
tmp = apk + ".tmp"
with zipfile.ZipFile(apk) as zin, zipfile.ZipFile(tmp, "w", zipfile.ZIP_DEFLATED) as zout:
    for item in zin.infolist():
        zout.writestr(item, zin.read(item.filename))
    zout.write(dex, "classes.dex")
    for rel in ("META-INF/xposed/module.prop", "META-INF/xposed/java_init.list", "META-INF/xposed/scope.list"):
        zout.write(os.path.join(module, rel), rel)
shutil.move(tmp, apk)
print("   entries:", len(zipfile.ZipFile(apk).namelist()))
PY

echo "== 7/7 zipalign + sign"
"$ZIPALIGN" -f 4 "$(native_path "$OUT/base.apk")" "$(native_path "$OUT/aligned.apk")"
if [ ! -f "$KS" ]; then
  "$KEYTOOL" -genkeypair -v -keystore "$(native_path "$KS")" -storepass "$KSPASS" -keypass "$KSPASS" \
    -alias aahook -keyalg RSA -keysize 2048 -validity 9125 \
    -dname "CN=AA Install Source Fix, O=Forsigh, C=IE" >/dev/null 2>&1
  echo "   keystore created in keys/ - keep it, updates must use the same key"
fi
VERSION="$(grep -o 'versionName="[^"]*"' "$MODULE/AndroidManifest.xml" | head -1 | cut -d'"' -f2)"
APKOUT="$ROOT/aa-hook-v${VERSION}.apk"
"$APKSIGNER" sign --ks "$(native_path "$KS")" --ks-pass "pass:$KSPASS" --key-pass "pass:$KSPASS" \
  --out "$(native_path "$APKOUT")" "$(native_path "$OUT/aligned.apk")"
echo "== done: $APKOUT"
