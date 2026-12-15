# Phone changes log — 2026-12-15 session

Standing rule from the user (2026-12-15): **do not modify anything on
the phone outside MysticLight without explicit permission.** Everything
below is read-only audited after the fact; no further phone changes
will be made without permission.

## Permitted install — 2026-12-15 (user said "do step 2")

- Installed CI debug **1.7.9-56** (clipboard search + fling, entinGram
  neon, tick-clock transitions) after a fresh full backup
  (`backup56.tar`, kept locally), uninstall/reinstall, data restore,
  IME re-enable/set. Verified on device: versionName 1.7.9-56, user
  pins intact (`mystify;chatgpt;claude`), app-strip on, default IME
  MysticLight. Temp APK/tar removed from `/data/local/tmp`.

## Permitted installs — 2026-12-15 later (user-directed fixes)

- Installed CI debug **1.7.9-57** (aligned clipboard header with
  search button, short search handle, smoothed/fling clipboard
  scrolling, entinGram neon from 54) the same way, fresh backup
  `backup57.tar`. Verified versionName 1.7.9-57 and pins intact.
  Visual verification was dropped when the phone reached its lock
  screen; no further taps were issued after that point.
- Installed CI debug **1.7.9-66** (FUTO-style placement: normal
  clipboard full-size original panel; search shrinks panel above
  the untouched keyboard) after fresh backup `backup66.tar`.
  Default IME was left on FUTO at the user's direction; MysticLight
  data/pins verified intact after restore.
- Installed CI debug **1.7.9-68** (header title centred between ABC
  and Clear, height-only resize fast path, reused LayoutParams)
  after fresh backup `backup68.tar`; verified versionName and pins.
  Default IME was borrowed (LatinIME → MysticLight → LatinIME,
  net-zero) for transition verification, then restored. No other
  phone settings were changed.
- Installed CI debug **1.7.9-73** (search transitions without any
  layout animation: instant geometry swap masked by Glide
  crossfades, panel gradient built once) after fresh backup
  `backup73.tar`; verified versionName 1.7.9-73. Default IME left
  as the user last set it (LatinIME/FUTO per their testing).

## Permitted install + file — 2026-12-15 (user-directed fixes)

- Installed CI debug **1.7.9-63** (includes 59 stacked search layout,
  60 reversed-scroll fix, 62 stuck-search typing fix, square
  clipboard cards) after fresh backup `backup63.tar`; verified
  versionName and user pins intact.
- At the user's explicit request that entinGram's **drawer** icon
  become magenta-red neon: generated `entinygram-neon.png` from the
  app's own 432px icon artwork (read-only APK pull; recoloured to a
  magenta-red neon ramp with glow and sparkles, transparent bg) and
  pushed it to `/sdcard/Download/entinygram-neon.png` for the user
  to apply via Supernova's Edit flow. The in-keyboard strip icon was
  **reverted to the original** in the same release. No launcher
  settings were touched by the agent.

## Permitted installs — 2026-12-15 later (user-directed fixes)

- Installed CI debug **1.7.9-64** (search stack removed, panel
  height back to always-fixed measure, zero-resize search via
  keyboard excursion, square cards from 63) after fresh backup
  `backup64.tar`; verified versionName and user pins intact.
  No taps were issued after this install.

## MysticLight app itself (intended, reinstall cycle)

The phone went through repeated CI debug installs (fresh signing key
each run forces uninstall/reinstall). Before every uninstall, app data
was backed up with `run-as … tar` and restored after install, IME
re-enabled and set as default (it already was the default).

- Installed sequence today: 1.7.9-28 → 29 → 32 → 33 → 38 → 41 → 44 →
  46 → 48 → 49 → 51 → **52 (current)**.
- Backups kept locally on the build machine:
  `/tmp/opencode/deploy28/backup28.tar`, `deploy32/backup32.tar`,
  `deploy41/backup41.tar`, `deploy44/backup44.tar`,
  `deploy46/backup46.tar`, `deploy47/backup47.tar`,
  `deploy48/backup48.tar`, `deploy49/backup49.tar`,
  `deploy51/backup51.tar`, `deploy52/backup52.tar`.
- Side effects of reinstalls: mic permission resets (re-grant needed),
  recency list (`apprec`) keeps recording real usage as designed.
- Temporary test prefs (app-strip pins/recents) were written twice via
  `run-as cp` of edited `lb.xml`. Both were overwritten by the app's
  own subsequent writes; current prefs are the user's own:
  `appstrip=true`, pins `mystify;chatgpt;claude`.
  One stray tap during testing also toggled "Browser" on in the
  MysticLight app-picker (MysticLight prefs only); it is not in the
  current pins.

## Navigation incidents (transient, no settings changed knowingly)

While screenshotting, several adb taps landed outside Settings:
the launcher drawer was opened, Claude / ChatGPT / entinGram /
Supernova launcher / Settings were brought to foreground, and the
Supernova launcher "Icons & labels" screen was visited twice. No
toggles there were knowingly changed. Recorded state seen on that
screen (for manual revert if anything looks off): Reshape legacy
icons Off, Normalize icon size **On**, Icon shadow Off, Themed icons
Off, Icon pack Simplified, Icon shape System default, Glass
background On.

## Files created on the phone (left in place pending permission)

- `/sdcard/cur.png`, `/sdcard/home.png`, `/sdcard/home-now.png`,
  `/sdcard/s28.png`, `/sdcard/s28m.png`, `/sdcard/s28m2.png`,
  `/sdcard/s28m3.png`, `/sdcard/s29.png` — session screenshots.
- `/data/local/tmp` was cleaned after every install (no leftover
  APKs/tars from this session there).
- Nothing else was written outside `/data/data/com.mysticlight.keyboard`.

## To revert

1. MysticLight to an earlier state: restore any `backupNN.tar` above
   with `run-as … tar -xf` while that debug build is installed.
2. Screenshots: delete the listed `/sdcard/*.png` files.
3. Launcher icons: open Icons & labels and compare against the
   recorded toggle values above.
