# Catgirl Downloader Go

“Go” means **on the go**. This is the native Android version of [My enhancement-focused CatgirlDownloaderQT fork](https://github.com/diverselightchara/CatgirlDownloaderQT), based on Catgirl Downloader by Nyarch Linux. It is written in Kotlin and Jetpack Compose. No Go backend, Wails, WebView or JavaScript frontend remains; the earlier desktop experiment remains in Git history.

The original Qt control order is retained: refresh at the left, Auto and its switch, Catgirl/Waifu/Danbooru source selector, conditional Danbooru gear, save, then menu. On narrow Android screens the actions wrap into two rows rather than shrinking touch targets. Images use aspect-fit below the toolbar. The menu contains About Art, Settings, About Catgirl Downloader and Quit, in the original order. Settings has the Images section, the three-way NSFW Mode dropdown (Show everything, Only NSFW, Block NSFW), an interval from 1–3600 seconds, and Close. Default is Block NSFW, Auto off, five seconds. Preferences persist privately; Auto pauses outside the foreground.

## Material 3 Expressive

This uses real AndroidX Material3 **1.5.0-alpha29** APIs: MaterialExpressiveTheme, MotionScheme.expressive(), expressive morphing IconButton shapes, and LoadingIndicator. Android 12+ uses system dynamic colors; older devices use a rose fallback. This is an alpha dependency, not a claim of stable API compatibility.

Reference: https://developer.android.com/jetpack/androidx/releases/compose-material3 and https://developer.android.com/reference/kotlin/androidx/compose/material3/LoadingIndicator.composable .

## Build and install

Requires JDK 17 or newer, Android SDK platform 37.1 and build-tools 37.0.0. Set ANDROID_HOME or create local.properties containing sdk.dir=/your/android-sdk. The checked-in Gradle wrapper is 9.3.1, Android Gradle Plugin is 9.1.1, and the Compose compiler plugin is Kotlin 2.2.10. AGP uses built-in Kotlin. Dependencies include Activity Compose 1.13.0, Compose UI/Foundation 1.13.0-alpha01, Lifecycle 2.10.0, OkHttp 4.12.0, coroutines 1.10.2 and kotlinx-serialization-json 1.9.0.

Run ./gradlew :app:assembleDebug :app:testDebugUnitTest. Install app/build/outputs/apk/debug/app-debug.apk with adb install -r. Run ./gradlew :app:connectedDebugAndroidTest on an Android 10+ device/emulator for MediaStore, rollback and preference tests.

Minimum Android is 10 (API 29); compile/target SDK is 37.1/37. The debug APK is a universal APK, including the AndroidX graphics-path native dependency for arm64-v8a, armeabi-v7a, x86 and x86_64. It is debug-signed, not a release/store build. Build artifacts live in ignored dist/ and build/ directories. Do not put a release signing key in this repository.

## Saving and safety

Save writes the original downloaded bytes, not a recompressed bitmap, to Pictures/CatgirlDownloaderGo via scoped-storage MediaStore. It sets IS_PENDING during the transaction, publishes only on success and deletes the pending record after write/publish failure. No broad storage permission is requested. GIF/WebP original bytes are retained, though the preview is a static decoded frame.

Missing/null/wrong-type moderation flags, tags or ratings fail closed. Prohibited tags are normalized and filtered. Danbooru accepts only literal conjunctive tags, rejects operators/rating overrides and applies the selected rating itself. Metadata and image requests allow only exact approved HTTPS provider hosts, reject private/reserved DNS answers and recheck every redirect. Metadata is capped at 2 MiB, images at 32 MiB and 40 million pixels, with timeouts and bounded preview decoding. These checks depend on providers' metadata being truthful; they cannot independently classify an image. Provider schema changes fail safely and may require a code update. No unsafe provider content was fetched for screenshots or testing.

## Native screenshots and offline fixture

Native Android screenshots are pending emulator verification; no browser renders are presented as native captures. The original Qt references were captured independently from unmodified upstream QML at 59d52e45.

The debug build alone accepts adb shell am start -S -n xyz.chararom.catgirldownloadergo/.MainActivity --ez fixture true and optional --es screen menu/category/settings. This loads the bundled original safe fixture without networking, including when refreshing or changing settings. Release builds ignore these extras. Use the fixture for repeatable UI testing.

## License and attribution

GPL-3.0-or-later; see LICENSE. Original Catgirl Downloader by Nyarch Linux; My enhancement fork and this Android port by Chara Yurichka and contributors. THIRD-PARTY-LICENSE.txt preserves the Apache 2.0 license text used by AndroidX/OkHttp; dependencies retain their own licenses (Kotlin/serialization Apache 2.0, coroutines Apache 2.0, JUnit EPL 1.0). No previous web fonts or desktop binaries are bundled.

## Release signing and launcher icon

The launcher uses the original Nyarch/Qt SVG artwork as an adaptive vector foreground, centered inside the 66dp safe zone, with its cream background and a monochrome themed variant for Android 13+. Original SVG is preserved in docs/upstream-icon.svg.

For release builds set CATGIRLGO_KEYSTORE to the private JKS path, CATGIRLGO_STORE_PASSWORD and CATGIRLGO_KEY_PASSWORD to its password. Alias is catgirlgo. Run ./gradlew :app:assembleRelease, then adb install -r app/build/outputs/apk/release/app-release.apk. Release enables R8 minification and resource shrinking. Keys and passwords must never be committed. Release and debug certificates differ; switching between them requires uninstalling the other build, which removes its private preferences. Keep the original release key backed up securely for future updates.

### Filtering and media

Blacklisted literal tags are space-separated in Settings. Search/blacklist conflicts
are rejected and stop auto reload. Danbooru searches have a two-tag anonymous budget,
including the rating filter; blacklist exclusions that do not fit that budget are
still enforced locally. Other tagged sources retry at most three times after the
initial attempt. Kitsune has no post tags and therefore fails closed when a
blacklist is configured. Waifu exclusions are also sent as `ExcludedTags`.

Danbooru requests 20 random candidates and skips unsupported or moderated metadata.
Yande.re uses `order:random`; its `s` rating means safe, unlike Danbooru's `s`.
Only the observed `files.yande.re` CDN is approved. Existing hard forbidden-tag
filters always apply, including to videos.

Static images, animated GIF/WebP and MP4/WebM are supported. Image downloads remain
limited to 32 MiB and 40 million pixels. Videos are capped at 64 MiB, and local
container dimensions are checked against the same pixel limit before playback.
ExoPlayer reads already downloaded bytes only, never remote URLs. Unsupported
containers/codecs fail visibly. Playback is manual and pauses in the background;
animations stop when backgrounded. Saved videos go to Movies/CatgirlDownloaderGo;
images go to Pictures/CatgirlDownloaderGo, preserving format and MIME type.
Images have pinch zoom, bounded pan, double-tap reset and a toolbar fit/fill toggle.

Feature credits: blacklist behaviour ports ideas from upstream PR #18 by n0bcode;
Danbooru batching and autocomplete port PR #23 ideas by Radinux. Yande.re addresses
upstream issue #26. Android media playback uses AndroidX Media3 (Apache-2.0) and
platform ImageDecoder (Android 10+).

### Optional app lock

App lock is off by default. Enabling requires a successful strong biometric or
Android device credential authentication. Cold starts always lock; the background
timeout can be Immediately, 30 seconds (default), or 5 minutes. While locked, the
browsing composition and its image requests do not exist. FLAG_SECURE prevents
screenshots/recents previews for the entire time app lock is enabled.
A device PIN, pattern or password must already be enrolled. On Android 11+ the
AndroidX BiometricPrompt uses BIOMETRIC_STRONG | DEVICE_CREDENTIAL. Android 10 does
not support that combination, so its strong biometric prompt offers a screen-lock
fallback using Android's credential confirmation activity; devices without strong
biometrics go straight to that credential confirmation. No app PIN is stored.

### Wallpaper

The current static image (or first GIF/WebP frame) can be sent to Android's native
wallpaper preview with a temporary private FileProvider URI and read grant. The
system preview controls cropping and destination. If no compatible native setter
is available, the app asks Home / Lock screen / Both before applying via
WallpaperManager. Videos are disabled. Decoding/writing/applying run off the main
thread. The SET_WALLPAPER normal permission supports that fallback; no runtime
permission or storage permission is requested. Only the dedicated wallpaper
cache directory is shared, not arbitrary app files.

### Optional launcher disguise

Settings includes an off-by-default app disguise with Calculator, Calendar and
Clock launcher identities. Each opens a working local utility instead of the
browser. Calculator supports basic arithmetic with multiplication/division
precedence; Calendar includes a month grid and YYYY-MM navigation; Clock shows
live local time. No additional permissions are used.

During setup, choose and repeat the visible secret before applying. For
Calculator, enter the 4–12 digit code and press equals. For Calendar, long-press
the chosen YYYY-MM-DD date (use month navigation to reach it). For Clock, hold
the displayed time continuously for the chosen 2–10 seconds. Returning from the
background or pressing Back from the real app returns to the decoy. Rotation
also returns to the decoy. App lock still gates the real app after the gesture;
its existing secure-window policy is unchanged.

Only the selected launcher alias is enabled. Some launchers update slowly or
remove pinned shortcuts when aliases change. The task label/icon matches the
selected disguise, but this is not a way to hide installation from Android
Settings, package inspection or system permission screens. Keep the secret
somewhere safe. Disguise can be changed or removed from the real app's settings.
Secrets are stored locally in private, non-backed-up app preferences, not as a
replacement for device authentication.
