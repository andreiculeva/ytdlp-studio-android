#!/bin/sh
# Builds standin.apk with the Android command line tools.
set -e
cd "$(dirname "$0")"
T=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
J="$ANDROID_HOME/platforms/android-34/android.jar"
rm -rf out && mkdir -p out/classes
"$T/aapt2" link --manifest AndroidManifest.xml -I "$J" -o out/base.apk
javac -nowarn --release 11 -cp "$J" -d out/classes $(find src -name '*.java')
"$T/d8" --min-api 24 --lib "$J" --output out $(find out/classes -name '*.class')
cd out && zip -q base.apk classes.dex && cd ..
"$T/zipalign" -f 4 out/base.apk out/aligned.apk
[ -f out/k.jks ] || keytool -genkeypair -keystore out/k.jks -storepass testtest -keypass testtest -alias t -keyalg RSA -validity 1000 -dname CN=test
"$T/apksigner" sign --ks out/k.jks --ks-pass pass:testtest --out standin.apk out/aligned.apk
rm -rf out
