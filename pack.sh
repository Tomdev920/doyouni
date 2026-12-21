#!/usr/bin/env bash
# second half of build.sh: package, gate, align, sign (reuses build/classes + build/rcls from the compile stage)
set -euo pipefail
cd "$(dirname "$0")"
SDK=${ANDROID_SDK:?set ANDROID_SDK}; KH=${KOTLIN_HOME:?set KOTLIN_HOME}
BT=$SDK/build-tools/34.0.0; AJ=$SDK/android-35/android.jar
: "${KEYSTORE:?}"; : "${KS_PASS_FILE:?}"; ALIAS=${KEY_ALIAS:-doyouni}
OUT=build
CLASSES=$(find $OUT/classes -name '*.class' | wc -l)
[ "$CLASSES" -ge 50 ] || { echo "NO CLASSES ($CLASSES) - refusing"; exit 1; }
echo "classes: $CLASSES"
$BT/d8 --release --min-api 26 --lib $AJ --output $OUT/apk $(find $OUT/classes $OUT/rcls -name '*.class') $KH/lib/kotlin-stdlib.jar
( cd $OUT/apk && cp base.apk unsigned.apk && zip -q -j unsigned.apk classes.dex )
unzip -p $OUT/apk/unsigned.apk classes.dex > $OUT/dexcheck.bin
for NEED in MainActivity ChatScreen Sync Commit Reminders AlarmReceiver BootReceiver ActionReceiver; do
  grep -qa "$NEED" $OUT/dexcheck.bin || { echo "DEX CHECK FAILED: $NEED"; exit 1; }
done
echo "dex check ok: $(grep -ao 'Lapp/doyouni/' $OUT/dexcheck.bin | wc -l) app.doyouni symbols"
$BT/zipalign -f -p 4 $OUT/apk/unsigned.apk $OUT/apk/aligned.apk
$BT/apksigner sign --ks "$KEYSTORE" --ks-key-alias "$ALIAS" --ks-pass file:"$KS_PASS_FILE" --key-pass file:"$KS_PASS_FILE" --out $OUT/doyouni.apk $OUT/apk/aligned.apk
$BT/apksigner verify --print-certs $OUT/doyouni.apk | head -4
ls -l $OUT/doyouni.apk
