"""Unit tests for Sarvam AI proxy configuration and language matrix."""

import os
import unittest

from backend.sarvam_proxy.languages import SUPPORTED_LANGUAGES


class SarvamProxyUnitTests(unittest.TestCase):
    def test_missing_provider_key(self):
        from unittest.mock import patch

        from backend.sarvam_proxy import app
        with patch.dict(os.environ, {"SARVAM_API_KEY": ""}), self.assertRaises(app.HTTPException) as error:
            app._get_api_key()
        self.assertEqual(error.exception.status_code,503)

    def test_supported_languages_include_11_verified_languages(self) -> None:
        self.assertEqual(len(SUPPORTED_LANGUAGES), 11)
        self.assertIn("hi-IN", SUPPORTED_LANGUAGES)
        self.assertIn("en-IN", SUPPORTED_LANGUAGES)
        self.assertEqual(SUPPORTED_LANGUAGES["od-IN"].bulbul_code, "od-IN")

    def test_env_example_contains_placeholder_only(self) -> None:
        env_path = os.path.join(os.path.dirname(__file__), ".env.example")
        with open(env_path, "r", encoding="utf-8") as fh:
            content = fh.read()
        self.assertIn("SARVAM_API_KEY=your_sarvam_api_key_here", content)


if __name__ == "__main__":
    unittest.main()
