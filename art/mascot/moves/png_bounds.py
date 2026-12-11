"""Print the box around a PNG's visible pixels: left top right bottom width height.

Used by encode_moves.sh to warn when a rendered move leaves the camera's framing. Reads only
8-bit RGBA PNGs (what Blender writes for the mascot), with no image library.
"""
import struct
import sys
import zlib


def read_png(path):
    """Decode an 8-bit RGBA PNG.

    Args:
        path: The PNG file, e.g. "out/nod/f_004.png".

    Returns:
        (width, height, rows): each row a bytearray of RGBA bytes, top row first.
    """
    data = open(path, "rb").read()
    assert data[:8] == b"\x89PNG\r\n\x1a\n"
    pos, idat, w = 8, b"", 0
    while pos < len(data):
        n, kind = struct.unpack(">I4s", data[pos:pos + 8])
        body = data[pos + 8:pos + 8 + n]
        if kind == b"IHDR":
            w, h, depth, ctype = struct.unpack(">IIBB", body[:10])
            assert depth == 8 and ctype == 6, (depth, ctype)
        elif kind == b"IDAT":
            idat += body
        pos += 12 + n
    raw = zlib.decompress(idat)
    stride, bpp = w * 4, 4
    rows, prev, i = [], bytearray(stride), 0
    for _ in range(h):
        f = raw[i]; line = bytearray(raw[i + 1:i + 1 + stride]); i += 1 + stride
        for x in range(stride):
            a = line[x - bpp] if x >= bpp else 0
            b = prev[x]
            c = prev[x - bpp] if x >= bpp else 0
            if f == 1: line[x] = (line[x] + a) & 255
            elif f == 2: line[x] = (line[x] + b) & 255
            elif f == 3: line[x] = (line[x] + (a + b) // 2) & 255
            elif f == 4:
                p = a + b - c; pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                line[x] = (line[x] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
        rows.append(line); prev = line
    return w, h, rows


w, h, rows = read_png(sys.argv[1])
t = int(sys.argv[2]) if len(sys.argv) > 2 else 40
xs, ys = [], []
for y, line in enumerate(rows):
    for x in range(w):
        if line[x * 4 + 3] > t:
            xs.append(x); ys.append(y)
print(min(xs), min(ys), max(xs), max(ys), w, h)
