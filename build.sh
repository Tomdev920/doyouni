#!/usr/bin/env bash
# Build + sign the native Kotlin Doyouni APK without Gradle.
# Needs: JDK 11+, Kotlin compiler 1.9 (KOTLINC), Android SDK (platforms/android-34, build-tools/34.0.0).
# Env: ANDROID_SDK, KOTLIN_HOME, KEYSTORE, KS_PASS_FILE (file with the keystore password), KEY_ALIAS (default doyouni), VERSION_CODE, VERSION_NAME
set -euo pipefail
cd "$(dirname "$0")"
SDK=${ANDROID_SDK:-$HOME/sdk/android}; KH=${KOTLIN_HOME:-$HOME/sdk/kotlinc}
BT=$SDK/build-tools/34.0.0; AJ=$SDK/platforms/android-34/android.jar
: "${KEYSTORE:?set KEYSTORE}"; : "${KS_PASS_FILE:?set KS_PASS_FILE}"; ALIAS=${KEY_ALIAS:-doyouni}
VERSION_CODE=${VERSION_CODE:-6}; VERSION_NAME=${VERSION_NAME:-2.3}
OUT=build; rm -rf $OUT; mkdir -p $OUT/{compiled,gen,rcls,classes,apk}
python3 tools/gen_icons.py >/dev/null
sed -e "s/package=\"app.doyouni\"/package=\"app.doyouni\" android:versionCode=\"$VERSION_CODE\" android:versionName=\"$VERSION_NAME\"/" \
    -e 's#<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />#<uses-sdk android:minSdkVersion="26" android:targetSdkVersion="34" />\n    &#' \
    app/src/main/AndroidManifest.xml > $OUT/AndroidManifest.xml
$BT/aapt2 compile --dir app/src/main/res -o $OUT/compiled/res.zip
$BT/aapt2 link -o $OUT/apk/base.apk -I $AJ --manifest $OUT/AndroidManifest.xml --java $OUT/gen $OUT/compiled/res.zip -A app/src/main/assets \
    --min-sdk-version 26 --target-sdk-version 34 --version-code $VERSION_CODE --version-name $VERSION_NAME
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -cp $AJ -d $OUT/rcls $(find $OUT/gen -name '*.java')
$KH/bin/kotlinc -jvm-target 1.8 -no-stdlib -no-reflect -cp "$AJ:$OUT/rcls:$KH/lib/kotlin-stdlib.jar" -d $OUT/classes $(find app/src/main/java -name '*.kt') 2>&1 | grep -v '^warning' || true
$BT/d8 --release --min-api 26 --lib $AJ --output $OUT/apk $(find $OUT/classes $OUT/rcls -name '*.class') $KH/lib/kotlin-stdlib.jar
( cd $OUT/apk && cp base.apk unsigned.apk && zip -q -j unsigned.apk classes.dex )
$BT/zipalign -f -p 4 $OUT/apk/unsigned.apk $OUT/apk/aligned.apk
$BT/apksigner sign --ks "$KEYSTORE" --ks-key-alias "$ALIAS" --ks-pass file:"$KS_PASS_FILE" --key-pass file:"$KS_PASS_FILE" --out $OUT/doyouni.apk $OUT/apk/aligned.apk
$BT/apksigner verify --print-certs $OUT/doyouni.apk | head -4
ls -la $OUT/doyouni.apk
