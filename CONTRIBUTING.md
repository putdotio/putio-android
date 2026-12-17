# Contributing

## Setup

Requires JDK 21, Node (from `.node-version`), pnpm (from `package.json`),
`python3`, and Homebrew on macOS. Run `./scripts/bootstrap.sh` in each new
clone or worktree. It sets `sdk.dir` in `local.properties`, installs the locked
Node tools, and fetches the [locked fonts](design/brand-fonts.lock.json).

Only live and authenticated proof lanes need the `devs-auto` put.io CLI profile.

## Build and Verify

```bash
./scripts/bootstrap.sh
./gradlew verify                                                  # canonical gate
./gradlew verifyDocs                                              # docs-only gate
./gradlew verifyMobile                                            # single lane
./gradlew :mobile:assembleProductionDebug :tv:assembleProductionDebug
```

[`PutioRootPlugin`](build-logic/src/main/kotlin/PutioRootPlugin.kt) registers
the verify lanes.

- `verifyDocs` requires `node` and `pnpm` (`pnpm install --frozen-lockfile` or
  `./scripts/bootstrap.sh`) to run `oxfmt` and the `DESIGN.md` lint; run
  `pnpm exec oxfmt '**/*.md'` to format Markdown files.
- `verifyScripts` requires `bash` 3.2+, `python3`, `shellcheck`, `ffprobe`, and
  `ffmpeg` with the `freezedetect` filter and `libx264` encoder on `PATH`.

## Unreleased Kotlin SDK

`gradle/libs.versions.toml` pins the released `putio-sdk-kotlin` version. To
build against a local checkout while iterating, set `putioSdkKotlinPath` in
`local.properties`. Release the SDK before opening an app pull request that
depends on it.

## Design Assets and Baseline Profiles

- **Design releases:** update the lock's version, tarball, and `integrity`
  (`npm view @putdotio/design@<version> dist.integrity`) under `design/`, run
  `./gradlew syncDesignAssets` (or `./gradlew generateIcons` for Phosphor
  icons), and replace any digest it reports as unlocked.
- **Baseline profiles:** to generate them locally, run
  `scripts/generate-baseline-profile.sh [mobile|tv] [<serial>]`.

## Pull Requests

Open pull requests against `main` using the
[pull request template](.github/pull_request_template.md).

Run the checks that [Build, Verify & Proof](AGENTS.md#build-verify--proof)
lists for your change, and note any skipped or unavailable proof.

## Google Play delivery

Local [builds and checks](#build-and-verify) require no Play publishing access.

### Play version codes

Local builds keep their version-derived codes. To check both production bundle
manifests offline, run `./gradlew -PplayArtwork=charcoal -PplayMobileCode=3000002 :mobile:syncPlayBundles`.
The [Internal workflow](.github/workflows/play-internal.yml) dry run also checks
signing inputs, lint and profiles. Preview codes are never upload authority.

Before the first real upload, the owner must stop other uploaders and verify the
highest code ever uploaded for `io.put.putio` across all tracks and artifacts,
including inactive builds and spent reservations. Verify the full main commit
of the last confirmed distribution. Resolve older candidates before initializing.
Use the upload job and Play Console together. A green run can be a dry run.
Set `BASE` to the confirmed commit and `HIGHEST` to the higher of the verified
maximum and `3000001`. Check that putio-ci has Variables read and write.
Create the repository variable once from a current checkout:

```bash
git merge-base --is-ancestor "$BASE" origin/main || exit 1
state=$(jq -cn --argjson highest "$HIGHEST" --arg baseline "$BASE" \
  '{highest:$highest,baseline:$baseline}')
gh api --method POST repos/putdotio/putio-android/actions/variables \
  -f name=DELIVERY_STATE -f value="$state" --silent
```

Only workflows in `play-delivery` may update `DELIVERY_STATE`. The variable
API has no conditional writes. Never edit it during a run or restore an old
value. Stop on missing or uncertain state and reconcile with Play first.

### Slack notifications

The Internal workflow announces a nightly or candidate after Play confirms both
bundles and the checkpoint advances. Recovery also announces a confirmed pair.
Only `confirm-release` announces publication. A promotion, staged rollout,
dry run, skip or cancellation never announces a public release. Check Slack
before retrying a failed announcement. Never repeat a store operation to send
a message.

### Scheduled Internal builds

[Play Nightly](.github/workflows/play-nightly.yml) checks main at 03:00 UTC
(06:00 Europe/Istanbul). It skips an unchanged range, docs, tests, CI,
unconfirmed push CI and paused distributions. A successful Starfield pair
updates the same baseline as Charcoal. It never creates a candidate tag.

Bump `putioVersionName` in [gradle.properties](gradle.properties) for mobile
and TV. Nightlies use that commit's version and reserve fresh codes for both.

Before activation, initialize the checkpoint and check the release environment,
upload certificate, signing key, service account and delivery app. Verify this
repository has access to the shared `SLACK_BOT_TOKEN` organization secret
(selected repositories). Check the `SLACK_CHANNEL_ID` variable and configure
[tester notes](https://github.com/putdotio/.github#actionsbeta-notes) in the `beta-notes` environment.
Restrict it to `main`. Set `OPENCODE_CLIENT_ID` and `BETA_NOTES_MODELS`.
Without either, automatic notes use filtered change titles.
Set `preview_base` to a past commit for a notes-only run without Play or Slack.

Only the owner arms the first nightly. Leave daily delivery unset or
false. Review the full SHA of current main and the changes since the confirmed
baseline. Pin that exact unshipped commit:

```bash
gh variable set PLAY_NIGHTLY_ENABLED --body false
gh api repos/putdotio/putio-android/branches/main --jq .commit.sha
gh variable set PLAY_NIGHTLY_FIRST_SHA --body "$REVIEWED_SHA"
```

Run `gh workflow run play-nightly.yml --ref main` or wait for the schedule.
Both paths require the same pin while daily delivery is off. If main moves, the run skips.
All normal gates apply. Reservation consumes the pin in the checkpoint, even if
the upload fails or is abandoned. Clear the variable after the run and
inspect the checkpoint before doing anything else:

```bash
gh variable delete PLAY_NIGHTLY_FIRST_SHA
gh variable get DELIVERY_STATE
```

Reconcile any interruption before arming another reviewed commit. Confirm
both Starfield bundles on Internal and the new baseline before enabling daily
delivery:

```bash
gh variable set PLAY_NIGHTLY_ENABLED --body true
```

To stop delivery, clear any remaining pin and disable the daily schedule:

```bash
gh variable set PLAY_NIGHTLY_ENABLED --body false
```

Check any run already in progress. Inspect the
checkpoint after interruption. A notification failure does not undo delivery.
Never repeat an upload to resend an alert.

### Recover Play delivery

Run [Play Recovery](.github/workflows/play-recovery.yml) on main with `inspect`.
Stop the old writer. Compare the recorded attempt, both hashes, open edits and
the committed track with Play. Supply the exact inspected revision and confirm
the result. Leave ambiguous state paused.

- `confirm-delivery` checks both committed bundles in a fresh edit. It repairs
  a missing candidate tag without uploading again.
- `abandon-upload` needs the pending TV code. First discard uncommitted edits
  and establish that the pair did not ship. Both codes stay spent.
- `finish-inspection` needs the interrupted promotion run and attempt, joined by
  a hyphen. Resolve the production result first. This only unlocks the writer.
- `confirm-release` needs the candidate TV code. Verify publication in Play
  Console, including review completion. The workflow checks the production pair.
  Upload, submission, rejection and a halted rollout all leave nightlies paused.
- `cancel-candidate` needs the active TV code. Use only after withdrawing the
  release. It resumes nightlies without rolling back the distribution baseline.

### Promote a candidate

The owner sets `PLAY_UPLOAD_CERT_SHA256` in the release environment to the
lowercase hexadecimal SHA-256 fingerprint of the **upload** certificate, without
separators. Protect `play-candidate/*` from updates and deletions. Each successful
candidate upload creates an annotated `play-candidate/<TV code>` tag. Its
message binds the commit, version, upload certificate and both signed bundles.

For an older untagged pair or a `v` tag alone, upload and test a replacement
before promotion. Never infer a receipt from the current track. For Internal,
enter the version and exact TV code in [Play Release](.github/workflows/play-release.yml).
If the edit expires or another writer invalidates it, inspect production
before starting a fresh run. For a staged production rollout, leave both fields
blank and select `production` to increase the fraction, halt or resume.
