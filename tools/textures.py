#!/usr/bin/env python3
"""Generates Unicraft's original 16x16 hardware textures (pure Python, no dependencies).

Run from the repository root: python3 tools/textures.py
"""
import os
import struct
import zlib

OUT = "src/main/resources/assets/unicraft/textures/block"


def png(path, pixels):
    raw = b"".join(b"\x00" + bytes(c for px in row for c in px) for row in pixels)
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff)
    data = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 16, 16, 8, 6, 0, 0, 0))
    data += chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(data)


def hexc(h, a=255):
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


def shade(c, d):
    return tuple(max(0, min(255, v + d)) for v in c[:3]) + (c[3],)


def canvas(color):
    return [[color] * 16 for _ in range(16)]


def noise(img, amount=6, seed=7):
    # Deterministic speckle for a brushed-metal feel.
    s = seed
    for y in range(16):
        for x in range(16):
            s = (s * 1103515245 + 12345) & 0x7fffffff
            img[y][x] = shade(img[y][x], (s % (2 * amount + 1)) - amount)
    return img


def rect(img, x0, y0, x1, y1, color):
    for y in range(y0, y1):
        for x in range(x0, x1):
            img[y][x] = color


CASE = hexc("2b2f36")
METAL = hexc("3a3f47")
LIGHT = hexc("565c66")
BLACK = hexc("15181d")
SCREEN = hexc("0c1117")
ACCENT = hexc("63e3cc")
GREEN = hexc("3ccf7a")
AMBER = hexc("e5b33a")


def computer_front():
    img = noise(canvas(CASE), 4)
    rect(img, 0, 0, 16, 1, shade(CASE, 18))
    rect(img, 3, 3, 13, 5, BLACK)          # optical slot
    rect(img, 4, 4, 12, 5, shade(BLACK, 12))
    for y in range(8, 13, 2):              # intake vents
        rect(img, 4, y, 12, y + 1, shade(CASE, -14))
    rect(img, 7, 14, 9, 15, ACCENT)        # power LED
    return img


def computer_side():
    img = noise(canvas(METAL), 5, 3)
    rect(img, 0, 0, 16, 1, shade(METAL, 16))
    rect(img, 2, 2, 14, 14, shade(METAL, -6))
    rect(img, 2, 2, 14, 3, shade(METAL, 10))
    return img


def computer_top():
    img = noise(canvas(METAL), 4, 11)
    for x in range(3, 13, 2):
        rect(img, x, 3, x + 1, 13, shade(METAL, -16))
    return img


def monitor_front():
    img = canvas(BLACK)
    rect(img, 1, 1, 15, 15, SCREEN)
    for y in range(1, 15):                  # subtle glass gradient
        for x in range(1, 15):
            if x + y < 9:
                img[y][x] = shade(SCREEN, 10)
    rect(img, 7, 15, 9, 16, shade(ACCENT, -60))
    return img


def monitor_back():
    img = noise(canvas(METAL), 4, 5)
    for y in range(4, 12, 2):
        rect(img, 4, y, 12, y + 1, shade(METAL, -14))
    return img


def stand():
    return noise(canvas(LIGHT), 5, 9)


def keyboard_top():
    img = canvas(shade(CASE, -6))
    for row, y in enumerate((2, 5, 8, 11)):
        offset = row % 2
        for x in range(1 + offset, 15, 2):
            img[y][x] = hexc("c9ced6")
            img[y + 1][x] = hexc("9aa1ab")
    rect(img, 4, 14, 12, 15, hexc("c9ced6"))  # space bar
    return img


def keyboard_side():
    img = canvas(shade(CASE, -10))
    rect(img, 0, 0, 16, 1, shade(CASE, 12))
    return img


def mouse_top():
    img = noise(canvas(hexc("d7dbe1")), 4, 13)
    rect(img, 8, 0, 9, 7, hexc("9aa1ab"))
    rect(img, 7, 2, 10, 4, ACCENT)
    return img


def server_front():
    img = noise(canvas(hexc("1d2127")), 3, 17)
    for i, y in enumerate((1, 5, 9, 13)):
        rect(img, 1, y, 15, y + 3, hexc("2b3038"))
        rect(img, 1, y, 15, y + 1, hexc("3a4049"))
        rect(img, 3, y + 1, 10, y + 2, BLACK)
        img[y + 1][12] = GREEN
        img[y + 1][13] = ACCENT if i % 2 == 0 else AMBER
    return img


def server_side():
    img = noise(canvas(hexc("2a2e35")), 4, 19)
    for y in range(0, 16, 4):
        rect(img, 0, y, 16, y + 1, hexc("1d2127"))
    return img


def server_top():
    img = noise(canvas(hexc("2a2e35")), 4, 23)
    for x in range(2, 14, 3):
        rect(img, x, 2, x + 2, 14, hexc("1d2127"))
    return img


TEXTURES = {
    "computer_front": computer_front, "computer_side": computer_side, "computer_top": computer_top,
    "monitor_front": monitor_front, "monitor_back": monitor_back, "monitor_stand": stand,
    "keyboard_top": keyboard_top, "keyboard_side": keyboard_side, "mouse_top": mouse_top,
    "server_front": server_front, "server_side": server_side, "server_top": server_top,
}

if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    for name, make in TEXTURES.items():
        png(os.path.join(OUT, name + ".png"), make())
    print("wrote", len(TEXTURES), "textures to", OUT)
