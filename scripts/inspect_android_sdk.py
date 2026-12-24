import json
import os
import re
from pathlib import Path
import xml.etree.ElementTree as ET

NAMES = ("android-37.0", "android-37")


def safe(value):
    text = str(value).strip()
    if len(text) <= 120 and re.fullmatch(r"[A-Za-z0-9 ._;/+():=-]*", text):
        return text
    return "<redacted/noncanonical>"


def metadata(path):
    out = {}
    if path.is_file():
        for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
            key, sep, value = line.partition("=")
            key = key.strip()
            if sep and re.fullmatch(r"(?:AndroidVersion|Pkg)\.[A-Za-z0-9_.-]+", key):
                out.setdefault(key, []).append(safe(value))
    return out


def xmlinfo(path):
    if not path.is_file():
        return {}
    try:
        tree = ET.parse(path)
    except ET.ParseError:
        return {"parse_error": True}
    out = {}
    for element in tree.iter():
        key = element.tag.rsplit("}", 1)[-1]
        if key == "localPackage":
            out["package_id"] = safe(element.get("path", ""))
        elif key in {
            "api-level", "minor-api-level", "extension-level", "base-extension",
            "codename", "major", "minor", "micro",
        } and element.text:
            out.setdefault(key, []).append(safe(element.text))
    return out


def main():
    root = Path(os.environ["ANDROID_HOME"])
    alt = os.environ.get("ANDROID_SDK_ROOT")
    if not root.is_dir() or (alt and Path(alt).resolve() != root.resolve()):
        raise SystemExit("Missing or conflicting Android SDK root")
    for name in NAMES:
        platform = root / "platforms" / name
        files = {}
        for file in ("source.properties", "android.jar", "package.xml"):
            path = platform / file
            files[file] = {"exists": path.is_file(), "nonempty": path.is_file() and path.stat().st_size > 0}
        print("SDK_DIAGNOSTIC", json.dumps({
            "candidate": name,
            "directory_exists": platform.is_dir(),
            "symlink": platform.is_symlink(),
            "resolved_basename": safe(platform.resolve().name),
            "files": files,
            "properties": metadata(platform / "source.properties"),
            "package_xml": xmlinfo(platform / "package.xml"),
        }, sort_keys=True))


if __name__ == "__main__":
    main()
