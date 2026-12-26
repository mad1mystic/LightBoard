# Merge upstream 1.4.0 into MysticLight (upstream-1.4)

Facts: merge base `16c8c15` (v1.2.0); upstream `bac99f5` (v1.4.0); fork `02fbb7b` (1.7.9-75).
Branch: `upstream-1.4`. Phase 1 only.

## Fork features to keep

Brand / packaging:
- [ ] Package `com.mysticlight.keyboard`, app name MysticLight, launcher icon (Fossify-style neon + monochrome layer), credits (MysticLight section, Lotus artwork, donation addresses, upstream credit).
- [ ] Version numbering bumped past 1.7.9-75 (versionCode 86).
- [ ] Fork README / privacy / license wording (MysticLight, VIBRATE note, English-only documents, removed Russian docs).
- [ ] Removed Russian layout, subtype, dictionary (`lex_ru.lex`) and Russian docs (APK size).
- [ ] Fork CI workflows (`ci.yml` debug artifact, `release.yml`) and `tools/make-keystore.sh`.
- [ ] `docs/` QR images removed; donation info kept in Settings credits.

Keyboard / typing:
- [ ] Hinglish layout, subtype, import names (`hinglish_*`, `hi_*`), Indian rupee ₹.
- [ ] Bundled `lex_en.lex` 52,446 words (frequency >= 36), not upstream 150,000.
- [ ] Period key setting (left of Enter or next to comma).
- [ ] Auto-pair, auto-space after period for any word, quote pairing, smart dash.
- [ ] Currency long-press set trimmed to `$ ₹ ¢ £ € ₿`.
- [ ] Smiley on symbol pages, symbol rail fixes, flush bottom edge.
- [ ] Vibration / haptic settings, long-press settings, key sound volume handling.
- [ ] Key popup / long-press improvements from 1.7.9-12.
- [ ] One-hand rail buttons (resize / reset width) with BUG-1 frozen placement/spacing/radius; rail hidden while clipboard is up.
- [ ] One-hand reset/exit glide, resize drag spring (`Glide`), resize overlay labels (`KbText` Reset/Apply), BUG-1/BUG-2 frozen.
- [ ] Keyboard width 50-100% setting + height/width reset buttons; settings search button.
- [ ] Hinglish / app translations in `L10n` (fork's string additions).

Look / settings:
- [ ] Neon keys, key borders, symbol colours consolidated into one collapsible block; per-key neon presets for Shift, Tab, Enter, Spacebar, 123, comma, period.
- [ ] `karui` UI style / custom settings layout.
- [ ] Pure lotus icon in MysticLight section; credits block; donation addresses on one line.
- [ ] Search button glass disc; cached glass gradient; square clipboard cards/search field.
- [ ] App strip settings translations.

Suggestion strip / apps:
- [ ] Apps in suggestion strip (6 slots; pinned 3 + recents 3), drag reorder, literal recents, current app never in recent slots 4-6, drawer opens recorded.
- [ ] App transitions on board tick clock; reveal closes auto-opened tools menu; undo chip dismisses after 2 s; idle apps return.
- [ ] Original app icons at 33 dp, adaptive foreground only, darken near-white glyphs, no theme tint, minimum separation, size follows slot step, dead space before slot 1 removed.
- [ ] entinGram strip icon neon treatment.
- [ ] Pinned mic/clipboard fixed at strip edges (BUG-2 frozen: PIN_R 19, PIN_GAP 6, PIN_STEP 44).
- [ ] Launcher icon opens app drawer only when default launcher handles ALL_APPS; else home.
- [ ] Foreground clipboard paste banner 1 s, then idle strip returns.

Clipboard:
- [ ] Clipboard search panel above keyboard (keyboard never moves), real search field, highlighted matches, fluid scroll/fling momentum, stable order.
- [ ] Clipboard panel styling: square cards, header title centred between ABC/Clear, Clear, search field.
- [ ] Search collapse returns straight to typing view in one layout pass (spring reversed); Enter stays search; Backspace edits query only.
- [ ] Search panel physically above keyboard, no overlap; transitions avoid layout animation / shader rebuilds.
- [ ] Clipboard history cache for wraps/lowercase search.
- [ ] Resize rail never appears while clipboard is up.
- [ ] Privacy filters unchanged; clipboard text/key/nonce never logged (ClipSync later).

Tooling:
- [ ] `KbText` fork additions (Reset/Apply, English default before language applied) used by resize overlay/clipboard/voice.
- [ ] `PrefsDelta`, `RemotePrefs`, `Scoped` etc. fork fixes.
- [ ] Fork unit tests updated (`ResizeMathTest`, `GlideTest`, `AutoPairTest`, `BottomRowTest`, `SwipeDecoderTest`, etc.).

## Upstream 1.4.0 features to take (incl. 1.3.0 since merge base 1.2.0)

Typing / suggestions:
- [ ] Number pad: hold *?123* slides number pad next to keyboard (`NumPad`).
- [ ] Swipe typing: candidate words shown while swiping; deleted-after-swipe word not offered by next swipe; all remembered words (incl. corrections) understood by swipe.
- [ ] Autocorrection improvements: more accurate, never split dictionary words; `i → I`, `im → I'm`; glued words split; accidental digits fixed; tap into word suggestions replace whole word.
- [ ] Hidden words / block word list: long-press suggestion to hide; dictionary Words list; never suggested/substituted (swipe/next-word included) — Phase 3 baseline.
- [ ] Suggestions use two previous words; remember more pairs.
- [ ] Swipe understands accented letters not on keys and hyphenated words; no dictionary duplicates.
- [ ] Turkish/German QWERTY/QWERTZ + special letters under keys; diacritic preselect option; popup menu fixes.
- [ ] Vietnamese Telex (`Telex`) and AZERTY/QWERTZ/QWERTY choice for Latin layouts (shown only for matching enabled language).
- [ ] Emoji: ~1500 incl. 270 flags, search replaces suggestion bar, flags by country in device language, long-press remove recents, smooth animations; missing popular emoji restored; wider emoji search field, button glides to middle; fixes composite emoji delete, duplicate search results.
- [ ] GIF tab in emoji panel: own GIF folder (Data), short silent videos, Emoji/GIF switch and default choice (Input) (`GifPane`).
- [ ] Toolbar ordering: every button on/off + reorder (Menu button order), icons scale up to 6+ buttons / narrow keyboard; new buttons Copy, Select, Floating keyboard, Undo, Redo.
- [ ] Undo / Redo buttons for deleted/pasted text.
- [ ] Floating keyboard: drag handle, corner resize, hold to reset; doesn't push app up.
- [ ] One-hand mode adjustable width 55-85% (fork has own rail; keep fork interaction, take upstream option/percent range if compatible).
- [ ] Comma key option (tap comma, hold emoji).
- [ ] Voice input: words shown while speaking; faster graceful stop; speech engine choice incl. third-party; new recognizer stop behaviour (`VoiceActivity` changes).
- [ ] Calculator improvements/fuzz tests.
- [ ] Sounds: 12 styles (`KeySounds`), shorter click starting faster; number pad/emoji/clipboard do not vibrate when vibration off; suggestion after full stop inserted with space.
- [ ] Incognito / learning fixes: unchecked words not learned; consonant clusters learned; backup keeps apostrophes/hyphens in hidden words.
- [ ] Dictionary importer: any word list (Hunspell/CSV-like), up to 96 MB, compact format, apostrophe words (`LexBuilder`, `Lexicon`).
- [ ] Direct Boot (minSdk 24, `directBootAware`, `Scoped` storage), fewer wake-ups (SMS receiver registered only while feature on; no suggestion recompute hidden; cheap field restart; theme applied only when changed).
- [ ] SMS receiver efficiency, screenshot chip stale fix, fast typing/swipe letter order fix, delete-by-swipe crash fix, space before closing quotes/brackets fix.

Look / settings:
- [ ] Material/Cupertino, themes, colours, blur, key height/rounding/font size/bold.
- [ ] Panel opacity, key opacity, key pad width/height 60-120%, equal letter size when digits shown, panel/key rounding sync.
- [ ] Background image with blur (stored 720 px), rounded like panel, under nav area Android 15+.
- [ ] Export/import themes (Look tab + background only).
- [ ] Per-app settings page, red Reset for one/all apps.
- [ ] Look tab reorganised into collapsible sections; dark-mode popup theme fix.
- [ ] Fonts: any system font separately for settings and keyboard (`Fonts`), font tests.
- [ ] Sliders mark default value with a dot (`SliderView`).
- [ ] Collapsible Reset settings list in More; highlighted reset-everything button.
- [ ] Settings search across all settings.
- [ ] Auto-backup to user-chosen folder, encrypted with password (`AutoBackup`, `Backup`).
- [ ] Password fields hidden by default with show/hide icons.
- [ ] Launcher icon hiding offered only on Android versions where it works (not 15+); smaller PNG icon.
- [ ] Translations packed into `l10n.tsv` + `L10n` loader (keep fork strings/translations).
- [ ] Theme switch cross-fade; `Ui` global/look keys split, `Scoped`, `PrefsDelta` etc.
- [ ] `androidx.autofill` dependency removed (use framework); stale/unused code removed.

Fixes / misc:
- [ ] Restoring menu button order from backup.
- [ ] Emoji / number pad / clipboard no vibration when off.
- [ ] `BackupCryptTamperTest`, security/config/source-rule tests.

## Conflicts where both sides implement the same thing (decisions)

- One-hand resizing: keep fork's rail buttons + resize overlay/spring (BUG-1/BUG-2 frozen); take upstream width option/test data where useful. Upstream `SideBar` drag-to-resize is superseded by fork overlay. Note here.
- Clipboard: keep fork's clipboard search panel / FUTO placement / 1 s foreground banner; take upstream clip fixes (store/retention) and privacy.
- Search: keep fork's clipboard search behaviour and settings search (both fork and upstream have settings search; fork's exists too) — merge upstream settings search improvements (search across all settings) into fork UI.
- Sounds: keep fork's vibration/sound volume options; take upstream 12 styles, shorter click, no-vibrate-when-off.
- Emoji: keep fork styling where present; take upstream emoji data, GIF pane, search width/glide, composite fixes.
- Legal: consolidate English-only MysticLight documents into upstream's `legal.txt` structure (4 sections) to keep fork branding/size; update `Legal`/`LegalTest`.
- README: keep fork's MysticLight sections and add upstream 1.4.0 feature notes (full doc pass in Phase 4).
- `SideBar.java` old package copy: delete; fork's one-hand rail remains.
- `KbText`: keep fork class for fork-specific strings (Reset/Apply etc.).
- Merge markers remained in `app/build.gradle` and `app/src/main/res/xml/method.xml`; resolved before release (fork app id/version, minSdk 24, no autofill; fork hi-Latn/uk/be plus upstream ru).



## ClipSync Integration (post-Phase 1)

### Stage 0: Recon (completed)
- [x] Baseline APK size reported (~450 KB baseline, ~50 KB headroom under 500 KB limit)
- [x] minSdk=24, targetSdk=36 in app/build.gradle (manifest does not override)
- [x] R8/minify settings noted from CI workflow
- [x] Clipboard detection points and existing encryption helpers identified
- [x] Settings screen structure for "Sync" section documented
- [x] INTERNET permission added to AndroidManifest.xml

### Stage 1-2: Sync package (completed)
- [x] `sync.Peer` and `sync.Wire` classes merged from clipsync branch (inner `Session`, `FrameCipher`, `Message`; no separate Identity/Channel classes)
- [x] NSD (`NsdManager`) service discovery with `_mysticclip._tcp` service type
- [x] LAN-only guard: private IP rejection (10/8, 172.16/12, 192.168/16, 169.254/10, fc00::/7)
- [x] NSD instance naming: `mc-` + short tag from device keys
- [x] serialize resolveService calls to avoid FAILURE_ALREADY_ACTIVE
- [x] Discovery stopped after connect or 15 s timeout

### Stage 3: Crypto (pending)
- [ ] Pending: implement `Identity` and `Channel` per `CLIPSYNC_CRYPTO.md` - X25519 key exchange, ChaCha20-Poly1305 encryption
- [ ] Current `Wire.FrameCipher` uses AES; the ECDH handshake/session core is present, but key-copy/add-device UI and stub removal are not
- [ ] Security details only in Stage 3; stub must not be in release APK

### Stage 4: Device pairing (pending)
- [ ] Public key exchange flow
- [ ] User confirms via fingerprint comparison on both phones
- [ ] Exactly one peer at a time; adding replaces old; removing clears key

### Release (pending)
- [x] Bump versionCode to 87 (from 85), versionName 1.7.9-77
- [x] Resolve merge markers in `app/build.gradle` and `app/src/main/res/xml/method.xml`; set minSdk 24, drop `androidx.autofill`
- [x] Add 500,000-byte APK size gate to `release.yml`
- [ ] Create stable branch and signed GitHub release
- [ ] Final APK size verification under 500,000 bytes
- [ ] Report all tests, size, permissions, feature decisions, and risks
