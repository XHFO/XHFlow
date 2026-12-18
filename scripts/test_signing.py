"""Release signing contracts. Does not require a key, an SDK, or a TV."""
import os
from pathlib import Path
import unittest
from unittest.mock import patch
from xml.etree import ElementTree as ET

import build


CERT = "d5022b83462165f54716ed5cc33ccc66d998cef0fbe871d04d0fe70dca479dda"
REPORT = f"""Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Number of signers: 1
Signer #1 certificate SHA-256 digest: {CERT}
Signer #1 public key SHA-256 digest: {'0' * 64}
"""


class SigningContract(unittest.TestCase):
    def test_no_implicit_test_key(self):
        with patch.dict(os.environ, {}, clear=True):
            for mode in ("release", "custom"):
                with self.assertRaisesRegex(RuntimeError, "XHFLOW_KEYSTORE"):
                    build.signing({}, mode)

    def test_test_signing_cannot_consume_private_settings(self):
        with patch.dict(os.environ, {"XHFLOW_KEYSTORE": "fixture"}, clear=True):
            with self.assertRaisesRegex(RuntimeError, "Unset private"):
                build.signing({}, "test")
        self.assertEqual(len(set(build.OUTPUTS.values())), 3)
        self.assertEqual(build.OUTPUTS["release"], "xh-flow.apk")

    def test_pin_certificate_not_public_key_or_filename(self):
        build.check_signer(REPORT)
        for invalid in (
                REPORT.replace(CERT, "1" * 64).replace("0" * 64, CERT),
                REPORT.replace("Number of signers: 1", "Number of signers: 2"),
                REPORT + f"Signer #2 certificate SHA-256 digest: {CERT}\n",
                REPORT.replace("true", "false"), ""):
            with self.subTest(report=invalid), self.assertRaises(RuntimeError):
                build.check_signer(invalid)

    def test_preflight_rejects_wrong_key(self):
        with patch.object(build.subprocess, "run") as export:
            export.return_value.returncode = 0
            export.return_value.stdout = b"unrelated certificate"
            with self.assertRaisesRegex(RuntimeError, "Wrong XHFlow"):
                build.check_release_key({"keytool": "keytool"}, Path("fixture"), "fixture", {})

    def test_reject_mislabelled_or_debuggable_apk(self):
        root = ET.Element("manifest", {build.ANDROID + "versionCode": "22",
                                       build.ANDROID + "versionName": "0.6.7"})
        expected = "package: name='net.xhfo.tvwled' versionCode='22' versionName='0.6.7'"
        for badging in [expected.replace("tvwled", "other"), expected.replace("22", "21"),
                        expected.replace("0.6.7", "0.6.6"), expected + "\napplication-debuggable"]:
            with self.subTest(badging=badging), patch.object(build, "run", side_effect=[REPORT, badging]):
                with self.assertRaises(RuntimeError):
                    build.verify_apk("fixture.apk", ["apksigner"], "aapt2", root, True)


if __name__ == "__main__":
    unittest.main()
