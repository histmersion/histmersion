import argparse
import re
from pathlib import Path


class Reader:
    def __init__(self, content):
        self.content = content
        self.position = 0

    def take(self, size):
        result = self.content[self.position : self.position + size]
        if len(result) != size:
            raise ValueError("Truncated class file")
        self.position += size
        return result

    def u1(self):
        return int.from_bytes(self.take(1), "big")

    def u2(self):
        return int.from_bytes(self.take(2), "big")

    def u4(self):
        return int.from_bytes(self.take(4), "big")


def surface(content):
    reader = Reader(content)
    if reader.u4() != 0xCAFEBABE:
        raise ValueError("Invalid class file")
    reader.take(4)
    size = reader.u2()
    constants = [None]
    index = 1
    while index < size:
        tag = reader.u1()
        if tag == 1:
            encoded = reader.take(reader.u2()).replace(b"\xc0\x80", b"\x00")
            constants.append(encoded.decode("utf-8", errors="surrogatepass"))
        elif tag in (7, 8, 16, 19, 20):
            constants.append(reader.u2())
        elif tag in (3, 4, 9, 10, 11, 12, 17, 18):
            reader.take(4)
            constants.append(None)
        elif tag in (5, 6):
            reader.take(8)
            constants.extend([None, None])
            index += 1
        elif tag == 15:
            reader.take(3)
            constants.append(None)
        else:
            raise ValueError(f"Unknown constant tag {tag}")
        index += 1

    def text(index):
        value = constants[index]
        if isinstance(value, int):
            return text(value)
        if not isinstance(value, str):
            raise ValueError(f"Not a text constant {index}")
        return value

    def attributes():
        result = []
        for _ in range(reader.u2()):
            name = text(reader.u2())
            data = Reader(reader.take(reader.u4()))
            if name == "Signature":
                result.append("signature " + text(data.u2()))
            elif name == "Exceptions":
                exceptions = [text(data.u2()) for _ in range(data.u2())]
                result.append("throws " + ",".join(exceptions))
        return sorted(result)

    def members(kind):
        result = []
        for _ in range(reader.u2()):
            access = reader.u2()
            name = text(reader.u2())
            descriptor = text(reader.u2())
            extra = attributes()
            if access & 5:
                result.append(f"{kind} {access} {name} {descriptor} {' '.join(extra)}".strip())
        return sorted(result)

    access = reader.u2()
    name = text(reader.u2())
    parent = reader.u2()
    parent = text(parent) if parent else ""
    parents = [text(reader.u2()) for _ in range(reader.u2())]
    fields = members("field")
    methods = members("method")
    extra = attributes()
    if not access & 1 or "$anon" in name:
        return []
    declaration = f"class {access} {name} {parent} {','.join(parents)} {' '.join(extra)}".strip()
    return [declaration] + fields + methods


parser = argparse.ArgumentParser(description="Record a new plugin SPI generation from its compiled classes")
parser.add_argument("--classes", type=Path, required=True)
arguments = parser.parse_args()
workspace = Path(__file__).resolve().parents[2]
plugin = workspace / "modules/plugin-api/src/main/scala/com/histmersion/plugin/api/Plugin.scala"
version = re.search(r"def current: Spi = Spi\((\d+)\)", plugin.read_text())
if version is None:
    raise SystemExit("Cannot read Plugin.Spi.current")
root = arguments.classes.resolve(strict=True) / "com/histmersion/plugin/api"
if not root.is_dir():
    raise SystemExit("The class directory contains no plugin API package")
lines = [line for path in sorted(root.rglob("*.class")) for line in surface(path.read_bytes())]
if not lines:
    raise SystemExit("The plugin API public surface is empty")
out = workspace / "modules/plugin-api/spi" / version.group(1) / "plugin-api-api.txt"
listing = "\n".join(lines) + "\n"
if out.exists():
    if out.read_text() != listing:
        raise SystemExit("The SPI surface changed: bump Plugin.Spi before recording it")
    print(f"SPI {version.group(1)} matches {len(lines)} signature lines")
else:
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(listing)
    print(f"Recorded SPI {version.group(1)}: {len(lines)} signature lines")
