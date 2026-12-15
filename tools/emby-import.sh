#!/usr/bin/env bash
# emby-import.sh —— 把下载好的剧集文件按 Emby 命名规范放进媒体库，并触发扫描
#
# 用法:
#   tools/emby-import.sh <剧名> <年份> <文件...>
#   tools/emby-import.sh --dry-run 完美世界 2021 ~/Downloads/完美世界*.mp4
#
# 示例:
#   tools/emby-import.sh 完美世界 2021 ~/Downloads/完美世界\ 第1集.mp4
#   → /Users/long/emby/media/剧集/完美世界 (2021)/Season 01/完美世界 S01E01.mp4
#
# 文件名里的集数会尽量自动识别：
#   "第N季 第N集" → Season N, Episode N
#   "第N集"       → Season 1, Episode N
#   "S01E01"      → Season 1, Episode 1
#   "01.mp4"      → Season 1, Episode 1
# 识别不到时用第 1 集依次编号。
#
# 环境变量 EMBY_TOKEN 或 /tmp/local_emby_token 有 token 时会顺手 POST /Library/Refresh。

set -euo pipefail

MEDIA_ROOT="${EMBY_MEDIA_ROOT:-/Users/long/emby/media/剧集}"
EMBY_BASE="${EMBY_BASE:-http://127.0.0.1:8096}"
DRY_RUN=0

if [[ "${1:-}" == "--dry-run" ]]; then DRY_RUN=1; shift; fi
if [[ $# -lt 3 ]]; then
  sed -n '2,20p' "$0" | sed 's/^# \{0,1\}//'
  exit 1
fi

SERIES="$1"; YEAR="$2"; shift 2

for f in "$@"; do
  [[ -f "$f" ]] || { echo "跳过（不存在）: $f" >&2; continue; }
  base="$(basename "$f")"

  season=1 episode=""
  if [[ "$base" =~ S([0-9]+)E([0-9]+) ]]; then
    season=$((10#${BASH_REMATCH[1]})); episode=$((10#${BASH_REMATCH[2]}))
  else
    [[ "$base" =~ 第[[:space:]]*([0-9]+)[[:space:]]*季 ]] && season=$((10#${BASH_REMATCH[1]}))
    if [[ "$base" =~ 第[[:space:]]*([0-9]+)[[:space:]]*集 ]]; then
      episode=$((10#${BASH_REMATCH[1]}))
    elif [[ "$base" =~ ^[^0-9]*0*([0-9]+)\. ]]; then
      episode=$((10#${BASH_REMATCH[1]}))
    fi
  fi
  [[ -z "$episode" ]] && { echo "无法从文件名识别集数: $base" >&2; continue; }

  ext="${base##*.}"
  destdir="$MEDIA_ROOT/$SERIES ($YEAR)/Season $(printf '%02d' "$season")"
  dest="$destdir/$SERIES S$(printf '%02d' "$season")E$(printf '%02d' "$episode").$ext"

  if [[ $DRY_RUN == 1 ]]; then
    echo "[dry-run] $f  ->  $dest"
    continue
  fi

  if [[ -e "$dest" ]]; then echo "已存在，跳过: $dest" >&2; continue; fi

  mkdir -p "$destdir"
  mv "$f" "$dest"
  echo "$f  ->  $dest"
done

if [[ $DRY_RUN == 0 ]]; then
  TOKEN="${EMBY_TOKEN:-$(cat /tmp/local_emby_token 2>/dev/null || true)}"
  if [[ -n "$TOKEN" ]]; then
    code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$EMBY_BASE/Library/Refresh?api_key=$TOKEN" || true)
    echo "已触发 Emby 扫描 (HTTP $code)"
  else
    echo "未找到 EMBY_TOKEN，请到 Emby 的「管理 → 媒体库 → 扫描所有媒体库」手动扫描"
  fi
fi
