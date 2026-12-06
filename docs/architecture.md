# Architecture

`putio-android` shares domain and core modules across two app targets (`:mobile` and `:tv`) that both ship under `io.put.putio`.

## Modules

```mermaid
flowchart LR
  subgraph Apps
    mobile[":mobile (phones, tablets)"]
    tv[":tv (Android TV)"]
  end

  subgraph Profiles["Baseline profiles"]
    bpMobile[":baselineprofile:mobile"]
    bpTv[":baselineprofile:tv"]
  end

  subgraph Domain["Shared domain modules"]
    domCommon["account, auth, files, history, playback, search, trash"]
    domMobile["sharing, transfers"]
  end

  subgraph Core["Core modules"]
    common[":core:common"]
    design[":core:design"]
    telemetry[":core:telemetry"]
  end

  sdk["io.put:putio-sdk-kotlin"]

  mobile --> domCommon & domMobile & Core
  tv --> domCommon & Core
  bpMobile -. profiles .-> mobile
  bpTv -. profiles .-> tv
  Domain --> Core & sdk
```

- **API boundary:** [`putio-sdk-kotlin`](https://github.com/putdotio/putio-sdk-kotlin) owns API calls (`PutioHttpClient.shared` for multipart uploads); local SDK overrides live in `local.properties` via `putioSdkKotlinPath` ([`settings.gradle.kts`](../settings.gradle.kts)).
- **Shared fakes:** each module owns its test fakes under `src/testFixtures`.
- **Error mapping:** domain modules wrap failures in `PutioFailure` (`AccountSettingsFailure`, `PlaybackFailure`) and report telemetry as coded `TelemetryFailure`.

## Original playback selection

`:domain:playback` decides whether to stream the original file directly or fall back to converted playback ([`OriginalPlaybackDecision.kt`](../domain/playback/src/main/kotlin/io/putdotio/android/playback/OriginalPlaybackDecision.kt)).

```mermaid
flowchart TD
  req["Playback request + OriginalVideoPolicy"] --> check{"Check media info and decoders"}
  check -- "Container, video, and audio supported" --> direct["Play original file (ExoPlayer + MediaCodec / FFmpeg)"]
  check -- "NoMediaInfo, PlaybackIssue, or unsupported codec/container" --> fallback["Fall back to converted / HLS stream (PlaybackFallbackReason)"]
  direct --> subs["ASS/SSA via libass (ass-media); standard cues via Media3"]
  fallback --> subs
```

- **Native decoders:** release builds bundle FFmpeg (`media3-ffmpeg-decoder`) and FriBidi/libass (`ass-media`) as separate native libraries ([`NOTICE`](../NOTICE)).
- **Session storage:** `:domain:auth` stores OAuth tokens in Android Keystore (`KeystoreAuthTokenStore`).
