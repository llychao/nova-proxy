import pathlib
import unittest
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[1]

class UpdateDownloadTest(unittest.TestCase):
    def test_system_background_flow(self):
        java = ROOT / "src/com/dsh/novaproxy"
        updates = (java / "AppUpdates.java").read_text()
        main = (java / "MainActivity.java").read_text()
        self.assertIn('private static final String REPO = "llychao/nova-proxy"', updates)
        self.assertIn('private static final String APK = "NovaProxy-v"', updates)
        self.assertIn("public void run() { download(next); }", updates)
        self.assertNotIn('open(RELEASES + "/download', updates)
        self.assertIn("manager.enqueue(request)", updates)
        self.assertIn("manager.enqueue(privateRequest)", updates)
        self.assertIn("setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS", updates)
        self.assertIn("setDestinationInExternalFilesDir(host, Environment.DIRECTORY_DOWNLOADS", updates)
        self.assertIn("DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED", updates)
        self.assertIn("application/vnd.android.package-archive", updates)
        self.assertIn("alreadyDownloading(manager, next)", updates)
        self.assertIn("Build.VERSION.SDK_INT < 29", updates)
        self.assertIn("appUpdates.onStoragePermissionResult(grantResults)", main)
        manifest = ET.parse(ROOT / "AndroidManifest.xml").getroot()
        attr = "{http://schemas.android.com/apk/res/android}"
        permissions = {p.get(attr+"name"):p for p in manifest.findall("uses-permission")}
        self.assertEqual(permissions["android.permission.WRITE_EXTERNAL_STORAGE"].get(attr+"maxSdkVersion"), "28")
