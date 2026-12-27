"""Safety/regression tests for explicit upload and local USB APK installation."""
import os
import pathlib
import shutil
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]


class DevCommandTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.work = pathlib.Path(self.temp.name)
        (self.work / "scripts").mkdir()
        (self.work / "bin").mkdir()
        (self.work / "home").mkdir()
        for name in ("dev.sh", "waze-check.sh"):
            shutil.copy(ROOT / "scripts" / name, self.work / "scripts" / name)
        self.log = self.work / "calls"
        self.env = dict(os.environ, HOME=str(self.work / "home"),
                        PATH=str(self.work / "bin") + ":" + os.environ["PATH"],
                        TEST_LOG=str(self.log),
                        WAYDIAL_ESP_ENV=str(self.work / "not-present"))
        self.env.pop("ANDROID_SERIAL", None)
        self.mock("fuser", "exit 1")
        self.mock("espflash", 'printf "%s\\n" "$*" >> "$TEST_LOG"')
        self.mock("adb", '''
printf '%s | %s\\n' "${ANDROID_SERIAL:-}" "$*" >> "$TEST_LOG"
case "$*" in
  "-d get-state"|"get-state") printf 'device\\n';;
  "-d get-serialno") printf 'TESTUSB\\n';;
  "-d install -r "*) printf 'Success\\n';;
  "shell pm path "*) printf 'package:/data/app/test.apk\\n';;
  "shell dumpsys package "*) printf 'versionName=18\\nversionCode=18\\n';;
  "shell cmd package query-services "*) printf 'com.chisadin.wazemod/.DataService\\n';;
  "shell cmd package query-activities "*) printf 'com.chisadin.wazemod/.AccessActivity\\n';;
esac
''')

    def mock(self, name, script):
        p = self.work / "bin" / name
        p.write_text("#!/bin/bash\n" + script + "\n")
        p.chmod(0o755)

    def run_dev(self, *args):
        return subprocess.run(["bash", str(self.work / "scripts/dev.sh"), *args],
                              env=self.env, cwd=self.work, stdin=subprocess.DEVNULL,
                              capture_output=True, text=True, timeout=10)

    def test_monitor_does_not_reset(self):
        result=self.run_dev("esp-monitor","/dev/null")
        self.assertEqual(result.returncode,0,result.stderr)
        self.assertIn("monitor --no-reset --non-interactive --port /dev/null",self.log.read_text())

    def test_upload_no_stdin_or_erase(self):
        build = self.work / "firmware/.build"
        build.mkdir(parents=True)
        elf = build / "app.elf"
        elf.touch()
        (build / "bootloader.bin").touch()
        (build / "last-elf").write_text(str(elf))
        result = self.run_dev("esp-upload", "/dev/null")
        self.assertEqual(result.returncode, 0, result.stderr)
        calls = self.log.read_text()
        self.assertIn("flash --skip-update-check --port /dev/null --chip esp32s3", calls)
        self.assertIn("--flash-size 16mb", calls)
        self.assertNotIn("erase", calls)
        self.assertNotIn("Type FLASH", result.stdout)

    def test_upload_missing_artifact(self):
        result = self.run_dev("esp-upload", "/dev/null")
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse(self.log.exists())

    def test_upload_busy_port_never_flashes(self):
        self.mock("fuser", "exit 0")
        result = self.run_dev("esp-upload", "/dev/null")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Close serial monitor first", result.stdout)
        self.assertFalse(self.log.exists())

    def test_unauthorized_usb_never_installs(self):
        apk = self.work / "WazeMod.apk"
        apk.touch()
        self.mock("adb", 'printf "%s\\n" "$*" >> "$TEST_LOG"; if [[ "$*" == "-d get-state" ]]; then exit 1; fi')
        result = self.run_dev("waze-install", str(apk))
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("install", self.log.read_text())

    def test_missing_apk_never_calls_adb(self):
        result = self.run_dev("waze-install", str(self.work / "absent.apk"))
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse(self.log.exists())

    def test_usb_install_keeps_existing_apps_and_checks_same_device(self):
        apk = self.work / "Waze Mod.apk"
        apk.touch()
        result = self.run_dev("waze-install", str(apk))
        self.assertEqual(result.returncode, 0, result.stderr)
        calls = self.log.read_text()
        self.assertIn(f"-d install -r {apk}", calls)
        self.assertIn("TESTUSB | shell cmd package query-services", calls)
        self.assertIn("TESTUSB | shell cmd package query-activities", calls)
        self.assertNotIn("uninstall", calls)
        self.assertNotIn("pm clear", calls)


if __name__ == "__main__":
    unittest.main()
