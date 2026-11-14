#!/usr/bin/env python3
"""Check PT_LOAD alignment of every 64-bit Android .so in an APK/AAB (not ZIP alignment)."""
import argparse
import struct
import zipfile


def load_alignments(data):
    if data[:5] != b"\x7fELF\x02":
        raise ValueError("Expected a 64-bit ELF file")
    endian = "<" if data[5] == 1 else ">"
    phoff = struct.unpack_from(endian + "Q", data, 32)[0]
    size, count = struct.unpack_from(endian + "HH", data, 54)
    return [struct.unpack_from(endian + "Q", data, phoff + i * size + 48)[0]
            for i in range(count) if struct.unpack_from(endian + "I", data, phoff + i * size)[0] == 1]


def audit(path):
    checked = 0
    failures = []
    with zipfile.ZipFile(path) as archive:
        for name in archive.namelist():
            if name.endswith(".so") and any("/" + abi + "/" in name for abi in ("arm64-v8a", "x86_64")):
                checked += 1
                alignments = load_alignments(archive.read(name))
                if not alignments or any(value < 16384 for value in alignments):
                    failures.append((name, alignments))
    for name, alignment in failures:
        print("FAIL", name, alignment)
    print(f"{checked} 64-bit native libraries checked; {len(failures)} failures")
    return not failures


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("artifact")
    args = parser.parse_args()
    raise SystemExit(0 if audit(args.artifact) else 1)
