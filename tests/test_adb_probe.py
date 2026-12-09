import contextlib
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import unittest
from unittest.mock import patch

SCRIPT_DIR = Path(__file__).resolve().parents[1] / "scripts"
HEADER = "List of devices attached\n"
READY = "PRIVATE-SERIAL device model:Xiaomi_15 transport_id:7\n"
SHELL = ("-t", "7", "shell")


def output(stdout="", code=0, stderr=""):
    return subprocess.CompletedProcess([], code, stdout, stderr)


class AdbProbeTests(unittest.TestCase):
    def setUp(self):
        self.assertTrue((SCRIPT_DIR / "adb_probe.py").is_file(), "ADB probe entrypoint is missing")
        sys.path.insert(0, str(SCRIPT_DIR))
        self.addCleanup(sys.path.remove, str(SCRIPT_DIR))
        import adb_probe

        self.probe = adb_probe
        self.responses = {("devices", "-l"): output(HEADER + READY)}
        self.shell = {
            ("id", "-u"): output("2000\n"),
            ("am", "get-current-user"): output("10\n"),
            ("getprop", "ro.product.model"): output("Xiaomi 15\n"),
            ("getprop", "ro.build.version.sdk"): output("37\n"),
            ("getprop", "ro.mi.os.version.incremental"): output("OS4.0.1.0.TEST\n"),
            ("cmd", "package", "resolve-activity", "--components", "--user", "10", "-a",
             "android.intent.action.MAIN", "-c", "android.intent.category.HOME"):
                output("com.miui.home/.Launcher\n"),
        }
        self.commands = []

    def fake(self, argv, **kwargs):
        self.assertEqual(argv[0], "adb-test")
        self.assertNotIn("-H", argv)
        self.assertNotIn("ADB_SERVER_SOCKET", kwargs["env"])
        self.assertNotIn("ANDROID_ADB_SERVER_ADDRESS", kwargs["env"])
        self.assertNotIn("ANDROID_ADB_SERVER_PORT", kwargs["env"])
        self.assertFalse(kwargs.get("shell", False))
        self.assertIsNotNone(kwargs.get("timeout"))
        key = tuple(argv[1:])
        self.commands.append(key)
        if key[:3] == SHELL:
            command = key[3:]
            if command[:3] == ("pm", "list", "packages"):
                package = command[-1]
                self.assertEqual(command[3:6], ("--show-versioncode", "--user", "10"))
                if package == "moe.shizuku.privileged.api":
                    return output(f"package:{package}.other versionCode:42\n")
                return output(f"package:{package} versionCode:42\n")
            if command[:2] == ("dumpsys", "package"):
                package = command[-1]
                return output(f"Packages:\n  Package [{package}] (abc):\n"
                              "    versionCode=42 minSdk=23 targetSdk=35\n"
                              "    versionName=4.2\n"
                              "Hidden system packages:\n"
                              f"  Package [{package}] (old):\n"
                              "    versionCode=3 minSdk=23 targetSdk=35\n"
                              "    versionName=old\n")
            if command[0].startswith("if "):
                return output("NOT_LISTABLE\n")
            return self.shell.get(command, output())
        response = self.responses[key]
        if isinstance(response, Exception):
            raise response
        return response

    def run_probe(self, *args):
        report = io.StringIO()
        server_env = {
            "ADB_SERVER_SOCKET": "tcp:example.invalid:5037",
            "ANDROID_ADB_SERVER_ADDRESS": "example.invalid",
            "ANDROID_ADB_SERVER_PORT": "5038",
        }
        with (
            patch.dict(os.environ, server_env),
            patch.object(self.probe.subprocess, "run", side_effect=self.fake),
            contextlib.redirect_stdout(report),
        ):
            code = self.probe.main(["--adb", "adb-test", *args])
        raw = report.getvalue()
        self.assertNotIn("PRIVATE-SERIAL", raw)
        return code, json.loads(raw)

    def test_empty_list(self):
        self.responses[("devices", "-l")] = output(HEADER)
        code, report = self.run_probe()
        self.assertEqual((code, report["outcome"]), (3, "NO_DEVICE"))
        self.assertEqual(self.commands, [("devices", "-l")])

    def test_unauthorized_and_offline_do_not_invoke_shell(self):
        for state in ("offline", "unauthorized"):
            with self.subTest(state=state):
                self.commands.clear()
                self.responses[("devices", "-l")] = output(HEADER + f"PRIVATE-SERIAL {state} transport_id:7\n")
                code, report = self.run_probe()
                self.assertEqual((code, report["outcome"]), (3, "DEVICE_NOT_READY"))
                self.assertEqual(report["devices"][0]["state"], state)
                self.assertEqual(self.commands, [("devices", "-l")])

    def test_multiple_devices_require_selection(self):
        self.responses[("devices", "-l")] = output(HEADER + READY + "OTHER device transport_id:8\n")
        self.assertEqual(self.run_probe()[1]["outcome"], "SELECT_TRANSPORT")
        self.assertEqual(self.commands, [("devices", "-l")])
        self.assertEqual(self.run_probe("--transport-id", "7")[0], 0)

    def test_wrong_transport(self):
        self.assertEqual(self.run_probe("--transport-id", "8")[1]["outcome"], "TRANSPORT_NOT_FOUND")

    def test_adb_timeout(self):
        self.responses[("devices", "-l")] = subprocess.TimeoutExpired(["adb"], 8)
        self.assertEqual(self.run_probe()[1]["outcome"], "ADB_TIMEOUT")

    def test_adb_failure_does_not_disclose_raw_stderr(self):
        self.responses[("devices", "-l")] = output(code=1, stderr="PRIVATE-SERIAL")
        self.assertEqual(self.run_probe()[1]["outcome"], "ADB_COMMAND_FAILED")

    def test_root_shell_uid_is_refused(self):
        self.shell[("id", "-u")] = output("0\n")
        self.assertEqual(self.run_probe()[1]["outcome"], "SHELL_IDENTITY_UNVERIFIED")
        self.assertEqual(self.commands, [("devices", "-l"), SHELL + ("id", "-u")])

    def test_metadata_and_exact_match(self):
        code, report = self.run_probe()
        self.assertEqual(code, 0)
        self.assertEqual(report["properties"]["ro.build.version.sdk"], "37")
        self.assertEqual(report["home"]["version_name"], "4.2")
        self.assertEqual(report["theme_manager_candidate"]["version_code"], "42")
        self.assertEqual(report["shizuku_manager"]["observation"], "NO_EXACT_MATCH")
        self.assertEqual(report["shizuku_client_state"], "UNVERIFIED")
        self.assertEqual(report["theme_directory"]["observation"], "NO_CANDIDATE")

    def test_android_resolver_is_not_home(self):
        command = next(item for item in self.shell if item[:3] == ("cmd", "package", "resolve-activity"))
        self.shell[command] = output("android/com.android.internal.app.ResolverActivity\n")
        self.assertEqual(self.run_probe()[1]["home"]["observation"], "UNVERIFIED")

    def test_unknown_foreground_user_skips_package_queries(self):
        self.shell[("am", "get-current-user")] = output("Permission denial", code=1)
        code, report = self.run_probe()
        self.assertEqual((code, report["outcome"]), (4, "INCOMPLETE"))
        self.assertFalse(any(item[3:4] in (("pm",), ("cmd",), ("dumpsys",)) for item in self.commands))

    def test_permission_denied_directory_is_not_marked_missing(self):
        code, report = self.run_probe("--theme-dir", "/product/media/theme/default")
        self.assertEqual(code, 0)
        self.assertEqual(report["theme_directory"]["observation"], "NOT_LISTABLE")
        self.assertTrue(any(item[3:4] and item[3].startswith("if ") for item in self.commands))

    def test_unsafe_inputs_are_rejected_before_any_adb_call(self):
        for args in (
            ("--theme-dir", "/product/theme/../default"),
            ("--theme-dir", "/product/theme/a;id"),
            ("--theme-dir", "/data/data/com.example/theme"),
            ("--theme-dir", "/product/theme//default"),
            ("--theme-package", "a.b;id"),
            ("--transport-id", "2;id"),
        ):
            with self.subTest(args=args), contextlib.redirect_stderr(io.StringIO()):
                with self.assertRaises(SystemExit) as result:
                    self.probe.main(list(args))
                self.assertEqual(result.exception.code, 2)
        self.assertEqual(self.commands, [])


if __name__ == "__main__":
    unittest.main()
