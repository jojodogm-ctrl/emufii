"""Prepare or verify the versioned Android update manifest in the repository."""

import argparse
import hashlib
import json
import re
import subprocess
from pathlib import Path

RELEASES = Path(__file__).resolve().parents[1] / "releases"
MANIFEST = "emufii-android-release.json"


def inspect_apk(apk, tools):
    size = apk.stat().st_size
    if not 0 < size <= 512 * 1024 * 1024:
        raise ValueError("APK exceeds the updater size limit or is empty")
    signatures = subprocess.check_output(
        ["java", "-jar", tools / "lib/apksigner.jar", "verify", "--print-certs", apk],
        encoding="utf-8", errors="replace",
    )
    signers = set(re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})", signatures))
    baseline = json.loads((RELEASES / "v3.0.0" / MANIFEST).read_bytes())
    if signers != {baseline["signer_sha256"]}:
        raise ValueError("APK must use the 3.0.0 release signing certificate")
    badging = subprocess.check_output(
        [tools / "aapt2", "dump", "badging", apk], encoding="utf-8", errors="replace",
    )
    match = re.match(r"package: name='([^']+)' versionCode='(\d+)' versionName='(\d+\.\d+\.\d+)'", badging)
    if not match or match[1] != baseline["package_name"]:
        raise ValueError("Expected the public Android package and a numeric release version")
    package, code, version = match.groups()
    if apk.name != f"Emufii-{version}-{code}.apk" or not 0 < int(code) <= 2_100_000_000:
        raise ValueError("Check the APK filename and version code")
    return {
        "package_name": package,
        "version_code": int(code),
        "version_name": version,
        "signer_sha256": baseline["signer_sha256"],
        "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
        "size": size,
        "asset": apk.name,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--build-tools", type=Path, required=True)
    parser.add_argument("--check", action="store_true", help="Verify the repository manifest without writing")
    args = parser.parse_args()
    try:
        data = inspect_apk(args.apk, args.build_tools)
        public = RELEASES / ("v" + data["version_name"]) / MANIFEST
        if args.check:
            if json.loads(public.read_bytes()) != data:
                raise ValueError("The repository manifest must match the signed APK")
            print(f"Verified {public} against {args.apk}")
            return
        latest = max(json.loads(p.read_bytes())["version_code"] for p in RELEASES.glob("v*/" + MANIFEST))
        if public.exists() or data["version_code"] <= latest:
            raise ValueError("Use a new release version and a higher version code")
        public.parent.mkdir(parents=True, exist_ok=True)
        with public.open("x", encoding="utf-8", newline="\n") as output:
            json.dump(data, output, indent=2)
            output.write("\n")
        print(f"Commit on main\n{public}")
        print(f"Only upload this file to v{data['version_name']}\n{args.apk}")
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
