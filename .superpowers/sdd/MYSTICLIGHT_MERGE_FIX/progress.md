# SDD ledger — plan: MYSTICLIGHT_MERGE_FIX.md

## Rulings (decisions made, with cost-if-wrong)
- (pending)

## Task log
- Task 0 (setup): in progress

- Task 0 (setup): DONE — on branch `stable` (== fe3feba), ledger created. Reviewed ci.yml (debug APK + unit tests + lint; must be dispatched manually for stable) and release.yml (workflow_dispatch with `tag` input; 500,000-byte gate; publishes GitHub Release). GH_REPO must be mad1mystic/LightBoard.

- Task 1 (conflict markers): in progress — 12 files (11 Java + README.md), 114 marker lines. BoardView 9, ClipView 3, KeyboardView 5, L10n 1, Layouts 2, Legal 1, MaterialView 3, MenuBar 2, SliderView 5, Ui 3, VoiceActivity 1, README 4.

- Task 1 progress: BoardView DONE (9 blocks: kept fork currency hint + upstream any[rr]; kept fork hint colour + added upstream drawMenu; added upstream liveBusy/lay.ru lines in runSwipe; combined upstream long-press conditions with fork lpMs timing; kept fork altItems long-press; kept fork menuArmed + added curX/curY; kept fork strip app-drag/stripIcon/mic menu; kept fork topYOf/centerYOf + Haptic.tap buzz; kept fork menuSel=0/menuArmed openMenu init). ClipView DONE (3 blocks: added upstream bd field + setBackdrop, kept fork shaderH/fixedH cache with upstream bd fade in gradient, kept fork clipboard header incl. search + collapse cue). Removed 1 stray brace after BoardView drawMenu; BoardView braces now balanced.
