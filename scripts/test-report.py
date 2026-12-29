"""Summarize selected standalone Gradle XML after a successful unfiltered build."""
import argparse
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("modules", nargs="+", choices=["core-circuit", "core-digital", "jvm-bridge", "jvm-data"])
    args = parser.parse_args()
    failed = False
    for module in dict.fromkeys(args.modules):
        files = sorted(Path("jvm-build/build", module, "test-results/test").glob("TEST-*.xml"))
        if not files:
            print(module + ": NO XML (not verified)")
            # Bridge currently has no standalone tests; do not claim PASS.
            failed |= module != "jvm-bridge"
            continue
        counts = dict.fromkeys(("tests", "failures", "errors", "skipped"), 0)
        try:
            for file in files:
                suite = ET.parse(file).getroot()
                if suite.tag != "testsuite":
                    raise ValueError("unexpected XML root")
                for key in counts:
                    counts[key] += int(suite.attrib.get(key, "0"))
        except (ET.ParseError, OSError, ValueError) as exc:
            print(module + ": INVALID XML: " + str(exc))
            failed = True
            continue
        print(module + ": " + " ".join(f"{k}={v}" for k, v in counts.items()) +
              " (Gradle may have reused results)")
        failed |= bool(counts["failures"] or counts["errors"] or not counts["tests"])
    return int(failed)

if __name__ == "__main__":
    sys.exit(main())
