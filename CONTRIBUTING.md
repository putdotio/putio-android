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
[CI](.github/workflows/ci.yml); Google Play uploads run from the `play-*.yml`
workflows in [`.github/workflows/`](.github/workflows).

- Run `./gradlew verify` and the debug assembles for code changes, or
  `./gradlew verifyDocs` for docs-only changes.
- Include the matching proof from [Build, Verify & Proof](AGENTS.md#build-verify--proof) and note
  any skipped or unavailable proof.
- Attach reviewed captures from `.evidence/` with `gh pr create --attach` or
  `gh pr comment <n> --attach`; never commit them.
