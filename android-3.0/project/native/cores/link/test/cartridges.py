from pathlib import Path
import argparse
import struct
import subprocess

HERE = Path(__file__).resolve().parent


def game_boy(system):
    rom = bytearray(32768)
    rom[0x100:0x104] = bytes.fromhex("00 c3 50 01")
    rom[0x134:0x13c] = b"LINKTEST"
    rom[0x143] = 0x80 if system == "gbc" else 0
    rom[0x147] = 3
    rom[0x149] = 2
    rom[0x14d] = (-sum(rom[0x134:0x14d]) - 25) & 255
    pos = 0x150
    labels = {}
    jumps = []

    def emit(hex_string):
        nonlocal pos
        data = bytes.fromhex(hex_string)
        rom[pos:pos + len(data)] = data
        pos += len(data)

    def jump(opcode, target):
        emit(opcode + " 00")
        jumps.append((pos - 1, target))

    # Wait for B on both machines. Holding A selects the internal clock.
    emit("f3 31 fe ff 3e 0a ea 00 00 3e 77 ea 03 a0 3e 10 e0 00")
    labels["input"] = pos
    emit("f0 00 e6 02")
    jump("20", "input")
    emit("f0 00 e6 01 ea 02 a0")
    # Give each console a different palette and tone.
    emit("f0 44 fe 90 38 fa af e0 40 fa 02 a0 3d e0 47")
    if system == "gbc":
        emit("3e 80 e0 68 fa 02 a0 3d e0 69 e0 69")
    emit("3e 91 e0 40 3e 80 e0 26 3e 77 e0 24 3e 11 e0 25 3e 80 e0 11 3e f0 e0 12")
    emit("fa 02 a0 3d e0 13 3e 86 e0 14 fa 02 a0 b7")
    jump("28", "master")
    emit("16 5a 1e a5 26 80")
    jump("18", "start")
    labels["master"] = pos
    emit("06 38 0e 00 0d 20 fd 05 20 f8 16 a5 1e 5a 26 " + ("83" if system == "gbc" else "81"))
    labels["start"] = pos
    emit("06 00 0e 00 af ea 00 a0 ea 01 a0")
    labels["loop"] = pos
    emit("7c e6 01")
    jump("28", "send")
    emit("2e 12 2d 20 fd")
    labels["send"] = pos
    # D and E hold opposite XOR masks. B is the low byte of the sequence number.
    emit("7a a8 e0 01 7c e0 02 3e 01 ea 04 a0 f0 02 cb 7f 20 fa f0 01 a8 bb")
    jump("20", "error")
    emit("af ea 04 a0 04 20 01 0c 78 ea 00 a0 79 ea 01 a0")
    jump("18", "loop")
    labels["error"] = pos
    emit("3e ee ea 03 a0 18 fe")
    for addr, label in jumps:
        rom[addr] = struct.pack("b", labels[label] - addr - 1)[0]
    return bytes(rom)


def advance(clang):
    obj = subprocess.run([
        clang, "-x", "assembler", "--target=armv4t-none-eabi",
        "-c", "-o", "-", str(HERE / "stream.s"),
    ], stdout=subprocess.PIPE, check=True).stdout
    if obj[:6] != b"\x7fELF\x01\x01":
        raise ValueError("Expected a 32-bit little-endian ELF object")
    table = struct.unpack_from("<I", obj, 32)[0]
    stride, count = struct.unpack_from("<HH", obj, 46)
    for index in range(count):
        hdr = struct.unpack_from("<10I", obj, table + index * stride)
        if hdr[1:3] == (1, 6) and hdr[5] == 0x8000:
            return obj[hdr[4]:hdr[4] + hdr[5]]
    raise ValueError("No 32 KiB executable section")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Build paired serial-port test cartridges")
    parser.add_argument("output", type=Path)
    parser.add_argument("--clang", default="clang")
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    for system in ("gb", "gbc"):
        (args.output / f"stream.{system}").write_bytes(game_boy(system))
    (args.output / "stream.gba").write_bytes(advance(args.clang))
