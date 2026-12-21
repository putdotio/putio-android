# Architecture

The [mobile](../mobile/build.gradle.kts) and [TV](../tv/build.gradle.kts)
apps share core and domain modules and ship under the same Play ID, `io.put.putio`.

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

  subgraph Domain["Domain modules"]
    domCommon["account, auth, files, history, playback, search, trash"]
    domMobile["sharing, transfers"]
  end

  subgraph Core["Core modules"]
    common[":core:common"]
    design[":core:design"]
    telemetry[":core:telemetry"]
  end

  sdk["io.put:putio-sdk-kotlin"]

  mobile --> domCommon & domMobile & Core & sdk
  tv --> domCommon & Core & sdk
  bpMobile -. profiles .-> mobile
  bpTv -. profiles .-> tv
  Domain --> common & telemetry & sdk
```

## Session storage

[`KeystoreAuthTokenStore`](../domain/auth/src/main/kotlin/io/putdotio/android/auth/KeystoreAuthTokenStore.kt)
stores the encrypted OAuth token in SharedPreferences. Android Keystore holds
the non-exportable encryption key.

## Original playback selection

[`PlaybackRepository`](../domain/playback/src/main/kotlin/io/putdotio/android/playback/PlaybackRepository.kt)
passes the device's playback capabilities to the SDK.
[`OriginalPlaybackDecision`](../domain/playback/src/main/kotlin/io/putdotio/android/playback/OriginalPlaybackDecision.kt)
checks the container, video and default audio stream when the policy is `Check`.

```mermaid
flowchart TD
  req{"MP4 preference and original video allowed?"} -- No --> fallback["Request converted video or HLS"]
  req -- Yes --> policy{"OriginalVideoPolicy"}
  policy -- Never --> fallback
  policy -- Always --> direct["Allow original video"]
  policy -- Check --> check{"Media info available, no playback issues and streams supported?"}
  check -- Yes --> direct
  check -- No --> fallback
```

Both paths use [ExoPlayer](../domain/playback/src/main/kotlin/io/putdotio/android/playback/PlaybackLibass.kt).
Media3 handles standard captions. ASS and SSA subtitles can use libass when
the device and caption settings allow it. See [NOTICE](../NOTICE) for the
native libraries and their licences.
