# Contributing

## Setup

Requires JDK 21, Node (from `.node-version`), pnpm (from `package.json`),
`python3`, and Homebrew on macOS. Run `./scripts/bootstrap.sh` once per
machine; its header lists the remaining tool preconditions.

Only live and authenticated proof lanes need the `devs-auto` put.io CLI profile.

## Build and Verify

```bash
./scripts/bootstrap.sh
./gradlew verify                                                  # canonical gate
./gradlew verifyDocs                                              # docs-only gate
./gradlew verifyMobile                                            # single lane
./gradlew :mobile:assembleProductionDebug :tv:assembleProductionDebug
```

Available verify lanes: `verifyDocs`, `verifyScripts`, `verifyLibraries`,
`verifyMobile`, `verifyTv`, and `verifyRelease`. CI also assembles
`:mobile:assembleNightlyDebug` and `:tv:assembleNightlyDebug`.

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
- **Baseline profiles:** Play Internal generates mobile and TV baseline profiles
  in CI before signing. To test locally, run
  `scripts/generate-baseline-profile.sh [mobile|tv] [<serial>]`.

## Pull Requests

Open pull requests against `main` using the
[pull request template](.github/pull_request_template.md). A merge runs
[CI](.github/workflows/ci.yml); the Google Play workflows in [Delivery](#delivery)
handle uploads.

- Run `./gradlew verify` and the debug assembles for code changes, or
  `./gradlew verifyDocs` for docs-only changes.
- Include the matching proof from [Build, Verify & Proof](AGENTS.md#build-verify--proof) and note
  any skipped or unavailable proof.
- Attach reviewed captures from `.evidence/` with `gh pr create --attach` or
  `gh pr comment <n> --attach`; never commit them.

## Delivery

Dispatch the Google Play workflows on `main`, in this order. Internal, Listing,
and Data safety take the head of `main`, and CI must pass on it first:

```bash
sha="$(gh api repos/putdotio/putio-android/commits/main --jq .sha)"
```

1. [Internal](.github/workflows/play-internal.yml) builds both apps, uploads
   them to the internal track, and tags the commit `v<version>`. Every upload
   needs a new `version`. Without `dry_run=false`, it validates the upload and
   commits nothing.

   ```bash
   gh workflow run play-internal.yml -f expected_sha="$sha" -f version=3.8.0 -f dry_run=false
   ```

2. [Listing](.github/workflows/play-listing.yml) replaces the store listing with
   `mobile/src/main/play/listings`.

   ```bash
   gh workflow run play-listing.yml -f expected_sha="$sha"
   ```

3. [Release](.github/workflows/play-release.yml) promotes the internal release
   to production. `version` must be the newest `v*` tag, with CI passed on its
   commit. Run it again with `from_track=production` to change the staged
   rollout; `rollout_percent=100` completes it.

   ```bash
   gh workflow run play-release.yml -f version=3.8.0 -f from_track=internal -f rollout_percent=10
   gh workflow run play-release.yml -f version=3.8.0 -f from_track=production -f rollout_percent=50
   ```

4. Halt stops the production rollout and does not wait for CI. Resume with a
   `from_track=production` run.

   ```bash
   gh workflow run play-release.yml -f version=3.8.0 -f from_track=production -f halt=true
   ```

After a change to `play/data-safety.csv` lands, run
[Data safety](.github/workflows/play-data-safety.yml). It replaces every Play
Data safety answer with the file.

```bash
gh workflow run play-data-safety.yml -f expected_sha="$sha"
```
