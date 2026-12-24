import io
import struct
import unittest
import warnings
import zipfile

from verify_native_alignment import ABI, EXPECTED, PAGE, elf, inventory, verify, verify_bundle_config


def make_elf(abi, align=PAGE, virt=0, machine=None):
    cls, m = ABI[abi]
    size = 64 if cls == 2 else 52
    fmt = "<IIQQQQQQ" if cls == 2 else "<IIIIIIII"
    ent = struct.calcsize(fmt)
    out = bytearray(128)
    out[:7] = b"\x7fELF" + bytes((cls, 1, 1))
    struct.pack_into("<HHI", out, 16, 3, m if machine is None else machine, 1)
    struct.pack_into("<Q" if cls == 2 else "<I", out, 32 if cls == 2 else 28, size)
    struct.pack_into("<HHH", out, 52 if cls == 2 else 40, size, ent, 1)
    struct.pack_into(fmt, out, size, *((1, 5, 0, virt, 0, 128, 128, align) if cls == 2 else (1, 0, virt, 0, 128, 128, 5, align)))
    return bytes(out)


def pack(kind, *, keys=EXPECTED, mutate=None, compress=False, align_zip=True):
    f = io.BytesIO()
    with zipfile.ZipFile(f, "w") as z:
        for abi, name in sorted(keys):
            path = ("lib/" if kind == "apk" else "base/lib/") + abi + "/" + name
            info = zipfile.ZipInfo(path)
            info.compress_type = zipfile.ZIP_DEFLATED if kind == "aab" or compress else zipfile.ZIP_STORED
            if kind == "apk" and align_zip:
                pad = (-(f.tell() + 30 + len(path))) % PAGE
                if pad < 4:
                    pad += PAGE
                info.extra = struct.pack("<HH", 0xCAFE, pad-4) + bytes(pad-4)
            data = make_elf(abi)
            data = mutate(abi, name, data) if mutate else data
            z.writestr(info, data)
    return f.getvalue()


class NativeTests(unittest.TestCase):
    def test_bundle_config_exact(self):
        config = '{"optimizations":{"uncompressNativeLibraries":{"enabled":true,"alignment":"PAGE_ALIGNMENT_16K"}}}'
        self.assertEqual(verify_bundle_config(config), "PAGE_ALIGNMENT_16K")

    def test_bundle_config_missing_or_conflicting(self):
        for config in (
            "",
            '{"optimizations":{}}',
            '{"optimizations":{"uncompressNativeLibraries":{"enabled":false,"alignment":"PAGE_ALIGNMENT_16K"}}}',
            '{"optimizations":{"uncompressNativeLibraries":{"enabled":true,"alignment":"PAGE_ALIGNMENT_4K"}}}',
            '{"optimizations":{"uncompressNativeLibraries":{"enabled":true,"alignment":"PAGE_ALIGNMENT_16K","alignment":"PAGE_ALIGNMENT_4K"}}}',
        ):
            with self.subTest(config=config), self.assertRaises(ValueError):
                verify_bundle_config(config)

    def test_exact(self):
        self.assertEqual(len(verify(pack("apk"), pack("aab"))), 8)

    def test_bad_align(self):
        for align in (0, 4096, 24576):
            with self.subTest(align=align), self.assertRaises(ValueError):
                elf(make_elf("arm64-v8a", align=align), "arm64-v8a")

    def test_bad_congruence(self):
        with self.assertRaises(ValueError):
            elf(make_elf("x86_64", virt=1), "x86_64")

    def test_machine(self):
        with self.assertRaises(ValueError):
            elf(make_elf("arm64-v8a", machine=62), "arm64-v8a")

    def test_truncated(self):
        with self.assertRaises(ValueError):
            elf(make_elf("x86")[:51], "x86")

    def test_malformed_table(self):
        data = bytearray(make_elf("arm64-v8a"))
        struct.pack_into("<Q", data, 32, 4096)
        with self.assertRaises(ValueError):
            elf(bytes(data), "arm64-v8a")

    def test_zip_alignment(self):
        with self.assertRaises(ValueError):
            inventory(pack("apk", align_zip=False), "apk")

    def test_compressed_apk(self):
        with self.assertRaises(ValueError):
            inventory(pack("apk", compress=True), "apk")

    def test_missing_native(self):
        with self.assertRaises(ValueError):
            inventory(pack("aab", keys=set(sorted(EXPECTED)[:-1])), "aab")

    def test_unexpected_lib(self):
        with self.assertRaises(ValueError):
            inventory(pack("aab", keys=EXPECTED | {("arm64-v8a", "unknown.so")}), "aab")

    def test_mismatch(self):
        with self.assertRaises(ValueError):
            verify(pack("apk"), pack("aab", mutate=lambda a, n, b: b[:-1] + b"\x01"))

    def test_duplicate_archive(self):
        data = io.BytesIO(pack("aab"))
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            with zipfile.ZipFile(data, "a") as z:
                abi, name = sorted(EXPECTED)[0]
                z.writestr("base/lib/" + abi + "/" + name, make_elf(abi))
        with self.assertRaises(ValueError):
            inventory(data.getvalue(), "aab")


if __name__ == "__main__":
    unittest.main()
