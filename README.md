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

[Get the app on Google Play](https://play.google.com/store/apps/details?id=io.put.putio).

## Use

Sign in with your put.io account. On Android TV, use the code on screen.
Browse Files or use Search to find a video or audio file. Both apps can play
the original file if your device supports it.

<p align="center">
  <img src="./mobile/src/main/play/listings/en-US/graphics/phone-screenshots/1.png" width="32%" alt="Files on a phone">
  <img src="./mobile/src/main/play/listings/en-US/graphics/phone-screenshots/3.png" width="32%" alt="Search on a phone">
  <img src="./mobile/src/main/play/listings/en-US/graphics/phone-screenshots/4.png" width="32%" alt="Downloads on a phone">
</p>

<p align="center">
  <img src="./mobile/src/main/play/listings/en-US/graphics/phone-screenshots/2.png" width="49%" alt="Video playback on a phone">
  <img src="./mobile/src/main/play/listings/en-US/graphics/tv-screenshots/1.png" width="49%" alt="Files on Android TV">
</p>

Both apps include History, Trash, and Account.

- **Phones and tablets:** Manage transfers, download files for offline use,
  or cast to another screen. Access files through the widget, shortcuts, or
  Android's file picker. Open Account to contact support by chat or email.
- **Android TV:** Browse Home, play videos full screen, or find files through
  system search. Resume playback from the launcher's Play Next row.

Turn off Diagnostics to stop crash reports. Product analytics require your opt-in.

## Docs

- [Architecture](./docs/architecture.md): modules and playback boundaries
- [Contributing](./CONTRIBUTING.md): setup, build, and pull requests
- [Design](./DESIGN.md): Android layout, typography, and interaction rules
- [Security policy](https://github.com/putdotio/.github/blob/main/SECURITY.md):
  report vulnerabilities privately

## License

[MIT](./LICENSE). Release builds bundle FFmpeg and FriBidi, both
LGPL-2.1-or-later, as separate native libraries. See [NOTICE](./NOTICE).
