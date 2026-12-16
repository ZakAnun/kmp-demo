#!/bin/sh
# 打出 iOS 模拟器包。解压后用 simctl 安装，不能装到真机。
# DEEPSEEK_API_KEY 为空时安装包没有在线推理。
set -eu
root=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
. "$root/scripts/release-env.sh"
check_deepseek_key
version=$(release_version)

major=$(java -version 2>&1 | sed -n 's/.* version "\([0-9][0-9]*\).*/\1/p' | head -n 1)
if [ -z "$major" ] || [ "$major" -lt 17 ]; then
  candidate=$HOME/Library/Java/JavaVirtualMachines/amazon-corretto-17.jdk/Contents/Home
  if [ ! -x "$candidate/bin/java" ]; then
    echo "JDK 17 or newer is required to build the iOS app" >&2
    exit 1
  fi
  export JAVA_HOME=$candidate
  export PATH="$JAVA_HOME/bin:$PATH"
fi

"$root/scripts/fetch-on-device-models.sh"

symroot=${IOS_SYMROOT:-/tmp/kmp-ios-simulator}
rm -rf "$symroot"
cd "$root"
xcodebuild \
  -project iosApp/iosApp.xcodeproj \
  -target iosApp \
  -sdk iphonesimulator \
  -configuration Release \
  CODE_SIGNING_ALLOWED=NO \
  CODE_SIGNING_REQUIRED=NO \
  ONLY_ACTIVE_ARCH=NO \
  SYMROOT="$symroot" \
  DEEPSEEK_API_KEY="${DEEPSEEK_API_KEY:-}"

app=$(find "$symroot" -type d -name 'kmp-demo.app' -print -quit)
if [ -z "$app" ] || [ ! -d "$app" ]; then
  echo "kmp-demo.app was not built" >&2
  exit 1
fi
for name in gemma3-1b-it-int4.litertlm mobile-actions_q8_ekv1024.litertlm; do
  if [ ! -f "$app/$name" ]; then
    echo "iOS app is missing $name" >&2
    exit 1
  fi
done
embedded=$(/usr/libexec/PlistBuddy -c 'Print :DEEPSEEK_API_KEY' "$app/Info.plist" 2>/dev/null || true)
if [ "$embedded" != "${DEEPSEEK_API_KEY:-}" ]; then
  echo "iOS build did not embed DEEPSEEK_API_KEY" >&2
  exit 1
fi

# 模拟器安装需要一个签名。减号是本机临时签名，不需要 Apple 证书。
if [ -d "$app/Frameworks" ]; then
  for framework in "$app/Frameworks"/*; do
    if [ -e "$framework" ]; then
      codesign --force --sign - --timestamp=none "$framework"
    fi
  done
fi
codesign --force --sign - --timestamp=none "$app"

mkdir -p "$root/dist"
out="$root/dist/kmp-demo-${version}-ios-simulator.zip"
rm -f "$out"
(
  cd "$(dirname "$app")"
  zip -qry "$out" "$(basename "$app")"
)
echo "ios simulator release: $out"
