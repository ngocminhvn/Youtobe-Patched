import sys
import unittest
from unittest.mock import patch, MagicMock
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
import fetch_source
import urllib.error

class RetryTests(unittest.TestCase):
    @patch("fetch_source.time.sleep")
    def test_retry_403(self, sleep):
        op = MagicMock()
        op.open.side_effect = [urllib.error.HTTPError("https://example.com", 403, "Forbidden", {}, None), "ok"]
        self.assertEqual(fetch_source.request(op, "https://example.com"), "ok")
        sleep.assert_called_once_with(15)

    @patch("fetch_source.time.sleep")
    def test_no_retry_404(self, sleep):
        op = MagicMock()
        op.open.side_effect = urllib.error.HTTPError("https://example.com", 404, "Not found", {}, None)
        with self.assertRaises(urllib.error.HTTPError):
            fetch_source.request(op, "https://example.com")
        sleep.assert_not_called()
