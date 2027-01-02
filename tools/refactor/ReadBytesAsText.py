import sys
from pathlib import Path

OPENING = "String("
CLOSINGS = (".toArray, UTF_8)", '.toArray, "UTF-8")')


def closing_at(text, cursor):
    return next((closing for closing in CLOSINGS if text.startswith(closing, cursor)), None)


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
            elif depth == 0 and closing_at(text, cursor):
                end = cursor
                closing = closing_at(text, cursor)
                break
            cursor += 1
        if end < 0:
            out.append(text[index : start + len(OPENING)])
            index = start + len(OPENING)
            continue
        inner = text[start + len(OPENING) : end]
        out.append(text[index:start])
        out.append(f"ByteFixture.text({inner})")
        index = end + len(closing)


def main(paths):
    for raw in paths:
        path = Path(raw)
        text = path.read_text()
        updated = rewritten(text)
        if updated != text:
            path.write_text(updated)
            print(path)


main(sys.argv[1:])
