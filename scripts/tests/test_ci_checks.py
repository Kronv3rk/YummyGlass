import hashlib
import pathlib
import tempfile
import unittest

from scripts.ci_checks import instrumentation_count, verify_baseline, release_version, verify_upgrade

def badging(code, version, package="dev.yummyglass.app.alpha"):
    return f"package: name='{package}' versionCode='{code}' versionName='{version}'\n"

class CiChecksTest(unittest.TestCase):
    def test_instrumentation_requires_nonempty_success(self):
        self.assertEqual(12, instrumentation_count("Time: 4.2\n\nOK (12 tests)\n"))
        self.assertEqual(1, instrumentation_count("OK (1 test)\r\n"))
        for log in ["", "OK (0 tests)", "FAILURES!!!\nTests run: 2, Failures: 1", "OK (2 tests)\nINSTRUMENTATION_FAILED: failed", "OK (1 test)\nOK (2 tests)"]:
            with self.subTest(log=log), self.assertRaises(ValueError):
                instrumentation_count(log)

    def test_release_metadata_must_match_manifest(self):
        metadata = {"applicationId": "dev.yummyglass.app.alpha", "elements": [{"versionCode": 14, "versionName": "0.9.0-beta.2"}]}
        self.assertEqual(("0.9.0-beta.2", 14), release_version(metadata, badging(14, "0.9.0-beta.2")))
        for invalid in [badging(13, "0.9.0-beta.2"), badging(14, "0.9.0-beta.3"), badging(14, "0.9.0-beta.2", "dev.other.app"), badging(14, "0.9.0-beta.2") + "application-debuggable\n"]:
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                release_version(metadata, invalid)

    def test_upgrade_requires_newer_code_and_exact_previous_version(self):
        verify_upgrade(badging(13, "0.9.0-beta.1"), badging(14, "0.9.0-beta.2"), "v0.9.0-beta.1")
        for prior, current, tag in [
            (badging(13, "0.9.0-beta.1"), badging(13, "0.9.0-beta.2"), "v0.9.0-beta.1"),
            (badging(13, "0.9.0-beta.1"), badging(12, "0.9.0-beta.2"), "v0.9.0-beta.1"),
            (badging(13, "0.9.0-beta.1"), badging(14, "0.9.0-beta.2"), "v0.9.0-alpha.3"),
        ]:
            with self.assertRaises(ValueError):
                verify_upgrade(prior, current, tag)

    def test_baseline_requires_exact_file_and_matching_checksum(self):
        with tempfile.TemporaryDirectory() as folder:
            root = pathlib.Path(folder)
            name = "Yammi-0.9.0-beta.1.apk"
            file = root / name
            file.write_bytes(b"fixture APK")
            digest = hashlib.sha256(file.read_bytes()).hexdigest()
            sums = root / "SHA256SUMS"
            sums.write_text(f"{digest}  {name}\n")
            self.assertEqual(file, verify_baseline(root, "v0.9.0-beta.1"))
            for line in [f"{digest}  ../{name}\n", f"{digest}  {name}\n{digest}  other.apk\n", f"{'0'*64}  {name}\n"]:
                sums.write_text(line)
                with self.assertRaises(ValueError):
                    verify_baseline(root, "v0.9.0-beta.1")
