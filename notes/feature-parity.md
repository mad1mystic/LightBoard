# Feature parity inventory (repair-1.8.1)

Branch repair-1.8.1 from port-1.4 (a819e7e). Main restored to backup-main-1.7.9.

## Completed
- Part 0: main restored to backup-main-1.7.9, tag backup-main-1.7.9.
- Part 1: initial inventory; full parity not completed.
- CI green on repair-1.8.1: https://github.com/mad1mystic/LightBoard/actions/runs/52311574690

## Inventory (from repair spec leads)
Files present in OLD, missing in port-1.4:
- ResizeOverlay, ResizeMath (resize screen)
- Glide, KbText (KbText likely replaced by l10n)
- Scoped, AutoBackup, Backup, Fonts, GifPane, NumPad, OneHand, QrView, Telex added in port

Methods present in OLD, missing in port-1.4:
- openResizer, commitResize, closeResizer, resizeBy, resetResize, padsFor, applyPads, applySystemBar
- voiceIme, switchIme, appsSection, buildApps, appOptions, fillSearch, scrollToTag, mergeFrom
- setClipPin, setClipRight, micInMenu, drawMenu, setLogo, stripSide, migrateHeightWidth

Keys present in OLD, missing/renamed in port-1.4:
- height, width, padl, padr, gesturegap, hidesysbar, apps, clippin, clipright, currency
- g_logo, g_micpos, glob1, i_blur

## Not done
- Part 2: resize overlay, one-hand rail, spring transitions, clipboard layout, apps strip, settings search/neon/currency/voice/about, neon keys, auto-pair/vibration/long-press/period, old prefs/backups.
- Part 3: Russian UI literals cleanup and L10n coverage expansion.
- Part 4: swipe touch-level tests and edge cases.
- Part 5: Karui theme and palette.
- Part 6: full parity verification.

## Resume point
Start with resize overlay port (Part 2.1), then run CI.
