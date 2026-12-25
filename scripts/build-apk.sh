#!/usr/bin/env bash
# Build manuel (sans Gradle) : aapt2 + javac + d8 + zipalign + apksigner.
# Clé de signature propre à Circuit RGIE, créée au premier build dans
# signing/ (gitignoré, jamais publiée). La garder : les mises à jour
# GitHub doivent être signées avec la même clé.
set -euo pipefail
cd "$(dirname "$0")/.."; PROJECT="$PWD"
JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk-17.0.21.1+2}"
ANDROID_HOME="${ANDROID_HOME:-$HOME/workspace/tools/android-sdk}"
BT="$ANDROID_HOME/build-tools/35.0.0"
JAR="$ANDROID_HOME/platforms/android-35/android.jar"
VERSION_CODE="${VERSION_CODE:-1}"
VERSION_NAME="${VERSION_NAME:-1.0.0}"
export PATH="$JAVA_HOME/bin:$PATH"

bash scripts/run-tests.sh

mkdir -p signing
if [ ! -f signing/signing.properties ]; then
  PASS="$(head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n')"
  keytool -genkeypair -keystore signing/circuit-rgie.keystore -alias circuit-rgie \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$PASS" -keypass "$PASS" \
    -dname "CN=Circuit RGIE, O=DeVroe Elec, C=BE" >/dev/null
  printf 'storeFile=signing/circuit-rgie.keystore\nstorePassword=%s\nkeyAlias=circuit-rgie\nkeyPassword=%s\n' \
    "$PASS" "$PASS" > signing/signing.properties
  chmod 600 signing/signing.properties signing/circuit-rgie.keystore
  echo "Nouvelle clé de signature créée (signing/, à sauvegarder, jamais publier)."
fi

BUILD="$PROJECT/build/manual"
rm -rf "$BUILD"; mkdir -p "$BUILD/compiled" "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"
"$BT/aapt2" compile --dir app/src/main/res -o "$BUILD/compiled/app.zip"
"$BT/aapt2" link -o "$BUILD/unsigned.apk" \
  --manifest app/src/main/AndroidManifest.xml -I "$JAR" \
  -R "$BUILD/compiled/app.zip" --java "$BUILD/gen" --auto-add-overlay \
  --min-sdk-version 26 --target-sdk-version 35 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME"
find app/src/main/java "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
javac -encoding UTF-8 --release 11 -cp "$JAR" -d "$BUILD/classes" @"$BUILD/sources.txt"
jar --create --file "$BUILD/classes.jar" -C "$BUILD/classes" .
"$BT/d8" --release --min-api 26 --lib "$JAR" --output "$BUILD/dex" "$BUILD/classes.jar"
cp "$BUILD/unsigned.apk" "$BUILD/with-dex.apk"
(cd "$BUILD/dex" && zip -q "$BUILD/with-dex.apk" ./*.dex)
"$BT/zipalign" -f -p 4 "$BUILD/with-dex.apk" "$BUILD/aligned.apk"

STORE_FILE="$(grep '^storeFile=' signing/signing.properties | cut -d= -f2-)"
STORE_PASS="$(grep '^storePassword=' signing/signing.properties | cut -d= -f2-)"
KEY_ALIAS="$(grep '^keyAlias=' signing/signing.properties | cut -d= -f2-)"
KEY_PASS="$(grep '^keyPassword=' signing/signing.properties | cut -d= -f2-)"
"$BT/apksigner" sign --ks "$STORE_FILE" --ks-pass "pass:$STORE_PASS" \
  --ks-key-alias "$KEY_ALIAS" --key-pass "pass:$KEY_PASS" \
  --out "$BUILD/circuit-rgie.apk" "$BUILD/aligned.apk"
"$BT/apksigner" verify --verbose "$BUILD/circuit-rgie.apk"
"$BT/apksigner" verify --print-certs "$BUILD/circuit-rgie.apk" | head -3
"$BT/aapt2" dump badging "$BUILD/circuit-rgie.apk" | head -5
ls -lh "$BUILD/circuit-rgie.apk"
sha256sum "$BUILD/circuit-rgie.apk"
