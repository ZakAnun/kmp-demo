#!/bin/sh
# 打出可旁加载的 release APK。权重从 models/ 打进 assets。
# DEEPSEEK_API_KEY 为空时安装包没有在线推理。
set -eu
root=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
. "$root/scripts/release-env.sh"
check_deepseek_key
version=$(release_version)

"$root/scripts/fetch-on-device-models.sh"

store="$root/dist/release.keystore"
mkdir -p "$root/dist"
rm -f "$store"
if [ -n "${ANDROID_KEYSTORE_BASE64:-}" ]; then
  tmp="$store.b64"
  printf '%s' "$ANDROID_KEYSTORE_BASE64" > "$tmp"
  if base64 -d < "$tmp" > "$store" 2>/dev/null; then
    :
  elif base64 -D < "$tmp" > "$store"; then
    :
  else
    rm -f "$tmp"
    echo "could not decode ANDROID_KEYSTORE_BASE64" >&2
    exit 1
  fi
  rm -f "$tmp"
  : "${ANDROID_KEYSTORE_PASSWORD:?ANDROID_KEYSTORE_PASSWORD is required with a keystore}"
  : "${ANDROID_KEY_ALIAS:?ANDROID_KEY_ALIAS is required with a keystore}"
  if [ -z "${ANDROID_KEY_PASSWORD:-}" ]; then
    ANDROID_KEY_PASSWORD=$ANDROID_KEYSTORE_PASSWORD
  fi
else
  ANDROID_KEY_ALIAS=kmpdemo
  ANDROID_KEYSTORE_PASSWORD=kmpdemo
  ANDROID_KEY_PASSWORD=kmpdemo
  keytool -genkeypair -keystore "$store" -storetype PKCS12 \
    -storepass "$ANDROID_KEYSTORE_PASSWORD" -keypass "$ANDROID_KEY_PASSWORD" \
    -alias "$ANDROID_KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=kmp-demo, O=kmp-demo, C=US"
fi

export ANDROID_KEYSTORE_FILE="$store"
export ANDROID_KEY_ALIAS ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_PASSWORD
export DEEPSEEK_API_KEY="${DEEPSEEK_API_KEY:-}"
export RELEASE_VERSION="$version"
export RELEASE_CODE="${RELEASE_CODE:-1}"

cd "$root"
./gradlew :androidApp:assembleRelease --stacktrace

apk=""
for candidate in androidApp/build/outputs/apk/release/*.apk; do
  case "$candidate" in
    *unsigned*) continue ;;
  esac
  if [ -f "$candidate" ]; then
    apk=$candidate
    break
  fi
done
if [ -z "$apk" ]; then
  echo "signed release apk not found" >&2
  exit 1
fi
for name in gemma3-1b-it-int4.litertlm mobile-actions_q8_ekv1024.litertlm; do
  if ! unzip -l "$apk" | grep -q "$name"; then
    echo "apk is missing $name" >&2
    exit 1
  fi
done

out="$root/dist/kmp-demo-${version}-android.apk"
cp "$apk" "$out"
echo "android release: $out"
