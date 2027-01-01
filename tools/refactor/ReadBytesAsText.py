import sys
from pathlib import Path

OPENING = "String("
CLOSING = ".toArray, UTF_8)"


def rewritten(text):
    out = []
    index = 0
    while True:
        start = text.find(OPENING, index)
        if start < 0:
            out.append(text[index:])
            return "".join(out)
        if start > 0 and (text[start - 1].isalnum() or text[start - 1] in "_."):
            out.append(text[index : start + len(OPENING)])
            index = start + len(OPENING)
            continue
        depth = 0
        cursor = start + len(OPENING)
        end = -1
        while cursor < len(text):
            char = text[cursor]
            if char == "(":
                depth += 1
            elif char == ")":
                if depth == 0:
                    break
                depth -= 1
            elif depth == 0 and text.startswith(CLOSING, cursor):
                end = cursor
                break
            cursor += 1
        if end < 0:
            out.append(text[index : start + len(OPENING)])
            index = start + len(OPENING)
            continue
        inner = text[start + len(OPENING) : end]
        out.append(text[index:start])
        out.append(f"ByteFixture.text({inner})")
        index = end + len(CLOSING)


def main(paths):
    for raw in paths:
        path = Path(raw)
        text = path.read_text()
        updated = rewritten(text)
        if updated != text:
            path.write_text(updated)
            print(path)


main(sys.argv[1:])
