#!/usr/bin/env python3
"""Offline structural check of the master task register; no builds or CI."""
from collections import Counter
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
register = ROOT / "docs" / "MASTER-TODO.md"
pattern = re.compile(
    r"^- \[([ x])\] \*\*([A-T]-\d+)\*\* · `(P[012]) / "
    r"(TODO|PARTIAL|IN PROGRESS|NOT VERIFIED|BLOCKED|DONE)` · After: "
    r"([^.]*)\. \*\*(.+?)\*\* Acceptance: (.+)$"
)
tasks = {}
errors = []
for number, line in enumerate(register.read_text(encoding="utf-8").splitlines(), 1):
    if not line.startswith("- ["):
        continue
    match = pattern.fullmatch(line)
    if not match:
        errors.append(f"line {number}: malformed task")
        continue
    checkbox, ident, priority, state, after, scope, acceptance = match.groups()
    if ident in tasks:
        errors.append(f"line {number}: duplicate {ident}")
    deps = [] if after == "—" else [s.strip() for s in after.split(",")]
    tasks[ident] = (state, deps, acceptance)
    if (checkbox == "x") != (state == "DONE"):
        errors.append(f"{ident}: checkbox and status disagree")
    if state == "DONE" and "Evidence:" not in acceptance:
        errors.append(f"{ident}: missing completion evidence")
    if state == "BLOCKED" and "blocker" not in acceptance.lower() and "blocker" not in scope.lower():
        errors.append(f"{ident}: missing blocker/resumption condition")

for ident, (state, deps, _) in tasks.items():
    for dep in deps:
        if dep not in tasks:
            errors.append(f"{ident}: unknown dependency {dep}")
        elif state == "DONE" and tasks[dep][0] != "DONE":
            errors.append(f"{ident}: DONE with incomplete prerequisite {dep}")

visited, active = set(), set()
def visit(ident):
    if ident in active:
        errors.append(f"dependency cycle at {ident}")
        return
    if ident in visited or ident not in tasks:
        return
    active.add(ident)
    for dep in tasks[ident][1]:
        visit(dep)
    active.remove(ident)
    visited.add(ident)

for ident in tasks:
    visit(ident)
for section in "ABCDEFGHIJKLMNOPQRST":
    if not any(ident.startswith(section + "-") for ident in tasks):
        errors.append(f"missing phase {section}")
if errors:
    print("\n".join(errors), file=sys.stderr)
    sys.exit(1)
print(f"PASS: {len(tasks)} tasks; {dict(sorted(Counter(t[0] for t in tasks.values()).items()))}; unique IDs, valid dependencies, no cycles")
