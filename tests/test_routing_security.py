import hashlib
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

class RoutingSecurity(unittest.TestCase):
    def test_native_directions(self):
        src=Path(__file__).resolve().parents[1]/"android/app/src/main/java/vn/waydial/app"
        activity=(src/"MainActivity.java").read_text()
        self.assertNotIn("www.google.com/maps/dir",activity)
        self.assertNotIn("MapsDirections",activity)
        self.assertIn("service.startDrive()",activity)
        for name in ("DriveApi","MapSource"):
            code=(src/(name+".java")).read_text()
            self.assertIn("NavigationHttps.open",code)
            self.assertIn("SSLException",code)
        tls=(src/"NavigationHttps.java").read_text()
        self.assertNotIn("setHostnameVerifier",tls)
        self.assertNotIn("checkServerTrusted",tls)

    def test_https_scoped_roots(self):
        main = Path(__file__).resolve().parents[1] / "android/app/src/main"
        android = "{http://schemas.android.com/apk/res/android}"
        app = ET.parse(main/"AndroidManifest.xml").find("application")
        self.assertEqual(app.get(android+"networkSecurityConfig"), "@xml/routing_security")
        for folder in ("xml", "xml-v34"):
            xml = ET.parse(main/f"res/{folder}/routing_security.xml")
            self.assertEqual(xml.find("base-config").get("cleartextTrafficPermitted"), "false")
            self.assertIsNone(xml.find("base-config/trust-anchors"))
            if folder=="xml-v34":
                self.assertIsNone(xml.find("domain-config"))
                continue
            config=xml.find("domain-config")
            self.assertEqual({d.text for d in config.findall("domain")},
                {"router.project-osrm.org","routing.openstreetmap.de","valhalla1.openstreetmap.de"})
            self.assertTrue(all(not d.attrib for d in config.findall("domain")))
            self.assertEqual([c.get("src") for c in config.findall("trust-anchors/certificates")],
                ["system","@raw/routing_roots"])
        bundle=(main/"res/raw/routing_roots.pem").read_bytes()
        self.assertEqual(hashlib.sha256(bundle).hexdigest(),
            "668c8c06495794a652c7e7bf02c28e400608823872f9ff090cc90779e2ee9550")
