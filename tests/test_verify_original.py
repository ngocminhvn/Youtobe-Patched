import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from verify_original import IDENTITIES, validate_signer


class VerifyOriginalSignerTests(unittest.TestCase):
    pin = IDENTITIES["youtube-music"][1]
    other = "0" * 64

    def test_numbered_signer(self):
        validate_signer(f"Signer #1 certificate SHA-256 digest: {self.pin}", self.pin)

    def test_sdk_range_signer_and_duplicate_identity(self):
        validate_signer(
            f"Signer (minSdkVersion=26, maxSdkVersion=32) certificate SHA-256 digest: {self.pin}\n"
            f"Signer (minSdkVersion=33, maxSdkVersion=37) certificate SHA-256 digest: {self.pin.upper()} ",
            self.pin,
        )

    def test_unknown_signer_rejected(self):
        with self.assertRaisesRegex(ValueError, "observed="):
            validate_signer(
                f"Signer #1 certificate SHA-256 digest: {self.pin}\n"
                f"Signer (minSdkVersion=33, maxSdkVersion=37) certificate SHA-256 digest: {self.other}",
                self.pin,
            )

    def test_missing_signer_rejected(self):
        with self.assertRaises(ValueError):
            validate_signer(f"Source Stamp certificate SHA-256 digest: {self.pin}", self.pin)

    def test_malformed_signer_rejected(self):
        with self.assertRaises(ValueError):
            validate_signer("Signer #1 certificate SHA-256 digest: invalid", self.pin)
