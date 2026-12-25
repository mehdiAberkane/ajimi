#!/usr/bin/env bash
# Démarre un émulateur sur une machine Linux x86 de la CI et y essaie un APK signé (AJI-147).
#   tools/smoke/ci.sh <apk signé> <dossier pour les captures>
# L'APK n'a que du code arm64 : l'image « google_apis » d'Android 14 le traduit. Outils et image viennent du SDK de Google.
set -euo pipefail
apk=$1 out=$2
here=$(cd "$(dirname "$0")" && pwd)
image="system-images;android-34;google_apis;x86_64"
sdk="$ANDROID_HOME/cmdline-tools/latest/bin"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH" ANDROID_SERIAL=emulator-5554
# avdmanager et l'émulateur ne cherchent pas les appareils au même endroit par défaut.
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$out" "$ANDROID_AVD_HOME"

# Sans accès à KVM, l'émulateur est trop lent pour servir.
sudo chmod 666 /dev/kvm
(yes || true) | "$sdk/sdkmanager" --install emulator platform-tools "$image" > /dev/null
echo no | "$sdk/avdmanager" create avd --force --name smoke --package "$image" --device pixel_6 > /dev/null

emulator -avd smoke -port 5554 -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect \
  -memory 4096 -cores 4 > "$out/emulator.txt" 2>&1 &
trap 'adb emu kill > /dev/null 2>&1 || true' EXIT

timeout 300 bash -c 'until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = 1 ]; do sleep 2; done' \
  || { echo "::error::L'émulateur n'a pas démarré"; tail -20 "$out/emulator.txt"; exit 1; }
adb shell getprop ro.product.cpu.abilist
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$scale" 0
done
python3 "$here/smoke.py" "$apk" "$out"
