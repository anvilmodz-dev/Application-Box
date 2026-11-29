# AGENTS.md — Application Box (AnvilHelios)

## Build & run

- **Do not attempt to build** — the gradle wrapper fails in non-interactive shells. Build on the user's machine only.
- Build: `gradlew build`
- Run: `gradlew run` — entrypoint is `spawner.main_frame`; application plugin resolves it via source scanning (the `mainClass` in `build.gradle` says `org.example.Main` which does not exist)
- Test: `gradlew test` — JUnit 5 configured but `src/test/` has no tests
- Gradle wrapper 8.10, Java 24, JavaFX 21.0.2 (controls/media/graphics), FlatLaf 3.5.4
- **Jar packaging is broken** — `tasks.jar.from()` filters `runtimeClasspath` for directories only (`it.isDirectory()`), so no dependency JARs are included

## Auth dialog

6-digit modal dialog (`auth_dialog.java` → `verification_code.java`). Three accepted keys:
- `654321` (base64 from `NjU0MzIx`) — normal access
- `254254` — opens stand-alone lyricist pad (`midus`) instead of main UI

Wrong key → `System.exit(0)`.

## Command input

Text field at bottom of log area. Prefixes:
- `# <question>` — Grok AI (llama-3.3-70b-versatile via Groq)
- `[question] <text>` — strict Q&A, response starts with `[answer]`
- `[AI] <text>` — AI chat mode
- `[batch] <instruction>` — generates `.bat` script, runs it, passes logs for AI analysis
- `developer on` / `developer off` — toggles dev mode (machine-locked via `developer_check.java`: PC name + machine UID must match encoded values)
- `print` — copies JAR SHA-256 to clipboard (dev mode only)
- `ping discord` / `wipe discord` — Discord API (token/channel from Steal Horse panel fields)

## Project layout

- `src/main/java/spawner/` — UI entrypoint (`main_frame.java`), panel helpers (`main_frame_helper.java`), FlatLaf theme wrappers (30+ IJ themes), fonts, `inactivity_animation.java` (Processing waves screensaver, trigger commented out at `main_frame.java:283`)
- `src/main/java/genesys/` — all feature logic:
  - `anvil_logic/` — APK tooling, ADB, Frida, modding, obfuscation, Grok AI, lyricist pad, iPhone tools, experiment panels
  - `anvil_logic/dialogs/` — auth dialog, verification code dialog
  - `encryption/` — base64, hashing, XML parsing
  - `integrity/` — `prevent_modding.is_client_safe()` (returns `true` unconditionally, tamper verification commented out), `developer_check.java`, `get_self_far_signature.java`
  - `memory/` — `cache.java` (`HashMap<String,String>` serialized to `anvil_memory_cache.dat` beside the JAR); `local_storage.java` — workspace paths, env dirs created at `ApkBox_Environment/{Decompiled,Compiled,Extracted,Resources,Logs}`. `get_default_path()` returns the JAR folder for a shipped build but walks up to the project root when the code source is a Gradle/IDEA output dir (`build/classes/java[/main]`, `out/production`, `bin`), so running from the IDE never writes into `build/`. First run also migrates a legacy `build/classes/java/ApkBox_Environment` + cache into the new root. Helpers: `get_environment_dir()`, `get_owlcat_dir()`, `get_owlcat_mcp_dir()`, `get_owlcat_skills_dir()`.
  - `anvil_logic/agent/` — OwlCat agent, the single implementation (the old `anvil_logic/agent/harness` package was merged into it and deleted): `owlcat_interface` (chat UI), `owlcat_dialogs` (settings hub + model picker + memory file picker), `owlcat_settings_dialog` (memory/permissions/workspaces), `owlcat_session` (+ session hub), `owlcat_toolbox`, `owlcat_api_connections`, `owlcat_provider_store`/`_config`/`_catalog`, `owlcat_key_vault`, `owlcat_memory_manager`, `owlcat_permissions`, `owlcat_logger`, `owlcat_constants`, `owlcat_animations`
  - `anvil_logic/agent/mcp_and_skills/` — MCP client (`mcp_client` stdio JSON-RPC: initialize → tools/list → tools/call), install registry (`mcp_registry` → `OwlCat/mcp/servers.json`), skills registry (`skills_registry` → `OwlCat/skills/<name>/SKILL.md`, front-matter name/description) and their dialog (`mcp_skills_dialog`)
  - `anvil_logic/agent/owlcat_video_harness/` — OwlCat Video panel, bridge, config, key store, timeline (moved out of `harness/`, now on the owlcat provider API)
- `ensure_my_tools_exist.java` — central tool-resource verifier: `verifyAll()`/`verifyAndLog()` cover 20 tools (apktool, apksigner, keystore, aapt2, zipalign, adb, apkeep, APKEditor, 7z, scrcpy, frida/frida-ps, ffmpeg, yt-dlp, java, python, pip, node, Notepad++, Android SDK). Probes never launch GUI apps (File.isFile + where/which + `--version` for CLIs only). Panels gate on `isXxxAvailable()` helpers.
- `spawner/app_theme.java` — single source of truth for UI colors. Tokens resolve from the active FlatLaf theme (`text()`, `muted()`, `accent()` (theme accent chain: `Component.accentColor` → `Button.default.background`), `accent2()` (`TabbedPane.underlineColor` → `ProgressBar.foreground`), `accentBorder()`, `cardBg()`, `panelBg()`, `separator()`, `brand()`/`brand2()` which auto-adjust for light themes, `GOOD`/`WARN`/`BAD`). Glass system = the OwlCat curved-border look, theme-derived: `glassPanelBg()`, `glassCardBg()`, `innerBorder()`/`accentBorder()`/`strongBorder()`, `glassPanel()`/`glassCard()`/`titledGlassCard()` factories, `outlineButton()`/`miniButton()`/`primaryButton()`/`dangerButton()` (styles use `$Component.accentColor` so they follow the theme). Also owns the shared `RoundedCard` + `card()` builder — the 7 copy-pasted `RoundedCard`/`cardBg()`/`uiText()`/`blend()` clones in main_frame, apktool_wrapper, mod_injection_tool_gui, app_scanner_panel, adb_connector, adb_explorer, handle_avd_integrity_bypass, spawn_emulator_panel were deleted and point at it. OwlCat Agent + OwlCat Video palettes repointed at tokens (event-card tints are translucent semantic fills, readable on any theme). RULE: new UI must use these tokens, never raw `new Color(...)` for fg/bg/borders. Deliberately dark components (code editor, chat input, timeline/preview canvas, danger buttons) keep paired dark-on-dark hardcodes — they render identically on every theme by design.
- `spawner/panel_toolbox.java` — pinned IntelliJ-style toolbar above panels area (always visible): PANELS button opens the Ctrl+M visibility popup anchored at the button (`showVisibilityMenuAt`), SETTINGS toggles the full-screen settings view. Right side shows live `visible/total panels` count. Menu items are sticky (custom `processMouseEvent` swallows release-click close) so toggling never hides/rebuilds the popup; search filter avoids `pack()` so no resize jumps; only an outside click dismisses.
- `anvil_logic/activities/` — `home_activity.java` (home chrome: header, tips banner, panels scroll, pinned toolbox, panels/settings cards), `settings_activity.java` (full-screen settings, rebuilt fresh on every show, replaces panels area, toolbar stays): Appearance (FlatLaf theme picker, persisted as `ui_theme` cache, honored at startup), Active Keys (app-access record, OwlCat providers table with enable/clear-key/delete + masked previews, Discord wiper creds), Caches (searchable key/value table, delete, clear-all, reset panel layout/divider), Tools (re-run verification, open Resources), Workspace (env folders + size), Session (build/session/cache info, exit). `cache.java` gained `keys()` + `remove()` for it.
  - `networking/` — OkHttp, Discord REST API, local TCP server/streams, SafeWebReader
  - `tools/` — constants (`version = "4.4"`, `version_name = "genesis"`), parsers, google-java-format, Notepad++ integration

## Architecture

- `main_frame.initializer()` → auth dialog → `main_home_builder()`: EDT block calls `ui_shell.buildShell()` → sets `mainFrameInstance` content pane, then panel factory thread builds panels off-EDT
- Shell owns ALL chrome: gradient header (brand, HOME/CONSOLE/MENU pills, predictive search, SESSION/ONLINE chips, gear settings), left slide menu (26px category icons), 3-column launchpad + tool grids, workspace with breadcrumb, floating console overlay
- Panels: deferred via `ui_shell.registerPanel(name, supplier)` (load-on-open), built via `ui_shell.markBuilt(name)`; visibility toggled via `Ctrl+M` popup, persisted in cache as `PANEL_VISIBILITY_<name>`
- `appendToLog(text, mode)` — modes: `debug`, `important`, `result`, `error`, `ai`, `info`
- `local_storage.get_default_path()` returns JAR parent dir
- Shortcuts: `Ctrl+X` kills `currentProcess`, `Ctrl+M` panel menu
- `midus` (lyricist pad) uses JavaFX `MediaPlayer` for audio — requires `javafx.media` module (already in `build.gradle`)
- Inactivity screensaver uses `processing:core` 3.3.7 for waves animation

## Secrets (runtime only — none hardcoded)

- No API keys in source. `my_precious_do_not_steal.java` deleted; `owlcat_provider_store.seedDefaults()` seeds keyless presets only (public base URLs).
- User adds their own key at runtime: OwlCat → Settings → **AI API settings** → "Add provider" → paste key → Verify (fetches models) → pick model via the model picker. That one dialog owns all provider actions; the rest of the app only opens it.
- Keys are AES-GCM sealed by `owlcat_key_vault` (key file `ApkBox_Environment/OwlCat/harness_vault.key`) and written twice: `ApkBox_Environment/OwlCat/owlcat_providers.json` (whole file encrypted) and an encrypted per-provider mirror entry in `anvil_memory_cache.dat` (`owlcat_key_<providerId>`). The mirror makes a key saved a second ago usable without a restart. A key sealed by the old root-level vault is still readable through the legacy-key fallback and is re-encrypted on the next save.
- Auth key base64: `auth_dialog.java:18` (app lock, not an API key)

## Session Progress — Refactoring & Feature Expansion

### Goal
Refactor duplicated mod injector classes into self-contained GUI+logic units, then implement a large set of new features across the APK toolchain.

### Constraints & Preferences
- `mod_express_injector` and `mod_lib_so_injector` must each host their own GUI panel and logic code, not be duplicates of `mod_injection_tool_gui`
- `mod_injection_tool_gui` remains the main Injector panel registry, embedding sub-panels
- No emoji characters in any source files
- Frida panel must be a step-by-step walkthrough covering both gadget and server usage
- All processes must log elapsed time (epoch timing)
- End of every process must check JVM heap and warn if critical
- Local TCP file transfer must work without WiFi/tethering/bluetooth, using raw IP sockets
- Use FlatLaf styling (`FlatClientProperties.STYLE`) for new buttons

### Done
- Refactored `mod_express_injector.java` — now contains only Express Injection GUI (`build_express_panel()`), watchers, and `expressInject()`; references shared checkboxes from `mod_injection_tool_gui`
- Refactored `mod_lib_so_injector.java` — now contains only .So Extract Injection GUI (`build_so_injector_panel()`), ADB helpers, and `cancelNativeInject()`
- Refactored `mod_injection_tool_gui.java` — now contains only Smali/JNI injection section, shares `execute_smali_logic()` as package-private, embeds sub-panels via `mod_express_injector.build_express_panel()` (y=3) and `mod_lib_so_injector.build_so_injector_panel()` (y=4)
- Updated `main_frame.java` import line 25: `cancelNativeInject` now imported from `mod_lib_so_injector` instead of `mod_injection_tool_gui`
- Removed emoji `\u2713` (checkmark) from `mod_injection_tool_gui.java:416` → replaced with `[OK]`
- Added to `apktool_wrapper.java`:
  - Public static fields: `zipalignSignCheckbox`, `customKeystoreCheckbox`, `keystorePathField`, `apkPackageLabel`, `apkSizeLabel`, `apkIconLabel`
  - Row 1 (gridy=1): APK info panel (`apkPackageLabel`, `apkSizeLabel`, `apkIconLabel`) with focus listener on `apkPathField` triggering `updateApkInfo()`
  - Row 3 (gridy=3): Zipalign+Sign checkbox next to include_res checkbox
  - Row 4 (gridy=4): Custom Keystore checkbox + keystore path field + Browse button
  - Deep Scan section (row 6-7): titled separator + single "Deep Scan" button that combines overlay permission injection, root activity detection, ad scanning, and full Sauron scan in one click
  - Open Manifest + Open Libs + Remove Ads buttons now in the Deep Scan row (row 7)
  - All subsequent gridy values fixed to be sequential after new row insertions
- Removed legacy buttons: `findActivityBtn`, `detectAdsBtn`, `scanDecompiledBtn` (functionality absorbed into Deep Scan)
- Removed dead static fields: `scanDecompiledBtn`, `detectAdsBtn`, `injectPermissionsBtn`
- Grid layout finalized: rows 0-11 sequential, no gaps
- `injectOverlayPermissions()` implemented in `apktool_wrapper.java:632` — adds SYSTEM_ALERT_WINDOW + POST_NOTIFICATIONS to AndroidManifest.xml
- Replaced AI Hint area with log window output — `grokHintArea` text area removed; Grok AI hints now log via `appendToLog`
- Grouped patch buttons under "Apply Patches" titled border — `removeAdsBtn`, `setInstallerBtn`, `patchIntegrityBtn` in one row (row 9), separated from Deep Scan
- Removed auto-enable-debug after decompile — no files modified unless user explicitly presses Remove Ads, Spoof Installer Source, or Patch Play Integrity
- Added FocusListeners on `apkPathField` and `outputPathField` to persist paths on focus loss (cache)
- Fixed inconsistent cache key: output browse button now uses `"apk_to_recompile"` (was `"apk_to_compile"`)
- Replaced single `outputPathField` JTextField + Select button with target `JList<String>` + [+] [-] buttons (matching injection module pattern). Paths persisted to cache. `outputPathField` kept as hidden field synced from list selection for backward compat.
- Removed incorrect separate path list component (was gridy=3)
- Row layout: 0=APK path, 1=APK info, 2=Targets list, 3=Checkboxes, 4=Keystore, 5=Actions, 6=Open folders, 7=RUN SCAN, 8=DEEP SCAN, 9+=Extras

### Done (Session 2 — UX cleanup & grok enhancements)
- Removed `apkPackageLabel`, `apkSizeLabel`, `apkIconLabel` from APK info row (row 1) and deleted their field declarations
- Removed `playProtectionBadge`, `installerBadge`, `debuggableBadge` from `addBadgePanel` and `apktool_helper` scan handler; deleted field declarations
- Removed orange IL2CPP `badge` JLabel from grok dialog header (`showGrokAnalysisDialog`)
- Added `apkIconPreviewLabel` (20x20 icon thumbnail) after "Decompiled Targets:" label — populated by `updateApkInfo()` via aapt2 badging icon path
- Made grok dialog screen-dimension-aware: `min(960, screenW-80) x min(760, screenH-80)` centered relative to `main_frame.mainFrameInstance`
- Added "Mod Links" button to grok dialog footer — calls `grok.getModLinks(pkgName)` (new method) in background thread, shows results in a child dialog; uses `MOD_LINKS_PROMPT` in `grok_constants.java`
- Added "APKBOX CAPABILITIES" section to `APK_ANALYSIS_PROMPT` listing Frida, ADB, APKTool, .SO injection, Express injection, JNI injection, custom keystore signing, Deep Scan, batch commands, lyricist pad
- Added grok usage hint bar (`# <question> | [question] <text> | [AI] <text> | [batch] <instruction>`) below the log input field
- Added Ctrl+Down / Ctrl+Up keyboard navigation in `start_listening_for_shortcuts` — cycles focus through visible panels in `managedPanels` order
- Fixed `JOptionPane.showMessageDialog(null, ...)` at `main_frame.java:208` to use `mainFrameInstance` as parent

### Done (Session 3 — BOM integrity fix, zipalign, native libs validation)
- Identified root cause of BOM APK install failure: `apkeep` downloads the same universal XAPK for both `arm64-v8a` and `armeabi-v7a` when no per-arch XAPK exists — my previous "fix" (arch-prefixing config splits) made it WORSE by renaming duplicate `config.arm64_v8a.apk` files with different arch prefixes, causing APKEditor to see TWO modules with the same `split` attribute → bad merge
- Added **XAPK dedup** (`bom_downloader.java:688`): tracks file sizes; skips extraction when same-size XAPK encountered (duplicate universal download)
- Added **config split dedup** (`bom_downloader.java:700`): deduplicates by `originalName:size` to prevent duplicate modules
- Added **APK name collision fix** (`bom_downloader.java:715-725`): prefixes `.apk` filenames with arch name to prevent overwrites when same-named files from different arch dirs collide
- Added **zipalign step** (`bom_downloader.java:775-791`): runs `zipalign -v -p -f 4` before signing; falls back gracefully if missing
- Added **native libs validation** (`bom_downloader.java:484-526`): new `validateNativeLibs()` parses `aapt2 dump badging` for `native-code:` lines; warns if any selected arch missing (`INSTALL_FAILED_NO_MATCHING_ABIS`)
- Added **download integrity check** in `runApkeepWithRetry()`: validates downloaded files are real ZIPs immediately after download; deletes HTML error pages, retries next source
- Added **universal APK fallback** (`runFallbackUniversalDownload()`): when per-arch XAPK downloads all fail integrity, retries without `-o "arch=..."` to get the universal APK directly
- Added **epoch timing** logs after download and merge phases
- Added `"warning"` mode to `main_frame.java:appendToLog()` (orange `[WARN]`); changed `"error"` to `[ERR]` (was `[WARN]`)

### Done (Session 4 — Government Sauron three-phase pipeline)
- `bills.java` rewritten: Step 1 — DeepSeek + OpenRouter each compile raw bill lists (20-30 negative + positive, plain text with short reasoning); Step 2 — Grok/Gemini/DeepSeek/OpenRouter (fallback chain) validates and produces final JSON with bill_title, bill_context, bill_summary, bill_status (BAD/GOOD)
- `bills.java` added `print_final_bills()` — neat formatted display separating BAD and GOOD bills with count summary
- `servants.java` Phase 3 (`verify_with_ai`) prompt rewritten: AI now extracts position, age, gender from Wikipedia bio; estimates salary based on position; generates background, time_served, track_sheet (notable moments); verifies still_in_office and EXCLUDES fired/former members
- `servants.java` display updated to use new Phase 3 fields (position, salary, time_served, track_sheet) with clean table-format output
- `government_detailer.java` `main()` rewritten: calls `bills.get_recent_notable_bills()` for section 1, then `servants.display_members_by_group()` for each of the 5 groups with clear section headers and elapsed time
- `servants.java` `get_wikipedia_profiles_batch()` — batched Wikipedia API (up to 50 names per call) to eliminate 429 bottleneck, with fallback entries for names without Wikipedia pages
- Removed all references to old fields (`title`, `bio`, `time_in_service`, `residence_location`, `estimated_salary`, `known_businesses`, `verification_notes`, `public_history`) from servants display — replaced with new field set

### Done (Session 5 — AAA UI makeover with right-side slide menu)
- Created `spawner/ui_shell.java` — new shell owning ALL chrome:
  - Palette resolved at runtime from FlatLaf: ACCENT #6C5CE7, ACCENT2 #00C2FF, GOOD #00E5A0, WARN #FFB020, BAD #FF5C7A; hero gradient #2A2354→#14202E
  - Header bar (gradient): "AB" brand mark, "Application Box v6.0 - crafted by Inks", SESSION chip from cache `lsc`, async ONLINE/OFFLINE chip, HOME / CONSOLE / HIDE MENU pills
  - Right-side animated `SlidePanel` (SLIDE_WIDTH=264, 180ms ease-in-out): NAVIGATION category rows (2-letter badge, tool counts), footer hint `Ctrl+M panels | Ctrl+X kill | Ctrl+Up/Down move`
  - CardLayout home: WELCOME (hero card + OPEN LAUNCHPAD + random tip + category cards via custom `WrapLayout`), CATEGORY (title/description + tool cards with READY/LOAD-ON-OPEN chip), WORKSPACE (breadcrumb + title + holder)
  - Console = bottom of one vertical `JSplitPane` (mainSplitPane, resizeWeight 1.0); `main_out_put_area` still the shared JTextPane log; AI input via `build_overlay_input(logScroll)` + grok hint bar; divider location persisted to `SPLIT_DIVIDER_LOCATION`
  - Navigation: `showHome()` / `showCategory(cat)` / `openTool(toolName)` (on-demand build thread + `showLoadingDialog`/`updateLoadingStatus`/`hideLoadingDialog`) / `presentTool`; tool cards marked READY via `ui_shell.chip` client property
  - Registration: `registerPanel(name, supplier)` (deferred) and `markBuilt(name)` (built) both trigger `refreshCatalogUI`
- Reworked `main_frame.java`:
  - EDT block now calls `ui_shell.buildShell()`, sets `mainFrameInstance.setContentPane(shellRoot)`, MAXIMIZED_BOTH; old header/tips/scroll/log layout removed
  - Panel factory loop: built panels → `managedPanels.put` + `ui_shell.markBuilt(name)`; deferred panels → `ui_shell.registerPanel(name, supplier)`
  - `updatePanelVisibility(name, true)` loads deferred panel then `ui_shell.openTool(name)`; `setAllPanelsVisible(true)` → `ui_shell.showHome()`
- Catalog in `ui_shell.defineCatalog()` matches `panelDefs` names exactly (verified: all 22 tool names present, case-sensitive; Steal Horse gated by `is_sudo`)

### Done (Session 6 — AAA UI polish: left menu, icons, search, settings, sessions)
- Moved slide menu + navigation from right to LEFT: `contentArea.add(buildSlideMenu(), BorderLayout.WEST)`; `MatteBorder` flipped to right-edge (`1, 0, 0, 1`); stale "right side menu" comments fixed
- **Replaced all 2-letter text badges with painted vector `categoryIcon(category, size, accent)`** (wrench=MODDING, phone=DEVICE & ADB, play triangle=MEDIA, globe+lines=NETWORK, shield=SECURITY, apple lobes=APPLE, fallback circle); used in slide `categoryRow` (26px), `buildCategoryCard` (34px), `buildToolCard` (34px)
- **Header rebuilt** (`buildHeaderBar`): left = AB brand mark + "ApkBox v" title + `divider()` + HOME/CONSOLE/MENU pills (HOME wired to `showHome()`); center = `buildSearchBox()`; right = SESSION chip (cache `lsc`) + async ONLINE/OFFLINE chip + divider + settings button
- **Settings gear top-right**: hand-built `JButton` with painted `gearIcon(16, textHi)` + "SETTINGS" label (no unicode glyph, per no-emoji rule); opens `showSettingsMenu()` — cycle theme, reset nav to home, open workspace folder (`Desktop.getDesktop().open(new File(root_dir))`), hide console, toggle menu, shortcut info
- **Predictive tool search** (`buildSearchBox`/`updateSearchMenu`/`openToolNow`): header-center `JTextField` + `FlatClientProperties.PLACEHOLDER_TEXT`, `JPopupMenu` + `JList<String>` dropdown, matches `TOOL_CATEGORY` name + `TOOL_DESC` (prefix-boosted), Up/Down/Enter/Escape keys, double-click to open; `openToolNow` clears field + calls `openTool`
- **Strict 3-column grids**: launchpad `catGrid` and `toolsGridPanel` both use `GridLayout(0, 3, 12, 12)` (replaces `WrapLayout`, which is retained but unused); cards get no fixed preferred size (GridLayout stretches)
- **Compact welcome hero**: title is now a 24px gradient-painted "Welcome to ApkBox" (ACCENT→ACCENT2) with sub + OPEN LAUNCHPAD + tip; `heroMarkSmall()`/`sectionDivider()` deleted; LAUNCHPAD text title removed
- **Section dividers / underlines**: `sectionDivider(label, accent)` (label + gradient line) on welcome; 3px gradient underline under category title and workspace breadcrumb header
- **Session persistence**: `persistSession()` writes `SHELL_VIEW`/`SHELL_CATEGORY`/`SHELL_TOOL`; `restoreSession()` (invokeLater at end of `buildShell()`) restores WORKSPACE via `openTool`, CATEGORY via `showCategory`, else home
- **Console overlay (no layout re-flow)**: floating `JLayeredPane` (`main_frame.mainSplitPane`) on `PALETTE_LAYER` above the content (`DEFAULT_LAYER`). Console never resizes or moves panels/activities behind it. Drag grip at top with 3-dot indicator; height clamped to `CONSOLE_MIN_HEIGHT` (50px) – `CONSOLE_MAX_HEIGHT` (400px); `Ctrl+Minus` toggles collapsed/expanded; `setConsoleHeight()`/`relayoutConsole()` manage layout; height persisted to `SPLIT_DIVIDER_LOCATION`. Content panel stops 16px above the console so nothing is clipped by the command input + hints bar.
- **Console drag grip**: `buildConsole()` adds an `N_RESIZE` grip (`dragY`/`dragH` capture) that updates `consoleHeight` + `relayoutConsole()` live
- **Nav order in header**: MENU, HOME, CONSOLE (slideToggleBtn, homeBtn, logToggleBtn) — brand + title first, divider, then those three
- **Ripple effect**: `startRipple(comp,x,y)` stores a `float[]{x,y,radius,alpha}` under client property `ui_shell.ripple` + runs a 12ms timer; `paintRipple(Graphics2D,comp)` draws an expanding white circle overlay. Wired into slide category rows and launchpad category cards via a `paint()` override after `super.paint(g)`
- **Gear/search glyph cleanup**: removed `\u2699` and `\u2315` unicode; replaced with painted `gearIcon`/`searchIcon`. Removed unused `badge` local in `presentTool`
- **Search lag fixed**: `scheduleSearchUpdate()` debounces via a 140ms single-shot `searchDebounce` timer (no per-keystroke work); lowercase name/desc indexes precomputed once in `defineCatalog()` into `SEARCH_NAMES`/`SEARCH_DESCS`; `updateSearchMenu()` skips re-show when query unchanged and menu already visible

### Done (Session 7 — ADB connector owns all connection logic + QR Code Pairing)
- **Moved ALL connection logic out of `adb_explorer.java` into `adb_connector.java`** — explorer is now pure file work (tree browsing, push/pull, install, delete, drag-and-drop, progress monitor)
- `adb_connector.java` now owns, from the explorer:
  - adb path resolution (`resolveAdbPath()`, `DEFAULT_ADB_PATH`, `resolvedAdbPath`)
  - DDMLib bridge init (`initializeDDMLib()`), device reconcile loop, `DeviceChangeListener`, `activeDevices` state
  - `jumpStartADB()`, `restartADB()`, `connectWifi()`, `pairWifi()`, `autoConnectCachedWifi()`, `persistWifiTarget()`, cache key `CACHE_WIFI_TARGETS`
- Added `adb_connector.DeviceConnectionListener` (deviceOnline/deviceOffline/statusChanged/busyChanged) + `registerDeviceConnectionListener`/`unregisterDeviceConnectionListener`; explorer subscribes to render its tree; connector panel subscribes for its own status label/device list. Both panels guard against double-registration
- Connector panel buttons now run real commands: USB → `initializeDDMLib()`, TCP/IP + Pairing-Finalize → `connectWifi(address)`, Start Pairing → `pairWifi(address, code)`; added live connector status label; pairing hint explains the connect port differs from the pairing port
- **Added QR Code Pairing (Android Studio style)** in the connector:
  - `startQrPairing()` generates `WIFI:T:ADB;S:studio-<random10>;P:<random10>;;` via ZXing (`com.google.zxing:core:3.5.3` added to `build.gradle`) and shows it in a dialog
  - Phone scans it via **Settings > Developer options > Wireless debugging > Pair device with QR code** (phone camera does the scanning — same reliability as Studio)
  - Connector discovers the phone through the adb server's OWN mDNS backend (`adb mdns services` — no JmDNS/library needed), parses `_adb-tls-pairing/_adb-tls-connect` instances, then auto-runs `adb pair` + `adb connect`, persists the WiFi target, and re-inits the bridge
  - `ensureMdnsSupportedOnce()` falls back to restarting the server with `ADB_MDNS_OPENSCREEN=1` if `adb mdns check` fails (adb-qr-style robustness)
  - Robust process capture: `runProcessCapture()` reads output on a daemon thread + `waitFor(timeout)` + `destroyForcibly()` — no hung streams
- `adb_explorer.java`: replaced `handleDeviceConnected` with `handleDeviceOnline`/`removeDeviceNode` (tree-only), `setConnectionBusy()` handles button locking; `find_device_for_node()` reads devices via `adb_connector.getActiveDevices()`; buttons delegate to `adb_connector.*`; removed `DeviceChangeListener`, `resolveAdbPath`, `connectWifi`, `pairWifi`, `persistWifiTarget`, `autoConnectCachedWifi`, `captureOutput`, `resetConnectButton`, reconcile/bridge fields
- **Explorer owns NO connection UI at all**: removed Connect WiFi / Pair WiFi / IP input field and the Start ADB Service / Jump-Start ADB / Restart ADB buttons; toolbar row is now just a hint label. `setConnectionBusy()` deleted (busyChanged is a no-op in the explorer); `set_ui_locked()` only toggles the tree + cursor. Jump-Start ADB and Restart ADB moved into the connector panel's device-list header (`list_actions` flow panel: Jump-Start, Restart, Refresh in EAST)
- **Auto-load of already-connected devices**: new `adb_connector.autoInitialize()` (idempotent) called at the end of both `build_adb_explorer_panel()` and `build_adb_connector_panel()` — if the bridge isn't up it runs `initializeDDMLib()`, otherwise just `reconcileDevices()`, so devices connected via USB or from a previous session appear automatically (multi-device supported via `deviceNodes` keyed by serial + `reconcileDevices()` loop over `debugBridge.getDevices()`)
- **Bundled adb preferred everywhere**: all raw `"adb"` ProcessBuilder/List.of usages replaced with `adb_connector.resolveAdbPath()` (prefers `ApkBox_Environment/Resources/adb.exe`, then SDK paths/ANDROID_HOME, then PATH fallback) in `adb_batch_apk_installer.java` (install/push/df/monkey) and `adb_connector.checkAdbAvailability()`; removed unused private `isAdbAvailable()` which used raw `"adb"`
- **Fixed explorer tree-reset recursion**: `handleDeviceConnected()` now uses `activeDevices.putIfAbsent(serial, ...)` and only fires `deviceOnline` for genuinely NEW devices — the 15s reconcile loop / `connectWifi`/`deviceChanged` no longer re-notify known devices, so `addOrRefreshDeviceNode()` no longer wipes + re-explores an existing node every cycle
- **Fixed WiFi connect spam**: `autoConnectCachedWifi()` now skips targets that already connected (`findConnectedTarget`), and `wifiConnectCooldown` (60s, `WIFI_RETRY_COOLDOWN_MS`) prevents re-trying failed/stale cached targets on every 15s reconcile tick
- `addOrRefreshDeviceNode()` also early-returns for already-populated nodes (child count/placeholder check) so a late duplicate `deviceOnline` never resets the tree
- **Explorer Refresh button**: `adb_connector.refreshDevices()` (public) re-scans the bridge — adds newly-found devices, drops ones no longer present, and starts the bridge via `autoInitialize()` if it isn't up; wired to a "Refresh Devices" button in the explorer header row (row 0, EAST of the hint label)

### Done (Session 8 - OwlCat/harness dedupe, MCP + skills, build-dir safety, chat + settings fixes)
- **Deleted `anvil_logic/agent/harness`** after folding everything it had into the owlcat classes: `harness_session_hub` was already merged into `owlcat_session`; `harness_session`'s richer system prompt moved into `owlcat_session.buildSystemPrompt()`; `harness_provider_store`/`_config`/`_api_client`/`_memory_manager`/`_key_vault`/`_toolbox`/`_logger` were duplicates of their owlcat counterparts (owlcat variants were supersets). `ai_provider_catalog` became `owlcat_provider_catalog`.
- Made the owlcat classes public where other packages need them (`owlcat_provider_config`, `owlcat_provider_store`, `owlcat_api_connections`, `owlcat_session`, `owlcat_toolbox`, `owlcat_memory_manager`, `owlcat_logger`) and repointed every user: `main_frame`, `settings_activity`, `commands`, `ai_helpers`, `audio_mastering_panel`, `wifi_brute_panel`, `module_updater`.
- Moved `harness/owlcat_video_harness` → `agent/owlcat_video_harness` (package rename, imports on owlcat provider/session/vault).
- **Fixed the "no key after restart" bug**: two vaults existed (`ApkBox_Environment/harness_vault.key` from the old harness and `OwlCat/harness_vault.key` from owlcat), so keys sealed by one were unreadable by the other. `owlcat_key_vault.unseal()` now falls back to the legacy root-level key and re-encrypts on the next save.
- **Keys mirrored into the shared cache**: `owlcat_provider_config.set_api_key()` also writes the sealed blob to `anvil_memory_cache.dat` as `owlcat_key_<id>`; `get_api_key()`/`has_key()` read it back, so a key saved in AI API settings is usable immediately (plus `owlcat_provider_store.reload()` + a store listener rebuild the chat pickers on every change - no restart).
- **Build folder is never touched**: `local_storage.get_default_path()` detects Gradle/IDEA output dirs and returns the project root (cached after the first call), migrating a legacy `build/classes/java/ApkBox_Environment` and `anvil_memory_cache.dat` once. New helpers `get_environment_dir()`, `get_owlcat_dir()`, `get_owlcat_mcp_dir()`, `get_owlcat_skills_dir()`; all OwlCat file writers use them.
- **MCP support (real, not a stub)**: `mcp_client` (stdio JSON-RPC: `initialize` → `notifications/initialized` → `tools/list` → `tools/call`, per-call process, hard timeouts, `cmd /c` shim for npx/npm on Windows), `mcp_registry` (`OwlCat/mcp/servers.json` + `mcp/<slug>/` folders, install from JSON incl. Claude/Cursor `mcpServers` shape, presets, enable/disable/delete, tool cache).
- **Skills support**: `skills_registry` (`OwlCat/skills/<name>/SKILL.md` or flat `.md`, front-matter `name`/`description`, enable/disable index in `skills.json`, install from file or pasted text, delete). Only name+description go into the system prompt; bodies load on demand.
- **Agent wiring**: `owlcat_session.buildSystemPrompt()` lists enabled skills and MCP servers; `owlcat_toolbox` gained `list_skills`, `use_skill`, `mcp_list`, `mcp_call` tools.
- **Three independent settings dialogs** (no duplicated actions): `settings_activity.show_manage_api_keys_dialog` = AI API settings (the only place with "Add provider" / edit / verify / import JSON); `mcp_skills_dialog` = MCPs and Skills (one add button per tab); `owlcat_settings_dialog` = memory, permissions and workspaces. `owlcat_dialogs.showSettingsHub` is a small launcher for all three; the old tabbed settings dialog, the duplicate provider-setup dialog, the duplicate edit-provider form, the dead provider list renderer and the dead memory editor were deleted.
- **Reduced repetition**: app Settings → "AI and Access Keys" is now a read-only provider table + one "Open AI API Settings" button (its toggle/remove/delete buttons were duplicates); chat model bar says "API keys" instead of "Add Provider"; sidebar has MCPs & Skills / Memory & access / All settings (the duplicate "Manage workspace" entry is gone, workspace add/remove lives in the Memory & access dialog).
- **Permissions persisted**: new `owlcat_permissions` (`owlcat_allowed_paths` + `owlcat_ask_outside` cache keys) replaces the in-memory `alwaysAllowedPaths` set, and the master "ask before outside access" switch is honoured by the permission asker.
- **Memory fixes**: model choice stored as `owlcat_model_key` (`providerId::modelId`) plus the plain model id and provider id; workspace list moved from `java.util.prefs` to cache key `owlcat_workspaces` (prefs kept as a legacy fallback); last workspace already persisted via `owlcat_project`.
- **Chat fixes**: empty assistant replies no longer leave an empty bubble (placeholder removed, warning logged); `STATUS`/`DONE` events (the "Step n/28 - provider - model" cards and "Done/Completed") are console-only so no model bubbles appear; new conversations are auto-renamed from the first prompt (`autoNameChat`/`topicFrom`).
- **Fixed infinite recursion** in the `Clear conversation` / `Detach` / `Copy Chat` buttons (interface delegated to dialogs which delegated back) - real implementations now live in `owlcat_interface` (transcript reset, detached window + re-attach, clipboard transcript).
- Dialogs now parent off `owlcatRootPanel` instead of the invisible `projectField`; MCP/skills dialog listeners are removed on close; provider listeners are registered once.
- `main_frame`/`apktool_wrapper` comments updated from "harness_provider_store" to the owlcat store.

### Done (Session 9 - production colour pass, duplicate chat bubbles, double-prompt guards)
- **Colour system hardened (`spawner/app_theme.java`)**: `text()` now targets 7:1 and `muted()` 4.5:1 (was 3:1, the cause of grey-on-black hints); new `onCard()`, `flatten()` (what the eye sees for translucent fills), `isNeutral()`, `effectiveBackground()` (resolves the first opaque/RoundedCard/GlassPanel ancestor), `nearestToken()`.
- **Automatic contrast normaliser**: `app_theme.normalizeContrast(container)` repairs only *neutral* (grey/white/black) text below 4:1, replacing it with the theme's `text()`/`muted()` (falling back to a contrast-safe shade); branded/semantic hues and disabled components are untouched. It runs at startup, on `addManagedPanel`, on `ensurePanelVisible`, after every `refreshTheme`, and on every dialog that takes focus (KeyboardFocusManager `activeWindow` hook), so no screen can keep white-on-white or grey-on-black.
- **Audit utility**: `app_theme.auditContrast(container, tag)` logs per-component fg/bg/ratio; enable with `-Dkit.color.audit=true` at startup.
- **OwlCat chat is fully theme-derived**: the old class-load snapshots (`GLASS_BG`, `CARD_BG`, `ACCENT`, `BG_DARK`) are now methods; `cardBg/cardBorder/cardTitleColor` blend the theme card with accent/semantic hues and pass through `readableOn()`, so bubbles flip correctly between dark and light themes; accent text uses `brand()/brand2()`; empty-state/status/project labels use `warn()/good()/bad()`.
- **OwlCat Video**: its 17 static palette snapshots became theme-resolved accessors; white-on-panelBg titles replaced with `text()`.
- **Frida/ADB helper panel + `requireAiKey`**: `Color.GRAY/DARK_GRAY/LIGHT_GRAY/RED/ORANGE` replaced with theme tokens; `requireAiKey` now opens AI API settings directly and re-checks for a key afterwards.
- **Duplicate assistant bubbles fixed**: the session reuses one mutable `AgentEvent` for every streaming delta and the final message, so the old listener could render the same message twice (late streaming runnable + final). The listener now snapshots `type/body/streaming/atMs` at dispatch time, tracks the streaming message by *object identity*, and keeps an identity set of finalized messages - a late delta for a finished message is dropped. The content-signature dedupe (which could also swallow two legitimately identical replies) was removed. `AgentEvent.sessionId` was added and the listener drops events from a chat that is no longer on screen.
- **No double prompts / no silent token spend**: `owlcat_session` has an `AtomicBoolean running` guard (`isRunning()`, `run()` refuses a second overlapping run) and `submit()` returns `false` instead of queueing. `owlcat_interface.dispatchPrompt()` is the single send path with `promptInFlight` + `sendEpoch` guards; the old "fetch models, sleep 1.5s, call sendPrompt again" hack was replaced by `waitForModelsThenSend(prov, capturedText, epoch)` which sends the captured text exactly once and aborts if Stop/chat switch happened. Creating a chat, switching chat, switching workspace, or clearing the transcript cancels the running session first.
- **Stop actually stops**: `owlcat_api_connections` registers live streaming connections per thread and `abort(thread)` disconnects the socket on cancel, so `isRunning()` drops immediately instead of waiting for the 45s read timeout (verified: cancel -> `isRunning == false`; a second `run` is refused in ~10ms with only one USER_PROMPT history entry).
- `testModel` ignores a second click while a test is in flight; the chat rail is capped at 30 conversations.
- **Thinking overlay clears completely**: `ThinkingOverlay.hideAnimation()` used to hide the layer without repainting the area underneath, so the last frame stayed on screen after the answer arrived ("animation stops but stays in position"). It now also hides the inner animation, wipes the pixel canvas on `stop()`, repaints the vacated rectangle on the `JLayeredPane` (immediate `paintImmediately`), and `owlcat_interface.setBusy(false)` repaints the chat layer/scroll as a second safety net.
- **FlatLaf style-key fixes**: `app_theme.outlineButton()` no longer sets `startBorderColor`/`endBorderColor` (unsupported by `FlatButtonUI`, which threw `UnknownStyleException` and skipped the remaining keys); the task-manager chip label no longer sets `borderColor` (unsupported by `FlatLabelUI`, `arc` is). `MAX_SYSTEM_CHARS` raised to 12000 so the system prompt (tools + skills + MCP + memory) is not truncated.

### Blocked
- (none)

### Key Decisions
- Kept shared checkboxes (`buildAfterInjectCheckbox`, `sendOverAdbCheckbox`, `installAfterSendCheckbox`) in `mod_injection_tool_gui` as `public static`, referenced from `mod_express_injector` — avoids circular dependency
- Made `execute_smali_logic()` package-private instead of public — only needed by same-package `mod_express_injector`
- Added new APK info row (y=1) between APK path (y=0) and output path (y=2) — best visual grouping
- Used `FocusListener` on `apkPathField` rather than `DocumentListener` to avoid excessive I/O during typing
- Will pass custom keystore path to `run_apksigner()` as parameter rather than adding a third overload
- `apkIconPreviewLabel` populates from aapt2 dump badging `icon=` attribute rather than re-parsing AndroidManifest.xml (avoids race with manifest inspection)
- `grok.getModLinks()` added as public method in `grok.java`; `MOD_LINKS_PROMPT` added to `grok_constants.java`
- Keyboard navigation uses `managedPanels.values()` ordering (LinkedHashMap insertion order) — same order as Ctrl+M menu

### Next Steps
1. Implement `updateApkInfo(String apkPath)` in `apktool_wrapper` — extract package name from `aapt dump badging`, get file size, extract icon (DONE — refactored for icon only since labels were removed)
2. Modify `run_apktool_recompile()` to check `zipalignSignCheckbox.isSelected()` before running zipalign/apksigner
3. Modify `run_apksigner()` to use `keystorePathField.getText()` when `customKeystoreCheckbox.isSelected()`
4. Add epoch timing to: `run_apktool_decompile`, `run_apktool_recompile`, `payload_run_apktool_recompile`, `injectNativeSo`
5. Add `checkHeapUsage()` utility to remaining long-running processes (already in BOM `finally` block)
6. Rewrite `build_frida_panel()` in `main_frame_helper.java` with step-through guide, scripts directory + dropdown
7. Evaluate existing `global_tcp_file_transfer` + `tcp_share` for internet-less file transfer; add GUI if needed

### Recent changes (not yet in AGENTS.md)
- `main_frame.java`: replaced `JSplitPane` console with floating `JLayeredPane` overlay; console never resizes/moves content behind it; min 50px / max 400px; drag grip with 3-dot white indicator; content panel stops 16px above console
- `about_activity.java`: capped max heights on `hero_panel`, `section_card()`, `fact_row()`, `link_row()` so sections never stretch on minimize/restore; removed entire "About A.R.E.K — what it is and why it exists" section (Platform/Interface/Pinned toolbar/Workspace/Build/Privacy fact rows)
- `agent_activity.java`: removed title header card ("OWLCAT (coding agent/workspace)" title/subtitle) and "Back to Panels" button; `build_panel()` now returns just the body panel
- `owlcat_interface.java`: reduced input row / Send / Stop heights from 104px to 42px; added `/` key trigger to show slash-command suggestion popup
- `owlcat_constants.java`: `TITLE` = "OWLCAT (coding agent/workspace)", `SUBTITLE` = ""

### Next Steps (Session 6)
1. Compile/run on the user's machine (`gradlew run`) and fix residual compile errors (search UI generics, settings button layout)
2. Smoke-test visually: left slide menu animation, header pills, search dropdown, settings menu, category → tool cards (3-col), workspace, console collapse, session restore on relaunch
3. Verify slide-menu width when collapsed (FlowLayout in `SlidePanel.setInner` + `setPreferredSize` may need width constraints now that it sits WEST)
4. Optional cleanup: remove unused `WrapLayout`, remove write-only `TOOL_BADGE` map and its `badge` param across the 22 `tool()` calls

### Relevant Files
- `.../app_package_injection_tool/mod_injection_tool_gui.java` — Main Injector panel, shared checkboxes, core injection methods
- `.../app_package_injection_tool/mod_express_injector.java` — Express Injection panel + watchers
- `.../app_package_injection_tool/mod_lib_so_injector.java` — .So Extract Injection panel + ADB helpers + cancelNativeInject
- `.../app_package_injection_tool/mod_packaging_tool.java` — Smali folder prep/merge utilities
- `.../app_package_injection_tool/mod_resource_injection.java` — Resource migration utility
- `.../apktool/apktool_wrapper.java` — All apktool operations, panel construction, recompile/signing
- `.../adb_operations/frida/frida_module.java` — Frida PID scanning, script execution, process management
- `spawner/main_frame_helper.java` — Frida panel (`build_frida_panel()`), ADB connector, installer
- `spawner/main_frame.java` — Panel registry, keyboard shortcuts, `cancelNativeInject` import
- `.../experiments/global_tcp_file_transfer.java` — Existing TCP file transfer GUI (sender/receiver modes)
- `.../experiments/tcp_share.java` — Raw TCP server/client protocol implementation

## Gotchas

- `build.gradle` `mainClass` (`org.example.Main`) is stale — real entry `spawner.main_frame`; `gradlew run` works via source scanning but `tasks.jar` manifest also uses the stale class
- `local.properties` has Android SDK path (user-specific, not committed)
- No `.gitignore` entries for `startup.txt` (Windows registry export), `bap_gremoire.dat` (midus save file), `temp_builds/`
- `prevent_modding.is_client_safe()` always returns `true`; the real tamper check (remote signature verification) is fully commented out
