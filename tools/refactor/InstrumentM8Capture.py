import argparse
import difflib
from pathlib import Path
import subprocess


PIN = "4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21"
ROOT = Path(__file__).resolve().parents[2]
DIRECTORY = "modules/server/src/test/scala/com/histmersion/server/"


def replace_once(source, before, after):
    if source.count(before) != 1:
        raise ValueError(f"expected exactly one instrumentation site: {before}")
    return source.replace(before, after, 1)


def instrument(suite, source):
    cfg = "cfg" if suite == "CatalogueOracleSuite" else "cfgFor(name)"
    source = replace_once(source, '      try body(s"http://127.0.0.1:${b.port}")',
                          f'      M8Capture.serving(b.port, "{suite}", {cfg}.db.url.value, tmp)\n'
                          '      try body(s"http://127.0.0.1:${b.port}")')
    source = replace_once(source, "      finally b.stop()", "      finally\n        M8Capture.stopped(b.port)\n        b.stop()")
    if "http.send(" not in source:
        raise ValueError(f"no request capture site in {suite}")
    source = source.replace("http.send(", "M8Capture.send(http, ")
    source = replace_once(source, "  override def afterSuite(): Unit =\n",
                          f'  override def afterSuite(): Unit =\n    M8Capture.finished("{suite}")\n')
    signature = "  private def compare(name: String, actual: String): Unit =\n"
    source = replace_once(source, signature, signature + f'    M8Capture.answer("{suite}", name, actual)\n')
    signature = next(line for line in source.splitlines() if "private def names(" in line)
    parameter = signature.split("names(")[1].split(":", 1)[0]
    renamed = signature.replace("def names(", "def uncapturedNames(")
    source = replace_once(source, signature,
                          signature + f'\n    M8Capture.identities("{suite}", uncapturedNames({parameter}))\n\n' + renamed)
    source = source.replace(
        '    def step(name: String, answer: String): String =\n      log ++= s"== $name\\n$answer\\n"\n      answer',
        '    def step(name: String, answer: => String): String = M8Capture.step(name) {\n'
        '      val result = answer\n      log ++= s"== $name\\n$result\\n"\n      result\n    }'
    )
    source = source.replace(
        '    def step(name: String, answer: String): Unit = log ++= s"== $name\\n$answer\\n"',
        '    def step(name: String, answer: => String): Unit = M8Capture.step(name) {\n'
        '      val result = answer\n      val _ = log ++= s"== $name\\n$result\\n"\n    }'
    )
    if 'def step(name: String, answer: String)' in source:
        raise ValueError(f"an uninstrumented step remains in {suite}")
    return source


def patch():
    out = []
    sources = {}
    for domain in ("Data", "Library", "Research", "Catalogue", "Media"):
        suite = f"{domain}OracleSuite"
        path = DIRECTORY + suite + ".scala"
        before = subprocess.check_output(["git", "-C", str(ROOT), "show", f"{PIN}:{path}"], text=True)
        after = instrument(suite, before)
        sources[path] = after
        out.extend(difflib.unified_diff(before.splitlines(keepends=True), after.splitlines(keepends=True),
                                        fromfile="a/" + path, tofile="b/" + path))
    path = DIRECTORY + "DataTreeOracleSuite.scala"
    before = subprocess.check_output(["git", "-C", str(ROOT), "show", f"{PIN}:{path}"], text=True)
    after = replace_once(before, '      try\n        val url = s"http://127.0.0.1:${b.port}"',
                         '      M8Capture.serving(b.port, "DataTreeOracleSuite", l.config.db.url.value, root)\n'
                         '      try\n        val url = s"http://127.0.0.1:${b.port}"')
    after = replace_once(after, "      finally b.stop()", "      finally\n        M8Capture.stopped(b.port)\n        b.stop()")
    after = after.replace("http.send(", "M8Capture.send(http, ")
    after = replace_once(after, "    val actual = tree()", '    M8Capture.finished("DataTreeOracleSuite")\n    val actual = tree()')
    sources[path] = after
    out.extend(difflib.unified_diff(before.splitlines(keepends=True), after.splitlines(keepends=True),
                                    fromfile="a/" + path, tofile="b/" + path))
    helper = (ROOT / "scripts/dev/m8/M8Capture.scala").read_text()
    out.extend(difflib.unified_diff([], helper.splitlines(keepends=True), fromfile="/dev/null", tofile="b/" + DIRECTORY + "M8Capture.scala"))
    return "".join(out), sources


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", type=Path, required=True)
    options = parser.parse_args()
    output, _ = patch()
    options.output.parent.mkdir(parents=True, exist_ok=True)
    options.output.write_text(output)
