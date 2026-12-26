import sys

path = sys.argv[2] if len(sys.argv) > 2 else "app/src/main/resources/l10n.tsv"
mode = sys.argv[1] if len(sys.argv) > 1 else ""
if mode not in ("table", "pack"):
    sys.exit("usage: l10n.py table|pack [file]")
rows = [line.split("\t") for line in open(path, encoding="utf-8").read().rstrip("\n").split("\n")]
if len({len(r) for r in rows}) != 1:
    sys.exit("rows have different lengths")
if (mode == "table") == (len(rows) == 12):
    rows = list(zip(*rows))
open(path, "w", encoding="utf-8", newline="").write("\n".join("\t".join(r) for r in rows))
