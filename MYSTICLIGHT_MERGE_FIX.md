# Fix the unfinished upstream merge (branch `stable`)

State at fe3feba: upstream bac99f5 is merged, but the code still has conflict markers
and will not compile. Read AGENTS.md first.

## Rules
- Work only on `stable`. Do not touch or merge into `main`.
- Do only this file. No new features, no sound/swipe/one-hand changes.
- Do not build locally. After pushing: `gh workflow run ci.yml --ref stable`
  (CI does not run on this branch by itself), then `gh run watch`.
- Never report success without a green CI run.

## 1. Conflict markers
`git grep -nE '^(<<<<<<<|=======|>>>>>>>)'` lists them: 11 Java files (BoardView,
ClipView, KeyboardView, L10n, Layouts, Legal, MaterialView, MenuBar, SliderView, Ui,
VoiceActivity) and README.md.
- Resolve block by block, combining both sides. Never take one side for a whole file.
- Example, BoardView near line 123: keep the fork's currency hint AND upstream's
  `any[rr] = true;`.
- Where both change the same behaviour, keep the fork's, and list it in your report.
- Afterwards, the command above must print nothing.

## 2. Internet permission
- Remove `android.permission.INTERNET` from AndroidManifest.xml. ClipSync is not
  connected to the app, so nothing needs it.
- Keep `sync/Peer.java`, `sync/Wire.java` and their tests, unwired.
- Make README, PRIVACY.txt and SECURITY.md match: no INTERNET permission.
- Check the merged manifest in CI shows no INTERNET permission.

## 3. Auto-backup
- `AutoBackup.maybeRun` is never called. Restore upstream's call in MysticLightIme
  (upstream: `if (!bootLocked) AutoBackup.maybeRun(this, cfgBase, state);`), adapting
  names to the fork.
- Rename `lightboard-auto.lbk` to `mysticlight-auto.lbk`.
- Old manual backups from the fork must still import. Add or run a test for this.

## 4. Leftovers
- `app/src/main/java/com/lightboard/keyboard/SideBar.java` duplicates
  `com/mysticlight/keyboard/SideBar.java`. Port any missing upstream behaviour, then
  delete the old one. Move `L10nTest.java` to the fork package.

## 5. Dropped code
Auto-backup was dropped silently, so check for more: compare with upstream bac99f5 for
classes or methods that are defined but never called, and settings that nothing reads.
Restore them.

## Report
CI result, debug APK location, release APK size in bytes (limit 500,000: report if over,
do not remove features), behaviour choices made, anything restored or left undone.
