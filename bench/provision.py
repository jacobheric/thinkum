"""Wrap your personal OpenAI key for one connected Thinkum install."""
import argparse
import base64
import hashlib
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

from compare import ROOT, key


def adb(*args):
    bundled = ROOT / ".tools/sdk/platform-tools/adb"
    exe = bundled if bundled.is_file() else shutil.which("adb")
    if not exe:
        raise SystemExit("Install Android Platform Tools")
    result = subprocess.run([exe, "-d", *args], capture_output=True, timeout=40)
    if result.returncode:
        raise SystemExit("Check that one unlocked phone is connected over USB")
    return result.stdout.decode().strip()


def verify(package, artifact):
    apk = ROOT / "app/build/outputs/apk" / artifact
    path = adb("shell", "pm", "path", package).removeprefix("package:")
    if not re.fullmatch(r"/data/app/[a-zA-Z0-9_./=~+-]+/base\.apk", path):
        raise SystemExit(f"Install the local build of {package} first")
    if hashlib.sha256(apk.read_bytes()).hexdigest() != adb("shell", "sha256sum", path).split()[0]:
        raise SystemExit(f"The installed {package} differs from the local build")


def instrument(operation, *extra):
    result = adb("shell", "am", "instrument", "-w", "-e", "class", "dev.tapline.KeySetup",
                 "-e", "operation", operation, *extra, "dev.tapline.test/androidx.test.runner.AndroidJUnitRunner")
    if "OK (1 test)" not in result:
        raise SystemExit("Phone key setup failed. Unlock the phone and check the test build.")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--enable", action="store_true",
                        help="allow paid review of swipe candidates in ordinary text fields, including unsent drafts")
    args = parser.parse_args()
    token = key().encode()
    if not token.startswith(b"sk-") or not 32 <= len(token) <= 190:
        raise SystemExit("Check the personal OpenAI key format and length")
    verify("dev.tapline", "personal/app-personal.apk")
    verify("dev.tapline.test", "androidTest/debug/app-debug-androidTest.apk")
    match = re.search(r"THINKUM_PUBLIC=([a-zA-Z0-9+/=]+)", instrument("public"))
    if not match:
        raise SystemExit("Could not read the device public key")
    with tempfile.TemporaryDirectory() as folder:
        public = Path(folder) / "phone.der"
        public.write_bytes(base64.b64decode(match[1], validate=True))
        result = subprocess.run([
            "openssl", "pkeyutl", "-encrypt", "-pubin", "-keyform", "DER", "-inkey", str(public),
            "-pkeyopt", "rsa_padding_mode:oaep", "-pkeyopt", "rsa_oaep_md:sha256",
            "-pkeyopt", "rsa_mgf1_md:sha1",
        ], input=token, capture_output=True, check=True)
    wrapped = base64.urlsafe_b64encode(result.stdout).decode()
    status = instrument("install", "-e", "wrapped", wrapped, "-e", "enable", "yes" if args.enable else "no")
    if "THINKUM_INSTALLED" not in status:
        raise SystemExit("Could not confirm installation")
    print("Personal key encrypted on device. Review " + ("enabled." if args.enable else "disabled."))


if __name__ == "__main__":
    main()
