#!/usr/bin/env python3
import json
import re
import sys
from pathlib import Path

NAME = r"(?:YouTube|YouTube-Music)-\d+(?:\.\d+)+-patch-\d+(?:\.\d+)+-\d{6}\.apk"
REV = r"\d+\.\d+"
MARK = re.compile(r"<!-- youtobe-build:(" + NAME + r")=(" + REV + r") -->")

def revisions(previous, current, builds):
    result = dict(MARK.findall(previous.get("body") or ""))
    for asset in previous.get("assets", []):
        name, label = asset["name"], asset.get("label") or ""
        if re.fullmatch(NAME, name) and re.fullmatch("build:" + REV, label):
            result.setdefault(name, label[6:])
    for build in builds:
        name, rev = build.get("OUTPUT_APK", ""), build.get("BUILD_REVISION", "")
        if re.fullmatch(NAME, name) and re.fullmatch(REV, rev):
            result[name] = rev
    return {name: result[name] for name in sorted({a["name"] for a in current["assets"]}) if name in result}

if __name__ == "__main__":
    prev, curr = [json.loads(Path(x).read_text()) for x in sys.argv[1:3]]
    builds = [dict(line.split("=", 1) for line in Path(x).read_text().splitlines() if "=" in line) for x in sys.argv[3:]]
    for name, rev in revisions(prev, curr, builds).items():
        print(f"<!-- youtobe-build:{name}={rev} -->")
