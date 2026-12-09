#!/usr/bin/env python3
"""Validate the bundled transparent Mila Browse brand PNG without third-party packages."""
from __future__ import annotations
import struct
import sys
import zlib
from pathlib import Path

path = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(
    "app/src/main/res/drawable-nodpi/mila_browse_logo.png"
)
data = path.read_bytes()
assert data.startswith(b"\x89PNG\r\n\x1a\n"), "brand image is not a PNG"
offset = 8
image_header = None
compressed = bytearray()
saw_end = False
while offset < len(data):
    assert offset + 12 <= len(data), f"truncated PNG chunk at byte {offset}"
    length = struct.unpack_from(">I", data, offset)[0]
    kind = data[offset + 4 : offset + 8]
    end = offset + 8 + length
    assert end + 4 <= len(data), f"truncated {kind!r} chunk"
    payload = data[offset + 8 : end]
    expected_crc = struct.unpack_from(">I", data, end)[0]
    assert zlib.crc32(kind + payload) & 0xFFFFFFFF == expected_crc, f"bad CRC in {kind!r}"
    if kind == b"IHDR":
        assert image_header is None and length == 13, "invalid PNG header"
        image_header = struct.unpack(">IIBBBBB", payload)
    elif kind == b"IDAT":
        compressed.extend(payload)
    elif kind == b"IEND":
        assert length == 0, "invalid IEND chunk"
        saw_end = True
        offset = end + 4
        break
    offset = end + 4
assert offset == len(data) and saw_end and image_header is not None and compressed, "incomplete PNG"
width, height, bit_depth, color_type, compression, filtering, interlace = image_header
assert (width, height) == (384, 384), f"unexpected logo dimensions: {width}x{height}"
assert bit_depth == 8 and color_type == 6, "logo must be 8-bit RGBA with transparency"
assert compression == 0 and filtering == 0 and interlace == 0, "unsupported PNG encoding"
raw = zlib.decompress(compressed)
expected = height * (1 + width * 4)
assert len(raw) == expected, f"decoded image data is short: expected {expected}, got {len(raw)}"
print(f"Brand asset OK: {path} ({width}x{height} RGBA, {len(data)} bytes; decoded {len(raw)} pixels rows)")
