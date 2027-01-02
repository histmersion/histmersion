import sys
from pathlib import Path

REWRITES = [
    ("      gated: Vector[ServerEndpoint[Any, Identity]],\n", ""),
    ("servedWith(rest, offered, gated, pages)", "servedWith(rest = rest, offered = offered, pages = pages)"),
    (
        "servedWith(endpoints, tools, Vector.empty, Vector.empty)",
        "servedWith(rest = endpoints, offered = tools, pages = Vector.empty)",
    ),
    (
        "servedWith(endpoints, tools, Vector.empty, articleRoutes.endpoints.toVector)",
        "servedWith(rest = endpoints, offered = tools, pages = articleRoutes.endpoints.toVector)",
    ),
    (")) ++ gated ++ pages :+ ApiFallback.route", ")) ++ pages :+ ApiFallback.route"),
]


def rewritten(text):
    for before, after in REWRITES:
        text = text.replace(before, after)
    return text


def main(paths):
    for path in map(Path, paths):
        text = path.read_text()
        result = rewritten(text)
        if result != text:
            path.write_text(result)
            print(f"rewrote {path}")


if __name__ == "__main__":
    main(sys.argv[1:])
