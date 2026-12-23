"""Run both seats of the serial test programs and compare their results."""

import argparse
from concurrent.futures import ThreadPoolExecutor
from contextlib import ExitStack, contextmanager
import ipaddress
from pathlib import Path
import re
import subprocess
import uuid


@contextmanager
def device(adb, serial, directory):
    command = [adb, "-s", serial]
    root = "/data/local/tmp/emufii-link-" + uuid.uuid4().hex
    files = ("link-test", "libemufii_gb_link.so", "libemufii_gba_link.so",
             "stream.gb", "stream.gbc", "stream.gba")
    subprocess.run([*command, "shell", "mkdir", root], check=True)
    try:
        subprocess.run([*command, "push", *(directory / f for f in files), root + "/"], check=True)
        subprocess.run([*command, "shell", "chmod", "755", root + "/link-test"], check=True)
        yield [*command, "shell", "cd", root, "&&"]
    finally:
        subprocess.run([*command, "shell", "rm", "-f", *(root + "/" + f for f in files)], check=True)
        subprocess.run([*command, "shell", "rmdir", root], check=True)


def play(directory, prefix, system, seat, host):
    model = "gba" if system == "gba" else "gb"
    command = [*prefix, "./link-test", f"./libemufii_{model}_link.so", system,
               "stream." + system, str(seat)]
    if host:
        command.append(str(host))
    result = subprocess.run(command, cwd=directory, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, text=True, timeout=100)
    output = result.stdout
    print(output, end="", flush=True)
    result.check_returncode()
    match = re.search(r"initial=(\w+) state=(\w+) video=(\w+) audio=(\w+)", output)
    if not match:
        raise RuntimeError("Missing test results")
    return match.groups()


def verify(args):
    with ExitStack() as stack, ThreadPoolExecutor(max_workers=2) as pool:
        peers = [stack.enter_context(device(args.adb, serial, args.directory)) for serial in args.device]
        if not peers:
            peers.append([])
        for system in ("gb", "gbc", "gba"):
            runs = [pool.submit(play, args.directory, peers[i % len(peers)], system, i + 1, args.host)
                    for i in range(2)]
            first, second = [run.result() for run in runs]
            if first[:2] != second[:2]:
                raise RuntimeError(f"{system} peers diverged")
            if first[2] == second[2] or first[3] == second[3]:
                raise RuntimeError(f"{system} did not select independent video and sound")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path, help="directory with link-test, shared libraries and test ROMs")
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--device", action="append", default=[], help="Android device serial, host first")
    parser.add_argument("--host", type=ipaddress.IPv4Address, help="use UDP and connect the guest to this IP")
    args = parser.parse_args()
    if len(args.device) > 2:
        parser.error("Use at most two devices")
    verify(args)
