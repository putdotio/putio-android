#!/usr/bin/env bash
# Regenerates the TV or mobile app's baseline profile offline on a Gradle
# Managed Device or a specified emulator. `scripts/generate-baseline-profile.sh --help` documents it.

usage() {
  cat <<'EOF'
Usage: scripts/generate-baseline-profile.sh [tv|mobile] [<emulator-serial>]

Runs :tv:generateBaselineProfile (default) or :mobile:generateBaselineProfile
offline using the nonMinifiedRelease local HTTP fixture interceptor, and writes
the gitignored <app>/src/main/generated/baselineProfiles/ directory for local
release or nightly builds. Play Internal releases generate profiles in CI.
Requires no putio CLI, devs-auto account, or network access.

  tv|mobile         app target to regenerate (defaults to tv)
  emulator-serial   optional running emulator at API 34 or newer, e.g.
                    emulator-5554; omit to run on the module's Gradle Managed
                    Device

Exit codes: 0 generated · 1 failed · 64 usage
EOF
}

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then
  usage
  exit 0
fi

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

target="tv"
serial=""

if [[ $# -eq 0 ]]; then
  target="tv"
elif [[ $# -eq 1 ]]; then
  if [[ "$1" =~ ^emulator-[0-9]+$ ]]; then
    target="tv"
    serial="$1"
  else
    target="$1"
  fi
elif [[ $# -eq 2 ]]; then
  target="$1"
  serial="$2"
else
  usage >&2
  exit 64
fi

case "${target}" in
  tv)
    gradle_task=":tv:generateBaselineProfile"
    output_dir="tv/src/main/generated/baselineProfiles/"
    ;;
  mobile)
    gradle_task=":mobile:generateBaselineProfile"
    output_dir="mobile/src/main/generated/baselineProfiles/"
    ;;
  *)
    usage >&2
    exit 64
    ;;
esac

gradle_args=(-q)

if [[ -n "${serial}" ]]; then
  [[ "${serial}" =~ ^emulator-[0-9]+$ ]] || { usage >&2; exit 64; }
  require_sdk_root
  adb_() { "${ADB}" -s "${serial}" "$@"; }
  [[ "$(adb_ get-state 2>/dev/null)" == "device" ]] || die "${serial} is not running"
  sdk="$(adb_ shell getprop ro.build.version.sdk | tr -d '\r')"
  ((sdk >= 34)) || die "${serial} runs API ${sdk}; the generator needs API 34 or newer"
  gradle_args+=(
    -PputioBaselineProfileUseConnectedDevices=true
    -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
  )
fi

gradle_args+=("${gradle_task}")

build_log=""
trap 'rm -f ${build_log:+"${build_log}"}' EXIT
build_log="$(mktemp)"

if [[ -n "${serial}" ]]; then
  if ! ANDROID_SERIAL="${serial}" ./gradlew "${gradle_args[@]}" >"${build_log}" 2>&1; then
    cat "${build_log}" >&2
    die "profile generation failed"
  fi
else
  if ! ./gradlew "${gradle_args[@]}" >"${build_log}" 2>&1; then
    cat "${build_log}" >&2
    die "profile generation failed"
  fi
fi

log "wrote ${output_dir}"
