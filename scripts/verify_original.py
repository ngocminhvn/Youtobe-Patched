#!/usr/bin/env python3
"""Validate original, signed standalone APK before patching or caching."""
import re
import subprocess
import sys
from pathlib import Path

IDENTITIES = {
    "youtube": ("com.google.android.youtube", "3d7a1223019aa39d9ea0e3436ab7c0896bfb4fb679f4de5fe7c23f326c8f994a"),
    "youtube-music": ("com.google.android.apps.youtube.music", "a2a1ad7ba7f41dfca4514e2afeb90691719af6d0fdbed4b09bbf0ed897701ceb"),
}

def validate_signer(output, expected):
    # New apksigner versions may label v3/v3.1 signers by SDK range
    # rather than by number. Reject any unknown signer, not just the first.
    fingerprints = []
    for line in output.splitlines():
        match = re.fullmatch(
            r"Signer (?:#\d+|\([^)]*\)) certificate SHA-256 digest:\s*(.*)",
            line.strip(),
        )
        if match:
            digest = match.group(1).strip().replace(":", "").lower()
            if not re.fullmatch(r"[0-9a-f]{64}", digest):
                raise ValueError("Malformed APK signer SHA-256 digest")
            fingerprints.append(digest)
    if set(fingerprints) != {expected}:
        observed = ", ".join(sorted(set(fingerprints))) or "no recognized signer lines"
        raise ValueError(
            f"Original APK signer is not the pinned Google certificate: "
            f"expected={expected}; observed={observed}"
        )


def validate(app, version, apk):
    package, cert = IDENTITIES[app]
    if not Path(apk).is_file():
        raise ValueError("Original APK missing")
    badging = subprocess.check_output(["aapt", "dump", "badging", apk], text=True)
    line = next((x for x in badging.splitlines() if x.startswith("package:")), "")
    if f"name='{package}'" not in line or f"versionName='{version}'" not in line or "split=" in line:
        raise ValueError("APK package/version mismatch or split APK")
    sig = subprocess.check_output(["apksigner", "verify", "--print-certs", apk], text=True)
    validate_signer(sig, cert)
    if app == "youtube-music":
        subprocess.check_call([sys.executable, str(Path(__file__).with_name("verify_native_libs.py")), apk])

if __name__ == "__main__":
    try:
        validate(*sys.argv[1:])
    except (ValueError, OSError, subprocess.CalledProcessError) as exc:
        sys.exit(str(exc))
