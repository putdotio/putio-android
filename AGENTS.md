# Agent Guide

The native put.io Android app: Kotlin and Compose for phones and tablets
(`mobile`) and Android TV (`tv`) from one codebase. [Contributing](CONTRIBUTING.md)
owns setup, local SDK overrides, and design asset locks; [Design](DESIGN.md) is
the Android design contract. Tests pin product rules; script headers and
`--help` own the harness.

## Conventions

- A domain failure with cases of its own wraps a `PutioFailure`
  (`AccountSettingsFailure`, `PlaybackFailure`).
- Kotlin packages stay `io.putdotio.android.*` whatever the module.
- Fakes reused across modules live in the owning module's `src/testFixtures`.
- Report failures as a `TelemetryFailure` of codes.
- The app's code is MIT; ask maintainers before widening `ALLOWED_LICENSES` in
  [PutioAndroidApplicationPlugin](build-logic/src/main/kotlin/PutioAndroidApplicationPlugin.kt).
- A media3-ffmpeg-decoder bump updates `playbackNotices` to the FFmpeg version
  its `ffmpeg` submodule pins; an ass-media bump updates them to the libraries
  its `libass-cmake` submodule pins; a Sentry bump updates `telemetryNotices` to
  the sentry-native version its NDK module depends on.
- A change to what the apps collect edits `play/data-safety.csv` in the same
  pull request.
- [`putio-sdk-kotlin`](https://github.com/putdotio/putio-sdk-kotlin) is the API
  boundary. Close SDK gaps there and release the SDK before an app pull request
  depends on it.
- Use `PutioHttpClient.shared` for multipart uploads: a custom SDK client drops
  the SDK's upload-timeout exemption.

## Hazards

- **The app id is live on Google Play.** `mobile` and `tv` both build
  `io.put.putio` in production (the legacy put.io TV app's id), so a release
  replaces it in place and TV imports its session. Keep the id unless product
  owners choose a new listing. Only the Google Play workflows upload.
- **Shared test account.** Live proof uses the `devs-auto` put.io CLI profile
  shared with the web, iOS, and TV harnesses. Create uniquely named fixtures,
  record their ids, and remove only those. Never empty Trash, use ID zero, or
  repeat a mutation whose outcome is unknown; `POST /files/delete` reads
  `skip_trash` from the query only, so a form value deletes permanently when
  Trash is off. Restore any account setting you change. Never use a personal
  profile or put tokens in the repo; app tokens belong in Android secure
  storage. Sign the mobile debug app in with `./scripts/sign-in-devs-auto.sh
  <serial>`; signing out in the app revokes the cached host token for every run.
- **Shared emulators.** Reuse running emulators, stop only the serial you
  booted, and delete only AVDs the harness created. Run lanes that drive Home,
  the launcher, or system settings only on an emulator you booted, and restore
  every setting changed.
- **Authenticated installs.** `connectedAndroidTest` and `scripts/prove.sh`
  uninstall the tested app and its session; run them before authenticated proof
  starts or after it ends.
- **Licensed fonts.** GT America and Berkeley Mono land in ignored
  `core/design/brand-fonts/`. Never commit or attach them; only the apps embed
  them.
- **Evidence.** Captures land in ignored `.evidence/`. Never commit them or
  upload quarantined captures, and inspect every capture before attaching it.
  Captures of the Blender Foundation's Sintel trailer need the attribution
  "© copyright Blender Foundation | durian.blender.org"
  ([CC BY 3.0](https://durian.blender.org/sharing/)).
- **Legal copy.** Privacy controls copy on mobile and TV is legal-approved;
  don't reword it without legal approval.
- **Tokened URLs.** Send tokened stream and download URLs only to the player,
  VLC, or the open-with chooser; a browser's history would keep the token.
- **OAuth override.** A malformed `putioMobileOAuthClientIdDebugOverride` in
  `local.properties` fails every build on the machine.

## Build and verify

```bash
./gradlew verify                                                  # canonical gate
./gradlew verifyMobile                                            # single lane: verifyDocs, verifyScripts, verifyLibraries, verifyMobile, verifyTv, verifyRelease
./gradlew :mobile:assembleProductionDebug :tv:assembleProductionDebug
```

`verifyDocs` needs `node` and `pnpm`; `verifyScripts` needs `bash` 3.2+,
`python3`, `shellcheck`, `ffprobe`, and `ffmpeg` with `freezedetect` and
`libx264` on `PATH` (see [Contributing](CONTRIBUTING.md#build-and-verify)).

- App and library modules run detekt without a baseline. Fix lint and detekt
  findings at the source; suppress only the narrowest declaration, with a
  comment naming the constraint.
- Script checks are cached on `scripts/`, the files they verify, and host tool
  versions. A new file a check reads must sit under those inputs, or the check
  will not rerun when it changes.
- `lintVital` is off (`checkReleaseBuilds = false`): AGP discards its report
  whenever full lint runs, so a release lane must run `lint` itself.

## Proof map

Code changes pass `./gradlew verify` and the debug assembles, plus the row that
matches. Report skipped or unavailable proof.

| Change                              | Proof                                                                                                                                                                                                                                                                                                                                     |
| ----------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Docs only                           | `./gradlew verifyDocs`; check web links and commands                                                                                                                                                                                                                                                                                      |
| Domain or core logic                | `./gradlew :domain:<name>:testDebugUnitTest` or `:core:<name>:testDebugUnitTest`; tests live in the owning module                                                                                                                                                                                                                         |
| App view models or services         | `./gradlew :mobile:testProductionDebugUnitTest` or `:tv:testProductionDebugUnitTest`                                                                                                                                                                                                                                                      |
| UI, navigation, playback, or launch | Mobile: `:mobile:verifyCiPhoneLaunchProof` (`-Pandroid.testInstrumentationRunnerArguments.class=io.putdotio.android.LaunchSmokeTest -Pandroid.testoptions.manageddevices.emulator.gpu=swiftshader`) and [verify-putio-android](.agents/skills/verify-putio-android/SKILL.md); TV: `./scripts/prove.sh tv` or its opt-in `*ProofTest` lane |
| Live API behavior                   | Mobile: [verify-putio-android](.agents/skills/verify-putio-android/SKILL.md) with its fixture ledger; TV: the lane's `devs-auto` steps                                                                                                                                                                                                    |
| Design tokens or icons              | `./gradlew syncDesignAssets` or `./gradlew generateIcons`, then `./gradlew verify`                                                                                                                                                                                                                                                        |
| Visible change                      | Reviewed captures from `.evidence/`, attached with `gh pr comment <n> --attach <file>`                                                                                                                                                                                                                                                    |

Keep docs high level: a new product area updates the README's feature list, and
a token or design-rule change updates DESIGN.md.
