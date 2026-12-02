#!/usr/bin/env python3
"""Refresh only the published Stable version block, preserving README prose."""
import argparse
import json
import re
from pathlib import Path

START = "<!-- latest-stable:start -->"
END = "<!-- latest-stable:end -->"


def update_readme(text, release):
    tag = release.get("tag_name", "")
    if release.get("draft") or release.get("prerelease") or not re.fullmatch(r"morphe-\d+(?:\.\d+)+", tag):
        raise ValueError("Not a published Stable release")
    patch = tag.removeprefix("morphe-")
    rows = []
    for app in ("YouTube", "YouTube-Music"):
        pattern = re.compile(rf"{app}-(\d+(?:\.\d+)+)-patch-{re.escape(patch)}-\d{{6}}\.apk")
        versions = {m[1] for a in release.get("assets", []) if (m := pattern.fullmatch(a["name"]))}
        if len(versions) != 1:
            raise ValueError(f"Expected one published version of {app}, got {versions}")
        rows.append(f"| {app.replace('-', ' ')} | **{versions.pop()}** |")
    block = "\n".join([
        START, "## Latest published Stable release", "",
        f"- Morphe patches: **v{patch}**", "",
        "| App | Published version |", "|---|---:|", *rows, "",
        "[Download latest release](../../releases/latest)", END,
    ])
    if text.count(START) != 1 or text.count(END) != 1 or text.index(START) > text.index(END):
        raise ValueError("Missing or ambiguous README markers")
    return text[:text.index(START)] + block + text[text.index(END) + len(END):]


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--json", required=True, type=Path)
    parser.add_argument("--output", default=Path("README.md"), type=Path)
    args = parser.parse_args()
    release = json.loads(args.json.read_text(encoding="utf-8"))
    args.output.write_text(update_readme(args.output.read_text(encoding="utf-8"), release), encoding="utf-8")
