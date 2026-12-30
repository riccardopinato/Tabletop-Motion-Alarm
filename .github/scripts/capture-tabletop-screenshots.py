#!/usr/bin/env python3
"""Real raw emulator screenshots only; no signing, alarm activation or personal data."""
import hashlib
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import time
import uuid
import xml.etree.ElementTree as ET
import zlib

PACKAGE = "com.riccardopinato.tabletopalarm"
ACTIVITY = re.compile(re.escape(PACKAGE) + r"/(?:\.MainActivity|" + re.escape(PACKAGE) + r"\.MainActivity)(?=\s|\}|$)")
APK = Path("app/build/outputs/apk/debug/app-debug.apk")
LABELS = {
    "it": {
        "skip": "Salta", "inactive": "Allarme non attivo",
        "events": "Eventi", "empty": "Nessun evento",
        "profile": "Profilo", "security": "Profilo e sicurezza",
    },
    "en": {
        "skip": "Skip", "inactive": "Alarm inactive",
        "events": "Events", "empty": "No events",
        "profile": "Profile", "security": "Profile and security",
    },
}


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def command(*args, timeout=30):
    return subprocess.check_output(args, timeout=timeout, stderr=subprocess.PIPE)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def png_dimensions(data):
    require(data.startswith(b"\x89PNG\r\n\x1a\n"), "Screenshot is not PNG")
    offset, shape, has_data = 8, None, False
    while offset + 12 <= len(data):
        size = struct.unpack_from(">I", data, offset)[0]
        end = offset + 12 + size
        require(end <= len(data), "Truncated PNG chunk")
        tag = data[offset + 4:offset + 8]
        payload = data[offset + 8:end - 4]
        crc = struct.unpack_from(">I", data, end - 4)[0]
        require(zlib.crc32(tag + payload) & 0xFFFFFFFF == crc, "Invalid PNG CRC")
        if tag == b"IHDR":
            require(offset == 8 and size == 13, "Invalid PNG header")
            width, height, depth, color_type, compression, filtering, interlace = struct.unpack(">IIBBBBB", payload)
            require(320 <= width < height <= 3840 and height / width <= 2.3, "Unsupported portrait screenshot dimensions/aspect")
            require(depth == 8 and color_type in (2, 6), "Expected raw RGB/RGBA screenshot")
            require(compression == 0 and filtering == 0 and interlace == 0, "Unexpected PNG layout")
            shape = (width, height, "RGBA" if color_type == 6 else "RGB")
        elif tag == b"IDAT":
            has_data = True
        elif tag == b"IEND":
            require(size == 0 and end == len(data), "Unexpected PNG ending")
            require(shape and has_data, "Invalid screenshot")
            return shape
        offset = end
    raise RuntimeError("Missing IEND")


def matching_nodes(root, label):
    return [
        node for node in root.iter("node")
        if node.get("package") == PACKAGE
        and node.get("text") == label
        and node.get("enabled") == "true"
    ]


def node_bounds(node):
    bounds = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    require(bounds, "Missing bounds")
    x1, y1, x2, y2 = map(int, bounds.groups())
    require(x1 < x2 and y1 < y2, "Empty node bounds")
    return x1, y1, x2, y2


def exact_foreground(activity_dump):
    # Android API 35 reports topResumedActivity=... or mResumedActivity: ...
    # Multiple resumed records are accepted only if all describe our activity.
    records = [
        line for line in activity_dump.splitlines()
        if re.search(r"\b(?:topResumedActivity|mResumedActivity)\s*[:=]", line)
        and "ActivityRecord{" in line
    ]
    return bool(records) and all(ACTIVITY.search(line) for line in records)


def expected_identity(gradle_source):
    def one(pattern):
        values = re.findall(pattern, gradle_source, re.MULTILINE)
        require(len(values) == 1, "Missing or ambiguous source app identity")
        return values[0]
    package = one(r'^\s*applicationId\s*=\s*"([^"]+)"\s*$')
    code = int(one(r"^\s*versionCode\s*=\s*(\d+)\s*$"))
    name = one(r'^\s*versionName\s*=\s*"([^"]+)"\s*$')
    require(package == PACKAGE, "Unexpected source package")
    return code, name


def verified_debug_digest(cert_info):
    # AOSP apksigner renamed signer labels for newer signature schemes.
    # Count every certificate record first; do not silently ignore unknown
    # or additional labels (rotation, hybrid signers, source stamps).
    certs = re.findall(r"^([^\r\n]+) certificate SHA-256 digest:[ \t]*([^\r\n]*)$", cert_info, re.MULTILINE)
    dns = re.findall(r"^([^\r\n]+) certificate DN:[ \t]*([^\r\n]*)$", cert_info, re.MULTILINE)
    require(len(certs) == 1 and len(dns) == 1, "Expected exactly one certificate digest and DN")
    signer, fingerprint = certs[0]
    dn_signer, dn = dns[0]
    single_signer_label = (
        r"(?:Signer #1|V[12] Signer:|"
        r"V3\.0 Signer:(?: \(minSdkVersion=\d+, maxSdkVersion=\d+\))?)"
    )
    require(signer == dn_signer and re.fullmatch(single_signer_label, signer),
            "Unsupported or inconsistent APK signer label")
    require(re.fullmatch(r"[0-9a-fA-F]{64}", fingerprint.strip()), "Invalid APK certificate digest")
    require(re.search(r"(?:^|,\s*)CN=Android Debug(?:,|$)", dn), "Expected only ephemeral Android debug signer")
    return fingerprint.strip().lower()

def verify_badging(badging, expected):
    observed = re.findall(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging, re.MULTILINE)
    require(len(observed) == 1 and observed[0][0] == PACKAGE and (int(observed[0][1]), observed[0][2]) == expected,
            "APK manifest differs from exact source identity")


def verified_apk_identity(apk, expected):
    sdk = Path(os.environ["ANDROID_HOME"]) / "build-tools"
    tools = [
        (tuple(map(int, path.name.split("."))), path)
        for path in sdk.iterdir()
        if re.fullmatch(r"\d+\.\d+\.\d+", path.name)
        and (path / "apksigner").is_file() and (path / "aapt2").is_file()
    ]
    require(tools, "Installed official Android build-tools not found")
    _, build_tools = max(tools)
    cert_info = command(str(build_tools / "apksigner"), "verify", "--print-certs", str(apk)).decode()
    cert_sha256 = verified_debug_digest(cert_info)
    badging = command(str(build_tools / "aapt2"), "dump", "badging", str(apk)).decode()
    verify_badging(badging, expected)
    return cert_sha256


def main():
    source_sha = os.environ["TABLETOP_SOURCE_SHA"]
    workflow_sha = os.environ["WORKFLOW_SHA"]
    event_sha = os.environ["GITHUB_SHA"]
    require(re.fullmatch(r"[0-9a-f]{40}", source_sha), "Invalid source SHA")
    require(re.fullmatch(r"[0-9a-f]{40}", workflow_sha) and workflow_sha == os.environ["GITHUB_WORKFLOW_SHA"],
            "Workflow SHA mismatch")
    require(re.fullmatch(r"[0-9a-f]{40}", event_sha), "Invalid event SHA")
    event_name = os.environ["GITHUB_EVENT_NAME"]
    require(event_name in ("workflow_dispatch", "pull_request"), "Unexpected workflow event")
    if event_name == "workflow_dispatch":
        require(source_sha == workflow_sha == event_sha and os.environ["GITHUB_REF"] == "refs/heads/main",
                "Manual main source/workflow/event SHA mismatch")
    require(command("git", "rev-parse", "HEAD").decode().strip() == source_sha, "Checkout mismatch")
    require(APK.is_file(), "Missing same-job APK")
    apk_sha256 = digest(APK.read_bytes())
    expected = expected_identity(Path("app/build.gradle.kts").read_text(encoding="utf-8"))
    debug_cert_sha256 = verified_apk_identity(APK, expected)
    lines = command("adb", "devices").decode().splitlines()[1:]
    devices = [line.split() for line in lines if line.strip()]
    require(len(devices) == 1 and len(devices[0]) == 2 and devices[0][0].startswith("emulator-") and devices[0][1] == "device",
            "A single fresh emulator is required")
    serial = devices[0][0]

    def adb(*args, timeout=30):
        return command("adb", "-s", serial, *args, timeout=timeout)

    def shell(*args, timeout=30):
        return adb("shell", *args, timeout=timeout).decode().strip()

    def is_foreground():
        return exact_foreground(shell("dumpsys", "activity", "activities"))

    def hierarchy():
        # Unique dump path each time; keep raw hierarchy off the artifact.
        # Fail closed if our exact Activity is no longer resumed.
        require(is_foreground(), "Expected Tabletop MainActivity foreground")
        remote_dump = "/data/local/tmp/tabletop-evidence-" + uuid.uuid4().hex + ".xml"
        try:
            shell("uiautomator", "dump", remote_dump, timeout=25)
            xml = shell("cat", remote_dump)
            require(is_foreground(), "Foreground changed during UI dump")
            return ET.fromstring(xml)
        finally:
            shell("rm", "-f", remote_dump)

    def wait_match(predicate, label):
        deadline = time.monotonic() + 60
        while time.monotonic() < deadline:
            try:
                root = hierarchy()
                result = predicate(root)
                if result is not None:
                    return result
            except (subprocess.CalledProcessError, subprocess.TimeoutExpired, ET.ParseError):
                pass
            time.sleep(1)
        raise RuntimeError("Expected app screen not observed: " + label)

    def wait_labels(labels):
        return wait_match(lambda root: root if all(matching_nodes(root, label) for label in labels) else None,
                          " / ".join(labels))

    def tap_text(label):
        def unique_click(root):
            nodes = matching_nodes(root, label)
            if len(nodes) != 1:
                return None
            node_bounds(nodes[0])
            return nodes[0]
        node = wait_match(unique_click, label)
        x1, y1, x2, y2 = node_bounds(node)
        shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))

    # New ephemeral emulator; do not install if package already exists.
    require("package:" + PACKAGE not in shell("pm", "list", "packages", PACKAGE).splitlines(), "Package already installed")
    require("Success" in adb("install", str(APK), timeout=90).decode(), "APK installation failed")
    launched = shell("am", "start", "-W", "-n", PACKAGE + "/.MainActivity")
    require(re.search(r"(?m)^Status:\s*ok\s*$", launched)
            and any(ACTIVITY.search(line) for line in launched.splitlines() if line.startswith("Activity:")),
            "MainActivity launch did not report success")
    package_dump = shell("dumpsys", "package", PACKAGE)
    code = re.search(r"\bversionCode=(\d+)\b", package_dump)
    name = re.search(r"\bversionName=([^\r\n]+)", package_dump)
    require(code and name and (int(code.group(1)), name.group(1).strip()) == expected,
            "Installed version differs from exact source/APK identity")
    language = wait_match(
        lambda root: next((lang for lang, labels in LABELS.items() if matching_nodes(root, labels["skip"])), None),
        "onboarding Skip/Salta")
    labels = LABELS[language]
    tap_text(labels["skip"])

    out = Path(os.environ["RUNNER_TEMP"]) / "tabletop-visual-evidence"
    out.mkdir(exist_ok=False)
    images = []
    first_hashes = set()

    def capture(screen, basename, expected, state):
        wait_labels(expected)
        require(is_foreground(), "Foreground changed before screenshot")
        data = adb("exec-out", "screencap", "-p")
        require(is_foreground(), "Foreground changed during screenshot")
        width, height, color_format = png_dimensions(data)
        require(len(data) <= 8 * 1024 * 1024, "Unexpected screenshot size")
        sha256 = digest(data)
        require(sha256 not in first_hashes, "Duplicate screenshot bytes")
        # Re-observe the expected UI after capture; fail closed if a popup or
        # transition appears. No image editing, cropping or generated pixels.
        after = hierarchy()
        require(all(matching_nodes(after, label) for label in expected), "UI changed during screenshot")
        first_hashes.add(sha256)
        (out / basename).write_bytes(data)
        images.append({"screen_id": screen, "state": state, "file": basename,
                       "width_px": width, "height_px": height, "sha256": sha256,
                       "png_color_format": color_format, "raw_alpha_channel_present": color_format == "RGBA",
                       "expected_ui_labels": expected, "visual_review": "NOT_VERIFIED", "store_asset_ready": False})

    capture("alarm", "01-alarm-inactive.png", ["Motion Alarm", labels["inactive"]],
            "fresh install, onboarding skipped through actual UI, alarm inactive, no PIN")
    tap_text(labels["events"])
    capture("events", "02-events-empty.png", [labels["empty"]],
            "fresh local history empty; no fabricated events")
    tap_text(labels["profile"])
    capture("profile", "03-profile-security.png", [labels["security"]],
            "fresh profile, settings unchanged, no PIN or admin grant")

    require(len(images) == 3, "Missing screenshot")
    release = {
        "app": "Tabletop Motion Alarm", "target_repo": os.environ["GITHUB_REPOSITORY"],
        "source_sha": source_sha, "source_branch_or_pr": os.environ["GITHUB_REF"],
        "workflow_sha": workflow_sha, "github_event_sha": event_sha,
        "package": PACKAGE, "version_code": int(code.group(1)), "version_name": name.group(1).strip(),
        "apk_sha256_ephemeral_debug": apk_sha256, "apk_debug_certificate_sha256": debug_cert_sha256,
        "artifact_scope": "CI_DEBUG_SCREENSHOT_ONLY",
        "platform": "Android emulator", "device_model": shell("getprop", "ro.product.model"),
        "android_api": shell("getprop", "ro.build.version.sdk"),
        "viewport": shell("wm", "size"), "density": shell("wm", "density"),
        "font_scale": shell("settings", "get", "system", "font_scale"),
        "ui_locale": language, "os_night_mode": shell("cmd", "uimode", "night"),
        "fixture": "clean emulator without account or app data; no sensor/FGS activation, no PIN, no permission grants",
        "test_run_url": f"{os.environ['GITHUB_SERVER_URL']}/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{os.environ['GITHUB_RUN_ID']}",
        "approved_design_ref": None, "images": images, "runtime_gate": "CAPTURED",
        "physical_gate": "NOT_VERIFIED", "reviewer_decision": "PENDING",
        "store_ready": False, "notes": "Synthetic emulator visual evidence only; not commercial, physical or Play listing acceptance.",
    }
    (out / "manifest.json").write_text(json.dumps(release, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("CAPTURED 3 real emulator screenshots; independent visual review required.")


def self_test():
    # Synthetic byte/XML fixtures exercise validators only. These are never
    # written to the evidence directory or labeled as screenshots.
    def chunk(tag, payload):
        return struct.pack(">I", len(payload)) + tag + payload + struct.pack(">I", zlib.crc32(tag + payload) & 0xFFFFFFFF)
    def fixture(width, height, color_type):
        components = 4 if color_type == 6 else 3
        header = struct.pack(">IIBBBBB", width, height, 8, color_type, 0, 0, 0)
        pixels = zlib.compress((b"\0" * (1 + width * components)) * height)
        return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", pixels) + chunk(b"IEND", b"")
    sample = fixture(320, 640, 2)
    require(png_dimensions(sample) == (320, 640, "RGB"), "Synthetic valid RGB PNG rejected")
    require(png_dimensions(fixture(320, 640, 6)) == (320, 640, "RGBA"), "Synthetic valid RGBA PNG rejected")
    for broken in (sample[:-1], sample[:-1] + bytes([sample[-1] ^ 1]), b"not png",
                   fixture(319, 640, 2), fixture(320, 737, 2), fixture(640, 320, 2)):
        try:
            png_dimensions(broken)
        except RuntimeError:
            continue
        raise RuntimeError("Bad PNG accepted")
    short_top = "topResumedActivity=ActivityRecord{abc u0 " + PACKAGE + "/.MainActivity t1}"
    full_top = "mResumedActivity: ActivityRecord{abc u0 " + PACKAGE + "/" + PACKAGE + ".MainActivity t1}"
    other_top = "topResumedActivity=ActivityRecord{abc u0 other/.Activity t1}"
    require(exact_foreground(short_top) and exact_foreground(full_top) and exact_foreground(short_top + "\n" + full_top),
            "Exact foreground fixtures failed")
    require(not exact_foreground("") and not exact_foreground(other_top)
            and not exact_foreground(short_top + "\n" + other_top), "Non-Tabletop foreground accepted")
    synthetic_gradle = 'applicationId = "' + PACKAGE + '"\nversionCode = 8\nversionName = "1.0.0"\n'
    require(expected_identity(synthetic_gradle) == (8, "1.0.0"), "Source identity fixture failed")
    try:
        expected_identity(synthetic_gradle + "versionCode = 9\n")
    except RuntimeError:
        pass
    else:
        raise RuntimeError("Ambiguous source version accepted")
    cert_fixture = "Signer #1 certificate DN: CN=Android Debug, O=Android, C=US\nSigner #1 certificate SHA-256 digest: " + "A" * 64 + "\n"
    for label in ("Signer #1", "V1 Signer:", "V2 Signer:",
                  "V3.0 Signer:", "V3.0 Signer: (minSdkVersion=28, maxSdkVersion=2147483647)"):
        require(verified_debug_digest(cert_fixture.replace("Signer #1", label)) == "a" * 64,
                "Debug signer parser failed: " + label)
    for invalid in ("", cert_fixture.replace("Android Debug", "Commercial"),
                    cert_fixture + "Signer #2 certificate SHA-256 digest: " + "b" * 64 + "\n",
                    cert_fixture + "V3.1 Signer: (minSdkVersion=33, maxSdkVersion=2147483647) certificate DN: CN=Android Debug\n",
                    cert_fixture.replace("Signer #1", "Unknown Signer"),
                    cert_fixture.replace("Signer #1 certificate DN", "V2 Signer: certificate DN"),
                    cert_fixture.replace("Signer #1", "V3.2 Hybrid Classical Signer:"),
                    cert_fixture.replace("A" * 64, "A" * 63),
                    cert_fixture + "Source Stamp Signer certificate SHA-256 digest: " + "c" * 64 + "\n"):
        try:
            verified_debug_digest(invalid)
        except RuntimeError:
            continue
        raise RuntimeError("Bad signer fixture accepted")
    badging = "package: name='" + PACKAGE + "' versionCode='8' versionName='1.0.0'\n"
    verify_badging(badging, (8, "1.0.0"))
    for invalid in (badging.replace("versionCode='8'", "versionCode='9'"), badging.replace(PACKAGE, "other.app"), badging + badging):
        try:
            verify_badging(invalid, (8, "1.0.0"))
        except RuntimeError:
            continue
        raise RuntimeError("Incorrect APK manifest accepted")
    tree = ET.fromstring('<hierarchy><node package="' + PACKAGE + '" text="Salta" enabled="true" bounds="[10,20][30,40]"/><node package="other" text="Salta" enabled="true"/><node package="' + PACKAGE + '" text="Salta" enabled="false"/></hierarchy>')
    hits = matching_nodes(tree, "Salta")
    require(len(hits) == 1 and node_bounds(hits[0]) == (10, 20, 30, 40) and not matching_nodes(tree, "Skip"), "Selector fixtures failed")
    print("Screenshot validator synthetic fixtures PASS; no emulator or visual evidence claimed.")


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    elif sys.argv[1:]:
        raise SystemExit("Unexpected arguments")
    else:
        main()
