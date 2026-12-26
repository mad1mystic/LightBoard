# MysticLight spec v2: merge upstream 1.4.0, volume fix, swipe add/blacklist

Replaces MYSTICLIGHT_SPEC.md (not yet run). Read AGENTS.md first.

## Rules
- Work on branch `upstream-1.4`. Never push to main until the user says so.
- Do not build locally. CI runs only on main, PRs and manual dispatch, so run
  `gh workflow run ci.yml --ref upstream-1.4` (or open a draft PR). The user needs a
  debug APK artifact after each phase; add the upload step if CI has none.
- Never add INTERNET or other new permissions beyond what upstream 1.4.0 declares.
- Keep frozen items in AGENTS.md (BUG-1, BUG-2).
- Phases in order. Commit each. Stop after each phase for the user to test.

## Phase 1: merge upstream

Facts: merge base 16c8c15; upstream bac99f5 (1.4.0); fork main 02fbb7b (1.7.9-75).
Trial merge: 48 conflicted paths, 39 Java. Worst: MysticLightIme.java (33 hunks),
SettingsActivity.java (19), BoardView.java (9). If upstream has moved, use latest and say so.

    git checkout main && git pull
    git checkout -b upstream-1.4
    git remote add upstream https://github.com/anlocky/LightBoard
    git fetch upstream && git merge upstream/main

Before resolving, write `notes/merge-1.4.md`: every fork feature (from CHANGELOG.md and
`git log 16c8c15..main`) and every upstream 1.4.0 feature. Tick each off when done.

Resolution method: for heavily changed files, start from upstream's version and re-apply
the fork's feature on top, one feature at a time. Do not take "ours" for a whole file,
which silently drops upstream features.

Must keep from the fork: package `com.mysticlight.keyboard`, name, icon, credits, version
numbering (bump it), Hinglish layout and its import names, neon keys/borders/symbols,
karui UI, resize and one-hand behaviour, apps in the suggestion strip, search panel,
foreground clip banner, auto-pair, vibration and long-press settings, period key,
`assets/lex/lex_en.lex` (52,446 words, not upstream's 150,000).

Must take from upstream: all 1.4.0 and 1.3.0 features, including number pad, swipe and
autocorrect improvements, blacklist, floating keyboard, toolbar ordering, undo/redo,
Vietnamese Telex, AZERTY/QWERTZ, auto-backup, fonts, settings search, Direct Boot
(minSdk 24), GIF and QR panes if present and working without INTERNET.

Where both implement the same thing differently (resize/one-hand, search, sounds,
emoji), keep the fork's behaviour, add upstream's extra options, and list each case in
notes/merge-1.4.md. New upstream settings must use the fork's karui style.

Move new upstream files and tests to the fork package. No conflict markers left.
All unit tests and lint pass. Target APK under 500 KB; if over, do not remove features:
report the size and the biggest items, and let the user decide.

## Phase 2: key sound independent of ring volume

Android has no private volume channel. Use the media channel and compensate.
In KeySounds.java (and the settings preview, every sound style):
- AudioAttributes usage `USAGE_MEDIA`.
- MAX_GAIN = 1.0. target = (soundvol2 / 100)^2.
- media = linear gain of STREAM_MUSIC: API 28+ from
  `getStreamVolumeDb(STREAM_MUSIC, index, TYPE_BUILTIN_SPEAKER)` relative to the max index;
  older: index / max. Refresh at most once a second.
- play gain = min(1, target / media). Media index 0: play nothing.
- Keep silent and vibrate mode muting clicks. Do not request audio focus, so music
  must not pause or duck.

### Audio wakelock (battery bug, do this in the same phase)
Measured: com.mysticlight.keyboard held the `AudioMix` wakelock 12h 4m in 21h.
Suspected cause (not proven): the SoundPool stays open. It is released only by
`trimMemory()` (8 s after `onWindowHidden`, or on a memory trim).
- On `onWindowHidden`, `onFinishInputView` and ACTION_SCREEN_OFF (receiver registered
  at runtime, unregistered in onDestroy): `autoPause()`, then `release()` the SoundPool
  at once, even if the input view still reports shown. Set `sounds = null`.
- Recreate it in `onStartInputView` only when key sound is on, so the first click works.
- A background load that finishes after the keyboard is hidden must release at once
  (check `warmSounds`). Turning key sound off releases it too.
- Settings preview: release after playing and in `onPause`.
- Look for any other path that leaves a player open, and report what you find.

## Phase 3: swipe on a suggestion

Upstream already blocks a word on long-press (`onSuggestLong`, pref `ban`, editable
list in Settings). Reuse it. Do not create a second blacklist.
- Word slots 0..2 only. Never app icons, menu, mic, clipboard chip, undo or autofill.
- Horizontal travel >= 40 dp and larger than vertical: right = add, left = blacklist.
  Decide before the same-slot release test, since the finger may leave the slot.
  Shorter movement stays a tap.
- Remove long-press blocking so words are not blocked by accident.
- Use `commit[i]` (no quotes), lower case. Do not insert the word.
- Left: the existing ban + `learner.forget`. When the 500 limit is reached, say so.
- Right: save with the existing personal words (`learnUser`), bypassing the auto-learn
  keyboard-row filter for this explicit action; remove it from `ban` if present.
  Works in any field type except password and incognito; if it cannot save, say why.
- Short confirmation and haptic.
- Verify with tests: a blocked word never appears from completion, next-word,
  autocorrect, split, system spelling or swipe (other words fill the empty slots);
  an added word is suggested by typing and by swipe.

## Phase 4: finish
Update CHANGELOG.md, README and the version line in AGENTS.md. Report: features kept,
differences chosen, APK size, anything not done.

## Phone checks
- Type with sound on, close the keyboard, turn the screen off for 10 minutes. Then
  `dumpsys power | grep AudioMix` (root or adb) shows nothing for MysticLight's uid,
  and over a day the battery report no longer shows a long AudioMix entry.
- Neon, resize, one-hand, app strip, Hinglish swipe and imported dictionaries still work.
- Clicks stay equally loud at low and high ring volume; silent mode mutes them.
- Swipe right adds, swipe left blocks, tap still types. Removing a word from the blocked
  list brings it back.
