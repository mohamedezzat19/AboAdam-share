#!/usr/bin/env python3
"""Create compact AOD1 content-defined APK delta patches.

Format: gzip(AOD1 header + ordered COPY/DATA operations). COPY operations refer
to byte ranges in the old APK; DATA operations carry new bytes. The Android
side verifies the reconstructed APK SHA-256 before it can be installed.
"""
import argparse
import gzip
import hashlib
import struct
from pathlib import Path

WINDOW = 64
MIN_CHUNK = 2048
MAX_CHUNK = 65536
MASK = (1 << 13) - 1
TABLE = [int.from_bytes(hashlib.sha256(b"AOD1-gear" + bytes([i])).digest()[:8], "big") for i in range(256)]
MAGIC = b"AOD1"


def rotl(value, bits=1):
    return ((value << bits) | (value >> (64 - bits))) & 0xFFFFFFFFFFFFFFFF


def chunks(data):
    start = 0
    h = 0
    window = bytearray()
    for i, byte in enumerate(data):
        if len(window) == WINDOW:
            old = window.pop(0)
            h ^= rotl(TABLE[old], WINDOW % 64)
        window.append(byte)
        h = rotl(h) ^ TABLE[byte]
        length = i + 1 - start
        if length >= MIN_CHUNK and ((h & MASK) == 0 or length >= MAX_CHUNK):
            yield start, data[start:i + 1]
            start = i + 1
            h = 0
            window.clear()
    if start < len(data):
        yield start, data[start:]


def make_patch(base_path, target_path, output_path):
    base = Path(base_path).read_bytes()
    target = Path(target_path).read_bytes()
    index = {}
    for offset, block in chunks(base):
        index.setdefault(hashlib.sha256(block).digest(), []).append((offset, len(block)))

    ops = []
    for _, block in chunks(target):
        digest = hashlib.sha256(block).digest()
        match = next((item for item in index.get(digest, ()) if item[1] == len(block)), None)
        if match:
            offset, length = match
            if ops and ops[-1][0] == 0 and ops[-1][1] + ops[-1][2] == offset:
                ops[-1] = (0, ops[-1][1], ops[-1][2] + length)
            else:
                ops.append((0, offset, length))
        else:
            if ops and ops[-1][0] == 1:
                ops[-1] = (1, ops[-1][1] + block)
            else:
                ops.append((1, block))

    with gzip.open(output_path, "wb", compresslevel=9, mtime=0) as out:
        out.write(struct.pack(">4sQ32sI", MAGIC, len(target), hashlib.sha256(target).digest(), len(ops)))
        for op in ops:
            if op[0] == 0:
                out.write(struct.pack(">BQI", 0, op[1], op[2]))
            else:
                out.write(struct.pack(">BI", 1, len(op[1])))
                out.write(op[1])

    patch_size = Path(output_path).stat().st_size
    print(f"base={len(base)} target={len(target)} patch={patch_size} saved={max(0, 100 - patch_size * 100 // max(1, len(target)))}%")
    return patch_size


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("base")
    parser.add_argument("target")
    parser.add_argument("output")
    parser.add_argument("--max-ratio", type=float, default=0.90)
    args = parser.parse_args()
    size = make_patch(args.base, args.target, args.output)
    target_size = Path(args.target).stat().st_size
    if size >= int(target_size * args.max_ratio):
        Path(args.output).unlink(missing_ok=True)
        print("delta_not_efficient; use full APK")
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
