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

## Play version codes

Local builds keep their version-derived codes. To check both production bundle
manifests offline, run `./gradlew -PplayArtwork=charcoal -PplayMobileCode=3000002 :mobile:syncPlayBundles`.
The [Internal workflow](.github/workflows/play-internal.yml) dry run also checks
signing inputs, lint and profiles. Preview codes are never upload authority.

Before the first real upload, the owner must stop other uploaders and verify the
highest code ever uploaded for `io.put.putio` across all tracks and artifacts,
including inactive builds. On a dedicated `play-state` branch, create a
`play-codes` file containing one line: `verified-through N`. Replace `N` with
the greater of that verified maximum and `3000001`. The first mobile code is
`N + 1`, TV is `N + 2`. Restrict writes to the owner and delivery app. Never
reset the branch or restore a previous file revision.

If the workflow stops at `reserved` or `uploading`, stop writers and inspect the
recorded run and attempt, commit, version and both codes. Check Play's bundles,
edits and committed track. Resolve outstanding edits and partial delivery first.
If the result is uncertain, leave the record in place. Once reconciled, the
owner can replace that exact revision with `verified-through N`, counting both
reserved codes as spent even if neither reached Play. Include any higher code
found in Play. For a missing ledger, recover its history and reconcile before
allowing writes. Never rerun an upload to repair a missing tag.

## Promote a candidate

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

## Pull Requests

Open pull requests against `main` using the
[pull request template](.github/pull_request_template.md).
[CI](.github/workflows/ci.yml) runs on every pull request and on `main`;
Google Play uploads run from the `play-*.yml` workflows in
[`.github/workflows/`](.github/workflows).

Run the proof that [Build, Verify & Proof](AGENTS.md#build-verify--proof)
lists for your change, and note any skipped or unavailable proof.
