# AGENTS.md — LightBoard / MysticLight

## Machine constraints (do not violate)
- The laptop is **4 GB RAM, Intel Celeron**. Keep everything minimal.
- **Never install or suggest Android Studio or emulators/AVDs.** They are not needed here.
- **Do not install compilers, SDKs, Gradle, or heavy frameworks locally** unless the user explicitly asks. The standing rule is: source edits + local git here, **builds and releases on GitHub Actions**.
- If a change must be seen on the device, the flow is: local commit → push → CI `assembleDebug` → download the `mysticlight-debug-apk` artifact → `adb install -r`.
- Heavy local builds are a last resort; if ever used, it is only: JDK 17 + cmdline-tools + platform-tools + build-tools + platform android-36 + Gradle 8.13 + dependency cache (~1.5–2 GB). No Studio, no emulator.

## What is allowed locally
- Editing Java/XML/Gradle files, `git` (add/commit/branch/diff/log), `adb` against the connected phone (serial `cea48875`, package `com.mysticlight.keyboard`), reading `logcat`, `screencap`, `run-as` prefs.

## Project facts
- App: MysticLight keyboard, `com.mysticlight.keyboard`, fork of `anlocky/LightBoard`.
- Current version: 1.8.1 (versionCode 101) on branch `repair-1.8.1`.
- Part 5 Karui is implemented: `design=karui`, `Theme.KARUI_PALETTES` (Gruvbox, Everforest, Tokyo Night, Catppuccin, Nord, Dracula), `Ui.designId`, `karui_palette`, square/flat settings via `Ui.karui`, and keyboard monospace/round=0/no blur via `MysticLightIme`. OLD prefs without an explicit design migrate to Karui.
- CI: `.github/workflows/ci.yml` builds `mysticlight-debug-apk` on push to `main`; `release.yml` builds signed releases on `v*` tags.
- Notes and patch archive live in `notes/`.
- One-hand rail buttons live in `SideBar.java` (`HANDLE_FREE` = resize, `HANDLE_NORMAL` = reset width).

## BUG-1 — SOLVED / FINAL (milestone)
- One-hand rail reset handle no longer bottom-pinned; it sits `STACK_GAP_DP = 15` dp below the resize handle (radius 16 dp, centre-to-centre 47 dp). Accepted by the user on commit `debdbe2` / artifact `451a3721…41edbb`.
- **Frozen:** do not change the placement, spacing, radius or anchoring of either rail button (resize or reset) unless the user explicitly reopens BUG-1.

## BUG-2 — SOLVED / FINAL (milestone)
- Pinned mic/clipboard strip buttons: `MaterialView` `PIN_R = 19` dp, `PIN_GAP = 6` dp, `PIN_STEP = 2*PIN_R + PIN_GAP = 44` dp centre-to-centre, `PIN_EDGE_BOTH = 34 + PIN_STEP + PIN_R + 5 = 102` dp. Commit `3eb89a6`, artifact `fcdf69aa…132970`. User confirmed.
- **Design rule for the suggestion strip:** every pinned button uses `PIN_R` circles and `PIN_STEP` spacing, so all pinned items have the same 6 dp edge gap. Extend `PIN_EDGE_BOTH` and the zone boundaries when adding slots.
- **Frozen:** do not change size/spacing/alignment of the mic and clipboard buttons unless the user reopens BUG-2.

## Done / remaining checks (1.8.1)
- Parts 0–2.9 are implemented on `repair-1.8.1`; Part 3 localization/test fix, Part 4 start-slot swipe + touch tests, and Part 5 Karui are complete. CI is green on final `cd71984` (run 52461169710); release APK 459,778 bytes.
- Remaining work is phone verification only: Karui keyboard/settings/palettes/neon on device, OLD-backup import, touch swipe in every theme, resize/rail visuals, clipboard search/paste banner feel. No known missing code from the repair spec.
