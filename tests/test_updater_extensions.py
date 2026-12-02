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
        })

    def test_missing_or_unpatched_variant_rejected(self):
        for patched in (
            {"extensions/shared.mpe": (1, 1, 1, 1)},
            {"extensions/shared.mpe": (1, 1, 0, 1), "extensions/shared-youtube.mpe": (1, 1, 1, 1)},
            {"extensions/shared.mpe": (2, 2, 2, 1), "extensions/shared-youtube.mpe": (1, 1, 1, 1)},
        ):
            with self.assertRaises(ValueError):
                validate_extensions(patched)
