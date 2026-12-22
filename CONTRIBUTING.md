# Contributing

## Setup

On macOS or Linux, put [JDK 21](.java-version), [Node](.node-version),
[pnpm](package.json) and Python 3 on `PATH`. Install the Android command-line
tools first, or let [bootstrap](scripts/bootstrap.sh) install them with
Homebrew on macOS.

Run `./scripts/bootstrap.sh` in each new clone or worktree. Allow several GB
for the first SDK download. Only authenticated checks need the `devs-auto`
put.io CLI profile.

## Build and verify

[Build, Verify & Proof](AGENTS.md#build-verify--proof) lists the build commands
and checks for each change. To format Markdown, run `pnpm exec oxfmt '**/*.md'`.

For `verifyScripts`, use Bash 3.2 or later and put `shellcheck`, `ffprobe` and
`ffmpeg` on `PATH`. FFmpeg needs the `freezedetect` filter and `libx264` encoder.

## Play delivery recovery

Only the repository owner dispatches Play workflows. **Never repeat an
upload while the commit outcome is unknown.**

1. Make sure the interrupted workflow has stopped. Run
   [Play Recovery](.github/workflows/play-recovery.yml) on `main` with `inspect`.
2. Compare the mobile and TV version codes, track and release status with
   Play Console. If the outcome is unclear, leave the checkpoint intact.
3. Choose the [recovery operation](build-logic/src/main/kotlin/OwnerTask.kt)
   below. Use the latest digest from `inspect` for each change.

| Situation                                                                 | Action                                                     |
| ------------------------------------------------------------------------- | ---------------------------------------------------------- |
| Play committed both bundles, but the workflow stopped before verification | Run `confirm-delivery`.                                    |
| The checkpoint has a receipt, but Play never committed                    | Run `abandon-upload`. The reserved codes stay spent.       |
| A promotion stopped midway                                                | Reconcile the production track before `finish-inspection`. |
| Both candidate codes are live in production                               | Run `confirm-release`.                                     |
| The candidate will never ship                                             | Run `cancel-candidate`.                                    |

An upload that stopped before its commit needs no recovery. The next delivery
replaces it, and its version codes stay spent.

[Play Release](.github/workflows/play-release.yml) and
[weekly submissions](.github/workflows/play-weekly.yml) roll out to everyone
after approval. If Play rejects a submission, fix the cause on `main` and
check the next submission in Play Console.

## Gradle dependency updates

After changing a dependency, run
`./gradlew --write-verification-metadata sha256 --no-configuration-cache verify`.
Check [new checksums](gradle/verification-metadata.xml) against the publisher's
artifacts before committing. Check platform-specific tools on each supported OS.
Investigate any changed checksum for an existing artifact before accepting it.
For wrapper upgrades, set [`distributionSha256Sum`](gradle/wrapper/gradle-wrapper.properties) from the
[Gradle release checksums](https://gradle.org/release-checksums/).

## Unreleased Kotlin SDK

To test a local SDK checkout, set [`putioSdkKotlinPath`](settings.gradle.kts)
in `local.properties`. Release the SDK and update the
[version catalog](gradle/libs.versions.toml) before opening a pull request
that depends on it. Remove the override to verify the published version.

## Design assets and baseline profiles

- For a design release, update the version, tarball and `integrity` in the
  [design lock](design/putio-design.lock.json). Look up the integrity value
  with `npm view @putdotio/design@<version> dist.integrity`. Run
  `./gradlew syncDesignAssets` and update any unlocked digests it reports.
- For [Phosphor icons](design/phosphor-icons.lock.json), run `./gradlew generateIcons`.
- To regenerate baseline profiles, follow the
  [generator's usage instructions](scripts/generate-baseline-profile.sh).

## Pull requests

Open pull requests against `main` using the
[pull request template](.github/pull_request_template.md). Note any checks
you skipped or couldn't run.
