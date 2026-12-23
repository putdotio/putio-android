#!/usr/bin/env bash
# Signs the mobile debug app in as devs-auto through its device-code screen and
# the putio CLI. `scripts/sign-in-devs-auto.sh --help` documents it.

usage() {
  cat <<'EOF'
Usage: scripts/sign-in-devs-auto.sh <serial> [package]

Signs the mobile debug app in as the shared test identity devs-auto, with no
browser and no password. The debug-only device-code screen
(io.putdotio.android.auth.DebugDeviceSignInActivity, absent from release
builds) shows a code; the putio CLI approves it after a dry run. The session is
the app's normal Keystore-backed one, as after a browser sign-in.

  serial    a running device, e.g. emulator-5554
  package   default io.put.putio.mobile.debug (the production debug build)

Prerequisites:
  - python3 on PATH
  - age on PATH and the age identity that unlocks fnox
  - putio CLI on PATH with the devs-auto test profile (see .agents/skills/verify-putio-android/SKILL.md)
  - the device running, e.g. scripts/emulator.sh boot phone --headless
  - a debug build of this revision installed:
    ./gradlew :mobile:assembleProductionDebug
    adb -s <serial> install -r mobile/build/outputs/apk/production/debug/mobile-production-debug.apk

Steps: check the CLI profile and its account ID, open the device-code screen,
read the code with uiautomator, approve it with
PUTIO_CLI_PROFILE=devs-auto putio auth approve (dry run first), wait for the
app's account ID and compare it with the CLI's, then open MainActivity and
wait for Files. An app already signed in as devs-auto passes with no approval.

Token cache: the first approval on a host caches the app's token in
$PUTIO_DEVS_AUTO_CACHE (default ~/.cache/putio-android/devs-auto), one file
per package, encrypted with the age identity. Later runs push the token into
the app with run-as and request no device code; put.io limits code
requests per IP. A cached token put.io rejects is dropped and replaced by one
new approval. Signing out in the app revokes the cached token for every run
on the host.

Stdout: SIGNED IN <account id>, then PROOF PASS sign-in-devs-auto.
Stderr: progress, and on failure one ERROR line naming the fix:
  - age or its identity missing, or a cached token that identity can't decrypt
  - python3 or putio missing, the profile signed out, or not on https://api.put.io
  - the dry run not previewing the app's code (nothing is approved)
  - device not running, or the package not installed
  - no device-code screen: a release build, or a debug build older than it
  - "Device sign-in stopped: <reason>": the app's code expired or put.io failed
  - app signed in as another account: sign out or pm clear the package first
  - a timeout waiting for the code, the account, or Files

No token enters an argument, the log or the output; an ambient
PUTIO_CLI_TOKEN is ignored. Each live approval creates a grant for the app on
devs-auto; signing out in the app revokes it.

Environment: PUTIO_DEVS_AUTO_CACHE overrides the cache directory;
FNOX_AGE_KEY_FILE the age identity (default ~/.config/fnox/age.txt);
PUTIO_SIGN_IN_TIMEOUT bounds each wait in seconds (default 90);
PUTIO_SIGN_IN_POLL is the pause between UI reads (default 2).
EOF
}

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then
  usage
  exit 0
fi

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

PROFILE="devs-auto"
API_BASE_URL="https://api.put.io"
SIGN_IN_ACTIVITY="io.putdotio.android.auth.DebugDeviceSignInActivity"
MAIN_ACTIVITY="io.putdotio.android.MainActivity"
TIMEOUT="${PUTIO_SIGN_IN_TIMEOUT:-90}"
POLL="${PUTIO_SIGN_IN_POLL:-2}"
CACHE_DIR="${PUTIO_DEVS_AUTO_CACHE:-${XDG_CACHE_HOME:-${HOME}/.cache}/putio-android/devs-auto}"
AGE_IDENTITY="${FNOX_AGE_KEY_FILE:-${XDG_CONFIG_HOME:-${HOME}/.config}/fnox/age.txt}"
IMPORT_FILE="files/harness/import-token"
EXPORT_FILE="files/harness/export-token"
EXPORT_EXTRA="io.putdotio.android.harness.EXPORT_TOKEN"

serial="${1:-}"
package="${2:-io.put.putio.mobile.debug}"
[[ -n "${serial}" && $# -le 2 ]] || die "usage: scripts/sign-in-devs-auto.sh <serial> [package]; see --help"
[[ "${package}" =~ ^[A-Za-z0-9_.]+$ ]] || die "invalid package name: ${package}"

# The profile alone decides the identity; an ambient token would override it.
cli() { env -u PUTIO_CLI_TOKEN PUTIO_CLI_PROFILE="${PROFILE}" putio "$@"; }

# Prints the value at a dotted path of the JSON on stdin; empty when absent or not JSON.
json_path() {
  python3 -I -c '
import json, sys
try:
    value = json.load(sys.stdin)
except ValueError:
    value = None
for key in sys.argv[1].split("."):
    value = value.get(key) if isinstance(value, dict) else None
print("" if value is None else json.dumps(value) if isinstance(value, bool) else value)
' "$1"
}

command -v python3 >/dev/null 2>&1 || die "python3 not on PATH; install Python 3"
command -v putio >/dev/null 2>&1 ||
  die "putio CLI not on PATH; install it (https://github.com/putdotio/putio-cli), then follow .agents/skills/verify-putio-android/SKILL.md"

status="$(env -u PUTIO_CLI_TOKEN putio auth status --profile "${PROFILE}" --output json 2>/dev/null)" ||
  die "putio auth status failed; follow .agents/skills/verify-putio-android/SKILL.md to import the test token"
[[ "$(json_path authenticated <<<"${status}")" == "true" &&
  "$(json_path profile <<<"${status}")" == "${PROFILE}" &&
  "$(json_path source <<<"${status}")" == "profile" ]] ||
  die "putio profile ${PROFILE} is not signed in; follow .agents/skills/verify-putio-android/SKILL.md to import the test token"
[[ "$(json_path apiBaseUrl <<<"${status}")" == "${API_BASE_URL}" ]] ||
  die "putio profile ${PROFILE} must use ${API_BASE_URL}"

whoami="$(cli whoami --fields info --output json 2>/dev/null)" || die "putio whoami failed for ${PROFILE}"
account_id="$(json_path info.user_id <<<"${whoami}")"
[[ "${account_id}" =~ ^[1-9][0-9]*$ && "$(json_path info.username <<<"${whoami}")" == "${PROFILE}" ]] ||
  die "putio profile ${PROFILE} does not resolve to the ${PROFILE} account"
log "CLI profile ${PROFILE} is account ${account_id}"

command -v age >/dev/null 2>&1 || die "age not on PATH; install it (https://github.com/FiloSottile/age)"
age -e -i "${AGE_IDENTITY}" </dev/null >/dev/null 2>&1 ||
  die "no usable age identity at ${AGE_IDENTITY}; restore the one that unlocks fnox, or create it with age-keygen -o ${AGE_IDENTITY}"

require_sdk_root
adb_() { "${ADB}" -s "${serial}" "$@"; }
[[ "$(adb_ get-state 2>/dev/null)" == "device" ]] ||
  die "${serial} is not a running device; boot one with scripts/emulator.sh boot phone --headless"
adb_ shell pm path "${package}" 2>/dev/null | grep -q '^package:' ||
  die "${package} is not installed on ${serial}; run ./gradlew :mobile:assembleProductionDebug, then adb -s ${serial} install -r mobile/build/outputs/apk/production/debug/mobile-production-debug.apk"

# Text and content descriptions of the app's own nodes, one per line, so another
# app's text can never be approved. The dump gets at most $1 seconds.
screen_texts() {
  python3 -I - "${BASH}" "${ADB}" "${serial}" "${package}" "$1" <<'PY'
import re, subprocess, sys

bash, adb, serial, package, budget = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4], max(float(sys.argv[5]), 1)
try:
    xml = subprocess.run([bash, "-c", 'exec "$@"', "adb", adb, "-s", serial, "exec-out", "uiautomator", "dump", "/dev/tty"],
                         capture_output=True, text=True, timeout=budget).stdout
except subprocess.TimeoutExpired:
    sys.exit(0)


def attribute(node, name):
    found = re.search(r'\s%s="([^"]*)"' % re.escape(name), node)
    return found.group(1) if found else ""


for node in re.findall(r"<node\b[^>]*>", xml):
    if attribute(node, "package") == package:
        for name in ("text", "content-desc"):
            if attribute(node, name):
                print(attribute(node, name))
PY
}

# Waits until a screen line matches $1 (an ERE); prints the first match. A line
# matching "Device sign-in stopped" ends the wait with the app's reason.
await_text() {
  local pattern="$1" what="$2" deadline=$((SECONDS + TIMEOUT)) texts match
  while ((SECONDS < deadline)); do
    texts="$(screen_texts $((deadline - SECONDS)))"
    match="$(grep -m1 -E "${pattern}" <<<"${texts}" || true)"
    [[ -n "${match}" ]] && { printf '%s\n' "${match}"; return 0; }
    match="$(grep -m1 -E '^Device sign-in stopped: ' <<<"${texts}" || true)"
    [[ -n "${match}" ]] && die "${match}"
    sleep "${POLL}"
  done
  die "timed out after ${TIMEOUT}s waiting for ${what} on ${serial}"
}

cache_file="${CACHE_DIR}/${package}.token.age"

open_sign_in() {
  local started
  started="$(adb_ shell am start -W --activity-clear-task --ez "${EXPORT_EXTRA}" true -n "${package}/${SIGN_IN_ACTIVITY}" 2>&1 || true)"
  [[ "${started}" != *Error* && "${started}" != *Exception* ]] ||
    die "${package} has no device-code sign-in; install a debug build of this revision"
}

# The token travels on stdin and stdout, never in an argument. adb joins its
# arguments into one device shell command, so each command is one string.
push_cached_token() {
  local token
  token="$(age -d -i "${AGE_IDENTITY}" "${cache_file}" 2>/dev/null)" ||
    die "could not decrypt ${cache_file} with ${AGE_IDENTITY}; use the identity that wrote it, or delete the file to approve a new code"
  printf '%s' "${token}" | adb_ exec-in "run-as ${package} sh -c 'mkdir -p files/harness && cat > ${IMPORT_FILE}'" ||
    die "could not push the cached token into ${package}"
}

cache_app_token() {
  local tmp token
  (umask 077 && mkdir -p "${CACHE_DIR}") || die "could not create ${CACHE_DIR}"
  tmp="$(umask 077 && mktemp "${CACHE_DIR}/.${package}.XXXXXX")" || die "could not write to ${CACHE_DIR}"
  token="$(adb_ exec-out "run-as ${package} sh -c 'cat ${EXPORT_FILE} && rm -f ${EXPORT_FILE}'" 2>/dev/null || true)"
  if [[ "${token}" =~ ^[A-Za-z0-9._~-]+$ ]]; then
    printf '%s' "${token}" | age -e -i "${AGE_IDENTITY}" >"${tmp}" || { rm -f "${tmp}"; die "could not encrypt the app's token"; }
    mv -f "${tmp}" "${cache_file}"
    log "cached the app's token for later runs on this host"
  else
    rm -f "${tmp}"
    log "WARNING: the app exported no token; the next fresh device needs another code"
  fi
}

signed_in_or_code='^(Activation code [A-Z0-9]+|Signed in account [0-9]+|Cached token rejected: .*)$'
if [[ -s "${cache_file}" ]]; then
  push_cached_token
  open_sign_in
  first="$(await_text "${signed_in_or_code}" "the cached session")"
  if [[ "${first}" == Cached\ token\ rejected:* ]]; then
    rm -f "${cache_file}"
    log "${first}; dropped it and requesting a device code"
    open_sign_in
    first="$(await_text "${signed_in_or_code}" "an activation code")"
  elif [[ "${first}" == Signed\ in\ account\ * ]]; then
    log "signed in with the cached token; no code requested"
  fi
else
  open_sign_in
  first="$(await_text "${signed_in_or_code}" "an activation code")"
fi

if [[ "${first}" == Activation\ code\ * ]]; then
  code="${first#Activation code }"
  payload="{\"code\":\"${code}\"}"
  preview="$(cli auth approve --json "${payload}" --dry-run --output json 2>/dev/null)" ||
    die "putio auth approve --dry-run failed"
  [[ "$(json_path command <<<"${preview}")" == "auth approve" &&
    "$(json_path dryRun <<<"${preview}")" == "true" &&
    "$(json_path request.code <<<"${preview}")" == "${code}" ]] ||
    die "putio auth approve dry run did not preview this code"
  cli auth approve --json "${payload}" --output json >/dev/null 2>&1 || die "putio auth approve failed"
  log "approved the app's code as ${PROFILE}"
  first="$(await_text '^Signed in account [0-9]+$' "the signed-in account")"
  approved=1
elif [[ "${first}" == Cached\ token\ rejected:* ]]; then
  die "${first}"
else
  log "app signed in; no approval needed"
fi

app_account="${first#Signed in account }"
[[ "${app_account}" == "${account_id}" ]] ||
  die "app is signed in as account ${app_account}, not ${PROFILE} (${account_id}); sign out or pm clear ${package} first"
echo "SIGNED IN ${app_account}"
if [[ -n "${approved:-}" ]]; then cache_app_token; fi

adb_ shell am start -W -n "${package}/${MAIN_ACTIVITY}" >/dev/null 2>&1 || die "could not open ${MAIN_ACTIVITY}"
# The Files root's search bar shows in every navigation layout; Welcome has none.
await_text '^Search your files$' "Files" >/dev/null
echo "PROOF PASS sign-in-devs-auto"
