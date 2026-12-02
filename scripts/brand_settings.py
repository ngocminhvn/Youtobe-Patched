#!/usr/bin/env python3
"""Change only the upstream settings title in a verified Morphe bundle."""
import argparse
import re
import zipfile
from pathlib import Path

TITLE = "Youtobe Patched"
RESOURCE = "addresources/values/shared/strings.xml"
PATTERN = re.compile(rb'(<string\b[^>]*\bname="morphe_settings_title"[^>]*>)[^<]*(</string>)')


def brand_bundle(source, target):
    source, target = Path(source), Path(target)
    if source.resolve() == target.resolve():
        raise ValueError("Keep the verified upstream bundle unchanged")
    count = 0
    with zipfile.ZipFile(source) as original, zipfile.ZipFile(target, "w") as branded:
        branded.comment = original.comment
        for info in original.infolist():
            data = original.read(info)
            if info.filename == RESOURCE:
                data, count = PATTERN.subn(
                    lambda m: m[1] + TITLE.encode() + m[2], data
                )
            branded.writestr(info, data)
    if count != 1:
        target.unlink(missing_ok=True)
        raise ValueError(f"Expected exactly one Morphe settings title, found {count}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("source", type=Path)
    parser.add_argument("target", type=Path)
    args = parser.parse_args()
    brand_bundle(args.source, args.target)
