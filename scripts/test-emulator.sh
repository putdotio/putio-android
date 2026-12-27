#!/usr/bin/env bash
# Fast, isolated contract tests for AVD provisioning and phone readiness.
# Uses a fake SDK and disposable AVD state; never touches a registered AVD.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
tmpdir="$(mktemp -d)"
fake_sdk="${tmpdir}/sdk"
state="${tmpdir}/state"
finish_signal_code=""
finishing=0
is_owned_fake_emulator() {
  local pid="$1" command
  [[ "${pid}" =~ ^[0-9]+$ ]] || return 1
  kill -0 "${pid}" 2>/dev/null || return 1
  command="$(ps -ww -p "${pid}" -o command= 2>/dev/null || true)"
  [[ "${command}" == "/usr/bin/env bash ${fake_sdk}/emulator/emulator "* ||
    "${command}" == "/usr/bin/bash ${fake_sdk}/emulator/emulator "* ||
    "${command}" == "/bin/bash ${fake_sdk}/emulator/emulator "* ||
    "${command}" == "bash ${fake_sdk}/emulator/emulator "* ||
    "${command}" == "${fake_sdk}/emulator/emulator "* ]]
}
cleanup() {
  local pid attempt cleanup_failed=0
  while read -r pid; do
    [[ "${pid}" =~ ^[0-9]+$ ]] || continue
    is_owned_fake_emulator "${pid}" || continue
    kill "${pid}" 2>/dev/null || true
    for attempt in {1..50}; do
      kill -0 "${pid}" 2>/dev/null || break
      sleep 0.02
    done
    if is_owned_fake_emulator "${pid}"; then
      kill -KILL "${pid}" 2>/dev/null || true
      for attempt in {1..50}; do
        kill -0 "${pid}" 2>/dev/null || break
        sleep 0.02
      done
    fi
    if is_owned_fake_emulator "${pid}"; then
      echo "emulator contract cleanup failed: owned fake emulator ${pid} survived" >&2
      cleanup_failed=1
    fi
  done 2>/dev/null < "${state}/emulator-pids" || true
  if [[ "${cleanup_failed}" == "1" ]]; then
    echo "preserving failed cleanup state at ${tmpdir}" >&2
    return 1
  fi
  rm -rf "${tmpdir}"
}
finish() {
  local code=$?
  finishing=1
  trap - EXIT
  # SAFETY: a cleanup failure outranks the signal code.
  if ! cleanup; then
    code=1
  elif [[ -n "${finish_signal_code}" ]]; then
    code="${finish_signal_code}"
  fi
  trap - INT TERM
  exit "${code}"
}
handle_signal() {
  finish_signal_code="$1"
  [[ "${finishing}" == "1" ]] || exit "$1"
}
trap finish EXIT
trap 'handle_signal 130' INT
trap 'handle_signal 143' TERM

mkdir -p \
  "${tmpdir}/bin" \
  "${fake_sdk}/platform-tools" \
  "${fake_sdk}/emulator" \
  "${fake_sdk}/cmdline-tools/latest/bin" \
  "${state}/avds"
export ANDROID_HOME="${fake_sdk}"
export FAKE_STATE_DIR="${state}"
# SAFETY: console port probes see only fake state, never this host's emulators.
export PATH="${tmpdir}/bin:${PATH}"
: > "${state}/listening-ports"
printf '5554\n' > "${state}/port"

cat > "${tmpdir}/bin/lsof" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
port=""
for arg in "$@"; do
  case "${arg}" in -iTCP:*) port="${arg#-iTCP:}" ;; esac
done
[[ -n "${port}" ]] || { echo "unexpected fake lsof call: $*" >&2; exit 2; }
grep -Fxq "${port}" "${FAKE_STATE_DIR:?}/listening-ports"
EOF

cat > "${fake_sdk}/platform-tools/adb" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
state="${FAKE_STATE_DIR:?}"
printf '%s\n' "$*" >> "${state}/adb-calls"
# The one fake emulator answers only on the console port it was launched with.
serial="emulator-$(<"${state}/port")"

if [[ "$*" == "devices" ]]; then
  echo "List of devices attached"
  case "$(<"${state}/running")" in
    1) printf '%s\tdevice\n' "${serial}" ;;
    offline) printf '%s\toffline\n' "${serial}" ;;
  esac
  exit 0
fi
if [[ "${1:-}" == "-s" && "${2:-}" != "${serial}" ]]; then
  echo "adb: device '${2:-}' not found" >&2
  exit 1
fi

case "$*" in
  "start-server") ;;
  *" emu avd name")
    [[ "$(<"${state}/running")" == "1" ]] || exit 1
    cat "${state}/name"
    ;;
  *" emu kill")
    echo 0 > "${state}/running"
    pid="$(cat "${state}/emulator-pid" 2>/dev/null || true)"
    if [[ "${pid}" =~ ^[0-9]+$ ]] && kill "${pid}" 2>/dev/null; then
      # Return only after the emulator's TERM handler has cleared its state;
      # a late handler would clobber the next fake emulator's running state.
      for attempt in {1..250}; do
        [[ -f "${state}/emulator-pid" ]] && kill -0 "${pid}" 2>/dev/null || break
        sleep 0.02
      done
    fi
    ;;
  *" install -r "*) echo "Success" ;;
  *" settings put global hide_error_dialogs 1") ;;
  *" getprop sys.boot_completed")
    # The fake emulator writes its port before it marks itself running, so
    # boot readiness must wait for the running state that stop looks up.
    [[ "$(<"${state}/running")" == "1" ]] || exit 1
    echo 1
    ;;
  *" getprop ro.build.version.sdk")
    failures="$(<"${state}/api-query-failures")"
    if (( failures > 0 )); then
      echo "$(( failures - 1 ))" > "${state}/api-query-failures"
      exit 1
    fi
    [[ "$(<"${state}/api-query-succeeds")" == "1" ]] || exit 1
    cat "${state}/api-level"
    ;;
  *" pm path android") echo "package:/system/framework/framework-res.apk" ;;
  *" pm path --user 0 com.android.chrome")
    [[ "$(<"${state}/chrome-present")" == "1" ]] || exit 1
    echo "package:/system/product/app/Chrome/Chrome.apk"
    ;;
  *" cmd role add-role-holder --user 0 android.app.role.BROWSER com.android.chrome")
    [[ "$(<"${state}/role-add-succeeds")" == "1" ]]
    ;;
  *" cmd role get-role-holders --user 0 android.app.role.BROWSER")
    [[ "$(<"${state}/role-query-succeeds")" == "1" ]] || exit 1
    cat "${state}/role-holder"
    ;;
  *" cmd package query-services -a android.support.customtabs.action.CustomTabsService -c androidx.browser.auth.category.AuthTab")
    [[ "$(<"${state}/auth-tab-query-succeeds")" == "1" ]] || exit 1
    auth_tab_package="$(<"${state}/auth-tab-package")"
    [[ -z "${auth_tab_package}" ]] || printf '      packageName=%s\n' "${auth_tab_package}"
    ;;
  *" dumpsys package com.android.chrome")
    [[ "$(<"${state}/version-query-succeeds")" == "1" ]] || exit 1
    echo "    versionName=145.0.0"
    ;;
  *) echo "unexpected fake adb call: $*" >&2; exit 1 ;;
esac
EOF

cat > "${fake_sdk}/cmdline-tools/latest/bin/avdmanager" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
state="${FAKE_STATE_DIR:?}"
avds="${state}/avds"

if [[ "${1:-} ${2:-}" == "list avd" ]]; then
  shopt -s nullglob
  entries=("${avds}"/*)
  if [[ "${3:-}" == "-c" ]]; then
    for entry in ${entries[@]+"${entries[@]}"}; do
      [[ -f "${entry}/config.ini" ]] && basename "${entry}"
    done
  else
    for entry in ${entries[@]+"${entries[@]}"}; do
      printf '    Name: %s\n    Path: %s\n' "$(basename "${entry}")" "${entry}"
    done
  fi
  exit 0
fi

if [[ "${1:-} ${2:-}" == "delete avd" ]]; then
  name="${4:?}"
  printf 'delete:%s\n' "${name}" >> "${state}/avd-operations"
  rm -rf "${avds:?}/${name}"
  exit 0
fi

if [[ "${1:-} ${2:-}" == "create avd" ]]; then
  shift 2
  name=""
  image=""
  while [[ $# -gt 0 ]]; do
    case "$1" in
      --name) name="${2:?}"; shift ;;
      --package) image="${2:?}"; shift ;;
      --device) shift ;;
      *) echo "unexpected avdmanager argument: $1" >&2; exit 1 ;;
    esac
    shift
  done
  printf 'create:%s:%s\n' "${name}" "${image}" >> "${state}/avd-operations"
  mkdir -p "${avds}/${name}"
  printf '%s\n' "${name}" > "${state}/name"
  registered_image="$(cat "${state}/create-image-override" 2>/dev/null || true)"
  [[ -n "${registered_image}" ]] || registered_image="${image}"
  printf 'image.sysdir.1=%s/\n' "$(tr ';' '/' <<<"${registered_image}")" > "${avds}/${name}/config.ini"
  exit 0
fi

echo "unexpected fake avdmanager call: $*" >&2
exit 1
EOF

cat > "${fake_sdk}/emulator/emulator" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
state="${FAKE_STATE_DIR:?}"
name=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    -avd) name="${2:?}"; shift ;;
    -port) printf '%s\n' "${2:?}" > "${state}/port"; shift ;;
  esac
  shift
done
printf '%s\n' "$$" >> "${state}/emulator-pids"
printf '%s\n' "${name}" > "${state}/name"
printf '%s\n' "$$" > "${state}/emulator-pid"
echo 1 > "${state}/running"
stop() { echo 0 > "${state}/running"; rm -f "${state}/emulator-pid"; exit 0; }
trap stop INT TERM
while true; do sleep 0.2; done
EOF

chmod +x \
  "${tmpdir}/bin/lsof" \
  "${fake_sdk}/platform-tools/adb" \
  "${fake_sdk}/cmdline-tools/latest/bin/avdmanager" \
  "${fake_sdk}/emulator/emulator"

fail() {
  local message="${1:-}"
  local log_file="${2:-}"
  echo "emulator contract test failed: ${message}" >&2
  if [[ -n "${log_file}" && -s "${log_file}" ]]; then
    echo "--- ${log_file} ---" >&2
    cat "${log_file}" >&2
  fi
  exit 1
}

# shellcheck source=lib.sh
source "${REPO_ROOT}/scripts/lib.sh"
require_sdk_root
target_image="system-images;android-37.0;google_apis_playstore;$(sdk_arch)"
mkdir -p "${fake_sdk}/$(tr ';' '/' <<<"${target_image}")"

reset_avd() {
  local name="$1" image="$2" running="$3"
  rm -rf "${state}/avds"
  mkdir -p "${state}/avds/${name}"
  printf '%s\n' "${name}" > "${state}/name"
  printf '%s\n' "${running}" > "${state}/running"
  printf '5554\n' > "${state}/port"
  printf 'image.sysdir.1=%s/\n' "$(tr ';' '/' <<<"${image}")" > "${state}/avds/${name}/config.ini"
  : > "${state}/avd-operations"
  : > "${state}/adb-calls"
}

reset_runtime() {
  printf '%s\n' "${1:-37}" > "${state}/api-level"
  printf '%s\n' "${2:-1}" > "${state}/chrome-present"
  printf '%s\n' "${3:-1}" > "${state}/role-add-succeeds"
  printf '%s\n' "${4:-com.android.chrome}" > "${state}/role-holder"
  printf '%s\n' "${5-com.android.chrome}" > "${state}/auth-tab-package"
  printf '1\n' > "${state}/api-query-succeeds"
  printf '0\n' > "${state}/api-query-failures"
  printf '1\n' > "${state}/role-query-succeeds"
  printf '1\n' > "${state}/auth-tab-query-succeeds"
  printf '1\n' > "${state}/version-query-succeeds"
  : > "${state}/adb-calls"
}

phone_recovery="explicitly run scripts/emulator.sh stop phone, then scripts/emulator.sh delete phone, then scripts/bootstrap.sh"
serial_recovery="explicitly run scripts/emulator.sh stop emulator-5554, then scripts/emulator.sh delete phone, then scripts/bootstrap.sh"
legacy_image="system-images;android-36;google_apis;$(sdk_arch)"
non_play_image="system-images;android-37.0;google_apis;$(sdk_arch)"

rm -rf "${state}/avds"
mkdir -p "${state}/avds"
printf '0\n' > "${state}/running"
: > "${state}/avd-operations"
: > "${state}/adb-calls"
printf '%s\n' "${non_play_image}" > "${state}/create-image-override"
if "${REPO_ROOT}/scripts/emulator.sh" create phone >"${tmpdir}/wrong-create.log" 2>&1; then
  fail "successful create with a wrong registration passed validation" "${tmpdir}/wrong-create.log"
fi
[[ "$(avd_image_for_name "${PHONE_AVD}")" == "${non_play_image}" ]] || \
  fail "post-create validation mutated the wrong registration" "${tmpdir}/wrong-create.log"
[[ "$(wc -l < "${state}/avd-operations" | tr -d ' ')" == "1" ]] || \
  fail "post-create validation performed an unexpected AVD mutation" "${tmpdir}/wrong-create.log"
grep -Fq "${phone_recovery}" "${tmpdir}/wrong-create.log" || \
  fail "post-create validation omitted its recovery command" "${tmpdir}/wrong-create.log"
rm "${state}/create-image-override"

rm -rf "${state}/avds"
mkdir -p "${state}/avds"
: > "${state}/avd-operations"
"${REPO_ROOT}/scripts/emulator.sh" create phone >/dev/null 2>&1 || \
  fail "missing canonical AVD was not created"
[[ "$(avd_image_for_name "${PHONE_AVD}")" == "${target_image}" ]] || \
  fail "created phone AVD did not use the pinned Google Play image"
grep -Fxq "create:${PHONE_AVD}:${target_image}" "${state}/avd-operations" || \
  fail "phone AVD creation did not request the pinned Google Play image"

reset_avd "${PHONE_AVD}" "${legacy_image}" 0
mismatch_out="${tmpdir}/mismatch.log"
if "${REPO_ROOT}/scripts/emulator.sh" create phone >"${mismatch_out}" 2>&1; then
  fail "mismatched canonical AVD was replaced" "${mismatch_out}"
fi
[[ "$(avd_image_for_name "${PHONE_AVD}")" == "${legacy_image}" ]] || \
  fail "mismatched AVD refusal changed its image" "${mismatch_out}"
[[ ! -s "${state}/avd-operations" ]] || fail "mismatched AVD refusal mutated state" "${mismatch_out}"
grep -Fq "${phone_recovery}" "${mismatch_out}" || fail "mismatched AVD refusal omitted its recovery command" "${mismatch_out}"

reset_avd "${PHONE_AVD}" "${target_image}" 0
rm "${state}/avds/${PHONE_AVD}/config.ini"
if "${REPO_ROOT}/scripts/emulator.sh" create phone >"${mismatch_out}" 2>&1; then
  fail "AVD with unreadable image metadata passed provisioning" "${mismatch_out}"
fi
grep -Fq "${phone_recovery}" "${mismatch_out}" || fail "unknown AVD image omitted its recovery command" "${mismatch_out}"
[[ ! -e "${state}/avds/${PHONE_AVD}/config.ini" ]] || \
  fail "unknown AVD image metadata was replaced" "${mismatch_out}"
[[ ! -s "${state}/avd-operations" ]] || fail "unknown AVD image refusal mutated state" "${mismatch_out}"

reset_avd "${PHONE_AVD}" "${target_image}" 0
printf 'image.sysdir.1=%s/\n' "$(tr ';' '/' <<<"${non_play_image}")" >> \
  "${state}/avds/${PHONE_AVD}/config.ini"
if "${REPO_ROOT}/scripts/emulator.sh" create phone >"${mismatch_out}" 2>&1; then
  fail "AVD with duplicate image metadata passed provisioning" "${mismatch_out}"
fi
[[ "$(grep -c '^image\.sysdir\.1=' "${state}/avds/${PHONE_AVD}/config.ini")" == "2" ]] || \
  fail "duplicate AVD image metadata was replaced" "${mismatch_out}"
[[ ! -s "${state}/avd-operations" ]] || fail "duplicate AVD image refusal mutated state" "${mismatch_out}"

reset_avd "${PHONE_AVD}" "${target_image}" 0
"${REPO_ROOT}/scripts/emulator.sh" create phone >/dev/null 2>&1 || \
  fail "matching canonical AVD was rejected"
[[ "$(avd_image_for_name "${PHONE_AVD}")" == "${target_image}" ]] || \
  fail "matching AVD idempotence changed its image"
[[ ! -s "${state}/avd-operations" ]] || fail "matching AVD idempotence mutated state"

custom_avd="putio-phone-recovery-test"
reset_avd "${custom_avd}" "${non_play_image}" 0
custom_out="${tmpdir}/custom-mismatch.log"
if "${REPO_ROOT}/scripts/emulator.sh" create phone --name "${custom_avd}" >"${custom_out}" 2>&1; then
  fail "mismatched custom AVD passed provisioning" "${custom_out}"
fi
[[ "$(avd_image_for_name "${custom_avd}")" == "${non_play_image}" ]] || \
  fail "custom AVD mismatch changed its registration" "${custom_out}"
[[ ! -s "${state}/avd-operations" ]] || fail "custom AVD mismatch mutated state" "${custom_out}"
grep -Fq "explicitly run scripts/emulator.sh stop phone --name ${custom_avd}, then scripts/emulator.sh delete phone --name ${custom_avd}, then scripts/emulator.sh create phone --name ${custom_avd}" \
  "${custom_out}" || fail "custom AVD mismatch targeted the wrong recovery AVD" "${custom_out}"

reset_avd "${custom_avd}" "${target_image}" 1
"${REPO_ROOT}/scripts/emulator.sh" stop phone --name "${custom_avd}" >/dev/null 2>&1 || \
  fail "named AVD recovery stop failed"
[[ "$(<"${state}/running")" == "0" ]] || fail "named AVD recovery stop left it running"

reset_avd "${PHONE_AVD}" "${non_play_image}" 0
reset_runtime
if "${REPO_ROOT}/scripts/emulator.sh" boot phone --headless >/dev/null 2>&1; then
  fail "same-API non-Play phone image passed boot readiness"
fi
[[ "$(<"${state}/running")" == "0" ]] || fail "image mismatch started an emulator"
grep -q '^start-server$' "${state}/adb-calls" && fail "image mismatch reached adb startup"

reset_runtime
prepare_device emulator-5554 phone >/dev/null 2>&1 || fail "valid phone runtime was rejected"

for running in 0 1; do
  reset_avd "${PHONE_AVD}" "${target_image}" "${running}"
  reset_runtime
  printf '1\n' > "${state}/api-query-failures"
  "${REPO_ROOT}/scripts/emulator.sh" boot phone --headless >"${tmpdir}/api-retry.log" 2>&1 || \
    fail "transient API read failure did not recover within the boot budget (preexisting=${running})" "${tmpdir}/api-retry.log"
  [[ "$(grep -c 'getprop ro.build.version.sdk$' "${state}/adb-calls")" == "2" ]] || \
    fail "API recovery did not retry exactly once" "${tmpdir}/api-retry.log"
  [[ "$(<"${state}/running")" == "1" ]] || fail "API recovery stopped the emulator" "${tmpdir}/api-retry.log"
  grep -q " emu kill" "${state}/adb-calls" && fail "API recovery killed the emulator" "${tmpdir}/api-retry.log"
  "${REPO_ROOT}/scripts/emulator.sh" stop phone >/dev/null 2>&1
  [[ ! -f "${state}/emulator-pid" ]] || fail "fake emulator did not finish stopping"
done

reset_avd "${PHONE_AVD}" "${target_image}" 1
reset_runtime
printf '0\n' > "${state}/api-query-succeeds"
"${REPO_ROOT}/scripts/emulator.sh" boot phone --headless >"${tmpdir}/api-interrupt.log" 2>&1 &
retry_pid=$!
for (( attempt=0; attempt<200; attempt++ )); do
  grep -q 'getprop ro.build.version.sdk$' "${state}/adb-calls" && break
  sleep 0.02
done
retry_started="$(grep -c 'getprop ro.build.version.sdk$' "${state}/adb-calls" || true)"
retry_interrupted="$(date +%s)"
kill -TERM "${retry_pid}" 2>/dev/null || true
retry_code=0
wait "${retry_pid}" || retry_code=$?
[[ "${retry_started}" != "0" ]] || fail "cancellation never reached API retry" "${tmpdir}/api-interrupt.log"
[[ "${retry_code}" == "143" ]] || fail "API retry cancellation returned ${retry_code}" "${tmpdir}/api-interrupt.log"
(( $(date +%s) - retry_interrupted <= 5 )) || fail "API retry cancellation did not return promptly" "${tmpdir}/api-interrupt.log"
[[ "$(<"${state}/running")" == "1" ]] || fail "API retry cancellation stopped reused state" "${tmpdir}/api-interrupt.log"
grep -q " emu kill" "${state}/adb-calls" && fail "API retry cancellation killed reused state" "${tmpdir}/api-interrupt.log"

runtime_out="${tmpdir}/runtime-readiness.log"
reset_runtime
printf '0\n' > "${state}/api-query-succeeds"
api_started="$(date +%s)"
if (prepare_device emulator-5554 phone "${PHONE_AVD}" "$(( api_started + 3 ))") >"${runtime_out}" 2>&1; then
  fail "permanent API transport failure passed readiness" "${runtime_out}"
fi
api_elapsed=$(( $(date +%s) - api_started ))
(( api_elapsed >= 3 && api_elapsed <= 5 )) || fail "API retry did not honor its existing deadline (${api_elapsed}s)" "${runtime_out}"
(( $(grep -c 'getprop ro.build.version.sdk$' "${state}/adb-calls") >= 1 )) || fail "API transport failure was not attempted (setup may use the budget before a second read)" "${runtime_out}"
grep -q "before the boot deadline" "${runtime_out}" || fail "API exhaustion omitted its deadline diagnostic" "${runtime_out}"
grep -q "pm path" "${state}/adb-calls" && fail "API exhaustion reached Chrome preparation" "${runtime_out}"

expect_readiness_refusal() {
  local label="$1" failing_query="$2" not_reached="$3" recovery="$4"
  shift 4
  reset_runtime "$@"
  [[ -z "${failing_query}" ]] || printf '0\n' > "${state}/${failing_query}"
  if (prepare_device emulator-5554 phone) >"${runtime_out}" 2>&1; then
    fail "${label} passed readiness" "${runtime_out}"
  fi
  if [[ -n "${not_reached}" ]] && grep -q -- "${not_reached}" "${state}/adb-calls"; then
    fail "${label} reached ${not_reached}" "${runtime_out}"
  fi
  if [[ "${recovery}" == "1" ]] && ! grep -Fq "${serial_recovery}" "${runtime_out}"; then
    fail "${label} omitted its recovery command" "${runtime_out}"
  fi
}
expect_readiness_refusal "failed API query" api-query-succeeds "" 1
expect_readiness_refusal "missing Chrome" "" add-role-holder 1 37 0
expect_readiness_refusal "regex-like browser role holder" "" query-services 0 37 1 1 comxandroid.chrome
expect_readiness_refusal "multiple browser role holders" "" query-services 0 37 1 1 $'com.android.chrome\ncom.example.browser'
expect_readiness_refusal "failed browser role query" role-query-succeeds "" 1
expect_readiness_refusal "missing Auth Tab service" "" "" 0 37 1 1 com.android.chrome ""
expect_readiness_refusal "failed Auth Tab service query" auth-tab-query-succeeds " install " 1
expect_readiness_refusal "failed browser role assignment" "" query-services 0 37 1 0
expect_readiness_refusal "wrong Auth Tab provider" "" " install " 0 37 1 1 com.android.chrome com.example.browser

reset_runtime
printf '0\n' > "${state}/version-query-succeeds"
prepare_device emulator-5554 phone >"${runtime_out}" 2>&1 || \
  fail "failed Chrome version query rejected a ready runtime" "${runtime_out}"
grep -Fq "Chrome unknown" "${runtime_out}" || fail "failed Chrome version query was not logged as unknown" "${runtime_out}"

reset_runtime 36
if (prepare_device emulator-5554 phone "${PHONE_AVD}" "$(( $(date +%s) + 30 ))") >/dev/null 2>&1; then
  fail "wrong API level passed readiness"
fi
[[ "$(grep -c 'getprop ro.build.version.sdk$' "${state}/adb-calls")" == "1" ]] || fail "API mismatch was retried"
grep -q "pm path" "${state}/adb-calls" && fail "wrong API level reached Chrome preparation"

tv_target_image="system-images;android-36;android-tv;$(sdk_arch)"
mkdir -p "${fake_sdk}/$(tr ';' '/' <<<"${tv_target_image}")"

reset_avd "${PHONE_AVD}" "${target_image}" 1
reset_runtime 37 1 1 com.android.chrome com.example.browser
if "${REPO_ROOT}/scripts/emulator.sh" boot phone --headless >/dev/null 2>&1; then
  fail "emulator.sh accepted a reused phone without Chrome Auth Tab support"
fi
[[ "$(<"${state}/running")" == "1" ]] || fail "reuse readiness failure stopped a reused emulator"
grep -q " emu kill" "${state}/adb-calls" && fail "reuse readiness failure killed a reused emulator"

prove_out="${tmpdir}/prove-negative.log"
fake_apk="${tmpdir}/app.apk"
: > "${fake_apk}"
: > "${state}/adb-calls"
if PUTIO_PROVE_APK="${fake_apk}" "${REPO_ROOT}/scripts/prove.sh" mobile --skip-build >"${prove_out}" 2>&1; then
  fail "prove.sh still accepted mobile flavor" "${prove_out}"
fi
grep -Fq "verifyCiPhoneLaunchProof" "${prove_out}" || fail "mobile refusal omitted GMD replacement command" "${prove_out}"
[[ ! -s "${state}/adb-calls" ]] || fail "mobile refusal touched adb" "${prove_out}"

mkdir -p "${tmpdir}/bin"
cat > "${tmpdir}/bin/putemu" <<'EOF'
#!/usr/bin/env bash
[[ "$1" == "--version" ]] || exit 1
echo "putemu 0.11.0"
EOF
chmod +x "${tmpdir}/bin/putemu"
for app in mobile tv; do
  if PATH="${tmpdir}/bin:${PATH}" "${REPO_ROOT}/scripts/prove.sh" "${app}" --putemu --keep >"${prove_out}" 2>&1; then
    fail "putemu proof accepted --keep" "${prove_out}"
  fi
  grep -Fq "ephemeral AVD" "${prove_out}" || fail "putemu proof did not require a disposable AVD" "${prove_out}"
  [[ ! -s "${state}/adb-calls" ]] || fail "putemu refusal touched adb" "${prove_out}"
done

proof_repo="${tmpdir}/proof-repo"
mkdir -p "${proof_repo}/scripts"
cp "${REPO_ROOT}/scripts/"{prove,emulator,lib}.sh "${proof_repo}/scripts/"
if PATH="${tmpdir}/bin:${PATH}" "${proof_repo}/scripts/prove.sh" tv --putemu --skip-build >"${prove_out}" 2>&1; then
  fail "putemu proof accepted a missing APK" "${prove_out}"
fi
grep -Fq -- "--skip-build but no APK" "${prove_out}" || fail "newer putemu did not reach APK checks" "${prove_out}"
[[ ! -s "${state}/adb-calls" ]] || fail "missing APK proof touched adb" "${prove_out}"
cat > "${proof_repo}/gradlew" <<'EOF'
#!/usr/bin/env bash
[[ "$1" == "-q" && "$2" == ":${PROOF_APP}:assembleProductionDebug" && "$3" == "${2}AndroidTest" ]]
EOF
chmod +x "${proof_repo}/gradlew"
for app in mobile tv; do
  apk_dir="${proof_repo}/${app}/build/outputs/apk/production/debug"
  mkdir -p "${apk_dir}"
  : > "${apk_dir}/${app}-production-debug.apk"
  for mode in build skip; do
    flags=()
    if [[ "${mode}" == skip ]]; then flags+=(--skip-build); fi
    if PATH="${tmpdir}/bin:${PATH}" PROOF_APP="${app}" "${proof_repo}/scripts/prove.sh" \
      "${app}" --putemu ${flags[@]+"${flags[@]}"} >"${prove_out}" 2>&1; then
      fail "putemu proof accepted a missing test APK" "${prove_out}"
    fi
    grep -Fq "missing test APK" "${prove_out}" || fail "putemu proof missed the test APK preflight" "${prove_out}"
    if grep -Fq "creating ephemeral AVD" "${prove_out}"; then fail "missing test APK reached AVD creation"; fi
    [[ ! -s "${state}/adb-calls" ]] || fail "missing test APK proof touched adb" "${prove_out}"
  done
done
cat > "${proof_repo}/gradlew" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
[[ "$#" == 2 && "$1" == ":tv:verifyLaunchProof" &&
  "$2" == "-Pandroid.testInstrumentationRunnerArguments.class=io.putdotio.android.LaunchSmokeTest" ]] || {
  echo "unscoped instrumentation would run opt-in feature suites" >&2
  exit 1
}
echo "selected LaunchSmokeTest" >> "${FAKE_STATE_DIR}/proof-selection"
echo "stopping after selected instrumentation boundary" >&2
exit 1
EOF
chmod +x "${proof_repo}/gradlew"
reset_avd "${TV_AVD}" "${tv_target_image}" 1
reset_runtime
if PUTIO_PROVE_APK="${fake_apk}" "${proof_repo}/scripts/prove.sh" tv --skip-build >"${prove_out}" 2>&1; then
  fail "tv launch proof ignored its failed instrumentation gate" "${prove_out}"
fi
[[ -f "${state}/proof-selection" ]] || fail "tv launch proof did not select only LaunchSmokeTest" "${prove_out}"
[[ "$(wc -l < "${state}/proof-selection" | tr -d ' ')" == "1" ]] || fail "non-render failure retried instrumentation" "${prove_out}"
[[ "$(<"${state}/running")" == "1" ]] || fail "tv launch-proof failure stopped a reused emulator" "${prove_out}"
grep -q '^PROOF FAIL tv$' "${prove_out}" || fail "tv launch-proof failure omitted its failure marker" "${prove_out}"

reset_avd "${PHONE_AVD}" "${target_image}" 0
reset_runtime 37 1 1 com.android.chrome com.example.browser
if "${REPO_ROOT}/scripts/emulator.sh" boot phone --headless >/dev/null 2>&1; then
  fail "fresh boot accepted a phone without Chrome Auth Tab support"
fi
[[ "$(<"${state}/running")" == "0" ]] || fail "fresh readiness failure leaked its emulator"

reset_avd "${TV_AVD}" "${tv_target_image}" 0
reset_runtime
if PUTIO_PROVE_FAIL_AT=after-boot PUTIO_PROVE_APK="${fake_apk}" "${REPO_ROOT}/scripts/prove.sh" tv --skip-build --ephemeral >"${prove_out}" 2>&1; then
  fail "ephemeral tv proof accepted injected failure" "${prove_out}"
fi
grep -qx 'INJECTED_FAILURE after-boot' "${prove_out}" || fail "ephemeral tv proof omitted injected failure" "${prove_out}"
grep -q '^PROOF FAIL tv$' "${prove_out}" || fail "ephemeral tv proof omitted its failure marker" "${prove_out}"
[[ "$(<"${state}/running")" == "0" ]] || fail "ephemeral tv failure leaked its emulator" "${prove_out}"
if grep -q . < <(find "${state}/avds" -mindepth 1 -maxdepth 1 -type d -name 'putio-tv-eph-*'); then
  fail "ephemeral tv failure leaked its AVD registration" "${prove_out}"
fi

reset_avd "${PHONE_AVD}" "${legacy_image}" 0
provision_out="${tmpdir}/provision.log"
if (provision_avds) >"${provision_out}" 2>&1; then
  fail "provisioning passed with a mismatched phone AVD" "${provision_out}"
fi
[[ "$(avd_image_for_name "${TV_AVD}")" == "${tv_target_image}" ]] || \
  fail "a mismatched phone AVD blocked TV AVD creation" "${provision_out}"
[[ "$(avd_image_for_name "${PHONE_AVD}")" == "${legacy_image}" ]] || \
  fail "provisioning replaced a mismatched phone AVD" "${provision_out}"
[[ "$(<"${state}/avd-operations")" == "create:${TV_AVD}:${tv_target_image}" ]] || \
  fail "provisioning performed unexpected AVD operations" "${provision_out}"
grep -Fq "${phone_recovery}" "${provision_out}" || fail "provisioning omitted the phone recovery command" "${provision_out}"
grep -Fq "AVD provisioning failed for: phone" "${provision_out}" || \
  fail "provisioning did not name the refused profile" "${provision_out}"

: > "${state}/avd-operations"
"${REPO_ROOT}/scripts/emulator.sh" delete phone >/dev/null 2>&1 || fail "could not delete the mismatched phone AVD"
: > "${state}/avd-operations"
(provision_avds) >"${provision_out}" 2>&1 || fail "provisioning failed after the phone AVD was recovered" "${provision_out}"
[[ "$(<"${state}/avd-operations")" == "create:${PHONE_AVD}:${target_image}" ]] || \
  fail "recovered provisioning touched the existing TV AVD" "${provision_out}"

google_tv_target_image="system-images;android-36;google-tv;$(sdk_arch)"
reset_avd "${PHONE_AVD}" "${target_image}" 0
google_tv_out="${tmpdir}/google-tv.log"
if "${REPO_ROOT}/scripts/emulator.sh" create google-tv >"${google_tv_out}" 2>&1; then
  fail "Google TV AVD was created without its system image" "${google_tv_out}"
fi
grep -Fq "system image ${google_tv_target_image} not installed; run scripts/bootstrap.sh --google-tv" \
  "${google_tv_out}" || fail "missing Google TV image omitted the opt-in bootstrap command" "${google_tv_out}"
[[ ! -s "${state}/avd-operations" ]] || fail "missing Google TV image mutated state" "${google_tv_out}"

mkdir -p "${fake_sdk}/$(tr ';' '/' <<<"${google_tv_target_image}")"
(provision_avds) >"${provision_out}" 2>&1 || fail "default provisioning failed" "${provision_out}"
[[ "$(<"${state}/avd-operations")" == "create:${TV_AVD}:${tv_target_image}" ]] || \
  fail "default provisioning did not keep to the phone and TV AVDs" "${provision_out}"

: > "${state}/avd-operations"
(provision_avds phone tv google-tv) >"${provision_out}" 2>&1 || \
  fail "opt-in provisioning failed" "${provision_out}"
[[ "$(<"${state}/avd-operations")" == "create:${GOOGLE_TV_AVD}:${google_tv_target_image}" ]] || \
  fail "opt-in provisioning did not create only the Google TV AVD" "${provision_out}"
[[ "$(avd_image_for_name "${GOOGLE_TV_AVD}")" == "${google_tv_target_image}" ]] || \
  fail "Google TV AVD did not use the pinned Google TV image" "${provision_out}"

reset_avd "${GOOGLE_TV_AVD}" "${tv_target_image}" 0
if "${REPO_ROOT}/scripts/emulator.sh" create google-tv >"${google_tv_out}" 2>&1; then
  fail "mismatched Google TV AVD was replaced" "${google_tv_out}"
fi
grep -Fq "explicitly run scripts/emulator.sh stop google-tv, then scripts/emulator.sh delete google-tv, then scripts/bootstrap.sh --google-tv" \
  "${google_tv_out}" || fail "mismatched Google TV AVD omitted its opt-in recovery command" "${google_tv_out}"
[[ ! -s "${state}/avd-operations" ]] || fail "mismatched Google TV AVD refusal mutated state" "${google_tv_out}"

reset_avd "${GOOGLE_TV_AVD}" "${google_tv_target_image}" 0
reset_runtime
google_tv_serial="$(PUTIO_EMULATOR_BOOT_TIMEOUT=10 "${REPO_ROOT}/scripts/emulator.sh" boot google-tv --headless 2>"${google_tv_out}")" || \
  fail "Google TV AVD did not boot" "${google_tv_out}"
[[ "${google_tv_serial}" == "emulator-5554" ]] || fail "Google TV boot printed '${google_tv_serial}'" "${google_tv_out}"
[[ "$(<"${state}/name")" == "${GOOGLE_TV_AVD}" ]] || fail "Google TV boot started the wrong AVD" "${google_tv_out}"
[[ "$(<"${state}/running")" == "1" ]] || fail "Google TV boot returned before its emulator was running" "${google_tv_out}"
if grep -Eq 'ro\.build\.version\.sdk|com\.android\.chrome' "${state}/adb-calls"; then
  fail "Google TV boot ran phone readiness checks" "${google_tv_out}"
fi
"${REPO_ROOT}/scripts/emulator.sh" stop google-tv >/dev/null 2>&1 || fail "could not stop the Google TV emulator"
[[ "$(<"${state}/running")" == "0" ]] || fail "Google TV stop left its emulator running"

[[ ! -f "${state}/emulator-pid" ]] || fail "fake Google TV emulator did not finish stopping"
printf '5554\n' > "${state}/listening-ports"
google_tv_serial="$(PUTIO_EMULATOR_BOOT_TIMEOUT=10 "${REPO_ROOT}/scripts/emulator.sh" boot google-tv --headless 2>"${google_tv_out}")" || \
  fail "Google TV AVD did not boot beside a busy console port" "${google_tv_out}"
[[ "${google_tv_serial}" == "emulator-5556" && "$(<"${state}/port")" == "5556" ]] || \
  fail "busy console port 5554 was not skipped (printed '${google_tv_serial}')" "${google_tv_out}"
[[ "$(<"${state}/running")" == "1" ]] || fail "Google TV boot returned before its emulator on port 5556 was running" "${google_tv_out}"
"${REPO_ROOT}/scripts/emulator.sh" stop google-tv >/dev/null 2>&1 || fail "could not stop the Google TV emulator"
[[ "$(<"${state}/running")" == "0" ]] || fail "Google TV stop missed the emulator on port 5556"

echo "emulator contract tests passed"
