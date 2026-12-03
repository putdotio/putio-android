#!/usr/bin/env bash
# Contract tests for generate-baseline-profile.sh over a fake gradlew and adb:
# offline GMD invocations (default tv, explicit tv, explicit mobile) require no
# putio CLI or adb; connected-emulator invocations check API >= 34 and pass the
# connected-device property; failed generator exits 1; invalid args exit 64.
# Touches no device.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
tmpdir="$(mktemp -d)"
trap 'rm -rf "${tmpdir}"' EXIT

mkdir -p "${tmpdir}/sdk/platform-tools"

cat > "${tmpdir}/sdk/platform-tools/adb" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" >> "${FAKE_STATE}/adb-calls"
shift 2
case "$*" in
  get-state) cat "${FAKE_STATE}/adb-state" 2>/dev/null || echo device ;;
  "shell getprop ro.build.version.sdk") cat "${FAKE_STATE}/adb-sdk" 2>/dev/null || echo 36 ;;
  *) echo "unexpected adb call: $*" >&2; exit 2 ;;
esac
EOF

cat > "${tmpdir}/gradlew" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" > "${FAKE_STATE}/gradle-args"
printf '%s\n' "${ANDROID_SERIAL:-}" > "${FAKE_STATE}/android-serial"
echo "fake generator output"
exit "$(cat "${FAKE_STATE}/gradle-exit" 2>/dev/null || echo 0)"
EOF
chmod +x "${tmpdir}/sdk/platform-tools/adb" "${tmpdir}/gradlew"

failures=0
fail() { echo "FAIL ${case_name}: $*" >&2; failures=$((failures + 1)); }

run_case() {
  case_name="$1"; shift
  state="${tmpdir}/state-${case_name}"
  mkdir -p "${state}"
  cp "${tmpdir}/gradlew" "${state}/gradlew"
  local args=() flag
  while [[ $# -gt 0 ]]; do
    flag="$1"; shift
    if [[ "${flag}" == "--" ]]; then
      args=("$@")
      break
    fi
    case "${flag}" in
      *=*) printf '%s\n' "${flag#*=}" > "${state}/${flag%%=*}" ;;
      *) touch "${state}/${flag}" ;;
    esac
  done
  status=0
  (cd "${state}" && env -i HOME="${state}" PATH="/usr/bin:/bin" \
    ANDROID_HOME="${tmpdir}/sdk" FAKE_STATE="${state}" \
    bash "${REPO_ROOT}/scripts/generate-baseline-profile.sh" ${args[@]+"${args[@]}"}) 2> "${state}/err" || status=$?
  err="$(cat "${state}/err")"
}

run_case gmd-default
[[ "${status}" == 0 ]] || fail "exit ${status}: ${err}"
[[ "${err}" == *"wrote tv/src/main/generated/baselineProfiles/"* ]] || fail "stderr: ${err}"
[[ "$(cat "${state}/gradle-args")" == "-q :tv:generateBaselineProfile" ]] || fail "gradle args: $(cat "${state}/gradle-args")"
[[ ! -e "${state}/adb-calls" ]] || fail "expected no adb calls in GMD mode"

run_case gmd-tv -- tv
[[ "${status}" == 0 ]] || fail "exit ${status}: ${err}"
[[ "${err}" == *"wrote tv/src/main/generated/baselineProfiles/"* ]] || fail "stderr: ${err}"
[[ "$(cat "${state}/gradle-args")" == "-q :tv:generateBaselineProfile" ]] || fail "gradle args: $(cat "${state}/gradle-args")"
[[ ! -e "${state}/adb-calls" ]] || fail "expected no adb calls in GMD mode"

run_case gmd-mobile -- mobile
[[ "${status}" == 0 ]] || fail "exit ${status}: ${err}"
[[ "${err}" == *"wrote mobile/src/main/generated/baselineProfiles/"* ]] || fail "stderr: ${err}"
[[ "$(cat "${state}/gradle-args")" == "-q :mobile:generateBaselineProfile" ]] || fail "gradle args: $(cat "${state}/gradle-args")"
[[ ! -e "${state}/adb-calls" ]] || fail "expected no adb calls in GMD mode"

run_case connected-default -- emulator-5554
[[ "${status}" == 0 ]] || fail "exit ${status}: ${err}"
[[ "${err}" == *"wrote tv/src/main/generated/baselineProfiles/"* ]] || fail "stderr: ${err}"
[[ "$(cat "${state}/android-serial")" == "emulator-5554" ]] || fail "serial: $(cat "${state}/android-serial")"
[[ "$(cat "${state}/gradle-args")" == *"-PputioBaselineProfileUseConnectedDevices=true"*":tv:generateBaselineProfile" ]] || fail "gradle args: $(cat "${state}/gradle-args")"

run_case connected-mobile -- mobile emulator-5554
[[ "${status}" == 0 ]] || fail "exit ${status}: ${err}"
[[ "${err}" == *"wrote mobile/src/main/generated/baselineProfiles/"* ]] || fail "stderr: ${err}"
[[ "$(cat "${state}/android-serial")" == "emulator-5554" ]] || fail "serial: $(cat "${state}/android-serial")"
[[ "$(cat "${state}/gradle-args")" == *"-PputioBaselineProfileUseConnectedDevices=true"*":mobile:generateBaselineProfile" ]] || fail "gradle args: $(cat "${state}/gradle-args")"

run_case connected-old-api adb-sdk=33 -- mobile emulator-5554
[[ "${status}" == 1 ]] || fail "exit ${status}"
[[ "${err}" == *"API 34 or newer"* ]] || fail "stderr: ${err}"

run_case generator-fails gradle-exit=1 -- mobile
[[ "${status}" == 1 ]] || fail "exit ${status}"
[[ "${err}" == *"fake generator output"*"ERROR: profile generation failed"* ]] || fail "stderr: ${err}"

run_case bad-target -- desktop
[[ "${status}" == 64 ]] || fail "exit ${status}"

run_case bad-serial -- mobile real-device-123
[[ "${status}" == 64 ]] || fail "exit ${status}"

if ((failures > 0)); then
  echo "baseline profile contract: ${failures} failure(s)" >&2
  exit 1
fi
echo "baseline profile contract: ok"
