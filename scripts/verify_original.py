#!/usr/bin/env python3
"""Validate original, signed standalone APK before patching or caching."""
import re
import shutil
import subprocess
import sys
from pathlib import Path
from apk_sigblock import APP_CERTS

IDENTITIES = {
    "youtube": ("com.google.android.youtube", "3d7a1223019aa39d9ea0e3436ab7c0896bfb4fb679f4de5fe7c23f326c8f994a"),
    "youtube-music": ("com.google.android.apps.youtube.music", "a2a1ad7ba7f41dfca4514e2afeb90691719af6d0fdbed4b09bbf0ed897701ceb"),
}

def validate_signer(output, allowed):
    # The Java helper emits only SHA-256 fingerprints from verified signers.
    fingerprints = set(output.split())
    if not fingerprints or any(not re.fullmatch(r"[0-9a-f]{64}", x) for x in fingerprints):
        raise ValueError("No valid verified APK signer fingerprints")
    if not fingerprints <= allowed:
        raise ValueError(
            "Original APK signer is not a pinned Google certificate: "
            f"expected={','.join(sorted(allowed))}; observed={','.join(sorted(fingerprints))}"
        )
    print("Verified Google APK signer SHA-256: " + ",".join(sorted(fingerprints)))


def verify_signatures(app, apk):
    executable = shutil.which("apksigner")
    if not executable:
        raise ValueError("Android SDK apksigner not found")
    jar = Path(executable).resolve().parent / "lib" / "apksigner.jar"
    if not jar.is_file():
        raise ValueError(f"Android SDK apksigner.jar not found: {jar}")
    helper = Path(__file__).with_name("VerifyApk.java")
    output = subprocess.check_output(
        ["java", "-cp", str(jar), str(helper), str(apk)], text=True
    )
    validate_signer(output, APP_CERTS[app])


def validate(app, version, apk):
    package, _ = IDENTITIES[app]
    if not Path(apk).is_file():
        raise ValueError("Original APK missing")
    badging = subprocess.check_output(["aapt", "dump", "badging", apk], text=True)
    line = next((x for x in badging.splitlines() if x.startswith("package:")), "")
    if f"name='{package}'" not in line or f"versionName='{version}'" not in line or "split=" in line:
        raise ValueError("APK package/version mismatch or split APK")
    verify_signatures(app, apk)
    if app == "youtube-music":
        subprocess.check_call([sys.executable, str(Path(__file__).with_name("verify_native_libs.py")), apk])

if __name__ == "__main__":
    try:
        validate(*sys.argv[1:])
    except (ValueError, OSError, subprocess.CalledProcessError) as exc:
        sys.exit(str(exc))
