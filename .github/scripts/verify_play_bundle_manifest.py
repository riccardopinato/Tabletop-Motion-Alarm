#!/usr/bin/env python3
"""Compare Android identity from official bundletool's base manifest dump."""
import argparse
import sys
import xml.etree.ElementTree as ET

ANDROID = "{http://schemas.android.com/apk/res/android}"

def verify(text, package, version_name, version_code, min_sdk, target_sdk):
    root = ET.fromstring(text)
    if root.tag != "manifest" or len(root.findall("uses-sdk")) != 1:
        raise ValueError("Expected one base manifest and one uses-sdk")
    sdk = root.find("uses-sdk")
    actual = (root.get("package"), root.get(ANDROID + "versionName"),
              root.get(ANDROID + "versionCode"), sdk.get(ANDROID + "minSdkVersion"),
              sdk.get(ANDROID + "targetSdkVersion"))
    expected = (package, version_name, version_code, min_sdk, target_sdk)
    for label, obs, want in zip(("package", "versionName", "versionCode", "minSdkVersion",
                                "targetSdkVersion"), actual, expected):
        if obs != want:
            raise ValueError(f"{label} mismatch: expected {want!r}, found {obs!r}")
    apps = root.findall("application")
    if len(apps) != 1 or apps[0].get(ANDROID + "debuggable") not in (None, "false"):
        raise ValueError("Expected one non-debuggable release application")
    return actual

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for k in ("package", "version-name", "version-code", "min-sdk", "target-sdk"):
        parser.add_argument("--" + k, required=True)
    args = parser.parse_args()
    try:
        values = verify(sys.stdin.buffer.read(), args.package, args.version_name,
                        args.version_code, args.min_sdk, args.target_sdk)
    except (ValueError, ET.ParseError) as err:
        parser.exit(1, f"Play bundle identity rejected: {err}\n")
    for k, v in zip(("package", "version_name", "version_code", "min_sdk", "target_sdk"), values):
        print(f"{k}={v}")

if __name__ == "__main__":
    main()
