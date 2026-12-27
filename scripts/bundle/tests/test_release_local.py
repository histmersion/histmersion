import os
from pathlib import Path
import platform
import subprocess
import tempfile
import unittest

CHECKOUT = Path(__file__).resolve().parents[3]
SCRIPT = CHECKOUT / "scripts/bundle/release-local.sh"
OWNER_MAC = (platform.system(), platform.machine()) == ("Darwin", "arm64")


class ReleaseLocalRefusalTest(unittest.TestCase):
    def setUp(self):
        (CHECKOUT / "target").mkdir(exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(dir=CHECKOUT / "target")
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.jdk = self.root / "jdk"
        (self.jdk / "bin").mkdir(parents=True)
        (self.jdk / "bin/java").write_text("#!/bin/sh\nexit 99\n")
        (self.jdk / "bin/java").chmod(0o755)
        pinned = next(line.split()[0] for line in (CHECKOUT / "scripts/bundle/graalvm-pins.txt").read_text().splitlines()
                      if line.strip() and not line.startswith("#"))
        (self.jdk / "release").write_text(f'JAVA_VERSION="{pinned}"\n')
        self.sloth = self.root / "sloth.jar"
        self.sloth.write_text("sloth")
        self.environment = {"PATH": os.environ["PATH"], "HOME": str(self.root), "HISTMERSION_NATIVE_HOST": "owner-mac",
                            "JAVA_HOME": str(self.jdk), "SLOTH_JAR": str(self.sloth)}

    def refused(self, *arguments, code=1):
        result = subprocess.run(["/bin/bash", str(SCRIPT), *arguments], env=self.environment, capture_output=True,
                                text=True, timeout=60)
        self.assertEqual(result.returncode, code, result.stdout + result.stderr)
        self.assertFalse((CHECKOUT / "target/release/refusal-test").exists())
        return result.stderr

    def test_unsafe_refs_and_unknown_options_are_usage_errors(self):
        for arguments in ((), ("../x",), ("-x",), ("v1 2",), ("refusal-test", "--native-relink")):
            with self.subTest(arguments=arguments):
                self.assertIn("usage:", self.refused(*arguments, code=2))

    @unittest.skipIf(OWNER_MAC, "the platform refusal is seen only off macOS arm64")
    def test_another_platform_is_refused(self):
        self.assertIn("owner's Mac", self.refused("refusal-test"))

    @unittest.skipUnless(OWNER_MAC, "the remaining guards follow the platform check")
    def test_host_jdk_and_sloth_are_required_before_anything_runs(self):
        for name, value, message in (("HISTMERSION_NATIVE_HOST", "", "HISTMERSION_NATIVE_HOST=owner-mac"),
                                     ("JAVA_HOME", str(self.root / "none"), "JAVA_HOME must name"),
                                     ("SLOTH_JAR", str(self.root / "none.jar"), "SLOTH_JAR must name")):
            with self.subTest(name=name):
                saved = self.environment[name]
                self.environment[name] = value
                self.assertIn(message, self.refused("refusal-test"))
                self.environment[name] = saved
        (self.jdk / "release").write_text('JAVA_VERSION="25.0.0"\n')
        self.assertIn("is not GraalVM", self.refused("refusal-test"))


if __name__ == "__main__":
    unittest.main()
