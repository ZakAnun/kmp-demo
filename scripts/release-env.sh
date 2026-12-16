# 被 release-android.sh 和 release-ios.sh source。不要直接执行。

check_deepseek_key() {
  # 空字符串表示没有在线推理。非空时只接受不会打破命令行和 BuildConfig 的字符。
  case "${DEEPSEEK_API_KEY:-}" in
    *[!A-Za-z0-9._-]*)
      echo "DEEPSEEK_API_KEY can only contain letters, digits, '.', '_' and '-'. Leave it empty to ship without online reasoning." >&2
      exit 1
      ;;
  esac
}

release_version() {
  version=${RELEASE_VERSION:-local}
  case "$version" in
    *[!A-Za-z0-9._-]*)
      echo "RELEASE_VERSION can only contain letters, digits, '.', '_' and '-'" >&2
      exit 1
      ;;
  esac
  printf '%s' "$version"
}
