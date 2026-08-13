# ApkBox — The All-in-One Android Reverse Engineering & APK Modding Suite

**Application Box · Beta ("apkbox")**

> One toolbox for Android APK decompiling, modding, smali injection, ADB device control, security scanning, Frida instrumentation, media downloads, and penetration-testing utilities — wrapped in a polished, dark, searchable desktop UI.

<p align="center">
  <br/>
  <b>Auth access code:</b> <code>654321</code>
  <br/><br/>
  <a href="https://discord.gg/azHyaRSXX3"><img src="https://img.shields.io/badge/Join_our_Discord-AnvilModz-5865F2?logo=discord" alt="Discord" /></a>
</p>

---

## Why ApkBox?

ApkBox is a desktop powerhouse built for **Android security researchers, modders, and penetration testers**. It bundles an entire APK toolchain into a single JavaFX + Swing application so you never have to juggle a dozen command-line tools again:

- Decompile, inspect, patch, and re-sign APKs without leaving the app
- Inject smali / native `.so` / JNI code into target APKs
- Drive connected devices over **ADB** — explore, install, and automate
- Run **Frida** instrumentation with a step-by-step walkthrough
- Scan decompiled apps with the **Sauron deep scanner** (ad SDKs, protections, tamper hints)
- Download and merge **XAPK / split APKs** with per-architecture validation
- Obfuscate your own code with a built-in **ProGuard dictionary builder**
- Strip, compress (Zstd), and secure your data
- Query **Grok, Gemini, DeepSeek, and OpenRouter** AI directly from the command bar

All modules live behind one access code, one unified console, and one searchable interface.

---

## A Personal Tool

ApkBox started as a **personal tool** — built for my own Android research and modding workflow, by me (Inks). I'm publishing it because **someone out there might need exactly this**, and if it saves you a fraction of the time it took me to assemble, it's worth sharing.

Be aware that some parts may still be **faulty or rough around the edges** — this is v1.0 of a tool that grew organically from a personal project, and not everything has been battle-tested on every device or APK. I'll keep updating and fixing things **as much as possible** as I learn about issues. If something misbehaves, hit the Discord and tell me — that's the fastest way to get it patched.

---

## Features

### APK Toolchain
| Feature | Description |
|---|---|
| **APK Decompiler** | Decompile any APK to smali + resources via ApkTool with one click |
| **APK Rebuilder** | Recompile with **zipalign + APK signer**, optional custom keystore |
| **Deep Scan (Sauron)** | Full intelligence scan: ad-SDK detection, root-activity detection, protection/obfuscation fingerprinting, installer-source detection, overlay permission injection, ad removal, Play Integrity patching, installer spoofing |
| **Manifest Workbench** | Read/edit `AndroidManifest.xml`, add/remove permissions, toggle debuggable |
| **APK Info** | Package name, version, size, and live icon preview extraction via `aapt2` |
| **APKx Converter** | Convert between APK container formats |

### Injection & Modding
| Feature | Description |
|---|---|
| **Smali / JNI Injector** | Inject custom smali classes (genesis) or JNI hooks into a decompiled target |
| **Express Injector** | Fast, single-click injection pipeline with build-after / ADB-send / install-after flows |
| **Native .So Injector** | Extract and inject native libraries into the `lib/` architecture folders |
| **Smali String Scanner** | Batch keyword scan across decompiled smali with open-on-hit |

### Device & Instrumentation
| Feature | Description |
|---|---|
| **ADB Connector** | Discover, connect, and manage devices over ADB |
| **ADB Explorer** | Remote file browsing, transfer, and shell access on connected devices |
| **Batch APK Installer** | Install many APKs to devices in one pass |
| **Frida Toolkit** | Step-by-step Frida server & gadget walkthrough, PID scanning, script runner |

### Downloads & Media
| Feature | Description |
|---|---|
| **Universal APK Downloader** | Fetch APK/XAPK by package name, split-per-architecture merge, **native-lib validation**, zipalign + sign, download integrity checks |
| **YouTube Downloader** | Pull videos/audio at chosen quality (yt-dlp powered) |
| **Instagram Downloader** | Save media content by URL |
| **FFmpeg Utility** | Transcode, merge, and process media files |

### Security & Obfuscation
| Feature | Description |
|---|---|
| **ProGuard Dictionary Builder** | Generate IlIll-style obfuscation dictionaries for ProGuard runs |
| **BS64 Obfuscation** | Base64 encode/decode and payload-style transform kit |
| **Zstd Compression Engine** | Zstandard compression with selectable level (1–22), compress/decompress any file |
| **Secure Data** | Encrypt and lock directories with the encryption toolkit |

### Network & Local Tools
| Feature | Description |
|---|---|
| **Local TCP File Transfer** | Raw-IP peer-to-peer file transfer — **works with no internet, WiFi, Bluetooth, or tethering** (pure sockets) |
| **AI Command Bar** | Query Grok (Llama-3.3-70B via Groq), strict Q&A, AI chat mode, and batch-script AI analysis right from the console |
| **Discord REST Toolkit** | Channel message wiper + message/media purge via bot token |

### Penetration-Testing Kits
| Feature | Description |
|---|---|
| **WiFi Pentest Kit** | WPA handshake capture + brute pipeline (hcxdumptool hashcat integration) |
| **iPhone Pentest Kit** | iOS metadata extraction / security research dumper |

> **Responsible use.** Reverse-engineering and penetration-testing modules are for **authorized testing, education, and research** on systems you own or have explicit permission to test. You are solely responsible for your usage.

---

## Getting Started

### Requirements
- **OS:** Windows (10/11)
- **Java:** JDK 24
- **Build:** Gradle wrapper 8.10 (bundled)
- **Android tooling** (optional, auto-detected): `apktool`, `aapt2`, `adb`, `zipalign`, `apksigner`, `ffmpeg`, `yt-dlp`

### Run
```bash
gradlew run          # launch the desktop app
```

### Build a portable fat JAR
```bash
gradlew build
java -jar build/libs/ApplicationBox-1.0-SNAPSHOT.jar
```
The build output is a fully self-contained JAR (all dependencies bundled, including JavaFX and Zstd).

### Unlock
On first launch you are greeted with the 6-digit access dialog. Enter:

```
654321
```

Once unlocked, you land on the ApkBox shell: gradient header with predictive **tool search**, left slide-menu navigation, launchpad, and a live bottom console.

---

## Using the Command Bar

Everything you type in the console input is interpreted:

| Input | Action |
|---|---|
| `# your question` | Ask **Grok AI** (Llama-3.3-70B via Groq) |
| `[question] text` | Strict Q&A — response prefixed `[answer]` |
| `[AI] text` | Open AI chat mode |
| `[batch] instruction` | Generate & run a `.bat` script, then feed the logs to AI for analysis |
| `developer on` / `developer off` | Toggle developer mode (locked to this machine) |
| `print` | Copy the application JAR SHA-256 to your clipboard (developer mode) |

### Hotkeys
| Shortcut | Action |
|---|---|
| `Ctrl+M` | Panel visibility menu |
| `Ctrl+X` | Kill the currently running process |
| `Ctrl+Up / Ctrl+Down` | Cycle focus through open tool panels |
| `Ctrl+-` | Collapse the console |

---

## Project Layout & Environment

ApkBox creates a workspace folder named **`ApkBox_Environment/`** beside the JAR:

```
ApkBox_Environment/
├── Decompiled/   # decompiled APK sources
├── Compiled/     # rebuilt, zipaligned & signed APKs
├── Extracted/    # split-module extractions
├── Resources/    # adb.exe, apktool.jar, keystores, toolchains
└── Logs/         # process logs
```

Core packages:

```
spawner/    UI shell, panel registry, themes (30+ IntelliJ FlatLaf themes), console
genesys/    Feature logic: APK tooling, ADB/Frida, injection, downloaders, AI,
            encryption, networking, memory (cache + workspace), obfuscation
```

---

## Tech Stack

- **Java 24 + JavaFX 21** (controls / media / graphics)
- **FlatLaf 3.5** — 30+ bundled IntelliJ dark/light themes
- **OkHttp 5** — HTTP + Discord REST
- **Gson / Jackson / org.json** — JSON everywhere
- **zip4j** — ZIP & APK handling
- **zstd-jni** — Zstandard compression engine
- **apk-parser / ddmlib / aapt2** — manifest, badging & device plumbing
- **processing:core** — ambient inactivity visuals

---

## Rooms Where You'll Find Us

- **Discord (AnvilModz):** https://discord.gg/azHyaRSXX3
- Crafted by **Inks** — builds, keys, and community live here.

---

## Disclaimer & License

ApkBox is distributed for **educational, research, and authorized-security purposes only**. The toolchain — decompiling, injection, Frida, WiFi/iPhone kits — must only be used against software and networks you own or are explicitly authorized to test. Misuse is your responsibility.

No warranty, express or implied — run at your own risk.

---

<p align="center">ApkBox v1.0 · AnvilHelios · <a href="https://discord.gg/azHyaRSXX3">discord.gg/azHyaRSXX3</a> · access code <code>654321</code></p>
