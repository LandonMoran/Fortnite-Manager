import os
import subprocess
import tempfile
import unittest
from pathlib import Path


SUCCESS_SUBJECT = "CN=Release, O=FortniteCloudSync, C=US"
SUCCESS_DIGEST = "65:B6:EA:BF:46:F3:2D:1A:B5:83:99:7D:53:AE:D3:B8:C7:A2:BD:A7:97:EC:63:5E:C1:DE:44:C1:2B:57:ED:48"


class ReleaseSignerCheckTest(unittest.TestCase):
    def setUp(self):
        self.repo = Path(__file__).resolve().parent.parent
        self.script = self.repo / "tools" / "check-release-signer.sh"

    def run_script(self, exit_code, output):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tools = root / "build-tools" / "35.0.0"
            tools.mkdir(parents=True)
            apksigner = tools / "apksigner"
            apksigner.write_text(
                "#!/usr/bin/env bash\n"
                "cat <<'EOF'\n"
                + output
                + "\nEOF\n"
                "exit " + str(exit_code) + "\n"
            )
            apksigner.chmod(0o755)
            apk = root / "app-release.apk"
            apk.write_bytes(b"apk")
            env = os.environ.copy()
            env["ANDROID_HOME"] = str(root)
            env.pop("ANDROID_SDK_ROOT", None)
            return subprocess.run(
                ["bash", str(self.script), str(apk)],
                env=env,
                text=True,
                capture_output=True,
            )

    def test_expected_signer_passes(self):
        output = (
            f"Signer #1 certificate DN: {SUCCESS_SUBJECT}\n"
            f"Signer #1 certificate SHA-256 digest: {SUCCESS_DIGEST}"
        )
        result = self.run_script(0, output)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("OK:", result.stdout)

    def test_nonzero_verify_exit_fails_even_with_cert_lines(self):
        output = (
            f"Signer #1 certificate DN: {SUCCESS_SUBJECT}\n"
            f"Signer #1 certificate SHA-256 digest: {SUCCESS_DIGEST}"
        )
        result = self.run_script(1, output)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("did not verify", result.stdout + result.stderr)
        self.assertNotIn("OK:", result.stdout)

    def test_does_not_verify_text_fails_even_with_exit_zero(self):
        output = (
            "DOES NOT VERIFY\n"
            f"Signer #1 certificate DN: {SUCCESS_SUBJECT}\n"
            f"Signer #1 certificate SHA-256 digest: {SUCCESS_DIGEST}"
        )
        result = self.run_script(0, output)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("did not verify", result.stdout + result.stderr)
        self.assertNotIn("OK:", result.stdout)


if __name__ == "__main__":
    unittest.main()
