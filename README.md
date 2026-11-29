# A.R.E.K ANDROID REVERSE ENGINEERING KIT (formally Application Box)

**Windows Android Reverse Engineering Kit**

AREK is an open-source desktop toolkit for Android reverse engineering: APK
decompiler, APK rebuild, smali injector, JNI injector, .so injector, APK signer,
ad and protection scanning, device management, native instrumentation and media
tooling, all in one JavaFX/Swing application.

Made with love by **inks** — built over years of personal research and modding workflow.

[Discord: https://discord.gg/azHyaRSXX3](https://discord.gg/azHyaRSXX3)

**Auth access code:** `654321`

## About

This is a personal tool that grew from my own Android research and modding workflow.
I'm publishing it because someone out there might need exactly this, and if it saves
you a fraction of the time it took to assemble, it's worth sharing.

Be aware that some parts may still be faulty or rough around the edges — this
is a tool that grew organically from a personal project, and not everything has
been battle-tested on every device or APK. I'll keep updating and fixing things
as I learn about issues. If something misbehaves, hit the Discord and tell me.

**Disclaimer:** AREK is a wrapper that bundles and integrates many excellent
open-source projects. I did not create the underlying tools — credit goes to
their respective authors and maintainers:

- [apktool](https://github.com/iBotPeaches/Apktool) — APK decompilation/recompilation
- [aapt2](https://android.googlesource.com/platform/frameworks/base/+/master/tools/aapt2) — Android Asset Packaging Tool
- [zipalign](https://developer.android.com/studio/command-line/zipalign) — APK alignment
- [apksigner](https://developer.android.com/studio/command-line/apksigner) — APK signing
- [ADB](https://developer.android.com/studio/command-line/adb) — Android Debug Bridge
- [scrcpy](https://github.com/Genymobile/scrcpy) — Screen mirroring
- [Frida](https://frida.re/) — Dynamic instrumentation
- [FFmpeg](https://ffmpeg.org/) — Media processing
- [yt-dlp](https://github.com/yt-dlp/yt-dlp) — Video downloader
- [apkeep](https://github.com/EFForg/apkeep) — APK downloader
- [7-Zip](https://www.7-zip.org/) — Compression
- [FlatLaf](https://www.formdev.com/flatlaf/) — Look and feel
- [Gson](https://github.com/google/gson) — JSON parsing
- [OkHttp](https://square.github.io/okhttp/) — HTTP client
- [JavaFX](https://openjfx.io/) — UI framework

Each bundled project keeps its own licence — see the **CREDITS** view in the app
for links and licence names.

## Highlights

- **APK Tool / APK Decompiler** - decompile, edit and rebuild APKs (apktool, zipalign, apksigner).
  The recompile button builds every queued decompiled target in sequence, then
  offers the optional Deep Scan (ads, protections, permissions).
- **APK SourcePack Injector** - smali, JNI and `.so` injection across targets.
- **SmaliScanner / Sauron** - 20+ ad SDKs, protection detection and modding score.
- **ADB Connector / Explorer** - USB, TCP/IP, QR pairing, file management.
- **Screen Share** - one-click scrcpy mirroring from the pinned toolbar.
- **AVD Workshop** - emulator creation and integrity-bypass helpers.
- **Frida** - PID scan, script execution, gadget and server workflows.
- **Media tools** - YouTube/Instagram downloaders, FFmpeg utility, audio mastering.
- **OwlCat AI** - bring-your-own-key assistant for analysis and batch scripting.
- **Task Manager** - live process list with elapsed/CPU stats, end and restart.
- **Credits** - every open-source dependency, licence and project link in-app.

Keywords: APK decompiler, APK signer, APK tool, smali injector, JNI injector,
.so injector, Android reverse engineering, APKTool, zipalign, adb, scrcpy,
Frida, ADB connector, APK decompilation, APK modding, Android modding,
reverse engineering toolkit, APK analysis, mobile reversing.

## UI

The pinned toolbar is always visible:

`PANELS | CREDITS | TASKS | SCREEN SHARE | DISCORD | SETTINGS`

All chrome resolves from the active FlatLaf theme through a single colour
module, so text stays readable on every bundled theme (including light ones).

## Build

Requirements: JDK 21 (Gradle 8.10 does not support running on JDK 24).

```bat
gradlew build
gradlew run
```

## Bundled tools

External binaries live under `ApkBox_Environment/Resources/`, grouped by use case:

```
reverse_engineering/   apktool, apksigner, aapt2, zipalign, editors,
                       keystore, IL2CPP/.NET tooling, crypto
networking/adb/        adb + USB DLLs
networking/scrcpy/     scrcpy and its runtime files
networking/pentest/    aircrack-ng, hashcat, hcxdumptool, libusb
media_tools/           ffmpeg (+ DLLs), yt-dlp
downloaders/           apkeep
compression/           7-Zip
ui/                    icons and optional credits logos
```

The resolver searches these folders recursively, so older installs that keep a
binary in the old flat `Resources/` root keep working.

## Workspace

`ApkBox_Environment/` beside the JAR:

```
Decompiled/  Compiled/  Extracted/  Payloads/  Logs/  Resources/
```

## Links

- Discord: https://discord.gg/azHyaRSXX3
- Source: https://github.com/inksthedev/AREK
- Issues and pull requests are welcome.

## Privacy

No telemetry is sent by default. Optional anonymous usage events contain only
an action label and the app version - never a hostname, machine id or IP.