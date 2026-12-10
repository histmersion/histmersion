from pathlib import Path
import struct
import subprocess
import zlib


def chunk(name, content):
    payload = name + content
    return struct.pack(">I", len(content)) + payload + struct.pack(">I", zlib.crc32(payload))


def png(width, height, rgba):
    raw = b"".join(b"\0" + rgba[y * width * 4:(y + 1) * width * 4] for y in range(height))
    header = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b"")


def decoded(path):
    output = subprocess.check_output(["dwebp", "-quiet", "-pam", str(path), "-o", "-"])
    header, separator, rgba = output.partition(b"ENDHDR\n")
    if not separator:
        raise ValueError("missing PAM header")
    fields = dict(line.split(b" ", 1) for line in header.splitlines() if b" " in line)
    if fields[b"DEPTH"] != b"4" or fields[b"MAXVAL"] != b"255":
        raise ValueError("unexpected PAM layout")
    return int(fields[b"WIDTH"]), int(fields[b"HEIGHT"]), rgba


def write_fixture(directory, name, width, height, pixel):
    raw = bytearray()
    for y in range(height):
        raw.append(0)
        for x in range(width):
            raw.extend(pixel(x, y))
    header = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header)
    png += chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b"")
    source = directory / (name + ".png")
    source.write_bytes(png)
    for method in (0, 6):
        subprocess.run(
            ["cwebp", "-quiet", "-lossless", "-exact", "-m", str(method), "-q", "100",
             str(source), "-o", str(directory / (name + "-m" + str(method) + ".webp"))],
            check=True,
        )
        actual_width, actual_height, rgba = decoded(directory / (name + "-m" + str(method) + ".webp"))
        expected = bytes(channel for y in range(height) for x in range(width) for channel in pixel(x, y))
        if actual_width != width or actual_height != height or rgba != expected:
            raise ValueError("independent decoder disagrees: " + name)


def controlled(directory, name, transform, metadata):
    bits = []

    def put(value, count):
        bits.extend((value >> shift) & 1 for shift in range(count))

    def tree(value):
        put(1, 1)
        put(0, 1)
        wide = value > 1
        put(int(wide), 1)
        put(value, 8 if wide else 1)

    def image(pixel, main):
        put(0, 1)
        if main:
            put(0, 1)
        for value in ((pixel >> 8) & 255, (pixel >> 16) & 255, pixel & 255, pixel >> 24, 0):
            tree(value)

    put(8, 14)
    put(8, 14)
    put(1, 1)
    put(0, 3)
    put(1, 1)
    put(transform, 2)
    put(0, 3)
    image(metadata, False)
    put(0, 1)
    image(0x719f238d, True)
    payload = b"\x2f" + bytes(sum(bits[at + shift] << shift for shift in range(min(8, len(bits) - at)))
                               for at in range(0, len(bits), 8))
    body = b"WEBPVP8L" + struct.pack("<I", len(payload)) + payload
    body += b"\0" if len(payload) % 2 else b""
    target = directory / (name + ".webp")
    target.write_bytes(b"RIFF" + struct.pack("<I", len(body)) + body)
    width, height, rgba = decoded(target)
    (directory / (name + ".png")).write_bytes(png(width, height, rgba))


def entropy_fixture(directory, name):
    bits = []

    def put(value, count):
        bits.extend((value >> shift) & 1 for shift in range(count))

    def one(value):
        put(1, 1)
        put(0, 1)
        put(int(value > 1), 1)
        put(value, 8 if value > 1 else 1)

    def pair(first, second):
        put(1, 1)
        put(1, 1)
        put(int(first > 1), 1)
        put(first, 8 if first > 1 else 1)
        put(second, 8)

    def sparse(alphabet, second):
        put(0, 1)
        put(0, 4)
        for value in (0, 0, 1, 1):
            put(value, 3)
        put(0, 1)
        for symbol in range(alphabet):
            put(int(symbol in (0, second)), 1)

    width, height = (8, 4) if name == "entropy-groups" else (16, 2)
    put(width - 1, 14)
    put(height - 1, 14)
    put(1, 1)
    put(0, 3)
    put(0, 1)
    if name == "entropy-groups":
        put(0, 1)
        put(1, 1)
        put(0, 3)
        put(0, 1)
        pair(0, 1)
        for value in (0, 0, 255, 0):
            one(value)
        put(0, 1)
        put(1, 1)
        for pixel in (0xff556677, 0x71a1b2c3):
            for value in ((pixel >> 8) & 255, (pixel >> 16) & 255, pixel & 255, pixel >> 24, 0):
                one(value)
    else:
        cache = name == "colour-cache"
        put(int(cache), 1)
        if cache:
            put(1, 4)
        put(0, 1)
        sparse(282 if cache else 280, 280 if cache else 265)
        for value in (0, 0, 255, 1):
            one(value)
        put(0, 1)
        if cache:
            for index in range(width * height - 1):
                put(1, 1)
        else:
            put(1, 1)
            put(6, 3)
    payload = b"\x2f" + bytes(sum(bits[at + shift] << shift for shift in range(min(8, len(bits) - at)))
                               for at in range(0, len(bits), 8))
    body = b"WEBPVP8L" + struct.pack("<I", len(payload)) + payload
    body += b"\0" if len(payload) % 2 else b""
    target = directory / (name + ".webp")
    target.write_bytes(b"RIFF" + struct.pack("<I", len(body)) + body)
    width, height, rgba = decoded(target)
    (directory / (name + ".png")).write_bytes(png(width, height, rgba))


def main():
    directory = Path(__file__).resolve().parents[2] / "modules/boundary-raster/src/test/resources/webp"
    directory.mkdir(parents=True, exist_ok=True)
    write_fixture(directory, "solid", 1, 1, lambda x, y: (240, 17, 91, 255))
    for count in (2, 4, 16, 32):
        def pixel(x, y, count=count):
            index = (x + y * 7) % count
            return (index * 7 % 256, index * 29 % 256, index * 53 % 256, 255)
        write_fixture(directory, "palette" + str(count), 19, 13, pixel)
    write_fixture(directory, "gradient", 64, 64,
                  lambda x, y: (x * 4, y * 4, (x * 3 + y * 5) % 256, 255))
    write_fixture(directory, "alpha", 33, 17,
                  lambda x, y: ((x * 47 + y) % 256, (y * 71) % 256, (x + y * 11) % 256,
                                (x * 13 + y * 17) % 256))
    write_fixture(directory, "repeated", 128, 64,
                  lambda x, y: ((x % 11) * 23, (y % 7) * 31, ((x // 8 + y // 8) % 3) * 97, 255))
    write_fixture(directory, "regions", 256, 128,
                  lambda x, y: ((x * 173 + y * 3) % 256, (x + y * 97) % 256,
                                (x * y * 11) % 256, 255) if x < 128 else
                  ((x // 16 % 2) * 255, (y // 8 % 2) * 255, 0, 255))
    for mode in range(14):
        controlled(directory, "predictor" + str(mode), 0, 0xff000000 | (mode << 8))
    controlled(directory, "signed-colour", 1, 0xff7fff80)
    for name in ("entropy-groups", "colour-cache", "overlapping-reference"):
        entropy_fixture(directory, name)
    terrain = Path(__file__).resolve().parents[2] / "modules/util/basemap/infra/src/test/resources/terrain"
    terrain.mkdir(parents=True, exist_ok=True)
    write_fixture(terrain, "parent", 2, 2, lambda x, y: (128 + y, x, 0, 255))
    print("Wrote sixty-three raster fixtures and three terrain fixtures")


if __name__ == "__main__":
    main()
