# Catgirl Downloader Go

A Go/Wails v2 rewrite of Chara's CatgirlDownloaderQT fork. The interface is hand-built Material 3 Expressive, with image-derived HCT color roles, rounded tonal controls, Fredoka display type, responsive layouts, shape morphing, physics-based spatial motion and a wavy indeterminate loading indicator. All assets are embedded; no frontend CDN or Node runtime is needed to run the app.

## Run and build

The supplied executable is **Linux amd64, dynamically linked**. It needs system GTK 3, WebKitGTK 4.1, GLib/GIO, normal desktop font/rendering libraries and a graphical session. It is not a static portable binary and does not bundle a browser engine. Built on Ubuntu 24.04 with Go 1.26.6 and Wails 2.15.0; newer glibc compatibility is required. For other distributions, build locally.

On Artix/Arch, install build dependencies and runtime libraries:


	sudo pacman -S --needed go gcc pkgconf gtk3 webkit2gtk-4.1
	make build
	./dist/CatgirlDownloaderGo

On Ubuntu 24.04:


	sudo apt install build-essential pkg-config libgtk-3-dev libwebkit2gtk-4.1-dev
	make build

The committed frontend bundle is ready to embed. To modify the UI, install Node/npm and run `make ui`, then `make build`. Check with `make vet test`. For UI smoke tests run a local server in `frontend/` on port 38429, then `npm run test:ui` (requires `npx playwright install chromium`).

## KDE and Wayland

This is a GTK/WebKit app, not a Qt/Kirigami app. It can run under a KDE Wayland session with the GTK Wayland backend; the compositor, WebKit build and installed graphics drivers determine behavior. An Artix/KDE Wayland machine has **not** been tested here. If your WebKit compositor path fails, try `GDK_BACKEND=x11 ./dist/CatgirlDownloaderGo` with XWayland installed. This is a fallback, not a guarantee. Native save dialogs follow GTK's system integration and may not look like Qt dialogs. Do not disable the WebKit sandbox to work around unrelated errors.

## Behavior and upstream parity

The reviewed upstream is `diverselightchara/CatgirlDownloaderQT` at `59d52e45e9897d3b415f4c37a6966a2fc843eb3e`. All Python source and QML views were reviewed before implementation.

The app preserves Catgirl (nekos.moe), Waifu (waifu.im), and Danbooru providers; their query modes; artist/source metadata; provider-based suggested filenames; original-byte saving through a native save dialog; source changes; initial automatic loading; auto-refresh off by default; a five-second default interval, clamped to 1–3600 seconds; Danbooru literal tags and retry moderation; content-mode persistence; errors and the previous image surviving failures; Ctrl+R, Ctrl+S and Ctrl+Q; art/about/settings views.

Safe content is the default. Content categories mirror upstream's three modes. Provider ratings cannot guarantee that every safe-rated result is appropriate. One native validation launch ran with demo mode unexpectedly absent and fetched a safe-rated provider result. That launch was stopped and its screenshot discarded. Final native validation used the original fixture. Moderation tests use harmless JSON fixtures. Screenshots use an original, nonsexual illustration of an actual cat.

Preferences are saved atomically to `$XDG_CONFIG_HOME/catgirldownloadergo/config.json` (normally `~/.config/catgirldownloadergo/config.json`). On first launch, existing QT preferences are read if there is no Go config. The QT file is never modified. Invalid settings fall back safely. Dynamic-color and reduced-motion preferences are local to the embedded webview. The system reduced-motion preference is also honored.

Intentional hardening beyond upstream includes HTTPS-only image/source links, redirect limits, an exact provider-host allowlist plus DNS/IP checks preventing private-network fetches, 32 MiB response limits, 40 megapixel dimension limits, sanitized filenames, safe text rendering, rejection of rating overrides, OR/tilde operators, metatags and moderated-tag transformations in user tags, immutable source snapshots during requests and a queued refresh when selection changes mid-load. PNG, JPEG, GIF and WebP are supported. Other formats fail visibly instead of being saved as misleading PNGs. There is no general-purpose backend file-write API exposed to JavaScript.

Metadata requests use a bounded 40-second aggregate context and a 10-second response-header timeout. Image requests have a 30-second HTTP timeout; an overall refresh is bounded to 70 seconds. Unlike upstream's per-request timeout shape, retry time is also bounded. Animations use an actual requestAnimationFrame spring integrator, not cubic-bezier approximations. Spatial springs can overshoot; effects should not. Current spatial parameters are product-tuned, not claimed as a bit-for-bit implementation of Compose tokens.

The browser preview (`?preview=1` or `?preview=empty`) is a fixture-only mode with no network provider access or native saving. `CATGIRLGO_DEMO=1` enables that safe fixture in the native binary. It is not a substitute for end-to-end service testing.

## Why Wails

Wails v2 fits a small Go desktop application with an embedded hand-built web interface, typed Go method bindings and native dialogs. It avoids shipping an Electron browser and Python/Qt stack while allowing the requested Expressive motion and dynamic-color system. It does trade those bundled dependencies for system GTK/WebKit requirements.

References used:

* [Wails architecture and bindings](https://wails.io/docs/howdoesitwork/)
* [Wails Linux installation](https://wails.io/docs/gettingstarted/installation/)
* [Building with M3 Expressive](https://m3.material.io/blog/building-with-m3-expressive)
* [M3 motion physics](https://m3.material.io/styles/motion/overview/how-it-works)
* [Motion specifications](https://m3.material.io/styles/motion/overview/specs)
* [Material Color Utilities](https://github.com/material-foundation/material-color-utilities)

The requested chub search was tried for Wails and wailsapp. There was no matching Wails reference; official Wails docs and installed v2.15.0 source were used instead.

## License

GPL-3.0-or-later, matching upstream. Nyarch Linux's upstream authorship is retained. Fredoka/Nunito use SIL OFL (included alongside fonts); Google's Material Color Utilities uses Apache-2.0 (included in THIRD-PARTY-LICENSE.txt). Go dependency licenses remain those of their modules; redistribution must retain applicable notices. No repository push or credentials are needed for these build steps.

## Validation limits

Go race tests pass with 68.9% statement coverage. Browser smoke tests pass for empty, loading, loaded, settings, tags, source changes, compact/dark layouts and reduced motion. Final native GTK/WebKit fixture screenshot was inspected successfully under Xvfb. Native save/overwrite dialogs, live provider schema compatibility and Artix/KDE Wayland remain unverified. Missing NSFW flags or moderation tag arrays fail closed before image fetching; incompatible provider schemas will show errors rather than bypass moderation. This is deliberately stricter than upstream.
