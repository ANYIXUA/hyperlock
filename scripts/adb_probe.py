#!/usr/bin/env python3
"""Collect scoped, read-only Android evidence through a local ADB server."""

import argparse
import json
import os
from pathlib import Path
import re
import shlex
import shutil
import subprocess


TIMEOUT_SECONDS = 8
PACKAGE = r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+"
COMPONENT = rf"(?P<package>{PACKAGE}|android)/(?P<activity>\.?[A-Za-z_][A-Za-z0-9_.$]*)"
SHIZUKU_MANAGER = "moe.shizuku.privileged.api"
PACKAGE_CHECKS = ("home", "theme_manager_candidate", "shizuku_manager")
THEME_NAMESPACES = tuple(
    f"/{partition}/{namespace}"
    for partition in ("system", "system_ext", "product", "vendor", "odm")
    for namespace in ("theme", "themes", "media/theme", "media/themes")
) + ("/data/system/theme", "/data/system/themes")
PROPERTIES = (
    "ro.product.manufacturer",
    "ro.product.model",
    "ro.product.device",
    "ro.build.version.release",
    "ro.build.version.sdk",
    "ro.build.version.incremental",
    "ro.mi.os.version.incremental",
    "ro.mi.os.version.name",
)


def package_arg(value):
    if len(value) <= 255 and re.fullmatch(PACKAGE, value):
        return value
    raise argparse.ArgumentTypeError("expected one exact Android package name")


def transport_arg(value):
    if re.fullmatch(r"[1-9][0-9]{0,18}", value):
        return value
    raise argparse.ArgumentTypeError("expected a positive ADB transport ID")


def theme_dir_arg(value):
    if len(value) <= 512 and re.fullmatch(r"(?:/[A-Za-z0-9_.-]+){2,}", value):
        in_namespace = any(value == root or value.startswith(root + "/") for root in THEME_NAMESPACES)
        if in_namespace and all(segment not in {".", ".."} for segment in value.split("/")[1:]):
            return value
    raise argparse.ArgumentTypeError("expected an absolute path in a supported theme namespace")


def adb_executable():
    executable = "adb.exe" if os.name == "nt" else "adb"
    for name in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        sdk = os.environ.get(name)
        if sdk:
            candidate = Path(sdk) / "platform-tools" / executable
            if candidate.is_file():
                return str(candidate.resolve())
    return shutil.which(executable)


def adb_run(executable, *args):
    env = os.environ.copy()
    # The report is local. Ignore custom server address/port/socket overrides.
    for key in ("ADB_SERVER_SOCKET", "ANDROID_ADB_SERVER_ADDRESS", "ANDROID_ADB_SERVER_PORT"):
        env.pop(key, None)
    try:
        result = subprocess.run(
            [executable, *args],
            capture_output=True,
            encoding="utf-8",
            errors="replace",
            timeout=TIMEOUT_SECONDS,
            env=env,
            check=False,
        )
    except subprocess.TimeoutExpired:
        return "TIMEOUT", ""
    except OSError:
        return "EXEC_FAILED", ""
    if result.returncode != 0:
        return "COMMAND_FAILED", ""
    return "OK", result.stdout.strip()


def parse_devices(stdout):
    lines = stdout.splitlines()
    if not lines or lines[0] != "List of devices attached":
        return None
    devices = []
    for line in lines[1:]:
        fields = line.split()
        if not fields:
            continue
        if len(fields) < 2:
            return None
        state = fields[1]
        if state == "no" and fields[2:3] == ["permissions"]:
            state = "no_permissions"
        if state not in {
            "device", "offline", "unauthorized", "authorizing", "connecting",
            "recovery", "sideload", "bootloader", "no_permissions",
        }:
            state = "unknown"
        transport = next(
            (item.split(":", 1)[1] for item in fields[2:] if re.fullmatch(r"transport_id:[1-9][0-9]{0,18}", item)),
            None,
        )
        devices.append({"transport_id": transport, "state": state})
    return devices


def single_line(stdout, limit=160):
    if stdout and len(stdout) <= limit and stdout.isprintable():
        return stdout
    return None


def read_foreground_user(shell):
    status, stdout = shell("am", "get-current-user")
    if status != "OK":
        return None, status
    if re.fullmatch(r"[0-9]{1,10}", stdout) and int(stdout) <= 2_147_483_647:
        return int(stdout), None
    return None, "USER_OUTPUT_UNRECOGNIZED"


def active_version_name(stdout, package, version_code):
    # dumpsys may show both the active package and an older factory package.
    active = stdout.split("Hidden system packages:", 1)[0]
    sections = re.split(r"(?m)^\s*Package \[([^]\r\n]+)\]\s*\([^\r\n]*\):\s*$", active)
    for name, detail in zip(sections[1::2], sections[2::2]):
        if name != package:
            continue
        code = re.search(r"(?m)^\s*versionCode=(\d+)\b", detail)
        version = re.search(r"(?m)^[ \t]*versionName=([^\r\n]+)", detail)
        if code and code.group(1) == version_code and version and version.group(1) != "null":
            return single_line(version.group(1))
    return None


def read_package(shell, user, package):
    item = {"package": package, "observation": "UNVERIFIED"}
    status, stdout = shell("pm", "list", "packages", "--show-versioncode", "--user", user, package)
    if status != "OK":
        return {**item, "reason": status}
    lines = [line for line in stdout.splitlines() if line.strip()]
    entries = [re.fullmatch(rf"package:({PACKAGE})\s+versionCode:(\d+)", line) for line in lines]
    if not all(entries):
        return {**item, "reason": "PACKAGE_OUTPUT_UNRECOGNIZED"}
    matches = [entry.group(2) for entry in entries if entry.group(1) == package]
    if not matches:
        return {**item, "observation": "NO_EXACT_MATCH"}
    if len(matches) != 1:
        return {**item, "reason": "PACKAGE_MATCH_AMBIGUOUS"}
    version_code = matches[0]
    status, stdout = shell("dumpsys", "package", package)
    version_name = active_version_name(stdout, package, version_code) if status == "OK" else None
    item.update(observation="EXACT_MATCH", version_name=version_name, version_code=version_code)
    if version_name is None:
        item["version_name_error"] = "VERSION_NAME_UNCONFIRMED" if status == "OK" else status
    return item


def read_home(shell, user):
    status, stdout = shell(
        "cmd", "package", "resolve-activity", "--components", "--user", user,
        "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME",
    )
    if status != "OK":
        return {"observation": "UNVERIFIED", "reason": status}
    component = re.fullmatch(COMPONENT, stdout)
    if not component or component.group("package") == "android" or component.group("activity").endswith(
        ("ResolverActivity", "ChooserActivity", "FallbackHome")
    ):
        return {"observation": "UNVERIFIED", "reason": "NO_CONCRETE_HOME"}
    return {**read_package(shell, user, component.group("package")), "component": stdout}


def read_theme_dir(shell, directory):
    if directory is None:
        return {"observation": "NO_CANDIDATE"}

    # Walk from the root, rejecting links before entering each component. Check
    # the physical path and list the held working directory to avoid reopening
    # a candidate path that may have changed since validation.
    parts = " ".join(shlex.quote(segment) for segment in directory.split("/")[1:])
    status, result = shell(
        "cd -P / 2>/dev/null || { printf DIRECTORY_UNCONFIRMED; exit; }; "
        "expected=; "
        f"for part in {parts}; do "
        'if [ -L "./$part" ]; then printf SYMLINK_REFUSED; exit; fi; '
        'if ! cd -P "./$part" 2>/dev/null; then printf DIRECTORY_UNCONFIRMED; exit; fi; '
        'expected="$expected/$part"; '
        'if [ "$(pwd -P 2>/dev/null)" != "$expected" ]; then printf DIRECTORY_UNCONFIRMED; exit; fi; '
        "done; "
        "if [ -r . ] && [ -x . ] && ls -A . >/dev/null 2>&1; "
        "then printf LISTABLE; else printf NOT_LISTABLE; fi"
    )
    if status == "OK" and result in {"DIRECTORY_UNCONFIRMED", "LISTABLE", "NOT_LISTABLE", "SYMLINK_REFUSED"}:
        return {"path": directory, "observation": result}
    reason = "DIRECTORY_OUTPUT_UNRECOGNIZED" if status == "OK" else status
    return {"path": directory, "observation": "UNVERIFIED", "reason": reason}


def collection_completeness(report, directory_requested):
    expected = 1 + len(PROPERTIES) + len(PACKAGE_CHECKS) + int(directory_requested)
    verified = int(report.get("foreground_user_consistency") == "MATCHED")
    verified += sum(value is not None for value in report.get("properties", {}).values())
    for field in PACKAGE_CHECKS:
        item = report.get(field, {})
        verified += item.get("observation") == "NO_EXACT_MATCH" or (
            item.get("observation") == "EXACT_MATCH" and item.get("version_name") is not None
        )
    verified += report.get("theme_directory", {}).get("observation") in {"LISTABLE", "NOT_LISTABLE"}
    state = "NOT_STARTED"
    if "shell_uid" in report:
        state = "COMPLETE" if verified == expected else "PARTIAL"
    return {"state": state, "verified": verified, "unverified": expected - verified,
            "not_requested": int(not directory_requested)}


def collect(args, report):
    executable = args.adb or adb_executable()
    if not executable:
        return 2, "ADB_NOT_FOUND"
    status, stdout = adb_run(executable, "devices", "-l")
    if status != "OK":
        return 2, f"ADB_{status}"
    devices = parse_devices(stdout)
    if devices is None:
        return 2, "ADB_DEVICE_LIST_UNRECOGNIZED"
    report["devices"] = devices
    if not devices:
        return 3, "NO_DEVICE"
    if args.transport_id is None and len(devices) > 1:
        return 3, "SELECT_TRANSPORT"
    selected = [
        device for device in devices if args.transport_id is None or device["transport_id"] == args.transport_id
    ]
    if len(selected) != 1:
        return 3, "TRANSPORT_NOT_FOUND"
    device = selected[0]
    if device["state"] != "device":
        return 3, "DEVICE_NOT_READY"
    transport = device["transport_id"]
    if transport is None:
        return 3, "TRANSPORT_ID_UNAVAILABLE"
    report["selected_transport_id"] = transport

    def shell(*command):
        return adb_run(executable, "-t", transport, "shell", *command)

    if shell("id", "-u") != ("OK", "2000"):
        return 4, "SHELL_IDENTITY_UNVERIFIED"
    report["shell_uid"] = 2000
    start_user, user_error = read_foreground_user(shell)
    if start_user is not None:
        report["foreground_user_at_probe_start"] = start_user
        user = str(start_user)
        package_observations = {
            "home": read_home(shell, user),
            "theme_manager_candidate": read_package(shell, user, args.theme_package),
            "shizuku_manager": read_package(shell, user, SHIZUKU_MANAGER),
        }
    properties = {}
    failures = {}
    for key in PROPERTIES:
        status, value = shell("getprop", key)
        properties[key] = single_line(value) if status == "OK" else None
        if status != "OK":
            failures[key] = status
        elif value and properties[key] is None:
            failures[key] = "PROPERTY_OUTPUT_UNRECOGNIZED"
    if properties["ro.build.version.sdk"] and not re.fullmatch(r"[1-9][0-9]{0,3}", properties["ro.build.version.sdk"]):
        properties["ro.build.version.sdk"] = None
        failures["ro.build.version.sdk"] = "PROPERTY_OUTPUT_UNRECOGNIZED"
    report["properties"] = properties
    report["property_errors"] = failures
    report["theme_directory"] = read_theme_dir(shell, args.theme_dir)

    end_user = None
    if start_user is not None:
        end_user, user_error = read_foreground_user(shell)
    if end_user is not None:
        report["foreground_user_at_probe_end"] = end_user
    if user_error:
        report["foreground_user_error"] = user_error
    if end_user is None:
        consistency = "UNVERIFIED"
    elif end_user != start_user:
        consistency = "CHANGED"
    else:
        consistency = "MATCHED"
    report["foreground_user_consistency"] = consistency
    if consistency == "MATCHED":
        report.update(package_observations)
    else:
        for field in PACKAGE_CHECKS:
            report[field] = {"observation": "UNVERIFIED", "reason": f"FOREGROUND_USER_{consistency}"}

    if consistency != "MATCHED" or not properties["ro.product.model"] or not properties["ro.build.version.sdk"]:
        return 4, "INCOMPLETE"
    return 0, "BASELINE_COLLECTED"


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", help="Path to the host ADB executable")
    parser.add_argument("--transport-id", type=transport_arg, help="Choose a transport ID from a prior run")
    parser.add_argument("--theme-package", type=package_arg, default="com.android.thememanager",
                        help="Exact theme-manager candidate for this ROM")
    parser.add_argument("--theme-dir", type=theme_dir_arg,
                        help="Check a theme namespace directory previously identified from ROM evidence")
    args = parser.parse_args(argv)
    report = {"schema_version": 1, "source": "adb_shell", "shizuku_client_state": "UNVERIFIED"}
    code, outcome = collect(args, report)
    report["outcome"] = outcome
    report["completeness"] = collection_completeness(report, args.theme_dir is not None)
    print(json.dumps(report, indent=2))
    return code


if __name__ == "__main__":
    raise SystemExit(main())
