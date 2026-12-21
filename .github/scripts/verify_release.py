"""Validate the two release APKs against the package, version and published signing certificate."""
import os
from pathlib import Path
import re
import subprocess
import sys


def require(condition, message):
    if not condition:
        sys.exit(f"::error::{message}")


def check_tool(tool, *args):
    require(tool.is_file(), f"Missing Android Build Tool {tool}")
    result = subprocess.run([tool, *args], text=True, capture_output=True)
    require(result.returncode == 0, f"{tool.name} failed for {args[-1]}: {result.stderr[:500]}")
    return result.stdout


def main():
    # Match the Build Tools used by AGP 8.10.1, even on runners with newer preview SDKs.
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools" / "35.0.0"
    metadata = Path("docs/publishing/com.sonnik.topower.yml").read_text()
    keys = re.findall(r"^AllowedAPKSigningKeys: ([a-f0-9]{64})$", metadata, re.MULTILINE)
    require(len(keys) == 1, "Expected exactly one SHA-256 certificate fingerprint in F-Droid metadata")
    props = dict(line.split("=", 1) for line in Path("gradle.properties").read_text().splitlines()
                 if "=" in line and not line.startswith("#"))
    version, code = props["appVersion"], props["appVersionCode"]
    require(version == os.environ["APP_VERSION"] and code.isdecimal(), "Inconsistent release version")
    for prefix in ("SonnikToPower-", "SonnikToPower-fdroid-"):
        apk = Path("dist") / f"{prefix}{version}.apk"
        require(apk.is_file(), f"Missing release artifact {apk}")
        print(f"Verifying {apk} with {tools.name}", flush=True)
        certs = check_tool(tools / "apksigner", "verify", "--print-certs", apk)
        signers = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest: ([a-f0-9]{64})$", certs, re.MULTILINE)
        require(signers == keys, f"Unexpected signing certificate or signer count for {apk}")
        info = check_tool(tools / "aapt2", "dump", "badging", apk)
        expected = f"package: name='com.sonnik.topower' versionCode='{code}' versionName='{version}'"
        require(info.startswith(expected), f"Unexpected package or version for {apk}")
        print(f"{apk.name} verified, version code {code}", flush=True)


if __name__ == "__main__":
    main()
