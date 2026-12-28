# LightBoard / MysticLight — notes

## Bug tracker

### BUG-2 — mic & clipboard pinned buttons too close — OPEN (instructions received, not started)
- **Symptom:** the mic button and the clipboard button sit almost touching; their icons have almost no gap.
- **Required:** at least **6 dp** of empty space between the two buttons.
- **Context:** both are **pinned buttons on the suggestion strip / suggestion bar**.
- **Status:** user still supplying instructions — do not change anything yet.

### BUG-2 — mic & clipboard pinned buttons too close — SOLVED / functional ✅ (milestone)
- **Symptom:** the pinned mic and clipboard buttons on the suggestion strip were drawn as 19 dp circles stepped exactly 38 dp apart, so their edges touched (0 dp gap).
- **Fix (commit `3eb89a6`):** `MaterialView` constants
  - `PIN_R = 19` (circle radius, dp)
  - `PIN_GAP = 6` (minimum empty space between pinned circles, dp)
  - `PIN_STEP = 2 * PIN_R + PIN_GAP = 44` (centre-to-centre distance, dp)
  - `PIN_EDGE_BOTH = 34 + PIN_STEP + PIN_R + 5 = 102` (strip width reserved per side when both pinned)
  - hit zones follow the circles: strip edge boundary `34 + PIN_STEP + PIN_R` = 97 dp, inner/edge split `34 + PIN_STEP/2` = 56 dp
- **Verified:** CI run 48503402365, artifact `fcdf69aa…132970`, installed; user confirmed "perfect, it worked".
- **MILESTONE / design rule — pinned strip buttons:** any button pinned to the suggestion bar/strip must use `PIN_R = 19 dp` circles and `PIN_STEP = 2*PIN_R + PIN_GAP` (44 dp) spacing, so **every pinned item has the same 6 dp edge gap**. Add new pinned slots by multiplying `PIN_STEP`, and extend `PIN_EDGE_BOTH` / the zone boundaries accordingly.
- **Frozen:** do not change the size, spacing, alignment or position of the mic and clipboard pinned buttons unless the user explicitly reopens BUG-2.

### BUG-1 — one-hand rail reset handle placement — SOLVED / functional ✅ (milestone)
- **Reported:** reset (width) handle sat pinned to the bottom edge of the board in one-hand mode, nearly touching the screen bottom.
- **Fix:** `SideBar.layoutHandles()` no longer bottom-pins the second handle. It is placed a fixed gap under the resize handle: `at[1] = at[0] + 2 * radius() + STACK_GAP_DP * den`.
- **Final accepted values** (`app/src/main/java/com/mysticlight/keyboard/SideBar.java`):
  - handle radius `16 dp`
  - `STACK_GAP_DP = 15f` (empty space between circle edges)
  - centre-to-centre distance = 32 dp + 15 dp = **47 dp**
  - resize handle position untouched (level with the number row)
  - short-board guard: `if (at[1] > H - pad) at[1] = Math.max(top, H - pad);`
- **Verified on device:** installed CI debug APK sha256 `451a3721…41edbb`, run 48500991319, commit `debdbe2`. User confirmed "satisfied, perfect".
- **MILESTONE — placement of the two one-hand rail buttons is FINAL.** Do not change the position, spacing, radius or anchoring of either the resize-keyboard button or the one-hand-mode reset button unless the user explicitly reopens BUG-1.

## Project rules (standing)
- Machine: **4 GB RAM, Intel Celeron** — keep it minimal.
- **No Android Studio, no emulators/AVDs, ever.**
- Use git locally + GitHub Actions for builds/releases. **Do not install compilers, dependencies, heavy frameworks or toolchains on this machine.** No JDK, Android SDK, Gradle, emulators, etc.
- Builds happen in CI (`assembleDebug` / tag-driven release); local work is source edits, git, and `adb` against the already-built APK.
- If a local build is ever unavoidable, the minimum set is: JDK 17, cmdline-tools, platform-tools, build-tools 35.x, platform android-36, Gradle 8.13, dependency cache (~1.5–2 GB). No Studio, no AVD.

## 1.7.9-23 "one-hand glide" patch (from Claude, 2026-12-10 02:42 UTC)

Full patch saved verbatim in `1.7.9-23-glide.patch`.

### What it does
- New `Glide.java`: shared transition vocabulary (GPU-layer transform animations: `in`, `out`, `fade`, `flip`) plus a damped-spring follower (`chase`) used for the live resize drag.
- `MysticLightIme`:
  - Resize drag no longer hard-snaps to the finger; `dragShow[]` chases `dragPctH/dragPad/dragL/dragR` per frame via `Glide.chase` (K=900, ζ=0.9, dt capped at 40 ms, 2 substeps), then `applyShown()` pushes it to board + rail + overlay.
  - `commitPending`: a width change saved mid-glide is committed only after the spring settles (no layout thrash mid-animation).
  - `resetResize()` rewritten: applies the final layout immediately, then `Glide.flip()` animates the old geometry away from the bottom-left pivot with the 340 ms overshoot-0.8 curve (same as one-hand mode). Old 320 ms ValueAnimator reset removed.
  - Resize overlay opens with scale 0.97→1 + fade (340 ms overshoot) and closes with 0.98→1 inverse (200 ms decel) instead of the old 120/90 ms fades.
  - Clipboard and emoji panels now share timings: panel in 340 ms overshoot, board fade-out 200 ms decel; panel out 280 ms decel, board back 300 ms.
- `ResizeOverlay.computeFrame()` now maps the board through `target.getMatrix()`, so rail/handles/badge track the board's transform during the flip.
- `GlideTest`: 5 JVM unit tests on the spring (settles <40 frames, <3% overshoot, follows a moving target, rests, survives a 5 s frame gap).
- `build.gradle`: versionCode 32→33, versionName 1.7.9-22→1.7.9-23.

### Verified state (read-only checks)
- Device serial `cea48875`, ADB connected, package `com.mysticlight.keyboard` installed, DEBUGGABLE, versionCode 33 / versionName 1.7.9-23, set as default IME.
- Installed `base.apk` sha256 `347585e9…7df7c56b` is byte-identical to the `mysticlight-debug-apk` artifact for run 48458833926 (the v1.7.9-23 build), so the phone is running exactly this patch.
- `classes3.dex` contains `Glide`, `chase`, `applyShown`, `snapShown`, `dragShow`, `commitPending` → patch compiled in.
- Tag `v1.7.9-23` upstream contains the patched `Glide.java`.
- No app crashes in logcat (only unrelated fingerprint-service tombstones).

### Review notes / things to watch (not changed)
- `Glide.flip()` registers an `OnPreDrawListener` and removes it on first draw; if the view is detached before that draw the listener stays registered (small leak, only on rapid reset+close).
- `resetResize()` uses a hard-coded `ohAnimEnd = now + 500L` as the "ignore one-hand taps during the glide" window — timing assumption, not tied to the actual `Glide.flip` duration (340 ms + overshoot).
- `commitPending` is decided by exact float equality of `dragShow[]` vs the drag targets; safe today because `chase` snaps exactly to target on settle, but it is fragile if the spring's settle rule changes.
- `Glide.out()`'s end action only runs if the animation completes; rapid open/close relies on the `clipShown`/`emojiShown` guards to clean up. Worth keeping those guards.
- `resizeAnim` field is now only cancelled/nulled; nothing else uses it.
- Drag now visually lags the finger by design (spring trail ~30–60 ms). If it ever feels heavy, raise `SPRING_K` or lower `SPRING_ZETA`.
