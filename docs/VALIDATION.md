# Android validation

Native implementation replaces the previous Go/Wails desktop experiment without rewriting its history. Source reference is CatgirlDownloaderQT commit 59d52e45e9897d3b415f4c37a6966a2fc843eb3e. Original upstream desktop captures were produced by the actual PySide6/Kirigami application and reviewed; no upstream QML was modified.

Build checks: assembleDebug, assembleDebugAndroidTest and testDebugUnitTest succeed. Seven JVM tests cover provider moderation across all modes, missing/null/wrong-type flags/tags, Danbooru ratings, literal query validation, prohibited-tag normalization, HTTPS hosts/redirects, private DNS, preferences and dimensions/limits. Android lint has zero errors and thirteen warnings, mainly pinned dependency updates and optional KTX suggestions. Material3 alpha29 is intentionally retained per the request, rather than upgrading to beta.

Instrumentation tests cover save transaction rollback on write/publish failures, original-byte MediaStore round trips, settings persistence and validation, and the actual native fixture UI. The UI test captures main/menu/settings/category screens after waiting for Compose idle. Auto uses lifecycle STARTED and cancellable jobs; reload generation checks prevent a cancelled request from changing the loading state of its replacement. A dedicated virtual-time timer test is not included.

No live provider image was fetched for testing. Tests use JSON fixtures and the bundled safe PNG. Current preview supports PNG/JPEG/GIF/WebP and retains original bytes for saving; animated formats show a static frame. Provider availability/authentication is not verified by the offline tests. Moderation is only as accurate as provider metadata.

Compile SDK 37.1 is installed; AGP 9.1.1 warns that it was officially tested through 37.0, but the actual builds succeed. The debug APK includes arm64-v8a, armeabi-v7a, x86 and x86_64 AndroidX graphics-path libraries. Universal compatibility is established by APK contents; only x86_64 emulator execution is tested, not physical arm64 hardware.

Release assembleRelease succeeds with R8 minification and resource shrinking. apksigner verifies APK Signature Scheme v2 with the laptop-generated RSA-4096 release certificate. Certificate SHA-256 is 84e0d994ff8a4745453fcdaa07d672e9a739551f7f287a6ad5603f84ace59385. Release APK is 2,602,226 bytes. Temporary sandbox key/password copies were deleted after verification; originals remain on the owner’s laptop. Native screenshot/runtime verification remains incomplete.
