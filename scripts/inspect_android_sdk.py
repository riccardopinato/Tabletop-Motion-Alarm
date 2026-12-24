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
            out.setdefault("package_id", []).append(safe(element.get("path", "")))
        elif key in {
            "api-level", "minor-api-level", "extension-level", "base-extension",
            "codename", "major", "minor", "micro",
        } and element.text:
            out.setdefault(key, []).append(safe(element.text))
    return out


def root_path():
    root = Path(os.environ["ANDROID_HOME"]).resolve()
    alt = os.environ.get("ANDROID_SDK_ROOT")
    if not root.is_dir() or (alt and Path(alt).resolve() != root):
        raise SystemExit("Missing or conflicting Android SDK root")
    if Path("local.properties").exists():
        raise SystemExit("Unexpected local SDK override")
    return root


def base_platform(root):
    candidates = [
        root / "platforms" / name
        for name in NAMES
        if (root / "platforms" / name).exists() or (root / "platforms" / name).is_symlink()
    ]
    if len(candidates) != 1:
        raise SystemExit("Missing or ambiguous base API37 platform")
    platform = candidates[0]
    if platform.is_symlink() or platform.resolve() != platform or not platform.is_dir():
        raise SystemExit("Noncanonical base API37 directory")
    for filename in ("source.properties", "android.jar", "package.xml"):
        path = platform / filename
        if not path.is_file() or path.is_symlink() or path.stat().st_size == 0:
            raise SystemExit(f"Missing or noncanonical base SDK file: {filename}")
    properties = metadata(platform / "source.properties")
    package = xmlinfo(platform / "package.xml")
    observed = "37.0" if platform.name == "android-37.0" else "37"
    if properties.get("AndroidVersion.ApiLevel") != [observed]:
        raise SystemExit("Base SDK API level mismatch")
    if package.get("package_id") != ["platforms;" + platform.name] or package.get("api-level") != [observed]:
        raise SystemExit("Base SDK package identity mismatch")
    if platform.name == "android-37.0":
        extension = properties.get("AndroidVersion.ExtensionLevel", [])
        if len(extension) != 1 or not extension[0].isdigit() or package.get("extension-level") != extension:
            raise SystemExit("Base SDK extension metadata mismatch")
        if (properties.get("AndroidVersion.IsBaseSdk") != ["true"]
                or package.get("base-extension") != ["true"]
                or properties.get("AndroidVersion.PreviewSdkInt") != ["0"]
                or properties.get("AndroidVersion.BetaVersion") != [""]
                or properties.get("AndroidVersion.CodeName") != [""]):
            raise SystemExit("Modern SDK is not the stable base API37.0 platform")
    else:
        # Legacy naming is only accepted for unambiguous stable API37 metadata.
        for key, permitted in (
            ("AndroidVersion.IsBaseSdk", ["true"]),
            ("AndroidVersion.PreviewSdkInt", ["0"]),
            ("AndroidVersion.BetaVersion", [""]),
        ):
            if key in properties and properties[key] != permitted:
                raise SystemExit("Legacy SDK is not stable base API37")
        if properties.get("AndroidVersion.CodeName", [""]) not in ([""], ["REL"]):
            raise SystemExit("Legacy SDK has a preview codename")
        if package.get("base-extension", ["true"]) != ["true"]:
            raise SystemExit("Legacy SDK is an extension-only platform")
    return platform.name


def main():
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument("--verify", action="store_true")
    args = parser.parse_args()
    root = root_path()
    if args.verify:
        print(base_platform(root))
        return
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
