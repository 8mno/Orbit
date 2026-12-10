"""Tests for the Windows window's update logic. Run: python -m unittest desktop/windows/test_update.py"""

import importlib.util
import pathlib
import unittest

spec = importlib.util.spec_from_file_location("orbit_win", pathlib.Path(__file__).with_name("orbit-win.py"))
orbit = importlib.util.module_from_spec(spec)
spec.loader.exec_module(orbit)

PREFIX = orbit.RELEASE_URL_PREFIX


def release(tag, installer=PREFIX + "x/Orbit-Setup.exe"):
    return {"tag_name": tag, "assets": [{"name": "Orbit-Setup.exe", "browser_download_url": installer},
                                        {"name": "SHA256SUMS", "browser_download_url": PREFIX + "x/SHA256SUMS"}]}


class UpdateTests(unittest.TestCase):
    def test_only_newer_releases_are_offered(self):
        self.assertEqual(orbit.newer_release(release("v0.1.30"), "0.1.27")[0], "0.1.30")
        self.assertIsNone(orbit.newer_release(release("v0.1.30"), "0.1.30"))
        self.assertIsNone(orbit.newer_release(release("v0.1.9"), "0.1.10"))
        self.assertEqual(orbit.newer_release(release("v0.2.0"), "0.1.99")[0], "0.2.0")

    def test_installers_from_other_hosts_are_ignored(self):
        self.assertIsNone(orbit.newer_release(release("v0.1.30", "https://example.com/Orbit-Setup.exe"), "0.1.1"))

    def test_checksum_lines(self):
        digest = "ab" * 32
        self.assertEqual(orbit.expected_checksum(digest + "  Orbit-Setup.exe\n", "Orbit-Setup.exe"), digest)
        self.assertIsNone(orbit.expected_checksum("short  Orbit-Setup.exe", "Orbit-Setup.exe"))
        self.assertIsNone(orbit.expected_checksum(digest + "  other.exe", "Orbit-Setup.exe"))

    def test_ticket_parsing(self):
        good = "port=51234\nsecret=" + "0" * 32
        self.assertEqual(orbit.parse_ticket(good), (51234, "0" * 32))
        self.assertIsNone(orbit.parse_ticket("port=0\nsecret=" + "0" * 32))
        self.assertIsNone(orbit.parse_ticket("port=80\nsecret=short"))


if __name__ == "__main__":
    unittest.main()
