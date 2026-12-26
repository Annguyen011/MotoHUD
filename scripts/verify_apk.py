#!/usr/bin/env python3
"""Reject truncated/corrupt APKs before copying a debug build to Downloads."""
import argparse
import zipfile
from pathlib import Path

def verify(path: Path) -> None:
    with zipfile.ZipFile(path) as archive:
        if archive.testzip() is not None:
            raise ValueError("APK CRC verification failed")
        names = set(archive.namelist())
        for entry in ("AndroidManifest.xml", "classes.dex", "resources.arsc"):
            if entry not in names or archive.getinfo(entry).file_size == 0:
                raise ValueError(f"APK missing {entry}")
        with archive.open("classes.dex") as dex:
            if not dex.read(8).startswith(b"dex\n"):
                raise ValueError("APK classes.dex has invalid magic")
        if "assets/hanoi.wdh" in names and archive.getinfo("assets/hanoi.wdh").compress_type != zipfile.ZIP_STORED:
            raise ValueError("Offline Hanoi data must be uncompressed for openFd")
    print(f"APK structure OK: {path.stat().st_size:,} bytes")

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=Path)
    verify(parser.parse_args().apk)
