import re
import sys
from pathlib import Path

REWRITES = [
    (re.compile(r'(s?"""(?:[^"]|"(?!""))*""")\.getBytes\(UTF_8\)'), r"ByteFixture.of(\1)"),
    (re.compile(r'(?<![A-Za-z0-9_(])("(?:[^"\\\n]|\\.)*")\.getBytes\(UTF_8\)'), r"ByteFixture.of(\1)"),
    (re.compile(r"(?<![A-Za-z0-9_(])([a-z][A-Za-z0-9_]*)\.getBytes\(UTF_8\)"), r"ByteFixture.of(\1)"),
    (re.compile(r"\bArray\.emptyByteArray\b"), "Vector.empty[Byte]"),
    (re.compile(r"\bArray\[Byte\]"), "Vector[Byte]"),
    (
        re.compile(r"\b([A-Za-z][A-Za-z0-9_.]*)\(ByteArrayInputStream\(([A-Za-z0-9_.]+)\.toArray\)\)"),
        r"ByteFixture.streamed(\2)(\1)",
    ),
    (re.compile(r"\.bytes\.toArray\b"), ".bytes"),
    (re.compile(r"\.toByteArray\b(?!\.toVector)"), ".toByteArray.toVector"),
    (re.compile(r"\bBase64\.getEncoder\.encodeToString\(([A-Za-z0-9_]+)\.toArray\)"), r"ByteFixture.base64(\1)"),
    (re.compile(r"\bBase64\.getEncoder\.encodeToString\(([A-Za-z0-9_]+)\)"), r"ByteFixture.base64(\1)"),
    (
        re.compile(r"private val ([a-z][A-Za-z0-9]*) = AtomicReference\(bytes\)"),
        r"private val \1: AtomicReference[Vector[Byte]] = AtomicReference(bytes)",
    ),
    (
        re.compile(r'HexFormat\.of\(\)\.formatHex\(MessageDigest\.getInstance\("SHA-256"\)\.digest\(([A-Za-z0-9_]+)\.toArray\)\)'),
        r"ByteFixture.digest(\1)",
    ),
]


def rewritten(text):
    for pattern, replacement in REWRITES:
        text = pattern.sub(replacement, text)
    return text


def main(paths):
    for raw in paths:
        path = Path(raw)
        text = path.read_text()
        updated = rewritten(text)
        if updated != text:
            path.write_text(updated)
            print(path)


main(sys.argv[1:])
