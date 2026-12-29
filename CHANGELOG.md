# Changelog

## MysticLight 1.8.1 (versionCode 101)

### Three designs: Material, Cupertino and Karui
- Karui is a new flat design with square corners, thin borders, monospace text and one accent colour. It has no blur, drop shadows or bundled fonts/images.
- Karui palettes: Gruvbox, Everforest, Tokyo Night, Catppuccin, Nord and Dracula. Light/dark follows the existing Theme setting; neon colours, borders, symbols and glow continue to work on top.
- Karui applies to the keyboard and to every settings element: cards, buttons, dialogs, fields, switches, segment pickers, sliders, bottom navigation, the settings search button and the palette picker. Material and Cupertino keep their previous appearance.
- Users with OLD/legacy preferences without an explicit design default to Karui. The design picker also accepts Karui in backups and per-app overrides.

### Localization and touch fixes
- Removed all Russian UI text: every Cyrillic literal has an l10n key and a non-Cyrillic English value; L10n initialization runs in every process before views/toasts (including resize, search and toasts). The test suite scans all UI literals.
- Suggestion swipes are decided from the slot where the touch started: horizontal >= 40 dp and greater than vertical movement, even when the finger ends outside the slot. Clipboard chips, undo, autofill and app icons block; a leftover clipboard string does not block a word swipe. Touch-level cases are covered by tests.

### Restored / repaired features
- Resize screen with edge handles, centre move, Reset, Done, defaults and toolbar; one-hand rail placement (BUG-1) and >=40 dp rail.
- Clipboard search/paste banner, app strip, settings search/currency/neon/About, old preferences/backups and app overrides migrate; period key position, auto-pair, vibration, long-press and sound behavior restored.
- Release APK from CI: 459,780 bytes (under the 500,000-byte target).

## MysticLight 1.7.9-75 (versionCode 85)

### APK size / dictionary
- The bundled English dictionary is now the 52,446 most frequent words
  (all words with frequency 36 or more) instead of 150,000 words. This
  removes ~252 KB from the compressed APK and brings the signed release
  below 500 KB while keeping the same binary dictionary format, frequency
  ranking, suggestions, swipe and correction behaviour.
- The in-app dictionary download/import (Settings → Dictionaries) still
  accepts full lists up to 150,000 words and keeps the imported dictionary
  on the device, so no feature is lost.
- README: documented the bundled dictionary size and full-download path.

## MysticLight 1.7.9-74 (versionCode 84)

### Clipboard search
- Search opens above the keyboard with the same spring arrival as before.
- A small tappable down-chevron now sits under the search icon while searching.
- Collapsing search (search icon/chevron tap) uses the same spring curve and
  speed reversed and returns straight to the keyboard typing view instead of
  the clipboard list.
- Enter stays in search; Backspace only edits the query and does nothing on
  an empty query. Only the search icon/chevron collapses search.

### Clipboard paste banner
- A clipboard copied while typing in the foreground app shows the paste
  banner in the suggestion strip for at most 1 second, then the strip returns
  to app suggestions.
- When switching to / opening another app, the banner follows the normal
  clipboard behaviour (default duration within the 60 s clipboard window).

### App shortcuts strip
- Tapping a launcher icon in the strip opens the app drawer only when the
  current default launcher handles the standard ALL_APPS action; otherwise it
  keeps opening the home screen (never another launcher's drawer).

### Earlier in this cycle (already on main)
- One-hand resize/reset rail is hidden while the clipboard panel is up.
- Search panel sits physically above the keyboard, never overlapping it.
- Search transitions no longer animate layout or rebuild the panel gradient.

## MysticLight 1.7.9-53 (versionCode 63)

First release with the app-shortcut suggestion strip.

### Suggestion strip apps
- New optional strip view (Settings → Typing → "Apps in the suggestion
  strip"): while you are not typing, six app icons appear between the
  menu button and the pinned microphone/clipboard, which never move.
- Slots 1–3 are your own pinned apps (chosen in "Choose apps"); slots
  4–6 are the third, second and most recently used apps. Apps opened
  from the drawer counts as used immediately.
- The app you are currently typing in never occupies a recent slot.
- Drag an icon along the strip to reposition it; positions are kept.
- Typing hides the apps with a short glide while word suggestions
  glide/fade in underneath, in the same motion language as the rest
  of the board. The undo chip dismisses after 2 seconds and the strip
  then returns to the idle app view.

### Settings polish
- Search button redrawn as a glass disc with a compact, short-handled
  magnifier (no more overlapping circles).
- More tab: MysticLight now lives in its own section block with the
  pure Mystify lotus artwork (no squircle behind it).
- Credits block for upstream LightBoard by anlocky, with Boosty and
  GitHub links and copyable USDT (TRC-20) / TON donation addresses —
  please support the original author if you like the keyboard.
- Look tab: neon keys, key borders and symbol colours consolidated
  into a single collapsible block.

### Fixes
- Strip app taps now open the app (zone ordering bug).
- Auto-opened tools menu no longer covers the idle app strip.
- Recent apps reappear correctly after opening them and returning.
- Icons never overlap: minimum separation is enforced and icon size
  tracks the slot step on narrow (one-hand) boards.
- All strip transitions run on the board tick clock (no separate
  animator), keeping motion smooth on low-end devices with no
  per-frame allocations in the new code paths.

Full-stride battery/RAM behaviour is unchanged: no polling, no held
wakelocks, icon bitmaps cached (max 8).
