#!/usr/bin/env python3
"""Compile local updater and replace only the upstream startup notice in MPP extensions."""
import argparse
import os
import re
import subprocess
import tempfile
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent


def run(*args):
    return subprocess.check_output([str(a) for a in args], text=True)


def validate_extensions(patched, patch_version):
    # Since Morphe 2.6 the updater hooks live only in the shared extension.
    required = {"extensions/shared.mpe"}
    if tuple(map(int, patch_version.split(".")[:2])) < (2, 6):
        required.add("extensions/shared-youtube.mpe")
    if set(patched) != required or any(counts != (1, 1, 1, 1) for counts in patched.values()):
        raise ValueError(f"Unexpected update/about extension layout: {patched}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("bundle", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("cli", type=Path)
    for key in ("app", "version", "patch", "date", "revision"):
        parser.add_argument(key)
    args = parser.parse_args()
    if args.app not in ("YouTube", "YouTube-Music"):
        raise ValueError("Unexpected app")
    for val in (args.version, args.patch, args.revision):
        if not re.fullmatch(r"\d+(?:\.\d+)+", val):
            raise ValueError("Invalid version")
    if not re.fullmatch(r"\d{6}", args.date):
        raise ValueError("Invalid build date")
    sdk = Path(os.environ["ANDROID_HOME"])
    def latest(paths):
        return max(paths, key=lambda p: tuple(int(x) for x in re.findall(r"\d+", p.parent.name if p.name == "android.jar" else p.name)))
    android = latest(sdk.glob("platforms/android-*/android.jar"))
    tools = latest(p for p in (sdk / "build-tools").iterdir() if (p / "d8").is_file())
    with tempfile.TemporaryDirectory() as tmp:
        work = Path(tmp)
        src = (HERE / "updater" / "StableUpdate.java").read_text()
        for key in ("app", "version", "patch", "date", "revision"):
            src = src.replace("@@" + key.upper() + "@@", getattr(args, key))
        source = work / "StableUpdate.java"
        source.write_text(src)
        classes = work / "classes"
        classes.mkdir()
        run("javac", "--release", "8", "-cp", android, "-d", classes, source)
        jar = work / "updater.jar"
        run("jar", "cf", jar, "-C", classes, ".")
        dexdir = work / "dex"
        dexdir.mkdir()
        run(tools / "d8", "--min-api", "26", "--lib", android, "--output", dexdir, jar)
        run("javac", "-cp", args.cli, "-d", work, HERE / "updater" / "RewriteUpdaterDex.java")
        cp = str(args.cli) + os.pathsep + str(work)
        patched = {}
        with zipfile.ZipFile(args.bundle) as original, zipfile.ZipFile(args.output, "w") as modified:
            modified.comment = original.comment
            for entry in original.infolist():
                data = original.read(entry)
                if data.startswith(b"dex\n") and (b"PatchesUpdateNoticePatch;" in data or b"SharedSettings;" in data or b"MorpheAboutPreference;" in data):
                    input_dex, output_dex = work / "input.dex", work / "output.dex"
                    input_dex.write_bytes(data)
                    output_dex.unlink(missing_ok=True)
                    result = run("java", "-cp", cp, "RewriteUpdaterDex", input_dex, dexdir / "classes.dex", output_dex)
                    if output_dex.exists():
                        match = re.search(r"hooks=(\d+) defaults=(\d+) about=(\d+) links=(\d+)", result)
                        if not match:
                            raise ValueError("Missing hook result")
                        patched[entry.filename] = tuple(map(int, match.groups()))
                        data = output_dex.read_bytes()
                        print(entry.filename, result.strip())
                modified.writestr(entry, data)
        try:
            validate_extensions(patched, args.patch)
        except ValueError:
            args.output.unlink(missing_ok=True)
            raise


if __name__ == "__main__":
    main()
