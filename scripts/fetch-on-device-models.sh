#!/bin/sh
set -eu
root=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
dest="$root/models"
mkdir -p "$dest"
fetch() {
  name="$1"
  url="$2"
  min="$3"
  max="$4"
  out="$dest/$name"
  if [ -e "$out" ]; then
    size=$(wc -c < "$out" | tr -d ' ')
    if [ "$size" -ge "$min" ] && [ "$size" -le "$max" ]; then
      echo "$name already present ($size bytes), skipping download"
      return 0
    fi
  fi
  partial="$dest/.$name.partial"
  # HF_TOKEN 只在需要鉴权时带上。公开地址不需要，也不要把它打进日志。
  if [ -n "${HF_TOKEN:-}" ]; then
    curl -fL --retry 3 -H "Authorization: Bearer ${HF_TOKEN}" -o "$partial" "$url"
  else
    curl -fL --retry 3 -o "$partial" "$url"
  fi
  size=$(wc -c < "$partial" | tr -d ' ')
  if [ "$size" -lt "$min" ] || [ "$size" -gt "$max" ]; then
    rm -f "$partial"
    echo "$name size $size is outside $min..$max" >&2
    exit 1
  fi
  mv -f "$partial" "$out"
}
# 权重约 800MB，超过 GitHub Secret 的 48KB 上限，不能把文件本身放进 Secret。
# 默认用公开地址。需要换源时把 GEMMA_MODEL_URL、FUNCTION_GEMMA_MODEL_URL 设成 Secret。
fetch gemma3-1b-it-int4.litertlm \
  "${GEMMA_MODEL_URL:-https://huggingface.co/aoiandroid/cription-agent-models/resolve/main/gemma3-1b-it-int4.litertlm}" \
  560000000 620000000
fetch mobile-actions_q8_ekv1024.litertlm \
  "${FUNCTION_GEMMA_MODEL_URL:-https://huggingface.co/litert-community/functiongemma-mobile-actions_q8_ekv1024.litertlm/resolve/main/mobile-actions_q8_ekv1024.litertlm}" \
  250000000 340000000
