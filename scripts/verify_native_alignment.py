import hashlib
import io
import json
import struct
import sys
import zipfile
from pathlib import Path

ABI = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40), "x86": (1, 3), "x86_64": (2, 62)}
LIBS = {"libandroidx.graphics.path.so", "libdatastore_shared_counter.so"}
EXPECTED = {(abi, name) for abi in ABI for name in LIBS}
PAGE = 16384


def require(ok, message):
    if not ok:
        raise ValueError(message)


def elf(data, abi):
    cls, machine = ABI[abi]
    size = 64 if cls == 2 else 52
    require(len(data) >= size and data[:4] == b"\x7fELF" and data[4:7] == bytes((cls, 1, 1)), "Wrong ELF class/data/version")
    typ, mach, ver = struct.unpack_from("<HHI", data, 16)
    require((typ, mach, ver) == (3, machine, 1), "Wrong ELF type/machine/version")
    phoff = struct.unpack_from("<Q" if cls == 2 else "<I", data, 32 if cls == 2 else 28)[0]
    ehsize, entsize, num = struct.unpack_from("<HHH", data, 52 if cls == 2 else 40)
    fmt = "<IIQQQQQQ" if cls == 2 else "<IIIIIIII"
    require(ehsize == size and entsize == struct.calcsize(fmt) and phoff >= size and 0 < num < 65535 and phoff + entsize * num <= len(data), "Malformed ELF header/table")
    loads = 0
    for i in range(num):
        segment = struct.unpack_from(fmt, data, phoff + i * entsize)
        if segment[0] != 1:
            continue
        loads += 1
        off, virt, filesz, memsz, align = (segment[2], segment[3], segment[5], segment[6], segment[7]) if cls == 2 else (segment[1], segment[2], segment[4], segment[5], segment[7])
        require(filesz <= memsz and off + filesz <= len(data), "Malformed PT_LOAD bounds")
        require(align >= PAGE and align & (align - 1) == 0 and (off - virt) % align == 0, "Unaligned PT_LOAD")
    require(loads > 0, "Missing PT_LOAD")


def inventory(data, kind):
    require(kind in ("apk", "aab"), "Unknown archive kind")
    prefix = "lib/" if kind == "apk" else "base/lib/"
    found = {}
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        names = archive.namelist()
        require(len(names) == len(set(names)) and archive.testzip() is None, "Duplicate or corrupt ZIP")
        for info in archive.infolist():
            name = info.filename
            if not name.lower().endswith(".so"):
                continue
            require(info.orig_filename == name and name.startswith(prefix), "Unexpected native path")
            rest = name[len(prefix):].split("/")
            key = tuple(rest)
            require(len(rest) == 2 and key in EXPECTED, "Unexpected native ABI/library")
            require(key not in found, "Duplicate native library")
            payload = archive.read(info)
            elf(payload, key[0])
            if kind == "apk":
                require(info.compress_type == zipfile.ZIP_STORED, "APK native library compressed")
                header = info.header_offset
                require(0 <= header <= len(data) - 30 and data[header:header+4] == b"PK\x03\x04", "Malformed ZIP local header")
                method = struct.unpack_from("<H", data, header+8)[0]
                n, e = struct.unpack_from("<HH", data, header+26)
                offset = header + 30 + n + e
                require(method == zipfile.ZIP_STORED and data[header+30:header+30+n] == name.encode("ascii") and offset % PAGE == 0 and offset + info.file_size <= len(data), "Unaligned/malformed APK native entry")
            found[key] = hashlib.sha256(payload).hexdigest()
    require(set(found) == EXPECTED, "Unexpected incomplete native inventory")
    return found


def verify(apk, aab):
    a = inventory(apk, "apk")
    b = inventory(aab, "aab")
    require(a == b, "APK/AAB native payload differs")
    return a


def verify_bundle_config(config):
    # bundletool 1.18.3 dump config emits a JSON representation of BundleConfig.
    def unique_fields(pairs):
        result = {}
        for key, value in pairs:
            require(key not in result, "Duplicate BundleConfig field")
            result[key] = value
        return result

    try:
        root = json.loads(config, object_pairs_hook=unique_fields)
        native = root["optimizations"]["uncompressNativeLibraries"]
        require(native["enabled"] is True and native["alignment"] == "PAGE_ALIGNMENT_16K",
                "AAB native packaging alignment missing or conflicting")
    except (TypeError, KeyError, json.JSONDecodeError) as error:
        raise ValueError("Malformed BundleConfig") from error
    return native["alignment"]


def main():
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument("apk")
    parser.add_argument("aab")
    parser.add_argument("--reference", nargs=2)
    parser.add_argument("--bundle-config")
    args = parser.parse_args()
    result = verify(Path(args.apk).read_bytes(), Path(args.aab).read_bytes())
    if args.reference:
        reference = verify(Path(args.reference[0]).read_bytes(), Path(args.reference[1]).read_bytes())
        require(result == reference, "Native signature payload differs from unsigned build")
    if args.bundle_config:
        print("AAB_NATIVE_ALIGNMENT", verify_bundle_config(Path(args.bundle_config).read_text(encoding="utf-8")))
    for (abi, name), sha in sorted(result.items()):
        print("NATIVE_16K", abi, name, sha)
    print("NATIVE_16K_PASS", len(result))


if __name__ == "__main__":
    main()
