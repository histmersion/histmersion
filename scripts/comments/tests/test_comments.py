import os
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
import comments as c  # noqa: E402


def verdicts(language: str, text: str, name: str = "x") -> list[tuple[int, str, str]]:
    path = Path(name)
    return [(comment.first_line, comment.verdict, comment.text) for comment in c.comments_of(path, text, language)]


class ShellLexing(unittest.TestCase):
    def test_a_hash_inside_a_word_quotes_or_an_expansion_is_no_comment(self):
        text = "echo a#b 'x # y' \"p # q\" $# ${#list[@]} ${v#pre} $(echo '#') $'#'\n"
        self.assertEqual(verdicts("shell", text), [])

    def test_a_comment_at_a_word_start(self):
        text = "x=1 # set\n# alone\nf() { # body\n  :\n}\n"
        self.assertEqual(
            verdicts("shell", text),
            [(1, c.COUNTED, "# set"), (2, c.COUNTED, "# alone"), (3, c.COUNTED, "# body")],
        )

    def test_a_heredoc_body_is_data(self):
        text = "cat <<'EOF'\n# data\nEOF\ncat <<-X\n\t# more\n\tX\n# code\n"
        self.assertEqual(verdicts("shell", text), [(7, c.COUNTED, "# code")])

    def test_a_here_string_is_not_a_heredoc(self):
        self.assertEqual(verdicts("shell", "read a <<< \"$b\" # c\n"), [(1, c.COUNTED, "# c")])

    def test_a_comment_inside_a_command_substitution(self):
        self.assertEqual(verdicts("shell", "x=$(\n  # inner\n  date)\n"), [(2, c.COUNTED, "# inner")])

    def test_the_help_range_a_script_prints_is_exempt(self):
        text = "#!/bin/bash\n# usage\n# more\nset -euo pipefail\n# not help\nsed -n '2,/^set -euo/p' \"$0\"\n"
        self.assertEqual(
            [verdict for _, verdict, _ in verdicts("shell", text)],
            ["shebang", "help-text", "help-text", c.COUNTED],
        )
        numbered = "#!/bin/bash\n# usage\n# cut\nsed -n '2,2p' \"$0\"\n"
        self.assertEqual([verdict for _, verdict, _ in verdicts("shell", numbered)], ["shebang", "help-text", c.COUNTED])


class Directives(unittest.TestCase):
    def test_a_directive_alone_is_exempt(self):
        for text in ("# noqa", "# noqa: E402", "# type: ignore", "# type: ignore  # noqa: F401", "# shellcheck disable=SC2086"):
            self.assertEqual(c.judged(0, len(text), 2, 2, text).verdict, "directive", text)

    def test_prose_after_a_directive_is_counted_and_the_directive_kept(self):
        comment = c.judged(0, 0, 2, 2, "# noqa: BLE001 — a reason")
        self.assertEqual((comment.verdict, comment.keep), (c.COUNTED, "# noqa: BLE001"))
        comment = c.judged(0, 0, 2, 2, "# shellcheck disable=SC2086  # a reason")
        self.assertEqual((comment.verdict, comment.keep), (c.COUNTED, "# shellcheck disable=SC2086"))

    def test_a_word_that_starts_like_a_directive_is_prose(self):
        self.assertEqual(c.judged(0, 0, 2, 2, "# noqa-like prose").keep, "")

    def test_a_shebang_only_on_the_first_line(self):
        self.assertEqual(c.judged(0, 0, 1, 1, "#!/bin/sh").verdict, "shebang")
        self.assertEqual(c.judged(0, 0, 3, 3, "#!/bin/sh").verdict, c.COUNTED)


class PythonComments(unittest.TestCase):
    def test_comments_docstrings_and_the_pep723_header(self):
        text = (
            "#!/usr/bin/env python3\n# /// script\n# dependencies = []\n# ///\n"
            '"""Usage."""\nimport sys\n\n\ndef f():\n    """Doc."""\n    return 1  # one\n\n\nprint(__doc__)\n'
        )
        self.assertEqual(
            [(line, verdict) for line, verdict, _ in verdicts("python", text)],
            [(1, "shebang"), (2, "pep723-header"), (3, "pep723-header"), (4, "pep723-header"), (5, "help-text"),
             (10, c.COUNTED), (11, c.COUNTED)],
        )

    def test_a_module_docstring_no_code_reads_is_counted(self):
        self.assertEqual(verdicts("python", '"""Doc."""\nx = 1\n'), [(1, c.COUNTED, '"""Doc."""')])


class OtherLanguages(unittest.TestCase):
    def test_css_ignores_a_comment_marker_in_a_string(self):
        self.assertEqual(verdicts("css", 'a { content: "/* no */"; } /* yes */\n'), [(1, c.COUNTED, "/* yes */")])

    def test_javascript_tells_a_regex_from_a_comment(self):
        text = "const r = /a\\/\\/b/; const u = 'http://x'; // yes\nconst q = a / b / c;\n"
        self.assertEqual(verdicts("javascript", text), [(1, c.COUNTED, "// yes")])

    def test_sql_ignores_dashes_in_a_string(self):
        self.assertEqual(verdicts("sql", "select '--x' -- yes\n"), [(1, c.COUNTED, "-- yes")])

    def test_html_reads_its_inline_style_and_script(self):
        text = "<!-- a --><style>/* b */</style><script>// c\n</script>\n"
        self.assertEqual([body for _, _, body in verdicts("html", text)], ["<!-- a -->", "/* b */", "// c"])

    def test_vendored_code_is_exempt(self):
        self.assertEqual(verdicts("javascript", "// v\n", "web/vendor/lib.js"), [(1, "vendored", "// v")])


class Removal(unittest.TestCase):
    def strip(self, language: str, text: str) -> str:
        counted = [comment for comment in c.comments_of(Path("x"), text, language) if comment.verdict == c.COUNTED]
        return c.removed(text, counted)

    def test_a_whole_line_comment_goes_with_its_line_and_a_trailing_one_with_its_spaces(self):
        self.assertEqual(self.strip("shell", "#!/bin/sh\n# a\necho x  # b\necho y\n"), "#!/bin/sh\necho x\necho y\n")

    def test_a_directive_keeps_its_directive(self):
        text = "try:\n    pass\nexcept Exception:  # noqa: BLE001 — why\n    pass\n"
        self.assertEqual(self.strip("python", text), "try:\n    pass\nexcept Exception:  # noqa: BLE001\n    pass\n")

    def test_a_docstring_goes_and_the_code_is_proved_unchanged(self):
        text = 'def f():\n    """Doc."""\n    return 1\n'
        result = self.strip("python", text)
        self.assertEqual(result, "def f():\n    return 1\n")
        self.assertIsNone(c.python_unchanged(text, result))

    def test_the_python_proof_refuses_changed_code(self):
        self.assertEqual(c.python_unchanged("x = 1\n", "x = 2\n"), "the AST differs")

    def test_the_shell_proof_accepts_a_removal_and_refuses_changed_code(self):
        with tempfile.TemporaryDirectory() as directory:
            scratch = Path(directory) / "scratch"
            text = "#!/bin/bash\n# a\ncat <<'EOF'\n# data\nEOF\necho x # b\n"
            self.assertIsNone(c.shell_unchanged(text, self.strip("shell", text), scratch))
            self.assertEqual(c.shell_unchanged("echo x\n", "echo y\n", scratch), "bash reads different code")
            self.assertEqual(
                c.shell_unchanged("cat <<'EOF'\n# data\nEOF\n", "cat <<'EOF'\nEOF\n", scratch), "bash reads different code"
            )


if __name__ == "__main__":
    unittest.main()
