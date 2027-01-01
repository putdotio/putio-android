#!/usr/bin/env bash
# One-command TV launch proof: boot emulator, install the debug APK, run the
# instrumented smoke test (LaunchSmokeTest via connectedAndroidTest), capture
# evidence, tear down. Mobile launch proof uses :mobile:verifyCiPhoneLaunchProof.
#
#   scripts/prove.sh tv [flags]
#   scripts/prove.sh <mobile|tv> --putemu [--skip-build] [--window]
#
# Flags:
#   --putemu        run the offline Files proof on a new, disposable emulator
#   --record        also capture a screen recording (default: screenshot only)
#   --seconds N     recording length (default 10)
#   --keep          leave the emulator running after the proof
#   --ephemeral     create a throwaway AVD for this run and delete it after
#   --window        show the emulator window (default: headless)
#   --skip-build    skip the explicit assemble (connectedAndroidTest still
#                   builds incrementally)
#
# Exit codes: 0 proof passed · 1 proof failed · 64 usage · 70 cleanup failed
# · 130/143 interrupted by SIGINT/SIGTERM (after stopping owned emulators)
#
# Ownership contract:
#   - A running emulator for the target AVD is reused and never stopped.
#   - An emulator booted by this invocation is stopped by exact serial on
#     completion, failure, SIGINT, and SIGTERM, and its absence from
#     `adb devices` is confirmed before exit (cleanup failure exits 70).
#   - AVD registrations are deleted only when created here via --ephemeral.
#
# Machine-readable stdout markers: BOOTED <serial>, EVIDENCE <path>,
# PROOF PASS|FAIL <flavor>.
#
# Test hooks: PUTIO_PROVE_FAIL_AT=after-boot|after-install injects a failure
# at that stage; PUTIO_PROVE_APK supplies a disposable package path for the
# isolated pre-install contract tests. Neither belongs in normal proof runs.
# Injection prints INJECTED_FAILURE <stage> before failing.

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

require_putemu() {
  local min="$1" output version
  output="$(putemu --version 2>&1)" || { echo "putemu ${min} or newer required: ${output:-putemu not found}" >&2; return 1; }
  version="${output#putemu }"
  if [ "$output" = "$version" ] || ! awk -v min="$min" -v found="$version" 'BEGIN { if (found !~ /^[0-9]+\.[0-9]+\.[0-9]+$/) exit 1; split(min, m, "."); split(found, v, "."); exit !(v[1]+0 > m[1]+0 || (v[1]+0 == m[1]+0 && (v[2]+0 > m[2]+0 || (v[2]+0 == m[2]+0 && v[3]+0 >= m[3]+0)))) }'; then
    echo "putemu ${min} or newer required; found ${output:-nothing}" >&2
    return 1
  fi
}

FLAVOR="${1:-}"; shift || { print_usage "${BASH_SOURCE[0]}"; exit 64; }
PUTEMU=0
if [[ "${1:-}" == "--putemu" ]]; then
  PUTEMU=1
  shift
fi
case "${FLAVOR}" in
  mobile)
    [[ "${PUTEMU}" == 1 ]] || die "mobile launch proof moved to Gradle Managed Device: ./gradlew :mobile:verifyCiPhoneLaunchProof -Pandroid.testInstrumentationRunnerArguments.class=io.putdotio.android.LaunchSmokeTest -Pandroid.testoptions.manageddevices.emulator.gpu=swiftshader"
    PROFILE="phone"
    APP_ID="io.put.putio.mobile.debug"
    ;;
  tv)
    PROFILE="tv"
    APP_ID="io.put.putio.debug"
    ;;
  *) die "unknown flavor '${FLAVOR}' (expected tv or mobile --putemu)" ;;
esac
GRADLE_TASK=":${FLAVOR}:assembleProductionDebug"
APK="${PUTIO_PROVE_APK:-${REPO_ROOT}/${FLAVOR}/build/outputs/apk/production/debug/${FLAVOR}-production-debug.apk}"

require_sdk_root

RECORD=0
RECORD_SECONDS=10
KEEP=0
EPHEMERAL="${PUTEMU}"
HEADLESS=1
SKIP_BUILD=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --record) RECORD=1 ;;
    --seconds) RECORD_SECONDS="${2:?--seconds requires a value}"; shift ;;
    --keep) KEEP=1 ;;
    --ephemeral) EPHEMERAL=1 ;;
    --window) HEADLESS=0 ;;
    --skip-build) SKIP_BUILD=1 ;;
    *) die "unknown argument: $1" ;;
  esac
  shift
done

if [[ "${PUTEMU}" == 1 ]]; then
  [[ "${RECORD}" == 0 && -z "${PUTIO_PROVE_APK:-}" ]] || die "--putemu requires the debug build without recording"
  PUTEMU_MIN="$(tr -d '[:space:]' < "${REPO_ROOT}/.putemu-version")"
  [[ -n "${PUTEMU_MIN}" ]] || die ".putemu-version is empty"
  require_putemu "${PUTEMU_MIN}" || exit 1
fi
if [[ "${KEEP}" == "1" && "${EPHEMERAL}" == "1" ]]; then
  die "--keep and --ephemeral conflict: an ephemeral AVD is always deleted"
fi

command -v ffprobe >/dev/null 2>&1 || die "ffprobe not found; run scripts/bootstrap.sh (installs ffmpeg)"

OWNED=0
CREATED_EPHEMERAL=0
SERIAL=""
BOOT_STATE=""
BOOT_PID=""
PROOF_OK=0

COMPONENT="${APP_ID}/io.putdotio.android.MainActivity"

AVD_NAME="$(avd_name_for "${PROFILE}")"
if [[ "${EPHEMERAL}" == "1" ]]; then
  AVD_NAME="putio-${PROFILE}-eph-$(date +%s)-$$"
fi

fail_marker() { echo "PROOF FAIL ${FLAVOR}"; }

SIGNAL_CODE=""

cleanup() {
  local code=$?
  # SAFETY: $? in a signal trap may be 0; an interrupted run never reports success.
  if [[ -n "${SIGNAL_CODE}" ]]; then code="${SIGNAL_CODE}"; fi
  trap - EXIT INT TERM
  local cleanup_failed=0
  if [[ -n "${rec_pid:-}" ]] && kill -0 "${rec_pid}" 2>/dev/null; then
    kill "${rec_pid}" 2>/dev/null || true
    wait "${rec_pid}" 2>/dev/null || true
  fi
  # SAFETY: the boot state file claims an emulator spawned during an interrupted handoff.
  if [[ "${OWNED}" != "1" && -n "${BOOT_STATE:-}" && -s "${BOOT_STATE}" ]]; then
    SERIAL="$(awk '{print $1}' "${BOOT_STATE}")"
    BOOT_PID="$(awk '{print $2}' "${BOOT_STATE}")"
    OWNED=1
  fi
  # SAFETY: a dead spawned pid makes the serial not ours; it must still leave adb before success.
  if [[ "${OWNED}" == "1" && -n "${BOOT_PID:-}" ]] && ! kill -0 "${BOOT_PID}" 2>/dev/null; then
    log "owned emulator process ${BOOT_PID} already exited; ${SERIAL} not ours to stop"
    OWNED=0
    if ! wait_serial_gone "${SERIAL}" 15; then
      state="$("${ADB}" devices 2>/dev/null | awk -v s="${SERIAL}" '$1 == s {print $2}')"
      if [[ "${state}" == "device" ]]; then
        log "${SERIAL} now serves another invocation; leaving it"
      else
        log "ERROR: dead emulator ${SERIAL} still listed (${state:-absent?}) in adb devices"
        cleanup_failed=1
      fi
    fi
  fi
  rm -f "${rec_out:-}" "${BOOT_STATE:-}" "${smoke_out:-}"
  if [[ "${KEEP}" == "1" && "${code}" -eq 0 ]]; then
    log "--keep: leaving ${SERIAL:-<none>} running"
  else
    if [[ "${KEEP}" == "1" ]]; then
      log "--keep ignored: proof did not succeed (exit ${code}); cleaning up"
    fi
    if [[ "${OWNED}" == "1" && -n "${SERIAL}" ]]; then
      serial_avd="$("${ADB}" -s "${SERIAL}" emu avd name 2>/dev/null | head -1 | tr -d '\r' || true)"
      if [[ -n "${serial_avd}" && "${serial_avd}" != "${AVD_NAME}" ]]; then
        log "ERROR: owned serial ${SERIAL} answers for AVD ${serial_avd}, not ${AVD_NAME}; refusing to stop it"
        cleanup_failed=1
      else
        log "stopping owned emulator ${SERIAL}"
        "${ADB}" -s "${SERIAL}" emu kill >/dev/null 2>&1 || true
        if ! wait_serial_gone "${SERIAL}" 30; then
          log "ERROR: owned emulator ${SERIAL} still in adb devices after cleanup"
          cleanup_failed=1
        else
          log "owned emulator ${SERIAL} confirmed gone"
        fi
      fi
    fi
    if [[ "${CREATED_EPHEMERAL}" == "1" ]]; then
      log "deleting ephemeral AVD ${AVD_NAME}"
      "${AVDMANAGER}" delete avd --name "${AVD_NAME}" >/dev/null 2>&1 || cleanup_failed=1
    fi
  fi
  # SAFETY: print the PROOF marker only after teardown, so stdout never holds both PASS and FAIL.
  if [[ "${cleanup_failed}" == "1" ]]; then
    fail_marker
    exit 70
  fi
  if [[ "${code}" -eq 0 && "${PROOF_OK}" == "1" ]]; then
    echo "PROOF PASS ${FLAVOR}"
    exit 0
  fi
  fail_marker
  [[ "${code}" -ne 0 ]] || code=1
  exit "${code}"
}
trap cleanup EXIT
trap 'SIGNAL_CODE=130 cleanup' INT
trap 'SIGNAL_CODE=143 cleanup' TERM

if [[ "${SKIP_BUILD}" == "1" ]]; then
  [[ -f "${APK}" ]] || die "--skip-build but no APK at ${APK}"
else
  log "building ${GRADLE_TASK}"
  tasks=("${GRADLE_TASK}")
  if [[ "${PUTEMU}" == 1 ]]; then tasks+=("${GRADLE_TASK}AndroidTest"); fi
  (cd "${REPO_ROOT}" && ./gradlew -q "${tasks[@]}")
  [[ -f "${APK}" ]] || die "build succeeded but APK missing at ${APK}"
fi

if [[ "${PUTEMU}" == 1 ]]; then
  test_apk="${REPO_ROOT}/${FLAVOR}/build/outputs/apk/androidTest/production/debug/${FLAVOR}-production-debug-androidTest.apk"
  [[ -f "${test_apk}" ]] || die "missing test APK at ${test_apk}; build with :${FLAVOR}:assembleProductionDebugAndroidTest"
fi

if [[ "${EPHEMERAL}" == "1" ]]; then
  if avd_registered "${AVD_NAME}"; then die "refusing an existing ephemeral AVD"; fi
  log "creating ephemeral AVD ${AVD_NAME}"
  "${REPO_ROOT}/scripts/emulator.sh" create "${PROFILE}" --name "${AVD_NAME}"
  CREATED_EPHEMERAL=1
fi

boot_flags=()
[[ "${HEADLESS}" == "1" ]] && boot_flags+=(--headless)
BOOT_STATE="$(mktemp)"
SERIAL="$(PUTIO_BOOT_STATE_FILE="${BOOT_STATE}" "${REPO_ROOT}/scripts/emulator.sh" boot "${PROFILE}" --name "${AVD_NAME}" ${boot_flags[@]+"${boot_flags[@]}"} | tail -1)"
[[ "${SERIAL}" == emulator-* ]] || die "emulator boot did not return a serial (got '${SERIAL}')"
if [[ -s "${BOOT_STATE}" ]]; then
  OWNED=1
  BOOT_PID="$(awk '{print $2}' "${BOOT_STATE}")"
else
  log "reusing running emulator ${SERIAL} (not owned; will not be stopped)"
fi
rm -f "${BOOT_STATE}"; BOOT_STATE=""
echo "BOOTED ${SERIAL}"

if [[ "${PUTIO_PROVE_FAIL_AT:-}" == "after-boot" ]]; then
  echo "INJECTED_FAILURE after-boot"
  die "injected failure: after-boot"
fi

if [[ "${PUTEMU}" == 1 ]]; then
  [[ "${OWNED}" == 1 ]] || die "putemu requires an owned emulator"
  "${ADB}" -s "${SERIAL}" install -t "${APK}"
  "${ADB}" -s "${SERIAL}" install -t "${test_apk}"
  python3 -B "${REPO_ROOT}/scripts/prove_putemu.py" "${ADB}" "${SERIAL}" "${APP_ID}"
  PROOF_OK=1
  exit 0
fi

log "installing ${APK##*/} on ${SERIAL}"
install_out="$("${ADB}" -s "${SERIAL}" install -r "${APK}" 2>&1)" || die "install failed: ${install_out}"

if [[ "${PUTIO_PROVE_FAIL_AT:-}" == "after-install" ]]; then
  echo "INJECTED_FAILURE after-install"
  die "injected failure: after-install"
fi

rec_pid=""
rec_out=""

CONNECTED_TASK=":${FLAVOR}:verifyLaunchProof"

smoke_out="$(mktemp)"

run_smoke_test() {
  (cd "${REPO_ROOT}" && ANDROID_SERIAL="${SERIAL}" ./gradlew "${CONNECTED_TASK}" \
    -Pandroid.testInstrumentationRunnerArguments.class=io.putdotio.android.LaunchSmokeTest) >"${smoke_out}" 2>&1
}

black_render_failure() {
  grep -q "screen is effectively black" "${smoke_out}" 2>/dev/null || \
    grep -rq "screen is effectively black" "${REPO_ROOT}/${FLAVOR}/build/outputs/androidTest-results" 2>/dev/null
}

# SAFETY: stale results from an earlier run must not classify this run's failure.
rm -rf "${REPO_ROOT}/${FLAVOR}/build/outputs/androidTest-results"

log "running instrumented launch proof (${CONNECTED_TASK}) on ${SERIAL}"
if ! run_smoke_test; then
  if black_render_failure; then
    log "black-render assertion failed; settling 10s and retrying once"
    sleep 10
    run_smoke_test || { tail -30 "${smoke_out}" >&2; die "instrumented launch proof failed twice; see ${FLAVOR}/build/reports/androidTests"; }
  else
    tail -30 "${smoke_out}" >&2
    die "instrumented launch proof failed (not a render flake); see ${FLAVOR}/build/reports/androidTests"
  fi
fi
rm -f "${smoke_out}"; smoke_out=""
log "instrumented launch proof passed"

# SAFETY: luma gates miss a crash into a bright dialog; check app health around every capture.
evidence_launch_healthy() {
  local resumed crash_log anr_log crashes anrs
  resumed="$("${ADB}" -s "${SERIAL}" shell dumpsys activity activities 2>/dev/null | grep -E 'topResumedActivity|ResumedActivity' | head -2 || true)"
  grep -qF "${APP_ID}" <<<"${resumed}" || { log "evidence launch not top-resumed"; return 1; }
  crash_log="$("${ADB}" -s "${SERIAL}" logcat -b crash -d 2>/dev/null)" || { log "crash buffer query failed"; return 1; }
  crashes="$(grep -F "${APP_ID}" <<<"${crash_log}" || true)"
  [[ -z "${crashes}" ]] || { log "evidence launch crashed: $(head -1 <<<"${crashes}")"; return 1; }
  anr_log="$("${ADB}" -s "${SERIAL}" logcat -b main -b system -d 2>/dev/null)" || { log "logcat query failed"; return 1; }
  anrs="$(grep -F "ANR in ${APP_ID}" <<<"${anr_log}" || true)"
  [[ -z "${anrs}" ]] || { log "evidence launch ANRed: $(head -1 <<<"${anrs}")"; return 1; }
}

evidence_launch() {
  install_out="$("${ADB}" -s "${SERIAL}" install -r "${APK}" 2>&1)" || die "reinstall failed: ${install_out}"
  "${ADB}" -s "${SERIAL}" logcat -b crash -b main -b system -c || true
  "${ADB}" -s "${SERIAL}" shell am force-stop "${APP_ID}" >/dev/null 2>&1 || true
  start_out="$("${ADB}" -s "${SERIAL}" shell am start -W -n "${COMPONENT}" 2>&1)" || die "evidence launch failed: ${start_out}"
  sleep 3
  evidence_launch_healthy || die "evidence launch is not healthy"
}

log "launching ${COMPONENT} for evidence"
evidence_launch
if ! shot="$("${REPO_ROOT}/scripts/evidence.sh" screenshot --serial "${SERIAL}" --label "${FLAVOR}-launch")"; then
  log "evidence screenshot failed its gate; settling 10s and relaunching once"
  sleep 10
  evidence_launch
  shot="$("${REPO_ROOT}/scripts/evidence.sh" screenshot --serial "${SERIAL}" --label "${FLAVOR}-launch")" || \
    die "evidence screenshot failed its gate twice (quarantined in .evidence/)"
fi
if ! evidence_launch_healthy; then
  mv "${shot}" "${shot%.png}.unverified.png" 2>/dev/null || true
  die "evidence launch died during capture — screenshot quarantined as ${shot%.png}.unverified.png"
fi
echo "EVIDENCE ${shot}"

if [[ "${RECORD}" == "1" ]]; then
  # SAFETY: screenrecord gets frames only on content change, so record a cold relaunch.
  record_relaunch() {
    "${ADB}" -s "${SERIAL}" shell am force-stop "${APP_ID}" >/dev/null 2>&1 || true
    rec_out="$(mktemp)"
    "${REPO_ROOT}/scripts/evidence.sh" record --serial "${SERIAL}" --label "${FLAVOR}-launch" --seconds "${RECORD_SECONDS}" >"${rec_out}" 2>&1 &
    rec_pid=$!
    sleep 1
    start_out="$("${ADB}" -s "${SERIAL}" shell am start -W -n "${COMPONENT}" 2>&1)" || die "recorded relaunch failed: ${start_out}"
    if ! wait "${rec_pid}"; then
      log "recording capture output: $(cat "${rec_out}")"
      rm -f "${rec_out}"
      rec_pid=""
      return 1
    fi
    rec="$(tail -1 "${rec_out}")"
    rm -f "${rec_out}"
    rec_pid=""
  }

  log "recording a relaunch (${RECORD_SECONDS}s)"
  if ! record_relaunch; then
    log "recording cycle failed; retrying the full record+relaunch once"
    record_relaunch || die "recording capture failed twice"
  fi
  post_shot=""
  quarantine_rec() {
    mv "${rec}" "${rec%.mp4}.unverified.mp4" 2>/dev/null || true
    if [[ -n "${post_shot}" ]]; then
      mv "${post_shot}" "${post_shot%.png}.unverified.png" 2>/dev/null || true
    fi
    die "$1 — recording quarantined as ${rec%.mp4}.unverified.mp4"
  }
  evidence_launch_healthy || quarantine_rec "recorded relaunch is not healthy"
  post_shot="$("${REPO_ROOT}/scripts/evidence.sh" screenshot --serial "${SERIAL}" --label "${FLAVOR}-launch-after-record")" || \
    quarantine_rec "screen black or corrupt after recorded relaunch"
  evidence_launch_healthy || quarantine_rec "recorded relaunch died during capture"
  log "recorded relaunch rendered (${post_shot##*/})"
  echo "EVIDENCE ${rec}"
fi

PROOF_OK=1
