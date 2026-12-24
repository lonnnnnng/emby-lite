#!/usr/bin/env zsh
set -euo pipefail

# long：先用同一组 Gradle 任务覆盖单测、Release lint 和 R8 Release 构建，避免只验到旧 APK。
script_dir=${0:A:h}
repo_root=${script_dir:h}
cd "$repo_root"

artifact_dir="reports/release-preflight/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$artifact_dir"
gradle_log="$artifact_dir/gradle.log"
apk_path="app/build/outputs/apk/release/app-release.apk"
mapping_dir="app/build/outputs/mapping/release"
expected_package='com.lonnnnnng.emby'
sdk_root=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-"$HOME/Library/Android/sdk"}}
apk_analyzer=${APK_ANALYZER:-$(command -v apkanalyzer || true)}

resolve_android_tool() {
    local tool_name="$1"
    local found_tool
    found_tool=$(command -v "$tool_name" 2>/dev/null || true)
    if [[ -n "$found_tool" ]]; then
        print -r -- "$found_tool"
        return
    fi
    find "$sdk_root/build-tools" -mindepth 2 -maxdepth 2 -type f -name "$tool_name" -print 2>/dev/null \
        | sort | tail -n 1
}

apk_signer=$(resolve_android_tool apksigner)
zip_aligner=$(resolve_android_tool zipalign)

print "Release 预检证据：$artifact_dir"
print "运行 JVM 单测、Release lint、Release 测试 APK 编译与正式包构建"
./gradlew --no-daemon --no-configuration-cache \
    :app:testDebugUnitTest :app:lintRelease :app:assembleReleaseAndroidTest :app:assembleRelease 2>&1 | tee "$gradle_log"

[[ -s "$apk_path" ]] || { print -u2 "Release APK 不存在或为空：$apk_path"; exit 3; }
[[ -s "$mapping_dir/mapping.txt" ]] || { print -u2 "Release mapping.txt 不存在或为空"; exit 3; }
[[ -s "$mapping_dir/configuration.txt" ]] || { print -u2 "Release configuration.txt 不存在或为空"; exit 3; }
grep -q -- '-dontoptimize' "$mapping_dir/configuration.txt" || {
    print -u2 "本次 Release 未关闭 R8 optimizer，预检拒绝通过"
    exit 3
}

[[ -n "$apk_analyzer" ]] || { print -u2 "找不到 apkanalyzer，不能核验正式包身份"; exit 3; }
[[ -n "$apk_signer" ]] || { print -u2 "找不到 apksigner，不能核验正式包签名"; exit 3; }
[[ -n "$zip_aligner" ]] || { print -u2 "找不到 zipalign，不能核验正式包对齐"; exit 3; }

metadata_path="app/build/outputs/apk/release/output-metadata.json"
[[ -s "$metadata_path" ]] || { print -u2 "Release output-metadata.json 不存在或为空"; exit 3; }
metadata_identity=$(python3 - "$metadata_path" <<'PY'
import json
import sys

with open(sys.argv[1], encoding="utf-8") as metadata_file:
    metadata = json.load(metadata_file)
elements = metadata.get("elements", [])
if metadata.get("variantName") != "release" or len(elements) != 1:
    raise SystemExit("Release 元数据缺少唯一正式 APK")
element = elements[0]
print("\t".join((metadata["applicationId"], str(element["versionCode"]), element["versionName"])))
PY
)
IFS=$'\t' read -r metadata_package expected_version_code expected_version_name <<< "$metadata_identity"
[[ "$metadata_package" == "$expected_package" ]] || {
    print -u2 "Gradle Release applicationId 不符合正式包名：$metadata_package"
    exit 3
}
apk_summary=$("$apk_analyzer" apk summary "$apk_path")
actual_package=$(print -r -- "$apk_summary" | awk -F '\t' '{print $1}')
actual_version_code=$(print -r -- "$apk_summary" | awk -F '\t' '{print $2}')
actual_version_name=$(print -r -- "$apk_summary" | awk -F '\t' '{print $3}')
[[ "$actual_package" == "$expected_package" && "$actual_package" == "$metadata_package" ]] || {
    print -u2 "APK 包名不匹配：APK=$actual_package，预期=$expected_package，Gradle=$metadata_package"
    exit 3
}
[[ "$actual_version_code" == "$expected_version_code" && "$actual_version_name" == "$expected_version_name" ]] || {
    print -u2 "APK 版本与本轮 Gradle 元数据不一致：APK=$apk_summary，元数据=$expected_version_code/$expected_version_name"
    exit 3
}
debuggable=$("$apk_analyzer" manifest debuggable "$apk_path")
[[ "$debuggable" == "false" ]] || { print -u2 "正式 APK 仍允许调试：$debuggable"; exit 3; }

"$apk_signer" verify --verbose --print-certs "$apk_path" > "$artifact_dir/apksigner.txt"
signer_count=$(awk -F': ' '/Number of signers:/ { print $NF; exit }' "$artifact_dir/apksigner.txt")
actual_certificate_sha256=$(awk -F': ' '/certificate SHA-256 digest:/ { print tolower($NF); exit }' "$artifact_dir/apksigner.txt")
expected_certificate_sha256=$(tr -d '[:space:]' < tools/release-certificate.sha256)
[[ "$signer_count" == "1" ]] || {
    print -u2 "正式 APK 必须只有一个签名证书，实际签名数：${signer_count:-unknown}"
    exit 3
}
[[ -n "$actual_certificate_sha256" && "$actual_certificate_sha256" == "$expected_certificate_sha256" ]] || {
    print -u2 "Release 签名证书不符合已发布证书：实际=${actual_certificate_sha256:-missing}，预期=$expected_certificate_sha256"
    exit 3
}
"$zip_aligner" -c -p 4 "$apk_path" > "$artifact_dir/zipalign.txt"

shasum -a 256 "$apk_path" > "$artifact_dir/apk.sha256"
shasum -a 256 "$mapping_dir/mapping.txt" > "$artifact_dir/mapping.sha256"
cp "$mapping_dir/configuration.txt" "$artifact_dir/configuration.txt"
printf '%s\n' "PASS" "APK=$apk_summary" "APK_SHA256=$(awk '{print $1}' "$artifact_dir/apk.sha256")" \
    "MAPPING_SHA256=$(awk '{print $1}' "$artifact_dir/mapping.sha256")" \
    "SIGNER_SHA256=$actual_certificate_sha256" "DEBUGGABLE=$debuggable" \
    "R8_OPTIMIZER=disabled" "ZIPALIGN=passed" > "$artifact_dir/preflight-result.txt"
print -r -- "$actual_certificate_sha256" > "$artifact_dir/signer.sha256"

print "Release 预检通过：$apk_summary"
print "APK、签名证书、mapping、R8 配置与对齐检查已写入 $artifact_dir"
print "PREFLIGHT_ARTIFACT_DIR=$artifact_dir"
