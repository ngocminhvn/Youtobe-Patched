import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from brand_settings import brand_bundle, RESOURCE
from update_readme import update_readme
from plan_updates import plan_updates


class BrandingTests(unittest.TestCase):
    def test_only_settings_title_changes(self):
        with tempfile.TemporaryDirectory() as d:
            source, target = Path(d) / "a.mpp", Path(d) / "b.mpp"
            with zipfile.ZipFile(source, "w") as z:
                z.writestr(RESOURCE, '<resources><string name="morphe_settings_title" translatable="false">Morphe</string><string name="other">Morphe</string></resources>')
                z.writestr("NOTICE", "keep")
            brand_bundle(source, target)
            with zipfile.ZipFile(target) as z:
                self.assertIn(b">Youtobe Patched</string>", z.read(RESOURCE))
                self.assertIn(b'name="other">Morphe</string>', z.read(RESOURCE))
                self.assertEqual(z.read("NOTICE"), b"keep")
            with zipfile.ZipFile(source) as z:
                self.assertNotIn(b"Youtobe Patched", z.read(RESOURCE))

    def test_missing_resource_fails(self):
        with tempfile.TemporaryDirectory() as d:
            source, target = Path(d) / "a.mpp", Path(d) / "b.mpp"
            with zipfile.ZipFile(source, "w") as z:
                z.writestr("other", "Morphe")
            with self.assertRaises(ValueError):
                brand_bundle(source, target)
            self.assertFalse(target.exists())


class ReadmeTests(unittest.TestCase):
    def test_published_versions_only_and_preserve_prose(self):
        release = {"tag_name": "morphe-2.4.0", "assets": [
            {"name": "YouTube-21.30.216-patch-2.4.0-261126.apk"},
            {"name": "YouTube-Music-9.30.53-patch-2.4.0-021226.apk"},
        ]}
        text = "before\n<!-- latest-stable:start -->\nold\n<!-- latest-stable:end -->\nafter"
        updated = update_readme(text, release)
        self.assertIn("**v2.4.0**", updated)
        self.assertIn("**9.30.53**", updated)
        self.assertTrue(updated.startswith("before\n"))
        self.assertTrue(updated.endswith("\nafter"))
        self.assertEqual(update_readme(updated, release), updated)
        release["assets"].pop()
        with self.assertRaises(ValueError):
            update_readme(text, release)

    def test_force_rebuild_only_when_requested(self):
        from test_plan_updates import meta, release
        self.assertEqual(plan_updates(meta(), release())["apps"], [])
        self.assertEqual(plan_updates(meta(), release(), True)["apps"], ["youtube", "youtube-music"])
