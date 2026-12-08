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
  Domain --> common & telemetry & sdk
```

## Original playback selection

`:domain:playback` decides whether to stream the original file directly or fall back to converted playback ([`OriginalPlaybackDecision.kt`](../domain/playback/src/main/kotlin/io/putdotio/android/playback/OriginalPlaybackDecision.kt)).

```mermaid
flowchart TD
  req{"OriginalVideoPolicy"} -- "Never, or the playback preference isn't MP4" --> fallback
  req -- "Always" --> direct
  req -- "Check" --> check{"Check media info and decoders"}
  check -- "Container, video, and audio supported" --> direct["Play original file (ExoPlayer + MediaCodec / FFmpeg)"]
  check -- "NoMediaInfo, PlaybackIssue, or unsupported codec/container" --> fallback["Fall back to converted / HLS stream (PlaybackFallbackReason)"]
  direct --> subs["ASS/SSA via libass (ass-media); standard cues via Media3"]
  fallback --> subs
```

- **Native decoders:** release builds bundle FFmpeg (`media3-ffmpeg-decoder`) and FriBidi/libass (`ass-media`) as separate native libraries ([`NOTICE`](../NOTICE)).
- **Session storage:** `:domain:auth` stores OAuth tokens in Android Keystore (`KeystoreAuthTokenStore`).
