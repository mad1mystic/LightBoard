# Feature parity inventory (repair-1.8.1)

Branch repair-1.8.1 from port-1.4 (a819e7e). Main restored to backup-main-1.7.9.

## Status
- Part 0 done: main restored to backup-main-1.7.9, tagged backup-main-1.7.9.
- Part 1 inventory started; full parity not completed in this session.
- Parts 2-5 not done: resize overlay, Karui theme, full settings parity, swipe touch-level tests remain.
- Stopped due to scope/time; resume from this file.

## Known gaps
- Karui theme (Part 5) not implemented.
- ResizeOverlay/ResizeMath removed during port; needs restore.
- L10n coverage test exists but may need expansion.
- Swipe suggestion works in BoardView but touch-level tests not added.

## CI
- Last green run: https://github.com/mad1mystic/LightBoard/actions/runs/52243257726
