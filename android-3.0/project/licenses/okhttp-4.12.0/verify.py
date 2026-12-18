"""Compare the bundled OkHttp rule tables with their editable MPL source."""

import gzip
import sys
from pathlib import Path
from zipfile import ZipFile


def tables(source):
    rules, exceptions = set(), set()
    for line in source.splitlines():
        if not line.strip() or line.startswith(b"//"):
            continue
        if line.startswith(b"!"):
            exceptions.add(line[1:])
        else:
            rules.add(line)
    for entries in (rules, exceptions):
        body = b"".join(rule + b"\n" for rule in sorted(entries))
        yield len(body).to_bytes(4, "big") + body


if __name__ == "__main__":
    source = Path(__file__).with_name("public_suffix_list.dat").read_bytes()
    with ZipFile(sys.argv[1]) as apk:
        actual = gzip.decompress(apk.read("okhttp3/internal/publicsuffix/publicsuffixes.gz"))
    if actual != b"".join(tables(source)):
        raise SystemExit("Public Suffix List differs from source")
    print("Both Public Suffix List tables match the source.")
