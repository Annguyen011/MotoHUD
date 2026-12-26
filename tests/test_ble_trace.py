"""Test the trace utility without any Android or ESP32 device."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]


class BleTraceTests(unittest.TestCase):
    def test_read_only_capture_and_redaction(self):
        with tempfile.TemporaryDirectory() as tmp:
            home = Path(tmp)
            bindir = home / "bin"
            bindir.mkdir()
            def stub(name, text):
                file = bindir / name
                file.write_text("#!/bin/bash\nset -eu\n" + text + "\n")
                file.chmod(0o700)
            stub("fuser", "exit 1")
            stub("adb", """
case "$1" in
get-state) echo device ;;
shell) [[ "$2" = dumpsys && "$3" = package ]]; printf 'versionCode=18\nversionName=0.8.2-motohud\n' ;;
logcat) [[ " $* " = *" -T 1 "* && " $* " != *" -c "* ]]; echo 'WayDialBle: GATT disconnected, status=19 28:84:85:88:1E:3A' ;;
*) exit 99 ;;
esac
""")
            stub("espflash", """
[[ "$1" = monitor ]]
if [[ "$2" = --help ]]; then echo '--no-reset --non-interactive'; exit; fi
[[ " $* " = *" --no-reset "* && " $* " = *" --non-interactive "* ]]
echo 'BLE Service Changed confirmation timeout'
echo 'BLE peer disconnected reason=0x216 duration=30001ms nav=35 service_timeout=true'
echo 'BLE passkey 123456'
echo 'raw location should never be in report'
""")
            env = os.environ.copy()
            env.update(HOME=str(home), PATH=f"{bindir}:{env['PATH']}")
            result = subprocess.run(["bash", str(ROOT / "scripts/ble-trace.sh"), "/dev/null", "1"],
                                    env=env, capture_output=True, text=True, timeout=15)
            self.assertEqual(result.returncode, 0, result.stderr)
            summary, = (home / "Downloads").glob("motohud-ble-*/summary.txt")
            report = summary.read_text()
            self.assertIn("versionName=0.8.2", report)
            self.assertIn("status=19 [MAC]", report)
            self.assertIn("Service Changed confirmation timeout", report)
            self.assertIn("duration=30001ms", report)
            self.assertNotIn("28:84:85:88:1E:3A", report)
            self.assertNotIn("123456", report)
            self.assertNotIn("raw location", report)
            self.assertEqual(summary.stat().st_mode & 0o777, 0o600)
            self.assertEqual(summary.parent.stat().st_mode & 0o777, 0o700)


if __name__ == "__main__":
    unittest.main()
