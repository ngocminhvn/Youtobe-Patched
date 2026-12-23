import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from install_updater import validate_extensions


class UpdateExtensionTests(unittest.TestCase):
    def test_both_known_variants(self):
        validate_extensions({
            "extensions/shared.mpe": (1, 1, 1, 1),
            "extensions/shared-youtube.mpe": (1, 1, 1, 1),
        }, "2.5.0")

    def test_shared_only_since_26(self):
        for version in ("2.6.0", "2.7.0", "2.10.0"):
            with self.subTest(version=version):
                validate_extensions({"extensions/shared.mpe": (1, 1, 1, 1)}, version)

    def test_invalid_shared_layout_rejected(self):
        for patched in (
            {},
            {"extensions/shared-youtube.mpe": (1, 1, 1, 1)},
            {"extensions/shared.mpe": (1, 1, 0, 1)},
            {"extensions/shared.mpe": (2, 1, 1, 1)},
            {"extensions/shared.mpe": (1, 1, 1, 1), "unexpected.mpe": (1, 1, 1, 1)},
        ):
            with self.subTest(patched=patched), self.assertRaises(ValueError):
                validate_extensions(patched, "2.7.0")

    def test_missing_or_unpatched_variant_rejected(self):
        for patched in (
            {"extensions/shared.mpe": (1, 1, 1, 1)},
            {"extensions/shared.mpe": (1, 1, 0, 1), "extensions/shared-youtube.mpe": (1, 1, 1, 1)},
            {"extensions/shared.mpe": (2, 2, 2, 1), "extensions/shared-youtube.mpe": (1, 1, 1, 1)},
        ):
            with self.assertRaises(ValueError):
                validate_extensions(patched, "2.5.0")
