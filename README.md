<div align="center">
  <p>
    <img src="https://static.put.io/images/putio-boncuk.png" width="72" alt="put.io boncuk">
  </p>

  <h1>putio-android</h1>

  <p>
    Native Android app for put.io on phones, tablets, and Android TV
  </p>

  <p>
    <a href="https://github.com/putdotio/putio-android/actions/workflows/ci.yml?query=branch%3Amain" style="text-decoration:none;"><img src="https://img.shields.io/github/actions/workflow/status/putdotio/putio-android/ci.yml?branch=main&style=flat&label=ci&colorA=000000&colorB=000000" alt="CI"></a>
    <a href="https://github.com/putdotio/putio-android/blob/main/LICENSE" style="text-decoration:none;"><img src="https://img.shields.io/github/license/putdotio/putio-android?style=flat&colorA=000000&colorB=000000" alt="license"></a>
  </p>
</div>

## Install

Get the app from [Google Play](https://play.google.com/store/apps/details?id=io.put.putio).

## Use

Sign in with your put.io account to browse, search, and stream your files.

<p align="center">
  <img src="./mobile/src/main/play/listings/en-US/graphics/phone-screenshots/1.png" width="32%" alt="Files on a phone">
  <img src="./mobile/src/main/play/listings/en-US/graphics/phone-screenshots/3.png" width="32%" alt="Search on a phone">
  <img src="./mobile/src/main/play/listings/en-US/graphics/phone-screenshots/4.png" width="32%" alt="Downloads on a phone">
</p>

<p align="center">
  <img src="./mobile/src/main/play/listings/en-US/graphics/phone-screenshots/2.png" width="49%" alt="Video playback on a phone">
  <img src="./mobile/src/main/play/listings/en-US/graphics/tv-screenshots/1.png" width="49%" alt="Files on Android TV">
</p>

- **Mobile:** Files, Search, History, Transfers, Trash, and Account with support chat or email; offline
  Downloads; video and audio playback, Cast, and original-file playback where
  the device decodes the file; a widget, shortcuts, and the system file picker.
- **TV:** device-code sign-in, Home, Files, Search, History, Trash, and
  Account; full-screen playback, with original files where the device
  decodes them; the launcher's Play Next row and system search.

Crash reports stay on unless Diagnostics is off. Product analytics run only
once the account turns them on.

## Docs

- [Architecture](./docs/architecture.md): modules and playback boundaries
- [Contributing](./CONTRIBUTING.md): setup, build, and pull requests
- [Design](./DESIGN.md): the Android design contract
- [Security policy](https://github.com/putdotio/.github/blob/main/SECURITY.md):
  report vulnerabilities privately

## License

[MIT](./LICENSE). Release builds bundle FFmpeg and FriBidi, both
LGPL-2.1-or-later, as separate native libraries. See [NOTICE](./NOTICE).
