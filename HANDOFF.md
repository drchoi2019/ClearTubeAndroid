# ClearTube for Android — Handoff Notes

Android version of `/Volumes/Storage/apps/ClearTube` (macOS). Same rules: UI strings in English, no autoplay
(except the opt-in Autoplay switch in an opened playlist, default off), no PiP, no background/notification player,
no login, no subscriptions, the list never changes when a video is opened, thumbnails are `i.ytimg.com/vi/<id>/mq2.jpg`,
search filters mirror youtube.com only. Audio-only downloads. Version 0.1 (2026-12-18), **never built yet**.

## Build / install
Double-click `빌드설치.command` (Gradle 8.14.3 wrapper → `assembleDebug` → adb install → launch).
Claude does not build or run adb for Android projects; the owner runs it and reports.
`local.properties` has `sdk.dir`; the debug keystore is `keystore/debug.keystore` (password `android`).

Stack: AGP 8.13.2, Kotlin 2.3.21, compileSdk/targetSdk 36, minSdk 31, Compose BOM 2026.05.01 (same as Cloudplayer),
NewPipeExtractor `com.github.teamnewpipe:NewPipeExtractor:v0.27.1` (JitPack, needs `desugar_jdk_libs_nio`),
Media3 1.10.1 (exoplayer, hls, datasource, database, ui), OkHttp 4.12, Coil 2.7.

## Files (`app/src/main/java/com/cleartube`)
| File | What it does |
|---|---|
| `ClearTubeApp.kt` | NewPipe init (device locale/country), Coil image loader with 1 GB disk cache |
| `Net.kt` | Shared OkHttp client, `OkDownloader` (NewPipeExtractor's HTTP) |
| `YouTube.kt` | `Video` model, search with our own `sp` (see below), channel videos tab, playlist, `resolve` (StreamInfo), comments, SponsorBlock |
| `Filters.kt` | YouTube filter groups and `sp` builder (bytes copied from the Mac `Filters.swift`), language filter |
| `AppModel.kt` | ViewModel: tabs, search, opened pages per tab, ExoPlayer, playlist queue/autoplay/prefetch, SponsorBlock skipping, comments, sleep timer, cache clearing |
| `MediaCache.kt` | Media3 `SimpleCache` in `files/media_cache` (LRU, size from Settings, default 4 GB), stable cache keys for googlevideo URLs |
| `AudioDownloads.kt` | m4a download in 4 MB `&range=` chunks → MediaStore `Music/ClearTube` → Drive upload (Retry); share sheet |
| `GoogleDrive.kt` | AuthorizationClient token (`drive` scope), finds `_음악` anywhere / creates `ClearTube` inside, resumable upload |
| `Favorites.kt` | Favorites tree + JSON identical to the Mac app (`{"app":"ClearTube","version":1,"items":[...]}`, sorted keys, ISO8601 dates, uppercase UUID ids) |
| `Settings.kt` | SharedPreferences: theme, autoplay, SponsorBlock categories, video cache GB, Drive connected (+ cached `driveFolderId`) |
| `MainActivity.kt` | Edge-to-edge, landscape + video = full screen (system bars hidden), Back pops pages/folders, pause on stop |
| `MainScreen.kt` | Top bar (sleep timer, theme, settings), player (`PlayerView`), video info (favorite, download audio), tabs |
| `Lists.kt` | Search tab + filter panel, result rows (long-press menu), channel/playlist page, Comments, Downloads |
| `FavoritesUI.kt` | Folder browsing, new/rename/move/delete, import/export (SAF), folder picker |
| `SettingsDialog.kt` | SponsorBlock, Connect/Disconnect Google Drive, cache size / usage / Clear Cache |

## How YouTube access works
- **Search**: NewPipeExtractor sends only fixed `params` (all/videos/channels/playlists). `YouTube.search` builds the
  `youtubei/v1/search` request itself (`prepareDesktopJsonBuilder` + `getJsonPostResponse`) with our `sp` and parses
  items with the extractor's public item extractors. Shorts (`shortsLockupViewModel` / `reelItemRenderer`) are parsed by hand.
- **Playback**: v0.27.1 uses only the visionOS client; `StreamInfo.hlsUrl` (HLS master, video+audio) is played with
  `HlsMediaSource` through `CacheDataSource`, visionOS user agent, max 1920×1080. Fallback: best muxed progressive stream.
- **Downloads**: highest-bitrate original-language m4a (`AudioStream`, PROGRESSIVE_HTTP), GET with `&range=a-b`.
- **Google Drive** (plan B, owner's choice): Drive REST with an AuthorizationClient token, full `drive` scope (needed to
  find the existing `_음악` folder). Target `_음악/ClearTube`; the phone copy in Music/ClearTube is kept.
  Android OAuth client "ClearTube Android" is registered (2026-12-18) in Cloud project `cloudplayer-505505`
  (console account: choi2019), `drive` scope added to Data access. Values: package `com.cleartube`,
  SHA-1 `9A:25:29:64:AE:AE:56:94:55:36:55:5E:EF:FE:55:C4:76:0F:2A:1B` (keystore/debug.keystore, copied from Cloudplayer — same key as Cloudplayer and Aview; do not replace), `drive` scope allowed.

## Fix log
- nanojson is `implementation` in the extractor → added to the app (same commit).
- `var x by mutableStateOf … private set` + `fun setX` clash on the JVM → settings functions are `saveX`.
- `LazyListState.scrollToItem` waits for the list's first layout; called before the first search it hung forever
  (search "dead") → `requestScrollToItem`.
- UX: tabs are icon + 11 sp label (Tab content overload, no 16 dp padding), 40 dp pill search box, sleep timer icon is Timer.

## Not verified
Playback (HLS GET vs NewPipe's POST data source), audio download GET with `&range=`, Drive upload.

### 2026-12-18 fixes (unverified)
- Playback stalled (black screen, buffer ~1/3): now plays NewPipe-style — video-only (≤1080p) + m4a audio via
  MergingMediaSource; googlevideo stream requests are POST with body `x\0` and an `rn` counter (MediaCache.youtubeRequest).
  HLS is the one-time fallback on error.
- Audio/Video mode toggle (headphones/videocam button under the player, `audioOnly` pref); audio mode shows the thumbnail.
- Drive: existing Mac-made `_음악` is stored NFD, so lookup missed it and created a duplicate. findFolder now searches
  NFC+NFD names, oldest first; folder cache key bumped to `driveFolderId2`.
