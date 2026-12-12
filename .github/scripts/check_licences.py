#!/usr/bin/env python3
"""QA-07: every library in the APK has a reviewed licence.

Reads the output of `./gradlew :app:dependencies --configuration debugRuntimeClasspath` (a file path argument)
and the table feature/settings/src/main/assets/licences/libraries.tsv, which the app also shows in
Settings > About > Open-source licences. Prints every resolved library with the licence it falls under and
exits 1 if any library matches no row of the table (add a row after checking that library's licence).
"""
import re
import sys
from pathlib import Path

TABLE = Path(__file__).resolve().parents[2] / "feature/settings/src/main/assets/licences/libraries.tsv"
LINE = re.compile(r"[+\\]--- ([\w.\-]+):([\w.\-]+)(?::([\w.\-]+))?(?: -> ([\w.\-]+))?")


def rows():
    out = []
    for n, line in enumerate(TABLE.read_text().splitlines(), 1):
        if not line.strip() or line.startswith("#"):
            continue
        cols = line.split("\t")
        if len(cols) != 4:
            sys.exit(f"{TABLE}:{n}: expected 4 tab-separated columns")
        out.append(cols)
    return out


def matches(match, group, artifact):
    if ":" in match:
        return match == f"{group}:{artifact}"
    if match.endswith("."):
        return group.startswith(match)
    return group == match or group.startswith(match + ".")


def main():
    tree = Path(sys.argv[1]).read_text()
    libs = {}
    for m in LINE.finditer(tree):
        group, artifact, version, resolved = m.groups()
        libs[(group, artifact)] = resolved or version or "?"
    if not libs:
        sys.exit("No libraries found in the dependency report: did the Gradle task run?")
    table = rows()
    missing = []
    print(f"| Library | Version | Licence |\n|---|---|---|")
    for (group, artifact), version in sorted(libs.items()):
        hits = [r for r in table if matches(r[0], group, artifact)]
        licence = ", ".join(sorted({r[2] for r in hits})) or "**NOT REVIEWED**"
        print(f"| {group}:{artifact} | {version} | {licence} |")
        if not hits:
            missing.append(f"{group}:{artifact}:{version}")
    print(f"\n{len(libs)} libraries in debugRuntimeClasspath, {len(libs) - len(missing)} with a reviewed licence.")
    if missing:
        print("::error::Libraries with no row in libraries.tsv (check each licence, then add a row):\n" + "\n".join(missing))
        sys.exit(1)


if __name__ == "__main__":
    main()
