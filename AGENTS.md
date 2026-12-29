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

Follow the [checks for this change](./CONTRIBUTING.md#build-and-verify).
