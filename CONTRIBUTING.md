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

## Play delivery recovery

Only the repository owner dispatches Play workflows. If a delivery stops,
stop the writer and run [Play Recovery](.github/workflows/play-recovery.yml)
on `main` with `inspect`. Compare both version codes, the track and the
release status with Play Console. Use the latest checkpoint digest for each
operation. Never repeat an upload while the commit outcome is unknown.

- Use `confirm-delivery` for a committed pair awaiting readback. Use
  `abandon-upload` only after ruling out a commit and discarding the edit.
  Reserved codes stay spent.
- For an interrupted promotion, reconcile the track before `finish-inspection`.
  Use `confirm-release` when both candidate codes are live. Use
  `cancel-candidate` only when the candidate will not ship.
- [Weekly](.github/workflows/play-weekly.yml) submits to everyone after approval.
  [Play Release](.github/workflows/play-release.yml) can halt only staged rollouts.
  If Play rejects a submission, correct the cause on `main` and verify the
  next submission in Play Console.

## Gradle dependency updates

After changing a dependency, run
`./gradlew --write-verification-metadata sha256 --no-configuration-cache verify`.
Review the changes in `gradle/verification-metadata.xml` against the publisher's
artifacts before committing. Check platform-specific tools on each supported OS.
Investigate any changed checksum for an existing artifact before accepting it.
For wrapper upgrades, update `distributionSha256Sum` from the
[Gradle release checksums](https://gradle.org/release-checksums/).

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
