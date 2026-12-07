#!/usr/bin/env python3
"""Summarise JUnit XML results: totals plus the name of every failing test. Usage: test_summary.py <label> <glob>..."""
import glob
import sys
import xml.etree.ElementTree as ET

label, patterns = sys.argv[1], sys.argv[2:]
tests = failures = errors = skipped = 0
failed = []
files = sorted({f for p in patterns for f in glob.glob(p, recursive=True)})
for path in files:
    root = ET.parse(path).getroot()
    suites = [root] if root.tag == "testsuite" else root.findall("testsuite")
    for s in suites:
        tests += int(s.get("tests", 0))
        failures += int(s.get("failures", 0))
        errors += int(s.get("errors", 0))
        skipped += int(s.get("skipped", 0))
        for case in s.findall("testcase"):
            problem = case.find("failure") if case.find("failure") is not None else case.find("error")
            if problem is not None:
                msg = (problem.get("message") or "").strip().splitlines()
                # Without a message (instrumented results), show the start of the stack trace instead.
                if not msg:
                    msg = [" | ".join(l.strip() for l in (problem.text or "").strip().splitlines()[:6])]
                failed.append(f"{case.get('classname')}.{case.get('name')}: {msg[0][:600] if msg else ''}")
passed = tests - failures - errors - skipped
print(f"**{label}:** {tests} tests, {passed} passed, {failures + errors} failed, {skipped} skipped ({len(files)} result files)")
for f in failed:
    print(f"- FAILED {f}")
