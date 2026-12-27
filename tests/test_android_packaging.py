import sys, tempfile, unittest, zipfile
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
from prepare_gradle_manifest import prepare, ANDROID
from verify_apk import verify

class AndroidPackagingTests(unittest.TestCase):
    def test_manifest_same_permissions_and_components(self):
        with tempfile.TemporaryDirectory() as tmp:
            source = ROOT / "android/app/src/main/AndroidManifest.xml"
            generated = Path(tmp) / "AndroidManifest.xml"
            prepare(source, generated)
            old = ET.parse(source).getroot()
            new = ET.parse(generated).getroot()
            self.assertNotIn("package", new.attrib)
            self.assertIsNone(new.find("uses-sdk"))
            self.assertEqual([x.attrib for x in old.findall("uses-permission")],
                             [x.attrib for x in new.findall("uses-permission")])
            # Both package variants must preserve capability and targeted package visibility.
            for manifest in (old,new):
                actions = {x.get(ANDROID + "name") for x in manifest.findall("queries/intent/action")}
                packages = {x.get(ANDROID + "name") for x in manifest.findall("queries/package")}
                self.assertTrue({"com.wazemod.api.action.BIND",
                                 "com.wazemod.api.action.REQUEST_ACCESS"} <= actions)
                self.assertTrue({"com.waze", "com.chisadin.wazemod"} <= packages)
                permissions = {x.get(ANDROID + "name") for x in manifest.findall("uses-permission")}
                self.assertNotIn("android.permission.QUERY_ALL_PACKAGES", permissions)
            for tag in ("activity", "service"):
                old_entries = old.findall("application/" + tag)
                new_entries = new.findall("application/" + tag)
                self.assertEqual(len(old_entries), len(new_entries))
                for before, after in zip(old_entries, new_entries):
                    expected = before.get(ANDROID + "name")
                    if expected.startswith("."):
                        expected = "vn.waydial.app" + expected
                    self.assertEqual(after.get(ANDROID + "name"), expected)
                    self.assertEqual(after.get(ANDROID + "exported"), before.get(ANDROID + "exported"))
    def test_nested_search_click_parameters(self):
        # Host tests don't compile the Android UI. Java forbids shadowing the
        # enclosing search click parameter in its nested sort listener.
        import re
        source = (ROOT / "android/app/src/main/java/vn/waydial/app/MainActivity.java").read_text()
        body = source.split("private void searchDialog()", 1)[1].split("input.setOnEditorActionListener", 1)[0]
        params = dict(re.findall(r"\b(go|sort)\.setOnClickListener\(\s*(\w+)\s*->", body))
        self.assertNotEqual(params["go"], params["sort"])

    def test_reject_invalid_apk(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp) / "bad.apk"
            with zipfile.ZipFile(apk, "w") as z:
                z.writestr("AndroidManifest.xml", b"manifest")
            with self.assertRaises(ValueError):
                verify(apk)

if __name__ == "__main__":
    unittest.main()
