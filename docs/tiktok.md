# TikTok mode

WearTok uses the native watch player to show public videos. Try the creator `@scout2015`, or share a [single example post](https://www.tiktok.com/@scout2015/video/6718335390845095173). Public availability varies with region, age restrictions and creator settings.

## What the watch can load

| Source | What to expect |
| --- | --- |
| Public feed | The first group of videos TikTok presents to a signed-out visitor. It may be small and repeat on refresh. |
| Creator | Recent public videos from a [creator profile card](https://developers.tiktok.com/docs/en/embed-creator-profiles). This usually gives a longer queue. |
| Shared post | One video from a public TikTok post. The provider accepts full links and `vm.tiktok.com`, `vt.tiktok.com` and `www.tiktok.com/t/` short links. |

The watch provider handles public videos. The [phone browser](browser.md) can send titles and links from a For You page if available. You can also opt in to [account actions](features.md#account-actions) through the linked browser. TikTok's [Display API](https://developers.tiktok.com/doc/display-api-overview/) exposes authorized creator data. Its [embedded player](https://developers.tiktok.com/docs/en/embed-player) requires a browser engine. The Pixel Watch 3 used in development had no system WebView.

## Implementation and privacy

[TikTokProvider](../watch/src/main/java/uk/me/phi/weartok/tiktok/TikTokProvider.kt) reads public page data over HTTPS. This is an unofficial integration. The server-rendered fields can change, TikTok can decline requests, and a video may expire between loading and playback. If a link expires, reopen its source. If TikTok rate-limits requests, wait before retrying.

Requests go directly to TikTok and its media hosts. Each page gets a fresh, in-memory cookie jar. A clip on a TikTok subdomain may need the anonymous session cookies from its own page for playback. The provider never asks for account cookies or passwords. Keep stream URLs and headers out of logs, shared queues and persistent storage. Save only the public source link if you want to reopen a clip.

## Open-source research

- [TikTokPlus](https://github.com/GabryDX/TikTokPlus) is an Apache-2.0 Android web wrapper. It depends on a browser engine.
- [ProxiTok](https://github.com/pablouser1/ProxiTok) is an AGPL-3.0 server-side alternative frontend. It requires a server to handle TikTok requests.
- [OffTikTok](https://github.com/MarsHeer/offtiktok) is a web client with a short-video feed. Its README mentions MIT licensing.

The provider was written independently. None of these projects' code is included in it.

## Verification

Run `gradlew.bat :watch:testDebugUnitTest` on Windows. The offline tests cover input normalization, host validation, private and missing posts, deduplication, page-state parsing and cookie scoping.

To check live availability, load a creator, then a full shared link. With the returned headers, a request for `Range: bytes=0-0` on the first clip should return an MP4 response. A range check establishes that the server returned media. Verify decoding, scrolling and audio separately on the watch.
