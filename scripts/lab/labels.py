"""The user's own labels for flagged moments, and how far the judge agrees with them.

`sheet` copies flagged pages and their maps into lab/labels/pages and adds a
blank entry for each to lab/labels/labels.yaml, taking moments of every kind in
turn until there are `SHEET` of them. The user fills in `pattern`, `part` and,
optionally, `remedy` from lab/taxonomy.yaml (or `fine` and `none`). `trust` asks
the judge about every labelled page and writes lab/labels/trust.yaml: agreement
and Cohen's kappa for the pattern and the part, agreement on the remedy where
the user gave one, and whether the judge is trusted, which
needs at least `LEAST` labels, a pattern kappa of `KAPPA` and part agreement of
`AGREE`. The fix loop only acts on the judge's blame when it is trusted.
"""

from __future__ import annotations

import shutil
import time
from collections import Counter
from itertools import zip_longest
from pathlib import Path

import yaml

from lab.judge import Judge
from lab.scenes import DATA

LABELS = DATA / "labels"
SHEET = 30
LEAST = 30
KAPPA = 0.6
AGREE = 0.75


def load(folder: Path = LABELS) -> list[dict]:
    path = folder / "labels.yaml"
    return (yaml.safe_load(path.read_text()) or {}).get("labels", []) if path.exists() else []


def save(entries: list[dict], folder: Path = LABELS) -> None:
    folder.mkdir(parents=True, exist_ok=True)
    head = ("# Fill in `pattern` and `part` for each moment from lab/taxonomy.yaml, after reading\n"
            "# pages/<moment>.txt and looking at pages/<moment>.svg. Use `fine` and `none` when the\n"
            "# helper was doing sensible work. `remedy`, what it should have done instead, is from\n"
            "# the same file and optional, and so is `note`, free text.\n")
    (folder / "labels.yaml").write_text(head + yaml.safe_dump({"labels": entries}, sort_keys=False, width=110))


def sheet(verdicts: list[tuple[Path, dict]], folder: Path = LABELS, size: int = SHEET) -> int:
    """Adds unlabelled moments from graded runs, mixing kinds, until the sheet holds `size`. Returns how many."""
    entries = load(folder)
    have = {entry["moment"] for entry in entries}
    by_kind: dict[str, list[tuple[Path, str, str]]] = {}
    for run, verdict in verdicts:
        for number, moment in enumerate(verdict["moments"], 1):
            name = f"{verdict['id']}-m{number}"
            if name not in have and (run / "pages" / f"{name}.txt").exists():
                by_kind.setdefault(moment["kind"].split("+")[0], []).append((run, name, moment["kind"]))
    added = 0
    for group in zip_longest(*by_kind.values()):
        for item in filter(None, group):
            if len(entries) >= size:
                break
            run, name, kind = item
            (folder / "pages").mkdir(parents=True, exist_ok=True)
            for suffix in (".txt", ".svg"):
                shutil.copy(run / "pages" / f"{name}{suffix}", folder / "pages" / f"{name}{suffix}")
            entries.append({"moment": name, "flagged": kind, "pattern": "", "part": "", "remedy": "", "note": ""})
            added += 1
    save(entries, folder)
    return added


def trust(judge: Judge, folder: Path = LABELS) -> dict:
    labelled = [entry for entry in load(folder) if entry.get("pattern") and entry.get("part")]
    pairs = []
    remedies = []
    for entry in labelled:
        answers = judge.read((folder / "pages" / f"{entry['moment']}.txt").read_text())
        pairs.append(((entry["pattern"], answers["pattern"]["pattern"]), (entry["part"], answers["part"]["part"])))
        if entry.get("remedy"):
            remedies.append((entry["remedy"], answers["mistake"]["remedy"]))
    patterns = [pattern for pattern, _ in pairs]
    parts = [part for _, part in pairs]
    report = {
        "model": judge.model,
        "at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "labels": len(pairs),
        "pattern_agreement": agreement(patterns),
        "pattern_kappa": kappa(patterns),
        "part_agreement": agreement(parts),
        "part_kappa": kappa(parts),
        "remedy_labels": len(remedies),
        "remedy_agreement": agreement(remedies),
        "disagreements": [{"moment": entry["moment"], "user": user, "judge": judged}
                          for entry, ((user, judged), _) in zip(labelled, pairs) if user != judged],
    }
    report["trusted"] = (len(pairs) >= LEAST and report["pattern_kappa"] >= KAPPA
                         and report["part_agreement"] >= AGREE)
    (folder / "trust.yaml").write_text(yaml.safe_dump(report, sort_keys=False, width=110))
    return report


def trusted(folder: Path = LABELS) -> bool:
    path = folder / "trust.yaml"
    return bool(path.exists() and (yaml.safe_load(path.read_text()) or {}).get("trusted"))


def agreement(pairs: list[tuple[str, str]]) -> float:
    return round(sum(a == b for a, b in pairs) / len(pairs), 3) if pairs else 0.0


def kappa(pairs: list[tuple[str, str]]) -> float:
    """Cohen's kappa: agreement beyond what two raters with these label rates would reach by chance."""
    if not pairs:
        return 0.0
    n = len(pairs)
    seen = agreement(pairs)
    first, second = Counter(a for a, _ in pairs), Counter(b for _, b in pairs)
    chance = sum(first[label] * second[label] for label in first) / (n * n)
    return 1.0 if chance == 1 else round((seen - chance) / (1 - chance), 3)
