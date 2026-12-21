#!/usr/bin/env bash
# Build + sign the native Kotlin Doyouni APK without Gradle.
# Needs: JDK 11+, Kotlin compiler 1.9 (KOTLINC), Android SDK (platforms/android-35, build-tools/34.0.0).
# Env: ANDROID_SDK, KOTLIN_HOME, KEYSTORE, KS_PASS_FILE (file with the keystore password), KEY_ALIAS (default doyouni), VERSION_CODE, VERSION_NAME
set -euo pipefail
cd "$(dirname "$0")"
SDK=${ANDROID_SDK:-$HOME/sdk/android}; KH=${KOTLIN_HOME:-$HOME/sdk/kotlinc}
BT=$SDK/build-tools/34.0.0; AJ=$SDK/android-35/android.jar
: "${KEYSTORE:?set KEYSTORE}"; : "${KS_PASS_FILE:?set KS_PASS_FILE}"; ALIAS=${KEY_ALIAS:-doyouni}
VERSION_CODE=${VERSION_CODE:-6}; VERSION_NAME=${VERSION_NAME:-2.3}
OUT=build; rm -rf $OUT; mkdir -p $OUT/{compiled,gen,rcls,classes,apk}
python3 tools/gen_icons.py >/dev/null
python3 - "$VERSION_CODE" "$VERSION_NAME" <<'PYEOF'
import sys, re
code, name = sys.argv[1], sys.argv[2]
s = open('app/src/main/AndroidManifest.xml', encoding='utf-8').read()
s = s.replace('<manifest xmlns:android="http://schemas.android.com/apk/res/android">',
    '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="app.doyouni" android:versionCode="%s" android:versionName="%s">' % (code, name), 1)
if '<uses-sdk' not in s:
    s = s.replace('<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />',
        '<uses-sdk android:minSdkVersion="26" android:targetSdkVersion="34" />\n    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />', 1)
open('build/AndroidManifest.xml','w',encoding='utf-8').write(s)
PYEOF
$BT/aapt2 compile --dir app/src/main/res -o $OUT/compiled/res.zip
$BT/aapt2 link -o $OUT/apk/base.apk -I $AJ --manifest $OUT/AndroidManifest.xml --java $OUT/gen $OUT/compiled/res.zip -A app/src/main/assets \
    --min-sdk-version 26 --target-sdk-version 34 --version-code $VERSION_CODE --version-name $VERSION_NAME
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -cp $AJ -d $OUT/rcls $(find $OUT/gen -name '*.java')
# the compiler needs real heap: this codebase OOMs at the default and exits 0 through a pipe,
# which is how an APK with no app classes got built. No pipe, no || true, and check the output.
$KH/bin/kotlinc -J-Xmx1300m -jvm-target 1.8 -no-stdlib -no-reflect -cp "$AJ:$OUT/rcls:$KH/lib/kotlin-stdlib.jar" -d $OUT/classes $(find app/src/main/java -name '*.kt') 2> $OUT/kotlinc.log || { echo "KOTLINC FAILED"; tail -30 $OUT/kotlinc.log; exit 1; }
CLASSES=$(find $OUT/classes -name '*.class' | wc -l)
if [ "$CLASSES" -lt 50 ]; then echo "KOTLINC PRODUCED $CLASSES CLASSES - refusing to package"; tail -30 $OUT/kotlinc.log; exit 1; fi
echo "kotlinc ok: $CLASSES classes"
$BT/d8 --release --min-api 26 --lib $AJ --output $OUT/apk $(find $OUT/classes $OUT/rcls -name '*.class') $KH/lib/kotlin-stdlib.jar
( cd $OUT/apk && cp base.apk unsigned.apk && zip -q -j unsigned.apk classes.dex )
# gate: the app's own classes must be in the dex or nothing else matters
unzip -p $OUT/apk/unsigned.apk classes.dex > $OUT/dexcheck.bin
for NEED in MainActivity ChatScreen Sync Commit Reminders AlarmReceiver BootReceiver ActionReceiver; do
  if ! grep -qa "$NEED" $OUT/dexcheck.bin; then echo "DEX CHECK FAILED: $NEED missing"; exit 1; fi
done
echo "dex check ok: $(grep -ao 'Lapp/doyouni/' $OUT/dexcheck.bin | wc -l) app.doyouni symbols"
$BT/zipalign -f -p 4 $OUT/apk/unsigned.apk $OUT/apk/aligned.apk
$BT/apksigner sign --ks "$KEYSTORE" --ks-key-alias "$ALIAS" --ks-pass file:"$KS_PASS_FILE" --key-pass file:"$KS_PASS_FILE" --out $OUT/doyouni.apk $OUT/apk/aligned.apk
$BT/apksigner verify --print-certs $OUT/doyouni.apk | head -4
ls -la $OUT/doyouni.apk
