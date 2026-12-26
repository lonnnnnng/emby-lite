#!/usr/bin/env zsh
set -euo pipefail

# long：这个门禁覆盖正式 APK 的安装、冷启动和日志收集，不清理账号数据，播放器路径由操作者在同一台真机上完成。

script_dir=${0:A:h}
repo_root=${script_dir:h}
cd "$repo_root"

device_serial=${DEVICE_SERIAL:-}
apk_path=${APK_PATH:-app/build/outputs/apk/release/app-release.apk}
requested_apk_path=${APK_PATH:-}
package_name=${EXPECTED_PACKAGE:-com.lonnnnnng.emby}
manual_player_smoke=false
include_release_instrumentation=false

for argument in "$@"; do
    case "$argument" in
        --manual-player-smoke) manual_player_smoke=true ;;
        --release-instrumentation) include_release_instrumentation=true ;;
        --help|-h)
            cat <<'USAGE'
用法：DEVICE_SERIAL=<真机 serial> ./tools/release-device-gate.sh [--manual-player-smoke]

环境变量：
  DEVICE_SERIAL  必填，禁止自动选择错误设备
  APK_PATH       默认为 app/build/outputs/apk/release/app-release.apk

默认先执行 `tools/release-preflight.sh`，再做正式包校验、覆盖安装、冷启动、进程存活检查和日志归档，不清除账号数据，也不运行 instrumentation。
设置 APK_PATH 时，指定文件必须与本轮预检构建的 APK 字节完全一致。
加 --manual-player-smoke 后，脚本会等待操作者在同一台真机完成详情、起播、横竖屏切换和退出，再检查崩溃日志。
加 --release-instrumentation 会先运行 connectedReleaseAndroidTest。Gradle 可能在测试结束时卸载正式包，只能用于可清理的验收设备，不能用于保留账号数据的主力手机。
USAGE
            exit 0
            ;;
        *) print -u2 "未知参数：$argument"; exit 2 ;;
    esac
done

[[ -n "$device_serial" ]] || { print -u2 "必须设置 DEVICE_SERIAL，避免多台设备时误操作"; exit 2; }
command -v adb >/dev/null || { print -u2 "找不到 adb"; exit 2; }

device_state=$(adb devices | awk -v serial="$device_serial" '$1 == serial { print $2 }')
[[ "$device_state" == "device" ]] || {
    print -u2 "目标设备未处于 device 状态：${device_state:-$device_serial}"
    exit 2
}

# long：真机门禁每次先重跑完整预检，保证安装的 APK 与本次单测、lint 和 R8 配置来自同一轮构建。
preflight_output=$(./tools/release-preflight.sh)
print -r -- "$preflight_output"
preflight_dir=$(print -r -- "$preflight_output" | sed -n 's/^PREFLIGHT_ARTIFACT_DIR=//p' | tail -n 1)
[[ -n "$preflight_dir" && -s "$preflight_dir/preflight-result.txt" ]] || {
    print -u2 "无法定位本轮 Release 预检证据"
    exit 3
}
if [[ -n "$requested_apk_path" ]]; then
    built_hash=$(shasum -a 256 app/build/outputs/apk/release/app-release.apk | awk '{print $1}')
    requested_hash=$(shasum -a 256 "$requested_apk_path" 2>/dev/null | awk '{print $1}')
    [[ -n "$requested_hash" && "$requested_hash" == "$built_hash" ]] || {
        print -u2 "APK_PATH 必须与本次预检构建的正式 APK 字节一致"
        exit 3
    }
    apk_path=$requested_apk_path
else
    apk_path=app/build/outputs/apk/release/app-release.apk
fi
[[ -f "$apk_path" ]] || { print -u2 "APK 不存在：$apk_path"; exit 2; }

if command -v apkanalyzer >/dev/null; then
    apk_summary=$(apkanalyzer apk summary "$apk_path")
    [[ "$(print "$apk_summary" | awk '{print $1}')" == "$package_name" ]] || {
        print -u2 "APK 包名与正式包名不符：$apk_summary"
        exit 3
    }
else
    print -u2 "找不到 apkanalyzer，无法在安装前校验 APK 包名"
    exit 3
fi

gate_version=$(print "$apk_summary" | awk '{print $2 "-" $3}' | tr -cd '[:alnum:]._-')
artifact_dir="reports/release-gate/${gate_version:-unknown}-$(date +%Y%m%d-%H%M%S)"
mkdir -p "$artifact_dir"
print "目标设备：$device_serial"
print "正式 APK：$apk_path"
print "APK 摘要：$apk_summary"
print "验收证据：$artifact_dir"

# long：每次发布都保存对应的混淆映射和 R8 配置，线上堆栈可以用这份 mapping 还原到源码行。
mapping_dir=app/build/outputs/mapping/release
[[ -s "$mapping_dir/mapping.txt" ]] || {
    print -u2 "Release mapping.txt 不存在或为空，无法保留崩溃还原映射。请先重新构建正式包。"
    exit 3
}
[[ -s "$mapping_dir/configuration.txt" ]] || {
    print -u2 "Release configuration.txt 不存在或为空，无法确认本次 R8 配置。请先重新构建正式包。"
    exit 3
}
grep -q -- '-dontoptimize' "$mapping_dir/configuration.txt" || {
    print -u2 "本次 Release 配置未关闭 R8 optimizer，播放器稳定性门禁拒绝继续。"
    exit 3
}
for mapping_file in mapping.txt configuration.txt seeds.txt usage.txt compose-mapping.txt compose-mapping-errors.txt; do
    [[ -f "$mapping_dir/$mapping_file" ]] && cp "$mapping_dir/$mapping_file" "$artifact_dir/$mapping_file"
done
cp "$apk_path" "$artifact_dir/app-release.apk"
shasum -a 256 "$apk_path" > "$artifact_dir/apk.sha256"
shasum -a 256 "$artifact_dir/mapping.txt" > "$artifact_dir/mapping.sha256"
cp "$preflight_dir/preflight-result.txt" "$artifact_dir/preflight-result.txt"
cp "$preflight_dir/signer.sha256" "$artifact_dir/signer.sha256"

logcat_pid=""
stop_logcat_capture() {
    if [[ -n "$logcat_pid" ]]; then
        kill "$logcat_pid" >/dev/null 2>&1 || true
        wait "$logcat_pid" >/dev/null 2>&1 || true
        logcat_pid=""
    fi
}
trap stop_logcat_capture EXIT
adb -s "$device_serial" logcat -v threadtime > "$artifact_dir/logcat.txt" 2>&1 &
logcat_pid=$!
sleep 0.3
# long：logcat 会带出历史缓冲，唯一标记确保本轮验收不会混入上一次运行的日志，也不能把空日志判为通过。
gate_marker="BEGIN $gate_version $(uuidgen)"
adb -s "$device_serial" shell log -t EmbyReleaseGate "$gate_marker"

if $include_release_instrumentation; then
    # long：Gradle 可能在测试收尾卸载正式包，所以先完成 instrumentation，再安装正式包进入人工验收。
    ANDROID_SERIAL="$device_serial" ./gradlew --no-daemon --no-parallel :app:connectedReleaseAndroidTest | tee "$artifact_dir/instrumentation.log"
fi

adb -s "$device_serial" install -r "$apk_path" | tee "$artifact_dir/install.log"
# long：覆盖安装不保证旧进程已停止，显式停止后再启动才能覆盖 Release 首次类加载路径。
adb -s "$device_serial" shell am force-stop "$package_name"
adb -s "$device_serial" shell am start -W -n "$package_name/com.yellowgm.emby.MainActivity" | tee "$artifact_dir/launch.log"
sleep 3

pid=$(adb -s "$device_serial" shell pidof "$package_name" | tr -d '\r' || true)
[[ -n "$pid" ]] || { print -u2 "正式包进程未存活"; exit 4; }
adb -s "$device_serial" shell dumpsys activity activities > "$artifact_dir/activity.txt"
grep -q "$package_name/com.yellowgm.emby.MainActivity" "$artifact_dir/activity.txt" || {
    print -u2 "MainActivity 未出现在 Activity 栈"
    exit 4
}
adb -s "$device_serial" exec-out screencap -p > "$artifact_dir/cold-start.png"
# long：把系统媒体会话和通知状态与冷启动画面一起归档，播放器回归失败时可以区分应用进程、MediaSession 和通知权限问题。
adb -s "$device_serial" shell dumpsys media_session > "$artifact_dir/media-session-cold-start.txt"
adb -s "$device_serial" shell dumpsys notification > "$artifact_dir/notification-cold-start.txt"

if $manual_player_smoke; then
    print "请在 $device_serial 上进入一个仍有下一集的剧集详情页并开始播放。保持播放器或锁屏通知可见，确认上一集、播放/暂停、下一集控制正常后输入 PLAYING。"
    print -n "播放中通知和控制正常后输入 PLAYING，其他内容视为失败："
    read -r playing_confirmation
    [[ "$playing_confirmation" == "PLAYING" ]] || { print -u2 "播放器播放中通知验收未通过"; exit 5; }
    # long：播放中先保存系统状态，确保下一集动作是在真实通知和 MediaSession 中出现，而不是只靠 JVM 测试推断。
    adb -s "$device_serial" shell dumpsys media_session > "$artifact_dir/media-session-player-playing.txt"
    adb -s "$device_serial" shell dumpsys notification > "$artifact_dir/notification-player-playing.txt"
    adb -s "$device_serial" exec-out screencap -p > "$artifact_dir/player-smoke-playing.png"
    # long：通知可能来自无 MediaSession 的前台服务，发布门禁必须确认播放器设置开启后系统会话确实注册。
    if ! grep -Eq "Media button session is .*${package_name}/" "$artifact_dir/media-session-player-playing.txt"; then
        print -u2 "播放中未发现 ${package_name} 的活跃 MediaSession，请确认已开启 MediaSession 设置"
        exit 5
    fi
    if ! grep -Eq '跳转到下一项|下一集' "$artifact_dir/notification-player-playing.txt"; then
        print -u2 "播放中通知缺少下一集动作，详见 $artifact_dir/notification-player-playing.txt"
        exit 5
    fi
    print "现在继续完成横竖屏切换、蓝牙或系统媒体键控制、退出播放器，并确认回到竖屏详情页。"
    print -n "全部完成且退出后通知与 MediaSession 已清理时输入 PASS，其他内容视为失败："
    read -r confirmation
    [[ "$confirmation" == "PASS" ]] || { print -u2 "播放器人工验收未通过"; exit 5; }
    # long：人工播放路径结束后再保存一次系统状态，保留通知动作、下一集能力和退出后的会话清理证据。
    adb -s "$device_serial" shell dumpsys media_session > "$artifact_dir/media-session-player-smoke.txt"
    adb -s "$device_serial" shell dumpsys notification > "$artifact_dir/notification-player-smoke.txt"
    adb -s "$device_serial" exec-out screencap -p > "$artifact_dir/player-smoke-end.png"
    if grep -Eq "Media button session is .*${package_name}" "$artifact_dir/media-session-player-smoke.txt"; then
        print -u2 "退出播放器后仍保留 MediaSession，详见 $artifact_dir/media-session-player-smoke.txt"
        exit 6
    fi
    if grep -Eq "pkg=${package_name} .*id=(1001|31)" "$artifact_dir/notification-player-smoke.txt"; then
        print -u2 "退出播放器后仍保留自建播放通知，详见 $artifact_dir/notification-player-smoke.txt"
        exit 6
    fi
fi

stop_logcat_capture
grep -Fq "$gate_marker" "$artifact_dir/logcat.txt" || {
    print -u2 "未采集到本次验收日志标记，不能确认崩溃检查结果"
    exit 6
}
awk -v marker="$gate_marker" 'index($0, marker) { current_run = 1 } current_run' \
    "$artifact_dir/logcat.txt" > "$artifact_dir/logcat-release-test.txt"
if grep -Eq 'FATAL EXCEPTION|VerifyError|Process: com\.lonnnnnng\.emby' "$artifact_dir/logcat-release-test.txt"; then
    print -u2 "发现正式包崩溃或 VerifyError，详见 $artifact_dir/logcat-release-test.txt"
    exit 6
fi

passed_checks="安装、冷启动、崩溃日志检查"
$include_release_instrumentation && passed_checks+="、Release instrumentation"
$manual_player_smoke && passed_checks+="、播放器人工路径"
printf '%s\n' "PASS" "APK=$apk_summary" "DEVICE=$device_serial" "CHECKS=$passed_checks" \
    > "$artifact_dir/gate-result.txt"
print "Release 真机门禁通过：$passed_checks"
print "映射证据：$artifact_dir/mapping.txt（SHA-256 已保存）"
print "设备日志：$artifact_dir/logcat-release-test.txt"
