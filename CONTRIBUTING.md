# Contributing

## Setup

On macOS or Linux, put the [JDK](.java-version), [Node](.node-version),
[pnpm](package.json) and Python 3 on `PATH`. Install the Android command-line
tools first, or let [bootstrap](scripts/bootstrap.sh) install them with
Homebrew on macOS.

Run `./scripts/bootstrap.sh` in each new clone or worktree. Allow several GB
for the first SDK download. Only authenticated checks need the `devs-auto`
put.io CLI profile.

## Build and verify

```bash
./gradlew verify                # canonical gate
./gradlew :mobile:assembleProductionDebug :tv:assembleProductionDebug
```

- [PutioRootPlugin](build-logic/src/main/kotlin/PutioRootPlugin.kt) registers the `verify` lanes.
- [Pull requests](.github/workflows/ci.yml) run `quickMobile`, `quickTv` and `quickShared` with `-PquickChecks=true`: detekt, compilation and the tests that need no Robolectric. A test file that uses `@RunWith` compiles and runs only in the full checks, so keep plain JVM tests in their own files and compile the others yourself when you change what they use.
- The [full checks](.github/workflows/full-checks.yml) run everything else, including Android lint, Robolectric tests and release builds, before a Play workflow publishes a commit, unless they already passed on it. To run them earlier, start that workflow by hand.
- App and library modules run detekt without a baseline; fix at source (narrowest suppression + constraint comment only).
- Script checks cache on `scripts/`, verified files, and host tool versions; register any new checked file under those inputs.
- `lintVital` is off (`checkReleaseBuilds = false`); release lanes must run `lint` explicitly.
- `verifyRelease` fails on declarations R8 removed that no source references; `verifyLibraries` fails on unused catalog aliases and hard-coded catalog coordinates. Delete the code or alias.

For code changes run `./gradlew verify`, both debug assembles and the checks
for the affected behavior. For copy-only changes run the normal build checks
and check the strings and placeholders. No device, live account or capture
is needed for wording alone. Keep the [legal and capture safeguards](AGENTS.md#hazards).
For docs only, use the first row. Report any required checks you skipped.

- **Docs only:** `./gradlew verifyDocs`, then run the edited commands.
- **Domain/core:** `./gradlew :domain:<name>:testDebugUnitTest` or `:core:<name>:testDebugUnitTest`.
- **App ViewModels/services:** `./gradlew :mobile:testProductionDebugUnitTest` or `:tv:testProductionDebugUnitTest`.
- **UI behavior, navigation, playback or launch:** Mobile `:mobile:verifyCiPhoneLaunchProof` (`-Pandroid.testInstrumentationRunnerArguments.class=io.putdotio.android.LaunchSmokeTest -Pandroid.testoptions.manageddevices.emulator.gpu=swiftshader`) + [verify-putio-android](.agents/skills/verify-putio-android/SKILL.md); TV `./scripts/prove.sh tv` or opt-in `*ProofTest`.
- **Live API:** Mobile [verify-putio-android](.agents/skills/verify-putio-android/SKILL.md) with fixture ledger; TV [`TvPinsLiveProofTest`](tv/src/androidTest/kotlin/io/putdotio/android/tv/TvPinsLiveProofTest.kt) requires an existing test session on the TV, `putio.tv.pins.fixture` and `putio.tv.pins.runId`. If signed out, report live proof as blocked. The mobile helper cannot sign in the TV.
- **Tokens/icons:** `./gradlew syncDesignAssets` or `generateIcons`, then `./gradlew verify`.
- **Layout or interaction change:** Reviewed `.evidence/` captures attached via `gh pr comment <n> --attach <file>`.
- Update `README.md` feature list for new product areas and `DESIGN.md` for token or design changes.

To format Markdown, run `pnpm exec oxfmt '**/*.md'`.

For `verifyScripts`, put `shellcheck`, `ffprobe` and `ffmpeg` on `PATH`.
FFmpeg needs the `freezedetect` filter and `libx264` encoder.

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

## Local put.io server

A debug build of either app can use a put.io server on your machine. Set the
address before the app starts:

```sh
adb -s <serial> reverse tcp:7888 tcp:7888
adb -s <serial> shell setprop debug.putio.local_server http://127.0.0.1:7888
adb -s <serial> shell setprop debug.putio.local_token <token>
adb -s <serial> shell am force-stop <package>
```

The address takes only `127.0.0.1` or `localhost` with a port. Leave out the
token to sign in with a device code on TV, and approve the code on the local
server: the QR code and `put.io/link` on the screen still lead to put.io. The app
keeps this sign-in in memory, so it ends when the app stops.

An installed app belongs to put.io or to a local server, never to both. The first
start decides. The app stops at launch when you start it the other way: uninstall
it or use a fresh emulator. To use put.io again, also set both properties to
`""`. Release builds do not contain the setting; `./gradlew verifyRelease` checks
each app for it.

### Offline Files proof

Put [putilator](https://github.com/putdotio/putio-emulator) on `PATH` after bootstrap:

```sh
./scripts/prove.sh mobile --putilator
./scripts/prove.sh tv --putilator
```

Each command creates a disposable emulator and a separate local account.
The debug app moves a video, sends it to Trash, retries a refused restore
and reopens the folder after a restart. The host checks the file ID and
parent, the request log and the fault count. The app reads a range from
the restored video. Requests outside the forwarded origin fail the proof.
Use `--skip-build` only when both debug APKs (app and test) are current.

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
