#!/usr/bin/env bash
#
# Regenerates the regression media set used to verify Emby Lite's player paths.
# Requires ffmpeg with libx264, libx265 and the experimental DCA (DTS) encoder.
#
#   ./tools/make-test-media.sh [output-dir]
#
# Drop the resulting folder into an Emby movie library (or point the library at it),
# trigger a library scan, and you get four clips that cover:
#   - direct play with multiple audio tracks
#   - embedded + external subtitles
#   - HDR10 / HEVC 10-bit 4K direct play
#   - server-side transcoding (DTS audio forces AudioCodecNotSupported)
#
set -euo pipefail

OUT="${1:-test-media}"
FF="${FFMPEG:-ffmpeg}"

if ! command -v "$FF" >/dev/null 2>&1; then
  echo "error: ffmpeg not found (set FFMPEG=/path/to/ffmpeg)" >&2
  exit 1
fi

for enc in libx264 libx265 dca; do
  if ! "$FF" -hide_banner -encoders 2>/dev/null | grep -q " $enc "; then
    echo "error: ffmpeg is missing the '$enc' encoder" >&2
    exit 1
  fi
done

mkdir -p "$OUT"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

log() { printf '\n== %s\n' "$1"; }

# ---------------------------------------------------------------- 1. multi-audio + subtitles
log "多音轨字幕测试 (2 audio tracks, embedded mov_text + external SRT)"
cat > "$TMP/embedded.srt" <<'SRT'
1
00:00:01,000 --> 00:00:20,000
内嵌字幕第一行 / embedded line 1

2
00:00:20,000 --> 00:00:40,000
内嵌字幕第二行 / embedded line 2

3
00:00:40,000 --> 00:01:00,000
内嵌字幕第三行 / embedded line 3
SRT
cat > "$OUT/多音轨字幕测试 (2024).chi.srt" <<'SRT'
1
00:00:01,000 --> 00:00:20,000
外挂字幕第一行 / external subtitle line 1

2
00:00:20,000 --> 00:00:40,000
外挂字幕第二行 / external subtitle line 2

3
00:00:40,000 --> 00:01:00,000
外挂字幕第三行 / external subtitle line 3
SRT
"$FF" -y -f lavfi -i "testsrc2=size=1280x720:rate=25:duration=60" \
  -f lavfi -i "sine=frequency=440:duration=60" \
  -f lavfi -i "sine=frequency=880:duration=60" \
  -i "$TMP/embedded.srt" \
  -map 0:v -map 1:a -map 2:a -map 3:s \
  -c:v libx264 -preset ultrafast -pix_fmt yuv420p -b:v 1200k \
  -c:a aac -b:a 96k -c:s mov_text \
  -metadata:s:s:0 language=chi -metadata:s:s:0 title="内嵌中文字幕" \
  -metadata:s:a:0 language=eng -metadata:s:a:0 title="English 440Hz" \
  -metadata:s:a:1 language=chi -metadata:s:a:1 title="Chinese 880Hz" \
  -movflags +faststart \
  "$OUT/多音轨字幕测试 (2024).mp4" >/dev/null 2>&1

# ---------------------------------------------------------------- 2. multi-audio, no subtitles
log "多音轨无字幕测试 (2 audio tracks, no subtitle streams)"
"$FF" -y -f lavfi -i "testsrc2=size=1280x720:rate=25:duration=60" \
  -f lavfi -i "sine=frequency=440:duration=60" \
  -f lavfi -i "sine=frequency=880:duration=60" \
  -map 0:v -map 1:a -map 2:a \
  -c:v libx264 -preset ultrafast -pix_fmt yuv420p -b:v 1200k \
  -c:a aac -b:a 96k \
  -metadata:s:a:0 language=eng -metadata:s:a:0 title="English 440Hz" \
  -metadata:s:a:1 language=chi -metadata:s:a:1 title="Chinese 880Hz" \
  -movflags +faststart \
  "$OUT/多音轨无字幕测试 (2024).mp4" >/dev/null 2>&1

# ---------------------------------------------------------------- 3. HDR10 / HEVC 10-bit 4K
log "HDR测试片 (HEVC Main10 4K, BT.2020 + PQ)"
"$FF" -y -f lavfi -i "testsrc2=size=3840x2160:rate=24:duration=20" \
  -f lavfi -i "sine=frequency=440:duration=20" \
  -map 0:v -map 1:a \
  -c:v libx265 -preset ultrafast -pix_fmt yuv420p10le -crf 28 \
  -x265-params "hdr-opt=1:repeat-headers=1:colorprim=bt2020:transfer=smpte2084:colormatrix=bt2020nc:master-display=G(13250,34500)B(32100,32750)R(34000,16000)WP(156.29,164.79)L(1000,0)" \
  -color_primaries bt2020 -color_trc smpte2084 -colorspace bt2020nc -color_range tv \
  -tag:v hvc1 \
  -c:a aac -b:a 128k -metadata:s:a:0 language=und \
  -movflags +faststart \
  "$OUT/HDR测试片 (2024).mp4" >/dev/null 2>&1

# ---------------------------------------------------------------- 4. transcode trigger (DTS)
log "需要转码测试 (HEVC 10-bit + DTS 5.1; clients rarely advertise DTS)"
"$FF" -y -f lavfi -i "testsrc2=size=1920x1080:rate=25:duration=30" \
  -f lavfi -i "sine=frequency=440:duration=30" \
  -map 0:v -map 1:a \
  -c:v libx265 -preset ultrafast -pix_fmt yuv420p10le -crf 30 \
  -x265-params "repeat-headers=1" -tag:v hvc1 \
  -c:a dca -strict -2 -b:a 768k -ac 6 -ar 48000 \
  -metadata:s:a:0 language=eng -metadata:s:a:0 title="DTS 5.1" \
  -metadata:s:a:0 handler_name="DTS" \
  "$OUT/需要转码测试 (2024).mkv" >/dev/null 2>&1

log "done"
ls -lh "$OUT"
cat <<'NOTE'

Next steps:
  1. Copy this folder into an Emby movie library, e.g.
       cp -r "test-media" "/path/to/emby/media/电影/_测试样本"
  2. Trigger a scan:  curl -X POST "http://SERVER:8096/Library/Refresh?api_key=TOKEN"
  3. In the app: 电影库 → _测试样本 → pick a clip.

Expected behaviour:
  - 多音轨字幕测试   direct play; audio menu lists 2 tracks; subtitle menu lists
                     an embedded MOV_TEXT track and an external SRT track.
  - 多音轨无字幕测试 direct play; subtitle menu shows "这个媒体没有内嵌或外挂字幕".
  - HDR测试片        direct play via the hardware HEVC decoder, HDR static metadata kept.
  - 需要转码测试     server transcodes (TranscodeReasons=AudioCodecNotSupported) and the
                     player shows a "转码" badge.
NOTE
