# MysticLight

**Screenshots:** https://drive.google.com/drive/folders/19qA0W0ss2sixZEYYyWG34ktCT-dyHhoT?usp=sharing

A lightweight, private keyboard for Android. Two designs (Material and an iOS-style Cupertino), swipe typing, smart suggestions from dictionaries you build yourself, an encrypted clipboard history and a small, fast, battery-friendly core.

- **No internet permission.** No analytics, no ads, no tracking.
- **Encrypted local data.** Clipboard history and learned words are sealed with a key held in the Android Keystore.
- **Light on resources.** One custom-drawn view instead of a view tree, compact dictionaries, background work only on demand.
- **Open source**, Apache License 2.0.

## Features

**Typing**
- Swipe typing with an optional trail, key popups and hints for digits and symbols; the decoder follows your finger speed and also weighs the word pairs you actually use
- Suggestions, next-word prediction and autocorrection from dictionaries built on your device; autocorrection also steers towards the words you have taught it
- 86 keyboard layouts: 26 with hand-made layouts (Latin, Cyrillic, Greek, Hebrew, Arabic, Persian) and 60 built from the language alphabet (more Latin and Cyrillic languages, Armenian, Georgian, Thai, Hindi, Bengali, Tamil, Telugu, Malayalam, Sinhala, Urdu); multilingual input follows the system language list
- Hinglish layout (Latin QWERTY with the ₹ symbol) alongside English, plus the existing hand-made and alphabet-derived layouts
- Phone, number, PIN and date pads; a dedicated tablet layout with arrow keys
- Auto-capitalisation, automatic period, space after `.` and `,`, smart dash
- Calculator: type `2+2*3=` and get the result in place
- Cursor control by swiping the space bar, or (off by default, replaces the cursor swipe) language switching by swiping it horizontally or vertically, with an adjustable swipe distance; erase-all gesture, Undo button for deleted or pasted text
- Incognito mode: nothing is learned or stored
- Voice input and an emoji panel with recent emoji

**Design**
- Material and Cupertino designs, light, dark and automatic themes, Material colour schemes
- Optional background blur (Cupertino, Android 12+), key height, keyboard width, rounding, font size, bold font option
- Keyboard width from 50% to 100% (centred, affects keys and panels) directly below the height slider
- Reset buttons appear next to the height and width sliders as soon as their value changes
- Circular search button in Settings to find any option and jump to its tab
- Material panel and key colour sliders
- Neon colour presets per key: Shift, Tab, Enter, Spacebar, 123, comma and period
- Period key can sit to the right of the comma or stay left of Enter (Look tab)
- One-hand rail with drag handles for keyboard height and width
- Bottom bar with globe and microphone, language key, swappable icons
- One-handed mode and split keyboard
- Per-app overrides for the most important options

**Clipboard and shortcuts**
- Clipboard history with a retention period, pinned entries and one-tap clearing
- Strings that look like passwords, one-time codes, tokens or recovery phrases are filtered out and not recorded (a heuristic filter, not a guarantee)
- SMS codes offered in the suggestion bar (only the code is read, nothing is stored)
- Recent screenshot in the suggestion bar for image-capable fields
- Autofill suggestions on supported Android versions

**Backup**
- Export and import of settings, learned words and clipboard history
- Anything personal (learned words, clipboard) is always encrypted with your password: AES-256-GCM, PBKDF2-HMAC-SHA256 with 600,000 iterations
- Password fields are hidden by default and have a show/hide button

**Languages of the interface:** English, Українська, Deutsch, Español, Português, Français, Italiano, Türkçe, Polski, Bahasa Indonesia, Tiếng Việt. Keyboard layouts also include Hinglish (English + ₹).

## Privacy and security

- The app declares no `INTERNET` permission and has `allowBackup` disabled.
- Learned words, word pairs and the clipboard history live in files encrypted with AES-256-GCM; the key never leaves the Android Keystore.
- Nothing is learned and the clipboard history is not recorded in password, e-mail, address and name fields, in fields that forbid personalised learning, or in incognito mode.
- Permissions are requested only when the matching feature is turned on: microphone (voice input), SMS (codes), photos (recent screenshots). The one exception is `VIBRATE`, a normal install-time permission with no prompt, used for adjustable key vibration.
- Voice input uses the speech service of your device. If a network recognizer is selected there, its provider receives the audio under its own policy; MysticLight itself cannot reach the internet.
- Details: [`PRIVACY.txt`](PRIVACY.txt), [`SECURITY.md`](SECURITY.md).

## Dictionaries

Dictionaries are built on your device from frequency lists (one `word count` per line), in *Settings → Dictionaries*:

1. **Download a dictionary** opens a source list in your browser (MysticLight itself has no network access).
2. **Import a dictionary** builds the compact dictionary from the file you saved.

The language is taken from the file name (for example `en_50k.txt`, or `hinglish_words.txt` for Hinglish) or detected from the words. Lists with counts are sorted by frequency, files up to 96 MB are accepted. After the import the source file can be deleted, the app keeps its own compact copy; every imported dictionary has a *Delete* button with a confirmation. Source licenses are listed in [`NOTICE`](NOTICE).

## What's New in 1.4.0

- Currency long-press set trimmed to `$ ₹ ¢ £ € ₿` in that order (removed `¥ ₴ ₸ ₺ ₩ ₪`).
- Period key setting: keep it left of Enter or place it next to the comma, left of the spacebar.
- Neon colour presets for Shift, Tab, Enter, Spacebar, 123, comma and period.
- One-hand rail now has freeform drag handles for keyboard height and width, with a live percentage badge.
- New Fossify-style neon keyboard launcher icon with a matching monochrome layer.

## What's New in 1.3.0

- Keyboard width setting (50–100%), centred and global for both designs, right below the height setting.
- Reset buttons for the height and width sliders, shown only after a value changes.
- Circular search button in Settings: type a few letters, tap a result, and land on the matching tab and option.
- Hinglish layout and input subtype, with the Indian rupee (₹) on the symbols page; dictionaries can be imported as `hinglish_*.txt` or `hi_*.txt`.
- Neon launcher icon (cyan/magenta on near-black) with a themed monochrome layer on Android 13+.
- Removed Russian layout, subtype, dictionary, legal files and documentation to reduce the APK size.
- Fixed the slider touch bug that could change a value on a simple tap or while scrolling.
- Dependency and backup hardening: `androidx.autofill` 1.3.0 and explicit data-extraction rules.
- GitHub Actions CI (tests, lint, debug APK) and a signed release workflow.

## Build

All official builds run on GitHub Actions; nothing has to be compiled on your phone.

1. Run **Generate signing keystore** once from the Actions tab and follow its summary to add the four signing secrets.
2. Run **CI** to execute unit tests, lint and produce a debug APK artifact.
3. Run **Release APK** (or push a `v*` tag) to build the signed universal APK and publish it in GitHub Releases.

For a local build you can still use `gradle assembleRelease`. Create `keystore.properties` to sign a release (the file is git-ignored). Without it the build is signed with the debug key and prints a warning; `-Plb.strictSigning=true` turns the warning into an error. Unit tests: `gradle testDebugUnitTest`.

Requirements: Android 6.0 (API 23) or newer. Built with Android Gradle Plugin 8.13, Gradle 8.13 and JDK 17; compiles and targets Android 16 (API 36).

## Support the project

MysticLight is free. If it is useful to you, you can support its development:

| Boosty | USDT (TRC-20) | TON / USDT (TON network) |
|:--:|:--:|:--:|
| [boosty.to/anlocky/donate](https://boosty.to/anlocky/donate) | <img src="docs/qr-usdt-trc20.png" width="150" alt="USDT TRC-20 QR code"> | <img src="docs/qr-ton.png" width="150" alt="TON QR code"> |
| | `TVTsixvbheZMNhD46SJELECFEw1ba5xknh` | `UQBKbiajQEHpBDEnwa9KRLcUs8mcl9fQpMA4xukmCCLqSXgn` |

Send only USDT on the Tron network to the first address and only TON or USDT on the TON network to the second one, otherwise the funds can be lost.

## License and documents

Licensed under the Apache License 2.0.

- [`LICENSE`](LICENSE), [`NOTICE`](NOTICE): license and notices
- [`PRIVACY.txt`](PRIVACY.txt): privacy policy
- [`CONTRIBUTING.md`](CONTRIBUTING.md), [`SECURITY.md`](SECURITY.md): contributing and reporting vulnerabilities

Names and trademarks of other companies belong to their owners. The project is independent and is not affiliated with them.
