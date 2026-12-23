---
name: verify-putio-android
description: Drive the put.io Android mobile app (`:mobile`, production debug) on an emulator signed in as devs-auto, and capture proof. Use to prove a mobile UI, navigation, playback or live-API change in the real app, or to check that a feature in features/ still works.
---

# Verify putio-android

Drives `:mobile` production debug (`io.put.putio.mobile.debug`). For `:tv`, use `Tv*ProofTest` in `tv/src/androidTest/`. Follow [AGENTS.md hazards](../../../AGENTS.md#hazards) and open the matching file under [`features/`](#features) first.

Prerequisites: `./scripts/bootstrap.sh`, `lsof`, `age` with the identity that unlocks fnox, and an authorized `devs-auto` CLI profile. If the profile is missing, pipe the provisioned test token from the approved provider into `putio auth login --profile devs-auto --token-stdin`. Recheck the account with `doctor.sh`. Stop on a mismatch. Never paste a token or request a password. `ui.sh` takes the serial; `session.sh`, `fixture.sh`, `capture.sh` and `doctor.sh` take the run name. Run a script without args for its usage. Stop only what `session.sh` recorded.

## Launch & Doctor

```bash
S=.agents/skills/verify-putio-android/scripts
RUN="verify-$(date -u +%Y%m%d-%H%M%S)-$(python3 -c 'import secrets; print(secrets.token_hex(3))')"
export PUTIO_CLI_PROFILE=devs-auto PATH="$(bash -c '. scripts/lib.sh && resolve_sdk_root')/platform-tools:$PATH"
unset PUTIO_CLI_TOKEN                         # ambient token overrides profile
./gradlew :mobile:assembleProductionDebug
SERIAL="$($S/session.sh up "$RUN" --fresh)"   # or --snapshot <name>, or --serial <serial>
$S/session.sh install "$RUN"
$S/session.sh relaunch "$RUN"
./scripts/sign-in-devs-auto.sh "$SERIAL"      # ready: SIGNED IN <id> + PROOF PASS sign-in-devs-auto
$S/session.sh relaunch "$RUN"                 # clears black snapshot window / System UI overlay
$S/doctor.sh "$RUN"                           # continue only on DOCTOR PASS
```

- New shell recovery: re-export `S`, `RUN`, `PUTIO_CLI_PROFILE` and `PATH`, `unset PUTIO_CLI_TOKEN`, read `SERIAL="$(sed -n 's/^SERIAL=//p' ".evidence/$RUN/run.env")"`.
- Snapshots require `-gpu swiftshader_indirect`. Transient snapshot validation failures (`ValidationUnavailable`), black windows (`capture.sh` rejects near-black), System UI overlays, or fresh-AVD Play Services restarts (`cast.framework.dynamite`) recover with `$S/session.sh relaunch "$RUN"`.
- After code edits, rebuild and run `session.sh install`. It keeps the session (`install -r`); re-check with Doctor.
- Never sign out, except as the last step of [Account and sign-out](features/account-and-sign-out.md). Sign-out revokes the cached host token.

## Drive & Fixtures

Drive real UI with `$S/ui.sh` from `putio://files`. Prefer handles in order:

1. Deep links: `putio://{files,transfers,transfers/add,search,history,trash,downloads,downloads/<id>,downloads/<id>/play}` or `https://app.put.io/...` (`ui.sh link` bypasses chooser).
2. Content descriptions (`Actions for <name>`, `More options`, `Sort files`, `Stop playback`, `Back`). Click labels like `Open player` aren't in the tree — tap visible text.
3. Visible text (tabs, buttons, full row names). Follow every action with `wait` or `gone`; if tap does nothing, tap its label text.

Live fixtures (`$S/fixture.sh`, local scratch files under `build/`):

```bash
$S/fixture.sh root $RUN                       # creates android-verify-<run>
$S/fixture.sh mkdir|upload $RUN <parent-id> ...
$S/fixture.sh intend $RUN "<desc>"            # BEFORE any UI write; blocks the next write or cleanup until settled
$S/fixture.sh adopt $RUN <id>                 # AFTER: every id you created, renamed or moved
$S/fixture.sh settle $RUN "<desc>"            # closes intent
```

Opt-in `*ProofTest` lanes live in `mobile/src/androidTest/`:

```bash
./gradlew :mobile:assembleProductionDebugAndroidTest
adb -s "$SERIAL" install -r mobile/build/outputs/apk/androidTest/production/debug/mobile-production-debug-androidTest.apk
adb -s "$SERIAL" shell am instrument -w -r -e class io.putdotio.android.<Class> \
  -e putio.<lane>.enabled true -e putio.<lane>.runId <uuid> <lane args> \
  io.put.putio.mobile.debug.test/androidx.test.runner.AndroidJUnitRunner
```

- Require `OK (n tests)`.
- Push media to `/sdcard/Android/data/io.put.putio.mobile.debug/files/` only after the app creates that folder. Never `adb shell mkdir` it.
- Drive TalkBack proof tests with `python3 -B scripts/talkback-input.py`; run it with `--help` for its usage.

## Evidence & Cleanup

- Capture: `$S/capture.sh $RUN <label> [--allow-dark]`.
- Proof rules: capture `before`, the action, and `after`; verify server mutations via `PUTIO_CLI_PROFILE=devs-auto putio files list --parent-id <id> --output json`; label runs with a faked API as synthetic; report unreachable paths with failing command + missing precondition.
- **Cleanup (always in this order, even on failure — stop emulator BEFORE fixture cleanup so app isn't mid-request):**

```bash
$S/session.sh down "$RUN"
$S/fixture.sh cleanup "$RUN"
```

If cleanup stops on an open intent or unknown outcome, inspect read-only, `adopt` what exists, then `settle` — never repeat the write. `.evidence/<run>/` stays intact.

## Features

- [Welcome and sign-in](features/welcome-and-sign-in.md) | [Files root and folders](features/files-root-and-folders.md) | [Search](features/search.md) | [Item actions](features/item-actions.md)
- [Files selection](features/files-selection.md) | [Transfers](features/transfers.md) | [Downloads and offline](features/downloads-and-offline.md)
- [Video player](features/video-player.md) | [Audio player](features/audio-player.md) | [Account and sign-out](features/account-and-sign-out.md) | [Tablet list-detail and viewers](features/tablet-list-detail-and-viewers.md)
