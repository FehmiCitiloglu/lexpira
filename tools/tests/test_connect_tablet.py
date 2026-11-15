"""Exercise the deploy CLI without accessing a real device or Gradle cache."""

import json
import os
from pathlib import Path
import shutil
import signal
import subprocess
import tempfile
import time
import unittest


SCRIPT = Path(__file__).resolve().parents[1] / "connect-tablet.sh"
SERIAL = "adb-R52XA02NSFK-test._adb-tls-connect._tcp"


class ConnectTabletTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="tablet cli ")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name).resolve()
        (self.root / "tools").mkdir()
        shutil.copy2(SCRIPT, self.root / "tools/connect-tablet.sh")
        self.log = self.root / "calls.jsonl"
        self.adb = self.root / "fake-adb"
        self.adb.write_text(
            "#!/usr/bin/env python3\n"
            "import json, os, sys\n"
            "from pathlib import Path\n"
            "root=Path(os.environ['FAKE_ROOT']); args=sys.argv[1:]\n"
            "with (root/'calls.jsonl').open('a') as f: f.write(json.dumps(['adb',*args])+'\\n')\n"
            "if args[:2]==['devices','-l']:\n"
            " print('List of devices attached')\n"
            f" print('{SERIAL} device model:SM_X920')\n"
            " print('emulator-5554 device model:Pixel')\n"
            "elif args[0]=='connect': print('connected to '+args[1])\n"
            "elif args[0]=='-s':\n"
            " if args[2:]==['shell','getprop','ro.serialno']:\n"
            "  key='HARDWARE_AFTER_BUILD' if (root/'built').exists() and os.environ.get('HARDWARE_AFTER_BUILD') else 'HARDWARE_SERIAL'\n"
            "  print(os.environ.get(key,'R52XA02NSFK'))\n"
            " elif args[2:]==['get-state']:\n"
            "  if os.environ.get('DROP_AFTER_BUILD') and (root/'built').exists() and not (root/'reconnected').exists():\n"
            "   (root/'reconnected').touch(); sys.exit(1)\n"
            "  print('device')\n"
            " elif args[2]=='install':\n"
            "  if os.environ.get('INSTALL_FAIL'): print('Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]'); sys.exit(1)\n"
            "  print('Success')\n"
        )
        self.adb.chmod(0o755)
        gradle = self.root / "gradlew"
        gradle.write_text(
            "#!/usr/bin/env python3\n"
            "import json, os, sys\n"
            "from pathlib import Path\n"
            "root=Path(os.environ['FAKE_ROOT'])\n"
            "with (root/'calls.jsonl').open('a') as f: f.write(json.dumps(['gradle',str(Path.cwd()),*sys.argv[1:]])+'\\n')\n"
            "if os.environ.get('BUILD_FAIL'): sys.exit(1)\n"
            "(root/'built').touch()\n"
            "if not os.environ.get('MISSING_APK'):\n"
            " apk=root/'app/build/outputs/apk/debug/app-debug.apk'\n"
            " apk.parent.mkdir(parents=True,exist_ok=True); apk.write_text('test apk')\n"
        )
        gradle.chmod(0o755)

    def environment(self, **extra):
        return dict(os.environ, ADB=str(self.adb), TABLET_SERIAL="R52XA02NSFK",
                    FAKE_ROOT=str(self.root), **extra)

    def calls(self):
        return [json.loads(line) for line in self.log.read_text().splitlines()] if self.log.exists() else []

    def run_cli(self, *args, **extra):
        return subprocess.run(
            ["bash", str(self.root / "tools/connect-tablet.sh"), *args],
            cwd="/", env=self.environment(**extra), capture_output=True,
            text=True, timeout=10,
        )

    def assert_no_install(self):
        self.assertFalse(any(call[0] == "adb" and "install" in call for call in self.calls()))

    def test_plain_connection_does_not_build_or_install(self):
        result = self.run_cli()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertFalse(any(call[0] == "gradle" for call in self.calls()))
        self.assert_no_install()

    def test_install_builds_at_project_root_and_targets_only_tablet(self):
        result = self.run_cli("--install")
        self.assertEqual(result.returncode, 0, result.stderr)
        calls = self.calls()
        build = ["gradle", str(self.root), ":app:assembleDebug", "--console=plain"]
        install = ["adb", "-s", SERIAL, "install", "-r", str(self.root / "app/build/outputs/apk/debug/app-debug.apk")]
        self.assertIn(build, calls)
        self.assertIn(install, calls)
        self.assertLess(calls.index(build), calls.index(install))

    def test_manual_address_and_flag_work_in_either_order(self):
        for args in (("--install", "192.168.1.22:34879"), ("34879", "--install")):
            with self.subTest(args=args):
                self.log.unlink(missing_ok=True)
                result = self.run_cli(*args)
                self.assertEqual(result.returncode, 0, result.stderr)
                installs = [call for call in self.calls() if "install" in call]
                self.assertEqual(installs[0][1:4], ["-s", "192.168.1.22:34879", "install"])

    def test_failed_build_never_installs_even_if_old_apk_exists(self):
        apk = self.root / "app/build/outputs/apk/debug/app-debug.apk"
        apk.parent.mkdir(parents=True)
        apk.write_text("old apk")
        result = self.run_cli("--install", BUILD_FAIL="1")
        self.assertNotEqual(result.returncode, 0)
        self.assert_no_install()

    def test_missing_apk_never_installs(self):
        result = self.run_cli("--install", MISSING_APK="1")
        self.assertNotEqual(result.returncode, 0)
        self.assert_no_install()

    def test_wrong_hardware_serial_stops_before_build(self):
        result = self.run_cli("--install", HARDWARE_SERIAL="OTHER-TABLET")
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse(any(call[0] == "gradle" for call in self.calls()))
        self.assert_no_install()

    def test_reconnects_after_build_before_installing(self):
        result = self.run_cli("--install", DROP_AFTER_BUILD="1")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("yeniden aranıyor", result.stdout)
        self.assertTrue(any("install" in call for call in self.calls()))

    def test_changed_device_after_build_is_not_installed(self):
        result = self.run_cli("--install", HARDWARE_AFTER_BUILD="OTHER-TABLET")
        self.assertNotEqual(result.returncode, 0)
        self.assertTrue(any(call[0] == "gradle" for call in self.calls()))
        self.assert_no_install()

    def test_install_failure_is_reported(self):
        result = self.run_cli("--install", INSTALL_FAIL="1")
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("debug sürümü tablete yüklendi", result.stdout)

    def test_pair_and_install_are_rejected_before_accessing_adb(self):
        result = self.run_cli("--pair", "--install", "34879")
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.calls(), [])

    def test_watch_installs_once_across_poll_cycles(self):
        # Replace only sleep, allowing several watch cycles without a long test.
        bin_dir = self.root / "bin"
        bin_dir.mkdir()
        sleep = bin_dir / "sleep"
        sleep.write_text("#!/bin/sh\nexec /bin/sleep 0.05\n")
        sleep.chmod(0o755)
        process = subprocess.Popen(
            ["bash", str(self.root / "tools/connect-tablet.sh"), "--watch", "--install"],
            env=self.environment(PATH=str(bin_dir) + os.pathsep + os.environ["PATH"]),
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True,
        )
        try:
            deadline = time.monotonic() + 5
            while time.monotonic() < deadline:
                calls = self.calls()
                if sum(call[:3] == ["adb", "devices", "-l"] for call in calls) >= 4:
                    break
                time.sleep(0.05)
            self.assertIsNone(process.poll())
            self.assertGreaterEqual(sum(call[:3] == ["adb", "devices", "-l"] for call in self.calls()), 4)
        finally:
            if process.poll() is None:
                os.killpg(process.pid, signal.SIGTERM)
            process.wait(timeout=3)
        self.assertEqual(sum(call[0] == "gradle" for call in self.calls()), 1)
        self.assertEqual(sum(call[0] == "adb" and "install" in call for call in self.calls()), 1)


if __name__ == "__main__":
    unittest.main()
