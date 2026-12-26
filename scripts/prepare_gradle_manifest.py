#!/usr/bin/env python3
"""Generate the alternative Android Gradle manifest without altering the SDK build."""
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"
ET.register_namespace("android", ANDROID)

def prepare(source: Path, destination: Path) -> None:
    tree = ET.parse(source)
    root = tree.getroot()
    package = root.attrib.pop("package")
    if package != "vn.waydial.app":
        raise ValueError("Unexpected upstream Android namespace")
    for attr in ("versionCode", "versionName"):
        root.attrib.pop(ANDROID + attr, None)
    sdk = root.find("uses-sdk")
    if sdk is None or sdk.get(ANDROID + "minSdkVersion") != "26" or sdk.get(ANDROID + "targetSdkVersion") != "34":
        raise ValueError("Android SDK constraints changed; review Gradle settings")
    root.remove(sdk)
    application = root.find("application")
    if application is None:
        raise ValueError("Manifest has no application")
    application.set(ANDROID + "label", "WayDial LCD147 Gradle")
    for child in application.iter():
        if child.tag not in {"activity", "service", "receiver", "provider", "activity-alias"}:
            continue
        for attr in ("name", "targetActivity"):
            key = ANDROID + attr
            value = child.get(key)
            if value:
                if value.startswith("."):
                    child.set(key, package + value)
                elif "." not in value:
                    child.set(key, package + "." + value)
    destination.parent.mkdir(parents=True, exist_ok=True)
    tree.write(destination, encoding="utf-8", xml_declaration=True)

if __name__ == "__main__":
    prepare(ROOT / "android/app/src/main/AndroidManifest.xml",
            ROOT / "android/.build/gradle/AndroidManifest.xml")
