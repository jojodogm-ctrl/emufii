"""Prepare or verify the Android update manifest and README badge."""

import argparse
import hashlib
import json
import re
import subprocess
from pathlib import Path

RELEASES = Path(__file__).resolve().parents[1] / "releases"
MANIFEST = "emufii-android-release.json"
BADGE = RELEASES.parent / ".github/readme/version.svg"


def version_badge(version):
    width = 76 + 8 * len(version)
    return f'''<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="28" viewBox="0 0 {width} 28" role="img" aria-labelledby="title">
  <title id="title">Emufii {version} Beta</title>
  <style>
    @media (prefers-color-scheme: dark) {{
      text {{ fill: #ffacc5 }}
    }}
  </style>
  <defs>
    <linearGradient id="rose" x2="1" y2="1">
      <stop stop-color="#f0569c"/>
      <stop offset="1" stop-color="#f2806b"/>
    </linearGradient>
  </defs>
  <rect width="{width}" height="28" rx="14" fill="url(#rose)" opacity=".16"/>
  <circle cx="19" cy="14" r="4" fill="url(#rose)"/>
  <text x="30" y="19" fill="#922045" font-family="Figtree, Arial, sans-serif" font-size="14" font-weight="700">{version}<tspan dx="8">Beta</tspan></text>
</svg>
'''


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
    parser.add_argument("--check", action="store_true", help="Verify the manifest and latest badge without writing")
    args = parser.parse_args()
    try:
        data = inspect_apk(args.apk, args.build_tools)
        public = RELEASES / ("v" + data["version_name"]) / MANIFEST
        latest = max(json.loads(p.read_bytes())["version_code"] for p in RELEASES.glob("v*/" + MANIFEST))
        badge = version_badge(data["version_name"])
        if args.check:
            if json.loads(public.read_bytes()) != data:
                raise ValueError("The repository manifest must match the signed APK")
            if data["version_code"] == latest and BADGE.read_text(encoding="utf-8") != badge:
                raise ValueError("The README badge must match the latest APK")
            print(f"Verified {public} against {args.apk}")
            return
        if public.exists() or data["version_code"] <= latest:
            raise ValueError("Use a new release version and a higher version code")
        public.parent.mkdir(parents=True, exist_ok=True)
        with public.open("x", encoding="utf-8", newline="\n") as output:
            json.dump(data, output, indent=2)
            output.write("\n")
        BADGE.write_text(badge, encoding="utf-8", newline="\n")
        print(f"Commit on main\n{public}\n{BADGE}")
        print(f"Only upload this file to v{data['version_name']}\n{args.apk}")
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
