# ANDROID REVERSE ENGINEERING KIT ()

A.R.E.K formerly application box was an open-source desktop toolkit for Android reverse engineering: APK
decompiler, APK rebuild, smali injector, JNI injector, .so injector, APK signer,
ad and protection scanning, device management, native instrumentation and media
tooling, all in one JavaFX/Swing application.

[Discord: https://discord.gg/azHyaRSXX3](https://discord.gg/azHyaRSXX3)

**Auth access code:** `654321`

## About

This was a personal tool that grew from my own Android research and modding workflow.
I'm publishing it because someone out there might need exactly this, and if it saves
you a fraction of the time it took to assemble, it's worth sharing.

Some parts may still be faulty or rough around the edges — this
is a tool that grew organically from a personal project, and not everything has
been battle-tested on every device or APK. I'll keep updating and fixing things
as I learn about issues. If something misbehaves, hit the Discord and tell me.

**Disclaimer:** A.R.E.K is a wrapper that bundles and integrates many excellent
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

- **APK Tool / APK Decompiler** - queue APKs for decompilation and decompiled
  folders for rebuild; `Decompile All` / `Recompile All` run the whole queue in
  order (apktool, zipalign, apksigner), then the optional Deep Scan (ads,
  protections, permissions).
- **APK SourcePack Injector** - smali and JNI injection across multiple targets.
- **APK to APK `.so` injection** - scan a source APK, tick which native
  libraries to carry over, then inject, align and sign without decompiling.
- **SmaliScanner / Sauron** - 20+ ad SDKs, protection detection and modding score.
- **ADB Connector / Explorer** - USB, TCP/IP, QR pairing, remote file management,
  and post-build push/install.
- **Screen Share** - one-click scrcpy mirroring from the pinned toolbar.
- **AVD Workshop** - emulator creation and integrity-bypass helpers.
- **Frida** - PID scan, script execution, gadget and server workflows.
- **Media tools** - YouTube/Instagram downloaders, FFmpeg utility, audio mastering.
- **OwlCat AI** - bring-your-own-key assistant for analysis and batch scripting.
- **Task Manager** - live process list with elapsed/CPU stats, end and restart.
- **Credits** - every open-source dependency, licence and project link in-app.

## Screenshots

**Main window — workspace, queued APK targets and the shared console**

![Main window with APK Tool](docs/screenshots/01-main-window-apk-tool.png)

| OwlCat agent — thinking | OwlCat agent — finished answer |
| --- | --- |
| ![OwlCat thinking](docs/screenshots/02-owlcat-thinking.png) | ![OwlCat answer](docs/screenshots/03-owlcat-answer.png) |

| Settings — workspace and environment folders | About — overview |
| --- | --- |
| ![Settings workspace](docs/screenshots/04-settings-workspace.png) | ![About overview](docs/screenshots/05-about-overview.png) |

| About — feature cards | Panel manager, categorised |
| --- | --- |
| ![About features](docs/screenshots/06-about-features.png) | ![Panel manager](docs/screenshots/07-panel-manager.png) |

## What this combination is for

Every tool in the list works on its own, but they are built to chain into one loop:

```
queue APKs -> decompile all -> inject one mod into all -> recompile + align + sign -> push / install over ADB -> test
```

That loop is the actual feature. Each piece removes one specific chore: a command
you would otherwise retype, a folder you would otherwise hunt for, a file you
would otherwise copy by hand. Nothing here replaces understanding the app you are
working on, it just gets the mechanical parts out of the way.

### Queue apps for decompilation and recompilation

**How it works.** APK Tool keeps two lists: applications to decompile and
decompiled folders to recompile. `Decompile All (N)` walks the first list and
produces one folder per APK; `Recompile All (N)` walks the second and rebuilds,
aligns and signs each result in turn. Both lists are remembered between sessions.

**Why it saves time.** A normal modding session touches several apps with the
same payload. Queueing turns that into one click per phase instead of
`apktool d` / edit / `apktool b` / `zipalign` / `apksigner` repeated by hand, and
a failure on one target never stops the rest of the queue.

**Keep in mind.** apktool decides what it can decode; unusual or heavily
protected packages may need manual work first. Batch runs are sequential, so the
total time is the sum of the individual builds.

### APK to APK `.so` injection (the C++ shortcut)

**How it works.** Point the injector at a source APK that contains the native
libraries you want and a target APK. It scans the source and lists every
`lib/<abi>/*.so` it finds with its ABI and size, all ticked by default; untick
what you do not want (or filter and use *Select all / none*). The ticked files
are written into the target (matching paths replaced, new ones added), then it
runs `zipalign -p -f 4` and `apksigner`. No decompilation, no smali round-trip.

**Why it saves time.** If your change is native, decompiling the target just to
repack the same files costs minutes and adds a rebuild step that can fail on
resource quirks. Picking the libraries and swapping them inside the ZIP takes
seconds and leaves every other entry in the archive as it was.

**Keep in mind.** This replaces libraries, it does not add the code that loads
them. If the app never calls `System.loadLibrary("yourlib")`, add that call with
the smali/JNI injector. Each picked library also has to match the device ABI
(`arm64-v8a`, `armeabi-v7a`, `x86_64`, ...), so carrying only some ABIs is a
deliberate choice.

### Send and install over ADB right after the build

**How it works.** With *Build after inject* + *Send over ADB* enabled, the freshly
built APK is pushed to the connected device. When *Install after sending* is
ticked it lands in `/data/local/tmp` (SELinux blocks installs from shared
storage) and is installed with `pm install -r`; otherwise it is copied to
`/storage/emulated/0/RecompiledAdb/` for you to pick up. USB and wireless ADB both
work.

**Why it saves time.** It closes the loop. There is no cable swap, no file
manager, no "where did the APK go" step between building and looking at the
result on the phone.

**Keep in mind.** The phone must be authorized (`adb devices` shows `device`).
Installing over a differently signed build requires uninstalling the old one
first, as with any Android package.

### ADB file explorer on the device

**How it works.** A tree of the device: browse folders, pull files to the PC,
push files back, delete, install an APK from the tree, or drag files between the
tree and Explorer in either direction.

**Why it saves time.** It replaces the `adb shell ls` / `adb pull` / `adb push`
cycle, which is especially tedious for `/data/local/tmp`, `/sdcard/Download` and
app folders you inspect repeatedly.

**Keep in mind.** Android permissions still apply; `/data/data` needs root, and
some directories are unreadable without it.

### Rooted AVD test device

**How it works.** The AVD Workshop creates and manages emulators, and the
Integrity Auto-Bypass helper walks through the setup as six steps: root with
rootAVD + Magisk, push the module ZIPs, install them with
`magisk --install-module`, apply the device config, add a keybox, then test.
It is a guided runner around those tools, not a reimplementation of them.

**Why it saves time.** You get a disposable, rooted test device with a passing
Play Integrity profile, reproducible from scratch, without rooting your daily
phone or re-deriving the module order each time.

**Keep in mind.** You supply the module ZIPs (Zygisk Next, Zygisk Assistant,
PlayIntegrityFork, TEESimulator, TrickyAddonModule) and a private keybox.
Integrity fingerprints change over time, so modules may need updating. Use it
for your own apps and testing.

### APK SourcePack Injector

**How it works.** One decompiled mod is the *source*; you list any number of
decompiled APKs as *targets*; `Inject All Targets` copies the mod's smali/JNI
files into each target at the package path you choose (default
`anvil/genesis`) and resolves file conflicts as it merges.

**Why it saves time.** One payload, many apps. Without it you copy the same
smali folder into every SMALI tree by hand and hope you did not miss one.

**Keep in mind.** The mod still has to match the target's smali layout and API
level; a payload written for one app family will not automatically work in an
unrelated app.

### Two real workflows

**Java/smali mod across several apps.**
Queue the APKs -> `Decompile All` -> inject the mod into every target ->
`Recompile All` -> push and install on the phone -> test -> repeat on the next
batch. The parts you repeat are one click each.

**Native-only tweak.**
Swap the `.so` inside the APK (APK-to-APK injector) -> sign -> push and install
-> test. No decompilation at all, so the edit-to-device time is a few seconds.

**Where this stops being the right tool.** Heavily obfuscated or protected apps
still need manual analysis; batch operations are sequential and target one
device at a time; Play Integrity behaviour is a moving target and is meant for
your own test devices.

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