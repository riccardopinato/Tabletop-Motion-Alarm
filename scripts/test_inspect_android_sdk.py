import tempfile
import unittest
from pathlib import Path

from inspect_android_sdk import base_platform


class AndroidSdkIdentityTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name).resolve()
        (self.root / "platforms").mkdir()

    def fixture(self, name="android-37.0", api="37.0", ext="22", stable=True):
        p = self.root / "platforms" / name
        p.mkdir()
        (p / "android.jar").write_bytes(b"synthetic SDK jar")
        (p / "source.properties").write_text(
            f"AndroidVersion.ApiLevel={api}\nAndroidVersion.ExtensionLevel={ext}\n"
            f"AndroidVersion.IsBaseSdk={'true' if stable else 'false'}\n"
            "AndroidVersion.PreviewSdkInt=0\nAndroidVersion.BetaVersion=\nAndroidVersion.CodeName=\n",
            encoding="utf-8",
        )
        (p / "package.xml").write_text(
            f'<repository><localPackage path="platforms;{name}"><type-details>'
            f'<api-level>{api}</api-level><base-extension>{"true" if stable else "false"}</base-extension>'
            f'<extension-level>{ext}</extension-level></type-details><revision><major>2</major></revision>'
            '</localPackage></repository>',
            encoding="utf-8",
        )
        return p

    def test_exact_modern_base_sdk(self):
        self.fixture()
        self.assertEqual(base_platform(self.root), "android-37.0")

    def test_legacy_named_stable_base_sdk(self):
        self.fixture(name="android-37", api="37")
        self.assertEqual(base_platform(self.root), "android-37")

    def test_modern_api_integer_not_exact(self):
        self.fixture(api="37")
        with self.assertRaises(SystemExit):
            base_platform(self.root)

    def test_missing_and_extension_only(self):
        with self.assertRaises(SystemExit):
            base_platform(self.root)
        self.fixture(name="android-37.1", api="37.1")
        with self.assertRaises(SystemExit):
            base_platform(self.root)

    def test_ambiguous_names(self):
        self.fixture()
        self.fixture(name="android-37", api="37")
        with self.assertRaises(SystemExit):
            base_platform(self.root)

    def test_incomplete_files(self):
        p = self.fixture()
        (p / "android.jar").unlink()
        with self.assertRaises(SystemExit):
            base_platform(self.root)

    def test_nonbase(self):
        self.fixture(stable=False)
        with self.assertRaises(SystemExit):
            base_platform(self.root)

    def test_conflicting_xml_api(self):
        p = self.fixture()
        f = p / "package.xml"
        f.write_text(f.read_text().replace("<api-level>37.0", "<api-level>37.1"))
        with self.assertRaises(SystemExit):
            base_platform(self.root)

    def test_conflicting_xml_extension(self):
        p = self.fixture()
        f = p / "package.xml"
        f.write_text(f.read_text().replace("<extension-level>22", "<extension-level>23"))
        with self.assertRaises(SystemExit):
            base_platform(self.root)

    def test_duplicate_identity_metadata(self):
        p = self.fixture()
        with (p / "source.properties").open("a") as f:
            f.write("AndroidVersion.ApiLevel=37.0\n")
        with self.assertRaises(SystemExit):
            base_platform(self.root)

    def test_preview_metadata(self):
        p = self.fixture()
        f = p / "source.properties"
        f.write_text(f.read_text().replace("PreviewSdkInt=0", "PreviewSdkInt=1"))
        with self.assertRaises(SystemExit):
            base_platform(self.root)


if __name__ == "__main__":
    unittest.main()
