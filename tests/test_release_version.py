import pathlib
import tempfile
import unittest
from scripts.release_version import apk_version, code, next_tag, parse, set_manifest

class ReleaseVersionTest(unittest.TestCase):
    def test_numeric_order_and_rollover(self):
        self.assertEqual(next_tag(["v1.0.9", "v1.0.42", "nightly"]), "v1.0.43")
        self.assertEqual(next_tag(["v1.2.999"]), "v1.3.0")
        self.assertEqual(next_tag(["v1.999.999"]), "v2.0.0")
        self.assertEqual(next_tag(["v1.0.42"], previous="v1.0.50"), "v1.0.51")
        self.assertEqual(next_tag(["v1.0.42"], "v2.0.0"), "v2.0.0")
        for tag in ["v1.0.42", "v1.0.41", "v1.00.43", "bad"]:
            with self.assertRaises(ValueError):
                next_tag(["v1.0.42"], tag)
        with self.assertRaises(ValueError):
            next_tag(["v999.999.999"])
    def test_manifest_and_badging(self):
        with tempfile.TemporaryDirectory() as directory:
            p = pathlib.Path(directory) / "AndroidManifest.xml"
            p.write_text(pathlib.Path("AndroidManifest.xml").read_text())
            set_manifest(p, "v1.0.43")
            self.assertIn('android:versionCode="1000043"', p.read_text())
            self.assertIn('android:versionName="1.0.43"', p.read_text())
        self.assertEqual(code(parse("v1.0.43")), 1000043)
        self.assertEqual(apk_version("package: name='com.dsh.novaproxy' versionCode='1000043' versionName='1.0.43'"), (1000043, "1.0.43"))
        with self.assertRaises(ValueError):
            apk_version("package: name='other' versionCode='1000043' versionName='1.0.43'")
