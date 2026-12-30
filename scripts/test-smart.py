"""Conservative standalone JVM test selection; never an Android acceptance gate."""
import argparse
import subprocess
import sys
from pathlib import Path

MODULES = ("core-circuit", "core-digital", "jvm-bridge", "jvm-data")

def select(paths):
    selected, deferred = set(), set()
    for path in paths:
        root = path.split("/")[0]
        if root in ("core-circuit", "core-digital"):
            selected.update(MODULES)
        elif root in ("core-bridge", "core-data"):
            selected.update(("jvm-bridge", "jvm-data"))
            deferred.add(root + " Android/canonical and excluded sources")
        elif root in ("docs",) or path in ("AGENTS.md", "README.md"):
            continue
        else:
            selected.update(MODULES)
            deferred.add(root + " outside standalone coverage")
    return [m for m in MODULES if m in selected], sorted(deferred)

def git(*args):
    return subprocess.check_output(["git", *args])

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", required=True, help="Last verified baseline commit")
    parser.add_argument("--all", action="store_true")
    parser.add_argument("--plan", action="store_true")
    args = parser.parse_args()
    base = git("rev-parse", "--verify", args.base + "^{commit}").decode().strip()
    # Include staged, unstaged, committed and untracked paths, including deletions.
    raw = git("diff", "--no-renames", "--name-only", "-z", base, "--")
    raw += git("ls-files", "--others", "--exclude-standard", "-z")
    paths = [p.decode(errors="surrogateescape") for p in raw.split(b"\0") if p]
    modules, deferred = select(paths)
    if args.all:
        modules = list(MODULES)
    print("HEAD:", git("rev-parse", "HEAD").decode().strip(), "baseline:", base, flush=True)
    print("JVM tasks:", ", ".join(modules) or "none", flush=True)
    for item in deferred:
        print("DEFERRED:", item, flush=True)
    if args.plan:
        return 0
    if not modules:
        print("NOT RUN: no selected JVM tasks")
        return 0
    # Gradle owns input fingerprinting and cache validity. No custom PASS cache.
    rc = subprocess.call(["bash", "scripts/test-jvm.sh", *[":" + m + ":test" for m in modules]])
    if rc:
        print("FAIL/BLOCKED: build failed; XML may be stale")
        return rc
    return subprocess.call([sys.executable, "scripts/test-report.py", *modules])

if __name__ == "__main__":
    sys.exit(main())
