#!/usr/bin/env bash
# Starts an emulator with the SDK's own tools, runs the phone tests, and prints the log and small pictures as text
# (lines "SHOT name base64"), so they can be read from the build log.
set -uo pipefail
sdk="$ANDROID_HOME"
bin="$sdk/cmdline-tools/latest/bin"
image="system-images;android-34;google_apis;x86_64"
yes | "$bin/sdkmanager" --licenses >/dev/null 2>&1
"$bin/sdkmanager" --install "$image" "emulator" "platform-tools" >/dev/null
echo no | "$bin/avdmanager" create avd -n jarvis -k "$image" -d pixel_6 --force >/dev/null
"$sdk/emulator/emulator" -avd jarvis -no-window -no-boot-anim -no-snapshot -gpu swiftshader_indirect -no-metrics -memory 4096 >/tmp/emulator.log 2>&1 &
adb="$sdk/platform-tools/adb"
"$adb" wait-for-device
for _ in $(seq 120); do [ "$("$adb" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
"$adb" shell settings put global window_animation_scale 0
"$adb" install -r -g app/build/outputs/apk/debug/app-debug.apk
"$adb" install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
"$adb" logcat -c
"$adb" shell am instrument -w com.phoneuse.test/androidx.test.runner.AndroidJUnitRunner | tee /tmp/run.txt
echo "---- log"
"$adb" logcat -d | grep -E "JarvisTest|JarvisVoice|Jarvis |sherpa|ReadAloud|AndroidRuntime|FATAL|dlopen|UnsatisfiedLink|Displayed" | tail -120
mkdir -p /tmp/shots
"$adb" pull /sdcard/Android/data/com.phoneuse/files/shots /tmp/ >/dev/null 2>&1
python3 - <<'P'
import base64, glob, os
for f in sorted(glob.glob("/tmp/shots/*.jpg")):
    b = base64.b64encode(open(f, "rb").read()).decode()
    for i in range(0, len(b), 3000): print("SHOT", os.path.basename(f), b[i:i + 3000])
P
grep -q "^OK (" /tmp/run.txt
