# CatgirlDownloaderGo

A Go rewrite of [CatgirlDownloaderQT](https://github.com/diverselightchara/CatgirlDownloaderQT), with a hand-built Material 3 Expressive interface. GPL-3.0-or-later.

## Why Wails

Wails v2 uses the system GTK/WebKit renderer on Linux. It lets the interface use real spring physics, morphing vector shapes, expressive typography and image-derived Material color schemes without bundling Chromium. Gio is lean but would require rebuilding accessible form controls and the entire expressive component vocabulary. Wails offers the better fit for this design.

This is one executable with embedded frontend assets, **not a statically linked or dependency-free executable**. GTK 3, WebKitGTK 4.1, glibc and their dependencies must be installed. It does not require Python, Qt, Flatpak, Node or a local web server at runtime. Development dependencies are separate.

## Features

Catgirl (nekos.moe), Waifu (waifu.im) and Danbooru source selection; manual refresh; configurable automatic discovery from 1 to 3600 seconds; native image save dialog; artist and original-source information; Danbooru search tags; persistent preferences. Existing Qt preferences are imported when no Go configuration exists.

Content filtering defaults to Block NSFW. The upstream content-mode choices are retained. Provider ratings are not a guarantee of appropriate content. Forbidden tags are moderated and metadata is checked before downloading. Network operations require HTTPS, have deadlines and byte/dimension limits, reject private-network destinations, and prevent overlapping downloads.

The interface includes tonal surfaces, large rounded filled and tonal buttons, shape morphing, damped spatial springs, a wavy loading indicator, locally bundled Fredoka/Nunito type, image-derived Material Expressive palettes, dark mode and reduced-motion support. Keyboard shortcuts are Ctrl+R for refresh, Ctrl+S for save and Ctrl+Q for quit.

## Linux build

On Artix/Arch install build dependencies and the system renderer:

`sudo pacman -S go nodejs npm base-devel gtk3 webkit2gtk-4.1`

Use Go 1.26.2 or newer and Node/npm for rebuilding the frontend. On Debian-like distributions the corresponding development packages are libgtk-3-dev and libwebkit2gtk-4.1-dev.

Run `make build` and `make test`.

The resulting linux-amd64 executable is in dist/CatgirlDownloaderGo. GTK supports Wayland; KDE/Artix Wayland still requires testing on the target machine. The provided binary is built against the sandbox's system libraries; rebuild locally if your distribution has older glibc. Native save dialogs may be GTK dialogs rather than KDE portal dialogs.

The frontend can be previewed with a static server from frontend/ and ?preview=empty or ?preview=1. Preview uses an original nonsexual SVG fixture and does not query image providers. Desktop calls require the executable. Screenshots and tests use this fixture, never unfiltered provider content.

## Design references

[Building with Material 3 Expressive](https://m3.material.io/blog/building-with-m3-expressive), [motion physics](https://m3.material.io/styles/motion/overview/how-it-works) and [wavy progress indicators](https://m3.material.io/components/progress-indicators/overview). This is an independent implementation of those design principles, not an official Google component library.

Original application by Nyarch Linux, forked by Chara Yurichka. See LICENSE and THIRD-PARTY-LICENSE.txt for software, dependency and font notices.
