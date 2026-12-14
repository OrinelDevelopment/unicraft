#!/usr/bin/env python3
"""Generates Unicraft's original mod icon: a 32x32 pixel-art design scaled to 512 px.

Run from the repository root: python3 tools/icon.py
"""
import struct
import zlib

N, SCALE = 32, 16


def png(path, pixels, size):
    raw = b"".join(b"\x00" + bytes(c for px in row for c in px) for row in pixels)
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff)
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0))
                + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def c(h, a=255):
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


CLEAR = (0, 0, 0, 0)
img = [[CLEAR] * N for _ in range(N)]


def rect(x0, y0, x1, y1, col):
    for y in range(y0, y1):
        for x in range(x0, x1):
            img[y][x] = col


# Rounded dark tile.
rect(1, 0, 31, 32, c("0f1620")); rect(0, 1, 32, 31, c("0f1620"))
rect(1, 1, 31, 2, c("1b2836"))
# Window: frame, title bar, traffic lights.
rect(4, 6, 28, 26, c("2b3746"))
rect(4, 6, 28, 9, c("3a4859"))
img[7][6], img[7][8], img[7][10] = c("ff5f57"), c("febc2e"), c("28c840")
# Content: teal gradient.
for y in range(9, 25):
    t = (y - 9) / 15
    col = tuple(int(a + (b - a) * t) for a, b in zip((99, 227, 204), (34, 122, 113))) + (255,)
    rect(5, y, 27, y + 1, col)
# A small isometric voxel cube: right and left faces, then the top rhombus over them.
top, left, right = c("e8fff9"), c("1d4a49"), c("2a6d68")
rect(10, 13, 16, 21, left)
rect(16, 13, 22, 21, right)
rect(12, 21, 16, 22, left); rect(16, 21, 20, 22, right)
rect(14, 22, 16, 23, left); rect(16, 22, 18, 23, right)
for row, half in ((10, 2), (11, 4), (12, 6), (13, 6), (14, 4), (15, 2)):
    rect(16 - half, row, 16 + half, row + 1, top)
# Shadow under the floating window.
rect(7, 27, 25, 28, c("0a0f16"))

big = [[img[y // SCALE][x // SCALE] for x in range(N * SCALE)] for y in range(N * SCALE)]
png("src/main/resources/assets/unicraft/icon.png", big, N * SCALE)
print("wrote 512x512 icon")
