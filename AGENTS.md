# Agent Guide

Native put.io Android app: Kotlin + Compose for phones/tablets (`:mobile`) and Android TV (`:tv`). [Architecture](docs/architecture.md) owns the module map, [Contributing](CONTRIBUTING.md) owns setup and asset locks, and [Design](DESIGN.md) owns Android design rules. Tests pin product rules; script headers and `--help` own harness usage.

## Conventions

- Domain failures wrap `PutioFailure` (`AccountSettingsFailure`, `PlaybackFailure`); report each failure as a coded `TelemetryFailure`.
- Keep Kotlin packages `io.putdotio.android.*`; put shared module fakes in the owning module's `src/testFixtures`.
- MIT codebase: ask maintainers before widening `ALLOWED_LICENSES` in [PutioAndroidApplicationPlugin](build-logic/src/main/kotlin/PutioAndroidApplicationPlugin.kt).
- Edit `play/data-safety.csv` in the same PR whenever collected data changes.
- [`putio-sdk-kotlin`](https://github.com/putdotio/putio-sdk-kotlin) is the API boundary. Close gaps and release the SDK before an app PR depends on it. Use `PutioHttpClient.shared` for multipart uploads (custom clients lose the upload-timeout exemption).

## Hazards

- **Live Play ID (`io.put.putio`):** Both `:mobile` and `:tv` ship as `io.put.putio` (replacing legacy TV in place and importing its session). Keep the ID unless product owners pick a new listing; only Play workflows upload, and only the repo owner or the `putio-scheduler` App dispatches them; agents never do.
- **Shared `devs-auto` account:** Use uniquely named fixtures, record IDs, and delete only those. Never empty Trash, use ID `0`, or repeat an unknown-outcome mutation; `POST /files/delete` reads `skip_trash` from **query only** (form value deletes permanently when Trash is off). Restore changed settings. Never use personal profiles or commit tokens (app tokens stay in Android secure storage). Sign in mobile debug with `./scripts/sign-in-devs-auto.sh <serial>`; **never sign out** in the app, except as the last step of the [account and sign-out recipe](.agents/skills/verify-putio-android/features/account-and-sign-out.md). Sign-out revokes the cached host token, so the next sign-in on the host approves one new code.
- **Shared emulators and installs:** Reuse running emulators; stop only serials you booted and delete only AVDs you created. Drive Home, launcher, and system settings only on emulators you booted and restore settings. `connectedAndroidTest` and `scripts/prove.sh` uninstall the app and session, so run them before or after authenticated proof.
- **Fonts and legal:** Never commit or attach `core/design/brand-fonts/` (GT America / Berkeley Mono). Privacy-controls copy on mobile and TV is legal-approved; do not reword it without legal approval.
- **Evidence:** Captures land in ignored `.evidence/`. Never commit `.evidence/` captures or upload quarantined captures; inspect every capture before attaching.
- **Tokened URLs and OAuth override:** Send tokened stream or download URLs only to the player, VLC, or open-with chooser (never a browser, because history retains tokens). A malformed `putioMobileOAuthClientIdDebugOverride` in `local.properties` breaks every local build.

## Build, Verify & Proof

```bash
./gradlew verify                # canonical gate
./gradlew :mobile:assembleProductionDebug :tv:assembleProductionDebug
```

- [PutioRootPlugin](build-logic/src/main/kotlin/PutioRootPlugin.kt) registers the `verify` lanes.
- App and library modules run detekt without a baseline; fix at source (narrowest suppression + constraint comment only).
- Script checks cache on `scripts/`, verified files, and host tool versions; register any new checked file under those inputs.
- `lintVital` is off (`checkReleaseBuilds = false`); release lanes must run `lint` explicitly.
- `verifyRelease` fails on declarations R8 removed that no source references; `verifyLibraries` fails on unused catalog aliases and hard-coded catalog coordinates. Delete the code or alias.

Code changes run `./gradlew verify`, the debug assembles, and each matching row. Docs-only changes run only the first row. Report skipped proof.

- **Docs only:** `./gradlew verifyDocs`, then run the edited commands.
- **Domain/core:** `./gradlew :domain:<name>:testDebugUnitTest` or `:core:<name>:testDebugUnitTest`.
- **App ViewModels/services:** `./gradlew :mobile:testProductionDebugUnitTest` or `:tv:testProductionDebugUnitTest`.
- **UI/navigation/playback/launch:** Mobile `:mobile:verifyCiPhoneLaunchProof` (`-Pandroid.testInstrumentationRunnerArguments.class=io.putdotio.android.LaunchSmokeTest -Pandroid.testoptions.manageddevices.emulator.gpu=swiftshader`) + [verify-putio-android](.agents/skills/verify-putio-android/SKILL.md); TV `./scripts/prove.sh tv` or opt-in `*ProofTest`.
- **Live API:** Mobile [verify-putio-android](.agents/skills/verify-putio-android/SKILL.md) with fixture ledger; TV [`TvPinsLiveProofTest`](tv/src/androidTest/kotlin/io/putdotio/android/tv/TvPinsLiveProofTest.kt) requires an existing test session on the TV, `putio.tv.pins.fixture` and `putio.tv.pins.runId`. If signed out, report live proof as blocked. The mobile helper cannot sign in the TV.
- **Tokens/icons:** `./gradlew syncDesignAssets` or `generateIcons`, then `./gradlew verify`.
- **Visible change:** Reviewed `.evidence/` captures attached via `gh pr comment <n> --attach <file>`.
- Update `README.md` feature list for new product areas and `DESIGN.md` for token or design changes.
