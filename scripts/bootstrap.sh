#!/usr/bin/env bash
# Bootstrap the Android toolchain from a clean checkout.
#
# Machine preconditions (everything else is installed by this script):
#   - macOS or Linux with the JDK from `.java-version` on PATH (`mise install`
#     or Homebrew temurin both work)
#   - Node and pnpm on PATH (this repo pins `.node-version` and `packageManager` in `package.json`)
#   - Python 3 on PATH (used by TalkBack input, Data safety, and harness checks)
#   - Homebrew on macOS if the Android cmdline-tools are not yet installed
#   - Network access for several GB of SDK packages on first run
#
# Installs: platform/build-tools for the compileSdk, emulator, the API 37
# Google Play phone image, the API 36 Android TV image, both reusable AVDs,
# locked Node tools (`pnpm install --frozen-lockfile`), and the licensed brand fonts. Writes local.properties.
# Idempotent: safe to re-run; already-installed packages are skipped.
#
#   scripts/bootstrap.sh [--google-tv]
#
# --google-tv also installs the API 36 Google TV image and provisions the
# opt-in putio-google-tv AVD.

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

AVD_PROFILES=(phone tv)
while [[ $# -gt 0 ]]; do
  case "$1" in
    --google-tv) AVD_PROFILES=(phone tv google-tv) ;;
    *) print_usage "${BASH_SOURCE[0]}"; exit 64 ;;
  esac
  shift
done

COMPILE_SDK_SOURCE="${REPO_ROOT}/build-logic/src/main/kotlin/PutioAndroidLibraryPlugin.kt"
COMPILE_SDK_MAJOR="$(sed -n 's/^    const val COMPILE = \([0-9][0-9]*\)$/\1/p' "${COMPILE_SDK_SOURCE}")"
COMPILE_SDK_MINOR="$(sed -n 's/^    const val COMPILE_MINOR = \([0-9][0-9]*\)$/\1/p' "${COMPILE_SDK_SOURCE}")"
[[ -n "${COMPILE_SDK_MAJOR}" && -n "${COMPILE_SDK_MINOR}" ]] || die "could not read compileSdk from PutioAndroidSdk"
COMPILE_SDK_PLATFORM="platforms;android-${COMPILE_SDK_MAJOR}.${COMPILE_SDK_MINOR}"
BUILD_TOOLS="build-tools;37.0.0"

JAVA_REQUIRED="$(tr -d '[:space:]' < "${REPO_ROOT}/.java-version")"
[[ "${JAVA_REQUIRED}" =~ ^[0-9]+$ ]] || die ".java-version must contain a Java feature version"

log "checking JDK"
java -version >/dev/null 2>&1 || die "no java on PATH; install JDK ${JAVA_REQUIRED} (mise install / brew install temurin@${JAVA_REQUIRED})"
JAVA_MAJOR="$(java -version 2>&1 | head -1 | sed -E 's/.*"([0-9]+).*/\1/')"
[[ "${JAVA_MAJOR}" -ge "${JAVA_REQUIRED}" ]] || die "JDK ${JAVA_REQUIRED}+ required, found ${JAVA_MAJOR}"

log "checking Node and pnpm"
command -v node >/dev/null 2>&1 || die "no node on PATH; install Node from .node-version"
command -v pnpm >/dev/null 2>&1 || die "no pnpm on PATH; install pnpm from package.json"

log "checking Python 3"
command -v python3 >/dev/null 2>&1 || die "no python3 on PATH; install Python 3"

if ! SDK_ROOT="$(resolve_sdk_root)"; then
  log "no Android SDK root found; installing cmdline-tools via Homebrew"
  command -v brew >/dev/null || die "Homebrew not found; install android-commandlinetools manually and re-run"
  brew install --cask android-commandlinetools
  SDK_ROOT="$(resolve_sdk_root)" || die "cmdline-tools install did not produce a usable SDK root"
fi
SDKMANAGER="${SDK_ROOT}/cmdline-tools/latest/bin/sdkmanager"
[[ -x "${SDKMANAGER}" ]] || die "sdkmanager missing under ${SDK_ROOT}"
log "SDK root: ${SDK_ROOT}"

SDK_PACKAGES=("platform-tools" "emulator" "${COMPILE_SDK_PLATFORM}" "${BUILD_TOOLS}")
for profile in "${AVD_PROFILES[@]}"; do
  SDK_PACKAGES+=("$(image_for "${profile}")")
done

packages_missing=0
for pkg in "${SDK_PACKAGES[@]}"; do
  [[ -d "${SDK_ROOT}/$(echo "${pkg}" | tr ';' '/')" ]] || packages_missing=1
done

if [[ "${packages_missing}" == "1" ]]; then
  log "accepting SDK licenses"
  # SAFETY: yes dies of SIGPIPE when sdkmanager exits first; that is not a failure.
  (yes || true) | "${SDKMANAGER}" --sdk_root="${SDK_ROOT}" --licenses >/dev/null

  log "installing SDK packages (first run downloads several GB)"
  "${SDKMANAGER}" --sdk_root="${SDK_ROOT}" --install "${SDK_PACKAGES[@]}"

  for pkg in "${SDK_PACKAGES[@]}"; do
    [[ -d "${SDK_ROOT}/$(echo "${pkg}" | tr ';' '/')" ]] || die "package ${pkg} missing after install"
  done
else
  log "all SDK packages already installed; skipping sdkmanager"
fi

apt_install() {
  local package="$1" purpose="$2" prefix=()
  if [[ "$(id -u)" -ne 0 ]]; then
    command -v sudo >/dev/null 2>&1 || die "${package} missing; install it with your system package manager and re-run"
    prefix=(sudo)
  fi
  log "installing ${package} for ${purpose}"
  ${prefix[@]+"${prefix[@]}"} apt-get update
  ${prefix[@]+"${prefix[@]}"} apt-get install -y "${package}"
}

if ! command -v ffmpeg >/dev/null 2>&1 || ! command -v ffprobe >/dev/null 2>&1; then
  if command -v brew >/dev/null 2>&1; then
    log "installing ffmpeg for evidence verification"
    brew install ffmpeg
  elif command -v apt-get >/dev/null 2>&1; then
    apt_install ffmpeg "evidence verification"
  else
    die "ffmpeg missing; install it with your system package manager and re-run"
  fi
fi
command -v ffmpeg >/dev/null 2>&1 || die "ffmpeg install did not put ffmpeg on PATH"

if ! command -v shellcheck >/dev/null 2>&1; then
  if command -v brew >/dev/null 2>&1; then
    log "installing shellcheck for script linting"
    brew install shellcheck
  elif command -v apt-get >/dev/null 2>&1; then
    apt_install shellcheck "script linting"
  else
    die "shellcheck missing; install it with your system package manager and re-run"
  fi
fi
command -v shellcheck >/dev/null 2>&1 || die "shellcheck install did not put shellcheck on PATH"

if ! command -v lsof >/dev/null 2>&1; then
  if command -v apt-get >/dev/null 2>&1; then
    apt_install lsof "emulator port discovery"
  else
    die "lsof missing; install it with your system package manager and re-run"
  fi
fi
command -v lsof >/dev/null 2>&1 || die "lsof install did not put lsof on PATH"
command -v ffprobe >/dev/null 2>&1 || die "ffmpeg install did not put ffprobe on PATH"
ffmpeg_filters="$(ffmpeg -hide_banner -filters 2>/dev/null)"
grep -q ' freezedetect ' <<<"${ffmpeg_filters}" || die "ffmpeg is missing the freezedetect filter"
ffmpeg_encoders="$(ffmpeg -hide_banner -encoders 2>/dev/null)"
grep -q ' libx264 ' <<<"${ffmpeg_encoders}" || die "ffmpeg is missing the libx264 encoder"

log "writing local.properties"
if [[ ! -f "${REPO_ROOT}/local.properties" ]]; then
  echo "sdk.dir=${SDK_ROOT}" > "${REPO_ROOT}/local.properties"
elif grep -q '^sdk\.dir=' "${REPO_ROOT}/local.properties"; then
  tmp="$(mktemp)"
  awk -v line="sdk.dir=${SDK_ROOT}" '/^sdk\.dir=/ { print line; next } { print }' \
    "${REPO_ROOT}/local.properties" > "${tmp}" && mv "${tmp}" "${REPO_ROOT}/local.properties"
else
  echo "sdk.dir=${SDK_ROOT}" >> "${REPO_ROOT}/local.properties"
fi
SDK_KOTLIN_PATH="$(sed -n 's/^putioSdkKotlinPath=//p' "${REPO_ROOT}/local.properties" | head -1)"
if [[ -n "${SDK_KOTLIN_PATH}" && ! -d "${SDK_KOTLIN_PATH}" ]]; then
  die "putioSdkKotlinPath in local.properties points at a missing checkout (${SDK_KOTLIN_PATH}); fix the path or remove the key to use the Maven Central SDK, then re-run bootstrap"
fi

log "installing locked Node tools"
(cd "${REPO_ROOT}" && pnpm install --frozen-lockfile) || die "pnpm install failed"

log "fetching licensed brand fonts"
"${REPO_ROOT}/gradlew" -p "${REPO_ROOT}" syncBrandFonts || die "brand font sync failed; builds fall back to the system face until it succeeds"

provision_avds "${AVD_PROFILES[@]}" || exit 1

log "bootstrap complete"
log "next: ./gradlew verify :mobile:assembleProductionDebug :tv:assembleProductionDebug :mobile:assembleNightlyDebug :tv:assembleNightlyDebug"
