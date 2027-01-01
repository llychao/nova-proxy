import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]

class HeaderLayoutTest(unittest.TestCase):
    def test_two_row_header_and_existing_handlers(self):
        source = (ROOT / "src/com/dsh/novaproxy/MainActivity.java").read_text()
        header = source[source.index("private void buildUi()"):source.index("LinearLayout stateRow")]
        self.assertLess(header.index("titleRow.addView(checkApp"), header.index("titleRow.addView(versionView"))
        self.assertLess(header.index("heroContent.addView(titleRow"), header.index("heroContent.addView(subtitleRow"))
        self.assertIn("subtitleRow.addView(speedBtn", header)
        self.assertIn("0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f", header)
        self.assertNotIn("\n        titleRow.addView(speedBtn", header)
        self.assertNotIn("root.addView(checkApp", source)
        self.assertEqual(source.count('checkApp.setText("检查更新")'), 1)
        self.assertIn("checkApp.setOnClickListener(checkUpdates)", header)
        self.assertIn("versionView.setOnClickListener(checkUpdates)", header)
        self.assertIn("speedBtn.setOnClickListener(v -> startSpeedTest())", source)
