---
name: verify-putio-android
description: Drive the put.io Android mobile app (`:mobile`, production debug) on an emulator signed in as devs-auto, and capture proof. Use to prove a mobile UI, navigation, playback or live-API change in the real app, or to check that a feature in features/ still works.
---

# Verify putio-android

Drives `:mobile` production debug (`io.put.putio.mobile.debug`). For `:tv`, use `Tv*ProofTest` in `tv/src/androidTest/`. Follow [AGENTS.md hazards](../../../AGENTS.md#hazards) and open the matching file under [`features/`](#features) first.

Prerequisites: `./scripts/bootstrap.sh`, `lsof`, `putio auth login --profile devs-auto`. Every command takes `-s <serial>`; stop only what `session.sh` recorded. Run scripts without args for full flag usage.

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

- New shell recovery: re-export `S`/`RUN`/`PUTIO_CLI_PROFILE`/`PATH`, `unset PUTIO_CLI_TOKEN`, read `SERIAL="$(sed -n 's/^SERIAL=//p' ".evidence/$RUN/run.env")"`.
- Snapshots require `-gpu swiftshader_indirect`. Transient snapshot validation failures (`ValidationUnavailable`), black windows (`capture.sh` rejects near-black), System UI overlays, or fresh-AVD Play Services restarts (`cast.framework.dynamite`) recover with `$S/session.sh relaunch "$RUN"`.
- After code edits, rebuild + `session.sh install` (`install -r` preserves session; re-check with Doctor). Never sign out except in `features/account-and-sign-out.md` (revokes cached host token).

## Drive & Fixtures

Drive real UI via `$S/ui.sh` (`wait`, `gone`, `refresh`, `scroll-to`, `tap`, `long-press`, `link`) from `putio://files`. Prefer handles in order:

1. Deep links: `putio://{files,transfers,transfers/add,search,history,trash,downloads,downloads/<id>,downloads/<id>/play}` or `https://app.put.io/...` (`ui.sh link` bypasses chooser).
2. Content descriptions (`Actions for <name>`, `More options`, `Sort files`, `Stop playback`, `Back`). Click labels like `Open player` aren't in the tree — tap visible text.
3. Visible text (tabs, buttons, full row names). Follow every action with `wait`/`gone`; if tap does nothing, tap its label text.

Live fixtures (`$S/fixture.sh`, local scratch files under `build/`):

```bash
$S/fixture.sh root $RUN                       # creates android-verify-<run>
$S/fixture.sh mkdir|upload $RUN <parent-id> ...
$S/fixture.sh intend $RUN "<desc>"            # BEFORE any UI write; blocks next write/cleanup until settled
$S/fixture.sh adopt $RUN <id>                 # AFTER: every created/renamed/moved id
$S/fixture.sh settle $RUN "<desc>"            # closes intent
```

Cleanup checks every ID's name/parent against the ledger and deletes via `skip_trash` (never empties Trash).

Opt-in `*ProofTest` in `mobile/src/androidTest/`: assemble `:mobile:assembleProductionDebugAndroidTest`, `adb -s "$SERIAL" install -r`, run via `adb -s "$SERIAL" shell am instrument -w -r -e class io.putdotio.android.<Class> -e putio.<lane>.enabled true -e putio.<lane>.runId <uuid> io.put.putio.mobile.debug.test/androidx.test.runner.AndroidJUnitRunner` (+ lane args), and require `OK (n tests)`. Push media to `/sdcard/Android/data/io.put.putio.mobile.debug/files/` only after letting the app create the dir (never `adb shell mkdir`). Most lanes fake API — label as synthetic proof. Drive TalkBack proof tests with `python3 -B scripts/talkback-input.py --serial "$SERIAL" --action swipe-right|swipe-left|double-tap --width <w> --height <h> --rotation <0..3>`.

## Evidence & Cleanup

- Capture: `$S/capture.sh $RUN <label> [--allow-dark]` (writes `.png`, `.xml`, `.logcat.txt` to `.evidence/<run>/`; fails on near-black or token-shaped text).
- Proof rules: capture `before` + action + `after`; verify server mutations via `PUTIO_CLI_PROFILE=devs-auto putio files list --parent-id <id> --output json`; label synthetic/faked runs as synthetic; report unreachable paths with failing command + missing precondition.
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
