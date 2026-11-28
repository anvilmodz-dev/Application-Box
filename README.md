# A.R.E.K ANDROID REVERSE ENGINEERING KIT (formally application Box)

**Windows Android Reverse Engineering Kit**

AREK is an open-source desktop toolkit for Android reverse engineering: APK
decompiler, APK rebuild, smali injector, JNI injector, .so injector, APK signer,
ad and protection scanning, device management, native instrumentation and media
tooling, all in one JavaFX/Swing application.

Made by **inksthedev** for the community, built to be improved by the community.

[Discord: https://discord.gg/azHyaRSXX3](https://discord.gg/azHyaRSXX3)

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

Each bundled project keeps its own licence - see the **CREDITS** view in the app
for links and licence names.

## Workspace

`ApkBox_Environment/` beside the JAR:

```
Decompiled/  Compiled/  Extracted/  Payloads/  Logs/  Resources/
```

## Community

- Discord: https://discord.gg/azHyaRSXX3
- Issues and pull requests are welcome. AREK was made by inksthedev for the
  community and exists to make reverse engineering transparent and to push back
  against corporate lock-in and user-hostile software practices.

## Privacy

No telemetry is sent by default. Optional anonymous usage events contain only
an action label and the app version - never a hostname, machine id or IP.
