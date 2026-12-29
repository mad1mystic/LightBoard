# Feature parity inventory (repair-1.8.1)

Branch `repair-1.8.1` from `port-1.4` (a819e7e). `main` restored to `backup-main-1.7.9` by commit 405788e (pushed; tree diff vs tag empty).

## Method / sources

- OLD = tag `backup-main-1.7.9` (MysticLight 1.7.9-75, versionCode 85): full `CHANGELOG.md`, `README.md`, `SettingsActivity.java`, all sources.
- UP = anlocky/LightBoard bac99f5 (1.4.0). Its features stay; Russian stays removed.
- port-1.4 = base of `repair-1.8.1` (code unchanged by the two notes commits).
- States: **ok** = present and matches OLD; **broken** = present but faulty (repair doc/leads); **missing** = no port counterpart (map renames, do not duplicate).
- Verification = code inspection of port files + unit tests + CI. No local builds (4 GB laptop); anything needing the phone is listed under "Needs phone check".

## Part 0 — main restored

- [x] `main` == `backup-main-1.7.9`; one commit `405788e`; pushed. No force-push, no tag moves.

## Inventory

### Typing / layout

| Feature / setting | OLD location | port-1.4 state | Verification / notes |
|---|---|---|---|
| Swipe typing, trail, key popups, digit/symbol hints, speed + word-pair weighting | `SwipeDecoder`, `Learner`, `Board` | ok | `SwipeDecoder.java`, `Trail.java`, `Learner.java` present; `SwipeAccuracyTest`/`TypingAccuracyTest` |
| Suggestions, next-word, autocorrection, learned words / pairs | `Learner`, `Lexicon`, `LearnStore` | ok (storage migration 2.9) | `Learner.java`, `Lexicon.java`, `LearnStore.java`; learn keys partly OLD-named |
| 86 layouts (hand-made + alphabet-derived), Hinglish with ₹ | `Layouts` | ok | `Layouts.java`; `LayoutSweepTest` |
| Phone / number / PIN / date pads, tablet arrow layout | OLD pad classes | ok | `NumPad.java` |
| Auto-capitalization, automatic period, space after `.`/`,`, smart dash | `Board`, `MysticLightIme` | ok | `autoperiod`, `bd_period` keys; `MysticLightIme.java` |
| Calculator (`2+2*3=`) | `Calc` | ok | `Calc.java` |
| Cursor swipe, language swipe (distance/direction), erase-all, Undo | `Board` | ok | `spacecursor`, `langswipe`, `langswipedist`, `langswipedir` |
| Incognito (no learning/storage) | `MysticLightIme`, `LearnStore` | ok | `incognito`; `SecurityConfigTest` |
| Voice input + emoji panel/recent emoji | `VoiceActivity`, `EmojiView` | ok | `voice_engine`; `VoiceActivity.java`, `EmojiView.java` |
| **Resize screen**: overlay, edge handles, centre move, Reset, Done, defaults, toolbar; height/width/side+bottom padding/gesture gap/hide system bar; no keyboard jump on open | `ResizeOverlay`, `ResizeMath`, `openResizer`, `commitResize`, `closeResizer`, `resizeBy`, `resetResize`, `padsFor`, `applyPads`, `applySystemBar`, `migrateHeightWidth` | **broken/missing** | No `ResizeOverlay`/`ResizeMath`; only one-hand rail resize in `MysticLightIme.resizeOneHand`/`SideBar`. Full popup missing → Part 2.1 |
| One-hand rail: two buttons (resize, normal), BUG-1 placement, rail ≥ 40 dp | `OneHand`, `SideBar` | ok (frozen) | `OneHand.RAIL_MIN_DP = 40`; `SideBar.HANDLE_FREE/HANDLE_NORMAL`; BUG-1 constants in AGENTS.md → Part 2.2 verify only |
| Smooth glide/spring transitions everywhere | `Anim`, `MenuFx`, board tick animations | ok (audit 2.3/2.4) | `Anim.java`, `MenuFx.java`; `ClipView` uses `Anim.ease`/spring factor |

### Clipboard / shortcuts

| Feature / setting | OLD location | port-1.4 state | Verification / notes |
|---|---|---|---|
| Clipboard history, retention, pins, one-tap clear, password/OTP/token/recovery filtering, SMS codes, recent screenshot, autofill | `ClipStore`, `SmsReceiver`, `AutofillBar` | ok (keys/migration 2.9) | `ClipStore.java`, `SmsReceiver.java`, `AutofillBar.java`; `clip_hist`, `clip_days`, `clip_swipe`, `clip_swipedir`, `autofill` |
| Clipboard search: button, panel above keyboard, spring arrival, down-chevron, Enter stays in search / Backspace edits query only, collapse only via icon/chevron | `ClipView` + CHANGELOG 1.7.9-74 | **broken** | `ClipView` has `searchOn/searchTarget/searchP` and chevron, but repair doc says search looks wrong; layout/Enter/Backspace/paste banner need port → Part 2.4 |
| Paste banner when copying while typing (1 s, then normal clipboard) | CHANGELOG 1.7.9-74 | **missing/broken** | Not evidenced in `ClipView`; implement → Part 2.4 |
| Pinned clipboard/mic buttons, BUG-2 geometry (PIN_R 19, gap 6, step 44, edge 102) | `MaterialView` | ok/frozen | `MaterialView` PIN constants; do not change → Part 2.4 verify |
| Apps in suggestion strip: pinned 1–3 + recent 4–6, chooser, drag reorder, hide while typing, tap opens app/drawer correctly | OLD `buildApps`, `appOptions`, `fillSearch`, `scrollToTag`, `appsSection` | **broken/missing** | `appstrip` key + `MysticLightIme.appStripOn`, but `buildApps`/`appOptions`/`fillSearch`/`scrollToTag` absent; chooser/reorder/hide need port → Part 2.5 |

### Settings

| Feature / setting | OLD location | port-1.4 state | Verification / notes |
|---|---|---|---|
| Settings search: magnifier top right level with title, jump to tab/option | OLD circular search | ok (search exists) | `SettingsActivity.openSearch()`; verify title/level and jump behavior → Part 2.6 |
| Collapsed neon section (keys, borders, symbol colors, delete, glow, presets) | OLD Look tab | ok (section exists) | `neon_*` keys; verify collapsed UX → Part 2.6/2.7 |
| Currency long-press set trimmed to `$ ₹ ¢ £ € ₿` | 1.4.0 change | **missing key** | No `currency` in port settings; add → Part 2.6 |
| Voice input engine selection | `askVoiceEngine` | ok | `voice_engine`; `VoiceActivity` |
| About / credits / donations (Boosty, USDT TRC-20, TON) | `tabAbout` | ok | `SettingsActivity.tabAbout` |
| Everything else from OLD settings/backup | OLD `SettingsActivity` | partial → 2.9 | See old keys below; old prefs/backups must load |

### Design / neon / one-hand

| Feature / setting | OLD location | port-1.4 state | Verification / notes |
|---|---|---|---|
| Material + Cupertino, light/dark/auto, Material schemes | `Theme` | ok | `Theme.java`; `app_theme`, `app_palette`, `theme` |
| Blur (Cupertino, Android 12+), key height/width/rounding/font/bold | `Blur`, `Theme` | ok | `Blur.java`; `keyPct`, `font`, `round`, `panelround`, `app_bold` |
| Width 50–100% centered below height + reset buttons | OLD sliders | partial | `width` key exists; old `padl/padr/gesturegap/hidesysbar` missing → 2.1/2.9 |
| Neon keys, borders, symbols, delete key, glow, presets for Shift/Tab/Enter/Space/123/comma/period | `Theme`, `KeyPlan` | ok | `neon_shift/tab/enter/space/comma/period/sign`, `neon_glow`, `neon_bw`, `neon_sign`; Karui default is Part 5 |
| Period key left of Enter vs next to comma | `bd_period`/`dotpos` | ok | verify visible position → Part 2.8 |
| One-hand rail ≥ 40 dp | `OneHand` | ok | `RAIL_MIN_DP = 40` |

### Backup / data / security

| Feature / setting | OLD location | port-1.4 state | Verification / notes |
|---|---|---|---|
| Export/import settings, words, clipboard; AES-256-GCM + PBKDF2 600k; password hide/show | `Backup`, `BackupCrypt` | ok (old backup keys 2.9) | `Backup.java`, `BackupCrypt.java`, `BackupCryptTamperTest` |
| Auto-backup | `AutoBackup` | ok (keep) | `AutoBackup.java` |
| Old preferences/backups load (OLD keys `apps`, `clips`, `clip_swipe`, `slidervib`, `sms`, `bk_enc/bk_learn/bk_settings`, `own/pairs/user_words/learned/forget*`, `tab`, `v`) | OLD `SettingsActivity`/backup | **broken/missing** | Port `PrefsDelta`/`Backup` migrate some; add OLD-key tests → Part 2.9 |
| No INTERNET permission, allowBackup false | manifest | ok | `SecurityConfigTest` |
| 52,446-word English dictionary | `Lexicon`/`LexBuilder` | ok (keep) | `LexFormatTest`, `LexBuilderRobustTest` |
| Hinglish | `Layouts`/`Telex` | ok | `Telex.java`, `LayoutSweepTest` |
| No Russian UI/layout/dictionary/legal | `L10n`, `Layouts` | in progress | Part 3; `l10n.tsv` coverage test exists (18f953f) |
| versionName 1.8.1 / versionCode 101 | plan rule | **missing** | `app/build.gradle` still 1.8.0/100 → setup commit |

### Known leads (files/methods/keys) — mapping, not duplication

- Gone files: `ResizeOverlay`, `ResizeMath` (needed by 2.1); `Glide` (confirm UP replacement); `KbText` (likely replaced by l10n — confirm). Gone raw/test/notes files are covered by `legal.txt`, new tests, and this inventory.
- Gone methods: `openResizer`, `commitResize`, `closeResizer`, `resizeBy`, `resetResize`, `padsFor`, `applyPads`, `applySystemBar`, `voiceIme`, `switchIme`, `appsSection`, `buildApps`, `appOptions`, `fillSearch`, `scrollToTag`, `mergeFrom`, `setClipPin`, `setClipRight`, `micInMenu`, `drawMenu`, `setLogo`, `stripSide`. Port equivalents must be mapped (e.g. voice engine via `askVoiceEngine`, strip via `appStripOn`/`appstrip`), not re-added under OLD names.
- Gone OLD keys: `height`, `width`, `padl`, `padr`, `gesturegap`, `hidesysbar`, `apps`, `clippin`, `clipright`, `currency`, `g_logo`, `g_micpos`, `glob1`, `i_blur`. Port has `height`/`width` but not the old padding/gesture/hide/sysbar/logo keys; map to `padh`/`padw`, `clip_swipe*`, `micpos`, `app_palette`, etc., and migrate OLD values in 2.9.

## Final status (2026-12-29, repair-1.8.1)

The provisional list above is superseded by the work actually committed on this branch.

- Part 3: complete. `l10n.tsv` is 12×361 with unique keys and a Cyrillic-free English row; every Cyrillic UI literal has a key/English value (`UiCyrillicTest` scans literals without regex backtracking); `L10n.set` runs in the IME, settings, resize/search/toast paths.
- Part 4: complete. `SwipeMath.gestureSwipe` decides from the start slot; horizontal >= 40 dp and > vertical; app/tool/pin/menu/clip/undo slots never swipe; leftover `clipText` does not block a word slot. `SuggestSwipeTouchTest` covers start-slot, short/vertical, non-word slots and leftover clip cases. Touch behavior still needs a phone check.
- Part 5: complete. `design=karui` with six palettes and light/dark, Karui settings styling across cards/buttons/dialogs/fields/switches/segment pickers/sliders/nav/search/palette, monospace keyboard/settings text, square corners, 1 dp borders, no blur/shadows, and neon on top. OLD prefs without an explicit design default to Karui; `karui_palette` is included in look keys/backups/import validation. `KaruiThemeTest` covers palettes, design mapping and old prefs.
- Part 6: complete. CI green on final code `cd71984` / run 52461169710; release APK 459,778 bytes (<500,000); CHANGELOG/README/AGENTS updated.
- Not done / phone checks only: touch-level Karui keyboard/settings/palettes/neon glow on a device, OLD-backup import on device, swipe add/blacklist at touch level in every theme, resize/rail visual placement, and the clipboard search/paste-banner feel listed in Needs phone check. No feature row above is known to be missing code at this point.

## Needs phone check (after CI/tests)

- Keyboard does not jump to top when resize opens; resize overlay positioning on small/large screens.
- One-hand rail BUG-1 placement and ≥40 dp on device.
- Clipboard search panel above keyboard, chevron/Enter/Backspace, paste banner timing.
- Apps strip drag-reorder and hide-while-typing feel.
- Karui keyboard + every settings element, palettes light/dark, neon glow on top.
- Swipe add/blacklist at touch level in every theme, password/incognito no-save.
## Status at stop (2026-12-28, repair-1.8.1)

- Done: Part 0 (main restored, 405788e, pushed); Part 1 inventory (517bd62, CI 52316715567); Part 2.1 resize screen + 2.2 one-hand rail (7cb487e, CI 52319160776; ResizeMath red 52317589573 → green 52318306540); Part 3 L10n table 12×336 equal and every `L10n.t` literal has a key/English value (L10nTest passes in CI); Part 4 swipe start-slot/leftover-clip fix (6bcb722, CI 52319848947; SuggestSwipeTest red on missing SwipeMath → green).
- Version bumped to 1.8.1 (101) in ec9c106.
- Not done / resume: 2.3 transition audit, 2.4 clipboard search/paste-banner port, 2.5 apps strip chooser/reorder/hide, 2.6 settings search/currency/neon/About completeness, 2.7 neon presets audit, 2.8 auto-pair/vibration/long-press/period device check, 2.9 old prefs/backups migration tests, Part 5 Karui theme + palettes + OLD-default, Part 6 final report/APK size/docs.
- Resume point: continue with 2.4 clipboard (ClipView/paste banner), then 2.5/2.6/2.7/2.8 and 2.9 old-key tests, then Part 5 Karui, then Part 6. No tags/releases; push to mad1mystic/LightBoard branch repair-1.8.1 only.
- Phone checks required for: resize overlay no-jump, rail BUG-1 placement, clipboard search/paste banner, swipe touch behavior, Karui keyboard/settings, old backup import.
