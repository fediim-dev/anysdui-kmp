---
description: Play the basic catalog's Video and AudioPlayer with the optional anysdui-compose-media module.
---

# Media catalog

## In depth

### The media players

`anysdui-compose-media` (`dev.fediim:anysdui-compose-media`) plays the `Video` and `AudioPlayer` components of [the basic catalog](foundation.md). It adds no component and no catalog id: `anysdui-compose-foundation` defines two renderer hooks and a media policy, and this module supplies one player per platform for them. Without the module, or without an allowed origin, both components draw the labelled placeholder they always drew.

**Install.** Add `dev.fediim:anysdui-compose-media`. It exposes `anysdui-compose-foundation` as an `api` dependency. On Android it depends on `androidx.media3:media3-exoplayer` and `media3-ui` (runtime scope); no other platform and no other module carries Media3.

**Provide the players and the policy.** Around the surface:

```kotlin
CompositionLocalProvider(
    LocalVideoRenderer provides PlatformVideoRenderer,
    LocalAudioPlayerRenderer provides PlatformAudioPlayerRenderer,
    LocalMediaSourcePolicy provides ImageSourcePolicy(setOf("https://media.example.com")),
) { /* the surface */ }
```

`LocalMediaSourcePolicy` is separate from `LocalImageSourcePolicy` and allows nothing by default, so allowing an image origin does not stream media from it. It is checked like the image policy: `https` only, no user info, private IPv4 ranges refused, a root-relative URL only with `baseOrigin`. A renderer is called only for an allowed URL, with the URL as the policy normalised it. You may supply your own `VideoRenderer` or `AudioPlayerRenderer` instead of the platform ones.

**Platforms.**

| Platform | Player | `posterUrl` |
|---|---|---|
| Android | Media3 `ExoPlayer` in a `PlayerView` | not shown |
| iOS | `AVPlayer` in an `AVPlayerViewController` | not shown |
| Web (js, wasmJs) | HTML `video` and `audio` elements | the `poster` attribute |
| Desktop (JVM) | none: the hooks are `null`, so the basic placeholder naming Desktop is drawn | not applicable |

No player autoplays. Audio shows its `description` as a title above play, pause and seek controls, and uses it as the screen-reader label. Each player is released when the component leaves composition.

**Errors.** A renderer reports a playback failure through its `onError`; the component writes one line to `SduiDiagnostics` per call, naming the component and the exception class and never the URL, host or message. The renderer keeps its own error display.

**What remains.**

- Only the first URL is checked. ExoPlayer, AVPlayer and the browser follow redirects and resolve DNS themselves, with no per-hop allowlist, so an allowed origin that redirects elsewhere is followed. Playlists (HLS, which AVPlayer and Safari play natively) may load segments and keys from other origins; Android ships no HLS module.
- The web elements carry no `crossorigin` attribute, so the browser may send the media origin's own cookies.
- On the web the element is a DOM overlay above the Compose canvas and is not clipped by a scroll container.
- iOS is compile-checked only; this repository has no arm64 simulator host, so iOS playback was not run.
