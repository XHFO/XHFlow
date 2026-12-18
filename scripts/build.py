#!/usr/bin/env python3
"""Build a release APK with the official SDK; never installs or publishes it."""
from pathlib import Path
import argparse
import hashlib
import os
import re
import secrets
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile
from common import ROOT, BUILD, java_tools, reset_dir, run

PLATFORM = "android-34"
BUILD_TOOLS = "35.0.0"
WEB_ASSETS = ("index.html", "styles.css", "model.js", "app.js", "console.js", "mark.svg")
ANDROID = "{http://schemas.android.com/apk/res/android}"
PACKAGE = "net.xhfo.tvwled"
# Public X.509 certificate shared by 0.6.6 and 0.6.7. Never pin the APK
# digest here: that changes every time a new version is released.
RELEASE_CERT_SHA256 = "d5022b83462165f54716ed5cc33ccc66d998cef0fbe871d04d0fe70dca479dda"
OUTPUTS = {"release": "xh-flow.apk", "test": "xh-flow-test.apk", "custom": "xh-flow-custom.apk"}


def check_release_key(java, key, alias, env):
    # Export only the public certificate. Do not put passwords in argv or logs.
    result = subprocess.run([java["keytool"], "-exportcert", "-keystore", key, "-alias", alias,
                             "-storepass:env", "XHFLOW_STORE_PASSWORD"], env=env,
                            capture_output=True, timeout=30)
    if result.returncode or not result.stdout:
        raise RuntimeError("Could not read the release certificate. Check the keystore and alias.")
    if hashlib.sha256(result.stdout).hexdigest() != RELEASE_CERT_SHA256:
        raise RuntimeError("Wrong XHFlow release certificate. Restore the original signing key.")


def signing(java, mode):
    env = os.environ.copy()
    private_path = env.get("XHFLOW_KEYSTORE")
    if mode != "test":
        if not private_path:
            raise RuntimeError("XHFLOW_KEYSTORE is required. For a local test APK use --test-signing.")
        key = Path(private_path).expanduser().resolve()
        if ROOT in key.parents:
            raise RuntimeError("Keep private release keystores outside the checkout.")
        if not key.is_file():
            raise RuntimeError("XHFLOW_KEYSTORE does not point to a file.")
        if not env.get("XHFLOW_KEY_ALIAS") or not env.get("XHFLOW_STORE_PASSWORD"):
            raise RuntimeError("Set XHFLOW_KEY_ALIAS and XHFLOW_STORE_PASSWORD for private signing.")
        env.setdefault("XHFLOW_KEY_PASSWORD", env["XHFLOW_STORE_PASSWORD"])
        if mode == "release":
            check_release_key(java, key, env["XHFLOW_KEY_ALIAS"], env)
        return key, env["XHFLOW_KEY_ALIAS"], "XHFLOW_STORE_PASSWORD", "XHFLOW_KEY_PASSWORD", env
    if any(name.startswith("XHFLOW_KEY") or name == "XHFLOW_STORE_PASSWORD" for name in env):
        raise RuntimeError("Unset private signing variables before using --test-signing.")
    directory = BUILD / "signing"
    directory.mkdir(parents=True, exist_ok=True)
    key, secret_file = directory / "local-test.p12", directory / "local-test-password.txt"
    if key.exists() != secret_file.exists():
        raise RuntimeError("Incomplete local test signing material; restore both files or remove build/signing/.")
    if not key.exists():
        password = secrets.token_urlsafe(32)
        secret_file.write_text(password, encoding="utf-8")
        secret_file.chmod(0o600)
        env["XHFLOW_LOCAL_PASSWORD"] = password
        run([java["keytool"], "-genkeypair", "-noprompt", "-storetype", "PKCS12",
             "-keystore", key, "-storepass:env", "XHFLOW_LOCAL_PASSWORD", "-keypass:env", "XHFLOW_LOCAL_PASSWORD",
             "-alias", "xhflow-local-test", "-dname", "CN=XHFlow local testing", "-keyalg", "RSA", "-keysize", "2048",
             "-validity", "3650"], label="Create an ignored local test signing key", env=env)
        key.chmod(0o600)
    env["XHFLOW_LOCAL_PASSWORD"] = secret_file.read_text(encoding="utf-8").strip()
    print("Signing with a local test key in ignored build/signing/; no release key is included.", flush=True)
    return key, "xhflow-local-test", "XHFLOW_LOCAL_PASSWORD", "XHFLOW_LOCAL_PASSWORD", env


def check_signer(report):
    # apksigner also reports a public key hash. Only match certificate hashes.
    certs = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9A-Fa-f]{64})\s*$",
                       report, flags=re.MULTILINE)
    if ("Number of signers: 1" not in report.splitlines() or
            [digest.lower() for digest in certs] != [RELEASE_CERT_SHA256]):
        raise RuntimeError("APK is not signed solely by the XHFlow release certificate.")
    for scheme in ("v2", "v3"):
        if not re.search(r"^Verified using " + scheme + r" scheme .*: true$", report, re.MULTILINE):
            raise RuntimeError("Missing required APK signature scheme: " + scheme)


def verify_apk(apk, signer, aapt, manifest, official):
    report = run([*signer, "verify", "--verbose", "--print-certs", apk], label="Verify APK signature")
    if official:
        check_signer(report)
    badging = run([aapt, "dump", "badging", apk], label="Inspect APK")
    if "application-debuggable" in badging:
        raise RuntimeError("Refusing a debuggable APK.")
    expected = (PACKAGE, manifest.get(ANDROID + "versionCode"), manifest.get(ANDROID + "versionName"))
    identity = re.search(r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging, re.MULTILINE)
    if not identity or identity.groups() != expected:
        raise RuntimeError("The APK package or version does not match the XHFlow source manifest.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    action = parser.add_mutually_exclusive_group()
    action.add_argument("--test-signing", dest="mode", action="store_const", const="test",
                        help="Use a local test key and write xh-flow-test.apk only.")
    action.add_argument("--custom-signing", dest="mode", action="store_const", const="custom",
                        help="Use your own keystore and write xh-flow-custom.apk only.")
    action.add_argument("--verify-release", type=Path, metavar="APK",
                        help="Verify an official APK against the release certificate and current source version.")
    parser.set_defaults(mode="release")
    args = parser.parse_args()
    sdk_value = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
    if not sdk_value:
        raise RuntimeError("Set ANDROID_SDK_ROOT or ANDROID_HOME to an official Android SDK installation.")
    sdk = Path(sdk_value).expanduser().resolve()
    platform = sdk / "platforms" / PLATFORM / "android.jar"
    tools = sdk / "build-tools" / BUILD_TOOLS
    suffix = ".exe" if os.name == "nt" else ""
    required = [platform, tools / ("aapt2" + suffix), tools / ("zipalign" + suffix),
                tools / "lib/d8.jar", tools / "lib/apksigner.jar"]
    if not all(path.is_file() for path in required):
        raise RuntimeError('Install official SDK packages with sdkmanager "platforms;android-34" "build-tools;35.0.0".')
    java = java_tools()
    app = ROOT / "app"
    manifest = app / "AndroidManifest.xml"
    root = ET.parse(manifest).getroot()
    application = root.find("application")
    if application is None or application.get(ANDROID + "debuggable", "false") != "false":
        raise RuntimeError("The public release manifest must use android:debuggable=false.")
    aapt = tools / ("aapt2" + suffix)
    signer = [java["java"], "-cp", tools / "lib/apksigner.jar", "com.android.apksigner.ApkSignerTool"]
    if args.verify_release:
        verify_apk(args.verify_release.resolve(), signer, aapt, root, True)
        print("Verified official XHFlow APK: " + str(args.verify_release))
        return
    key, alias, store_env, key_env, env = signing(java, args.mode)
    classes, dex, generated, assets = [BUILD / name for name in ("classes", "dex", "generated", "assets")]
    for directory in (classes, dex, generated, assets):
        reset_dir(directory)
    for name in WEB_ASSETS:
        shutil.copyfile(ROOT / "web-console" / name, assets / name)
    shutil.copyfile(app / "assets/THIRD_PARTY_NOTICES.txt", assets / "THIRD_PARTY_NOTICES.txt")
    run([aapt, "compile", "--dir", app / "res", "-o", BUILD / "compiled-res.zip"], label="Compile Android resources")
    run([aapt, "link", "-I", platform, "--manifest", manifest, "--java", generated,
         "-A", assets, BUILD / "compiled-res.zip", "-o", BUILD / "base.apk"], label="Link release resources and allowlisted assets")
    sources = sorted((app / "src").rglob("*.java")) + sorted(generated.rglob("*.java"))
    if not sources:
        raise RuntimeError("No Android Java sources found in app/src/.")
    run([java["javac"], "--release", "8", "-encoding", "UTF-8", "-classpath", platform,
         "-d", classes, *sources], label="Compile Java sources")
    run([java["java"], "-cp", tools / "lib/d8.jar", "com.android.tools.r8.D8", "--release",
         "--min-api", "26", "--lib", platform, "--output", dex, *sorted(classes.rglob("*.class"))], label="Generate DEX")
    unsigned = BUILD / "unsigned.apk"
    shutil.copyfile(BUILD / "base.apk", unsigned)
    with zipfile.ZipFile(unsigned, "a", compression=zipfile.ZIP_DEFLATED) as apk:
        for source in sorted(dex.glob("*.dex")):
            apk.write(source, source.name)
    aligned, output = BUILD / "aligned.apk", BUILD / OUTPUTS[args.mode]
    run([tools / ("zipalign" + suffix), "-f", "4", unsigned, aligned], label="Align APK")
    with tempfile.TemporaryDirectory(dir=BUILD) as staging:
        candidate = Path(staging) / output.name
        run([*signer, "sign", "--ks", key, "--ks-key-alias", alias, "--ks-pass", "env:" + store_env,
             "--key-pass", "env:" + key_env, "--out", candidate, aligned], label="Sign APK", env=env)
        verify_apk(candidate, signer, aapt, root, args.mode == "release")
        candidate.replace(output)
        idsig = candidate.with_suffix(".apk.idsig")
        if idsig.is_file():
            idsig.replace(output.with_suffix(".apk.idsig"))
    print("APK: build/" + output.name + " (" + str(output.stat().st_size) + " bytes)")


if __name__ == "__main__":
    try:
        main()
    except (OSError, RuntimeError, ET.ParseError, ValueError) as error:
        print("Build failed: " + str(error), file=sys.stderr)
        sys.exit(1)
