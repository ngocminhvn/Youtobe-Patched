import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
import subprocess

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from verify_original import APP_CERTS, validate_signer, verify_signatures


class VerifyOriginalSignerTests(unittest.TestCase):
    allowed = APP_CERTS["youtube-music"]
    pin = sorted(allowed)[0]

    def test_single_verified_signer(self):
        validate_signer(self.pin + "\n", self.allowed)

    def test_known_rotated_signers(self):
        validate_signer("\n".join(sorted(self.allowed)), self.allowed)

    def test_unknown_signer_rejected(self):
        with self.assertRaisesRegex(ValueError, "observed="):
            validate_signer(self.pin + "\n" + "0" * 64, self.allowed)

    def test_empty_or_malformed_output_rejected(self):
        for output in ("", "not a digest", "Source Stamp: " + self.pin):
            with self.subTest(output=output), self.assertRaises(ValueError):
                validate_signer(output, self.allowed)

    def test_other_app_signer_rejected(self):
        with self.assertRaises(ValueError):
            validate_signer(next(iter(APP_CERTS["youtube"])), self.allowed)

    def test_crypto_failure_never_falls_back(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            (root / "lib").mkdir()
            (root / "lib" / "apksigner.jar").touch()
            with patch("verify_original.shutil.which", return_value=str(root / "apksigner")), \
                 patch("verify_original.subprocess.check_output", side_effect=subprocess.CalledProcessError(1, "java")):
                with self.assertRaises(subprocess.CalledProcessError):
                    verify_signatures("youtube-music", "bad.apk")
