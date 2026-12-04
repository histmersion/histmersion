#!/usr/bin/env python3
from __future__ import annotations

import ast
import io
import os
import re
import subprocess
import sys
import tokenize
from dataclasses import dataclass
from pathlib import Path

USAGE = """usage: comments.py <command> [path ...]

  inventory [path ...]   every comment of the scanned languages, one tab-separated row each:
                         path, language, first line, last line, verdict, text
  check [path ...]       exit 1 when a comment that is not exempt remains
  strip path ...         remove the comments that are not exempt from the given files, each file
                         written only when its code is proved unchanged (Python: equal AST;
                         shell: bash -n and equal declare -f of the file as a function body)

Paths default to every file git tracks. Scanned: Python, shell, SQL, CSS, JavaScript, HTML.
Exempt: vendored code (a vendor/ directory), a shebang, a PEP 723 header, //> using, # noqa,
# shellcheck, and the help text a script prints from its own source (a shell header inside the
sed -n range read from "$0", the module docstring of a Python file that reads __doc__)."""

COUNTED = "counted"


@dataclass(frozen=True)
class Comment:
    start: int
    end: int
    first_line: int
    last_line: int
    verdict: str
    text: str
    keep: str = ""


DIRECTIVE = re.compile(
    r"#[ \t]*(?:noqa(?::[ \t]*[A-Z]+[0-9]+(?:[ \t]*,[ \t]*[A-Z]+[0-9]+)*)?"
    r"|type:[ \t]*ignore(?:\[[\w, -]*\])?"
    r"|shellcheck(?:[ \t]+[a-z-]+=[^\s#]+)+)"
    r"(?=\s|$)"
)


def directive_prefix(text: str) -> str:
    end = 0
    while True:
        match = DIRECTIVE.match(text, end)
        if match is None:
            return text[:end].rstrip()
        end = match.end()
        while end < len(text) and text[end] in " \t":
            end += 1


def language_of(path: Path, head: str) -> str | None:
    suffix = path.suffix.lower()
    by_suffix = {
        ".py": "python",
        ".sh": "shell",
        ".bash": "shell",
        ".sql": "sql",
        ".css": "css",
        ".js": "javascript",
        ".mjs": "javascript",
        ".html": "html",
        ".htm": "html",
    }
    if suffix in by_suffix:
        return by_suffix[suffix]
    first = head.split("\n", 1)[0]
    if first.startswith("#!"):
        if re.search(r"\b(ba|z)?sh\b", first):
            return "shell"
        if "python" in first:
            return "python"
    return None


def is_vendored(path: Path) -> bool:
    return "vendor" in path.parts


def line_starts(text: str) -> list[int]:
    starts = [0]
    for index, char in enumerate(text):
        if char == "\n":
            starts.append(index + 1)
    return starts


def line_of(starts: list[int], offset: int) -> int:
    low, high = 0, len(starts) - 1
    while low < high:
        middle = (low + high + 1) // 2
        if starts[middle] <= offset:
            low = middle
        else:
            high = middle - 1
    return low + 1


def judged(start: int, end: int, first_line: int, last_line: int, text: str) -> Comment:
    if first_line == 1 and text.startswith("#!"):
        return Comment(start, end, first_line, last_line, "shebang", text)
    if text.startswith("//> using"):
        return Comment(start, end, first_line, last_line, "using-directive", text)
    directive = directive_prefix(text)
    if directive == text.rstrip() and directive:
        return Comment(start, end, first_line, last_line, "directive", text)
    return Comment(start, end, first_line, last_line, COUNTED, text, directive)


def pep723_lines(text: str) -> set[int]:
    lines = text.split("\n")
    exempt: set[int] = set()
    for index, line in enumerate(lines):
        if re.fullmatch(r"# /// [a-zA-Z0-9-]+\s*", line):
            for end in range(index + 1, len(lines)):
                if lines[end].rstrip() == "# ///":
                    exempt.update(range(index + 1, end + 2))
                    break
                if not lines[end].startswith("#"):
                    break
    return exempt


def python_comments(text: str) -> list[Comment]:
    starts = line_starts(text)
    header = pep723_lines(text)
    found: list[Comment] = []
    for token in tokenize.generate_tokens(io.StringIO(text).readline):
        if token.type != tokenize.COMMENT:
            continue
        line, column = token.start
        start = starts[line - 1] + column
        end = start + len(token.string)
        if line in header:
            found.append(Comment(start, end, line, line, "pep723-header", token.string))
        else:
            found.append(judged(start, end, line, line, token.string))
    tree = ast.parse(text)
    reads_doc = re.search(r"\b__doc__\b", text) is not None
    for owner, node in docstring_nodes(tree):
        start = starts[node.lineno - 1] + node.col_offset
        end = starts[node.end_lineno - 1] + node.end_col_offset
        verdict = "help-text" if isinstance(owner, ast.Module) and reads_doc else COUNTED
        found.append(Comment(start, end, node.lineno, node.end_lineno, verdict, text[start:end]))
    return sorted(found, key=lambda comment: comment.start)


def docstring_nodes(tree: ast.AST) -> list[tuple[ast.AST, ast.Expr]]:
    owners = (ast.Module, ast.ClassDef, ast.FunctionDef, ast.AsyncFunctionDef)
    found = []
    for owner in ast.walk(tree):
        if isinstance(owner, owners) and owner.body:
            first = owner.body[0]
            if (
                isinstance(first, ast.Expr)
                and isinstance(first.value, ast.Constant)
                and isinstance(first.value.value, str)
            ):
                found.append((owner, first))
    return found


SHELL_WORD_BREAK = set(" \t\n;&|()<>")


class ShellLexer:
    def __init__(self, text: str) -> None:
        self.text = text
        self.position = 0
        self.comments: list[tuple[int, int]] = []
        self.pending_heredocs: list[tuple[str, bool]] = []

    def at(self, offset: int = 0) -> str:
        index = self.position + offset
        return self.text[index] if index < len(self.text) else ""

    def word_start(self) -> bool:
        return self.position == 0 or self.text[self.position - 1] in SHELL_WORD_BREAK

    def run(self) -> list[tuple[int, int]]:
        self.code(closer="")
        return self.comments

    def code(self, closer: str) -> None:
        depth = 0
        while self.position < len(self.text):
            char = self.at()
            if closer == ")" and char == ")" and depth == 0:
                self.position += 1
                return
            if char == "#" and self.word_start():
                end = self.text.find("\n", self.position)
                end = len(self.text) if end < 0 else end
                self.comments.append((self.position, end))
                self.position = end
            elif char == "\\":
                self.position += 2
            elif char == "'":
                self.single_quoted()
            elif char == '"':
                self.position += 1
                self.double_quoted()
            elif char == "`":
                self.backticks()
            elif char == "$":
                self.dollar()
            elif char == "<" and self.at(1) == "<" and self.at(2) != "<":
                self.heredoc_operator()
            elif char == "<" and self.at(1) == "<" and self.at(2) == "<":
                self.position += 3
            elif char == "\n":
                self.position += 1
                self.heredoc_bodies()
            elif char == "(":
                depth += 1
                self.position += 1
            elif char == ")":
                depth -= 1
                self.position += 1
            else:
                self.position += 1

    def single_quoted(self) -> None:
        end = self.text.find("'", self.position + 1)
        self.position = len(self.text) if end < 0 else end + 1

    def ansi_quoted(self) -> None:
        self.position += 2
        while self.position < len(self.text) and self.at() != "'":
            self.position += 2 if self.at() == "\\" else 1
        self.position += 1

    def double_quoted(self) -> None:
        while self.position < len(self.text):
            char = self.at()
            if char == '"':
                self.position += 1
                return
            if char == "\\":
                self.position += 2
            elif char == "`":
                self.backticks()
            elif char == "$":
                self.dollar()
            else:
                self.position += 1

    def backticks(self) -> None:
        self.position += 1
        while self.position < len(self.text) and self.at() != "`":
            self.position += 2 if self.at() == "\\" else 1
        self.position += 1

    def dollar(self) -> None:
        following = self.at(1)
        if following == "(" and self.at(2) == "(":
            self.position += 3
            self.arithmetic()
        elif following == "(":
            self.position += 2
            self.code(closer=")")
        elif following == "{":
            self.position += 2
            self.parameter()
        elif following == "'":
            self.position += 1
            self.ansi_quoted()
        else:
            self.position += 2 if following else 1

    def arithmetic(self) -> None:
        depth = 0
        while self.position < len(self.text):
            char = self.at()
            if char == ")" and self.at(1) == ")" and depth == 0:
                self.position += 2
                return
            if char == "(":
                depth += 1
            elif char == ")":
                depth -= 1
            elif char == "$":
                self.dollar()
                continue
            self.position += 1

    def parameter(self) -> None:
        while self.position < len(self.text):
            char = self.at()
            if char == "}":
                self.position += 1
                return
            if char == "\\":
                self.position += 2
            elif char == "'":
                self.single_quoted()
            elif char == '"':
                self.position += 1
                self.double_quoted()
            elif char == "$":
                self.dollar()
            else:
                self.position += 1

    def heredoc_operator(self) -> None:
        self.position += 2
        strip_tabs = self.at() == "-"
        if strip_tabs:
            self.position += 1
        while self.at() in (" ", "\t"):
            self.position += 1
        match = re.match(r"""(['"]?)([A-Za-z_0-9][A-Za-z_0-9.-]*)\1""", self.text[self.position :])
        if match is None:
            return
        self.pending_heredocs.append((match.group(2), strip_tabs))
        self.position += match.end()

    def heredoc_bodies(self) -> None:
        while self.pending_heredocs:
            delimiter, strip_tabs = self.pending_heredocs.pop(0)
            while self.position < len(self.text):
                end = self.text.find("\n", self.position)
                end = len(self.text) if end < 0 else end
                line = self.text[self.position : end]
                self.position = min(end + 1, len(self.text))
                if (line.lstrip("\t") if strip_tabs else line) == delimiter:
                    break


def shell_help_lines(text: str) -> set[int]:
    lines = text.split("\n")
    exempt: set[int] = set()
    for match in re.finditer(r"""sed -n '(\d+),(\d+|/[^/']*/)p' "\$0\"""", text):
        first = int(match.group(1))
        bound = match.group(2)
        if bound.isdigit():
            last = int(bound)
        else:
            pattern = re.compile(bound[1:-1])
            last = next(
                (number for number in range(first, len(lines) + 1) if pattern.search(lines[number - 1])),
                len(lines),
            )
        exempt.update(range(first, last + 1))
    return exempt


def shell_comments(text: str) -> list[Comment]:
    starts = line_starts(text)
    help_lines = shell_help_lines(text)
    found = []
    for start, end in ShellLexer(text).run():
        line = line_of(starts, start)
        body = text[start:end]
        if line in help_lines:
            found.append(Comment(start, end, line, line, "help-text", body))
        else:
            found.append(judged(start, end, line, line, body))
    return found


def c_like_comments(text: str, line_comment: str | None, quotes: str) -> list[tuple[int, int]]:
    found = []
    position = 0
    while position < len(text):
        char = text[position]
        if char in quotes:
            position += 1
            while position < len(text) and text[position] != char:
                position += 2 if text[position] == "\\" else 1
            position += 1
        elif text.startswith("/*", position):
            end = text.find("*/", position + 2)
            end = len(text) if end < 0 else end + 2
            found.append((position, end))
            position = end
        elif line_comment is not None and text.startswith(line_comment, position):
            end = text.find("\n", position)
            end = len(text) if end < 0 else end
            found.append((position, end))
            position = end
        else:
            position += 1
    return found


def javascript_comments(text: str) -> list[tuple[int, int]]:
    found = []
    position = 0
    previous = ""
    while position < len(text):
        char = text[position]
        if char in "'\"`":
            position += 1
            while position < len(text) and text[position] != char:
                position += 2 if text[position] == "\\" else 1
            position += 1
            previous = char
        elif text.startswith("/*", position) or text.startswith("//", position):
            closing = "*/" if text[position + 1] == "*" else "\n"
            end = text.find(closing, position + 2)
            end = len(text) if end < 0 else end + (2 if closing == "*/" else 0)
            found.append((position, end))
            position = end
        elif char == "/" and (previous == "" or previous in "(,=:[!&|?{};+-*%<>~^"):
            position += 1
            in_class = False
            while position < len(text) and (text[position] != "/" or in_class):
                if text[position] == "\\":
                    position += 1
                elif text[position] == "[":
                    in_class = True
                elif text[position] == "]":
                    in_class = False
                position += 1
            position += 1
            previous = "/"
        else:
            if not char.isspace():
                previous = char
            position += 1
    return found


def html_comments(text: str) -> list[tuple[int, int]]:
    found = []
    for match in re.finditer(r"<!--.*?-->", text, re.DOTALL):
        found.append((match.start(), match.end()))
    for match in re.finditer(r"(<style\b[^>]*>)(.*?)</style>", text, re.DOTALL | re.IGNORECASE):
        offset = match.start(2)
        found += [(offset + start, offset + end) for start, end in c_like_comments(match.group(2), None, "'\"")]
    for match in re.finditer(r"(<script\b[^>]*>)(.*?)</script>", text, re.DOTALL | re.IGNORECASE):
        offset = match.start(2)
        found += [(offset + start, offset + end) for start, end in javascript_comments(match.group(2))]
    return sorted(found)


def spans_to_comments(text: str, spans: list[tuple[int, int]]) -> list[Comment]:
    starts = line_starts(text)
    return [
        judged(start, end, line_of(starts, start), line_of(starts, max(start, end - 1)), text[start:end])
        for start, end in spans
    ]


def comments_of(path: Path, text: str, language: str) -> list[Comment]:
    if language == "python":
        found = python_comments(text)
    elif language == "shell":
        found = shell_comments(text)
    elif language == "sql":
        found = spans_to_comments(text, c_like_comments(text, "--", "'"))
    elif language == "css":
        found = spans_to_comments(text, c_like_comments(text, None, "'\""))
    elif language == "javascript":
        found = spans_to_comments(text, javascript_comments(text))
    else:
        found = spans_to_comments(text, html_comments(text))
    if is_vendored(path):
        return [Comment(c.start, c.end, c.first_line, c.last_line, "vendored", c.text) for c in found]
    return found


def tracked_files(root: Path, arguments: list[str]) -> list[Path]:
    listed = subprocess.run(
        ["git", "ls-files", "-z", "--", *arguments], cwd=root, check=True, capture_output=True
    ).stdout.decode("utf-8")
    return [Path(name) for name in listed.split("\0") if name and (root / name).is_file() and not (root / name).is_symlink()]


def scanned(root: Path, arguments: list[str]) -> list[tuple[Path, str, str]]:
    result = []
    for path in tracked_files(root, arguments):
        try:
            text = (root / path).read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue
        language = language_of(path, text[:200])
        if language is not None:
            result.append((path, text, language))
    return result


def removed(text: str, comments: list[Comment]) -> str:
    output = []
    cursor = 0
    for comment in comments:
        if comment.keep:
            output.append(text[cursor : comment.start] + comment.keep)
            cursor = comment.end
            continue
        line_begin = text.rfind("\n", 0, comment.start) + 1
        line_end = text.find("\n", comment.end)
        line_end = len(text) if line_end < 0 else line_end
        before = text[line_begin : comment.start]
        after = text[comment.end : line_end]
        if before.strip() == "" and after.strip() == "":
            output.append(text[cursor:line_begin])
            cursor = min(line_end + 1, len(text))
        else:
            output.append(text[cursor : comment.start].rstrip(" \t") if after.strip() == "" else text[cursor : comment.start])
            cursor = comment.end
    output.append(text[cursor:])
    return "".join(output)


def without_docstrings(tree: ast.AST) -> str:
    for owner, node in docstring_nodes(tree):
        owner.body = owner.body[1:] or [ast.Pass()]
    return ast.dump(tree, include_attributes=False)


def python_unchanged(before: str, after: str) -> str | None:
    try:
        after_tree = ast.parse(after)
    except SyntaxError as error:
        return f"the result does not parse: {error}"
    if without_docstrings(ast.parse(before)) != without_docstrings(after_tree):
        return "the AST differs"
    return None


BASH = "/bin/bash"
CANONICAL = 'shopt -s extglob; eval "__hmx_body() {\n$(cat "$1")\n}" && declare -f __hmx_body'


def shell_canonical(text: str, scratch: Path) -> tuple[int, str]:
    scratch.write_text(text, encoding="utf-8")
    syntax = subprocess.run([BASH, "-n", str(scratch)], capture_output=True, text=True)
    if syntax.returncode != 0:
        return syntax.returncode, syntax.stderr
    printed = subprocess.run(
        [BASH, "--norc", "--noprofile", "-c", CANONICAL, "canonical", str(scratch)], capture_output=True, text=True
    )
    return printed.returncode, printed.stdout + printed.stderr


def shell_unchanged(before: str, after: str, scratch: Path) -> str | None:
    before_code, before_form = shell_canonical(before, scratch)
    after_code, after_form = shell_canonical(after, scratch)
    scratch.unlink()
    if before_code != 0:
        return f"bash cannot read the original: {before_form.strip()}"
    if after_code != 0:
        return f"bash cannot read the result: {after_form.strip()}"
    if before_form != after_form:
        return "bash reads different code"
    return None


def command_inventory(root: Path, arguments: list[str]) -> int:
    for path, text, language in scanned(root, arguments):
        for comment in comments_of(path, text, language):
            flat = comment.text.replace("\t", " ").replace("\n", "\\n")
            print(
                f"{path}\t{language}\t{comment.first_line}\t{comment.last_line}\t{comment.verdict}\t{flat}\t{comment.keep}"
            )
    return 0


def command_check(root: Path, arguments: list[str]) -> int:
    failures = 0
    for path, text, language in scanned(root, arguments):
        for comment in comments_of(path, text, language):
            if comment.verdict == COUNTED:
                failures += 1
                print(f"{path}:{comment.first_line}: a comment in {language}: {comment.text.splitlines()[0]}")
    return 1 if failures else 0


def command_strip(root: Path, arguments: list[str]) -> int:
    if not arguments:
        print("strip needs the paths of the files to change", file=sys.stderr)
        return 2
    refused = 0
    for path, text, language in scanned(root, arguments):
        counted = [comment for comment in comments_of(path, text, language) if comment.verdict == COUNTED]
        if not counted:
            continue
        if language not in ("python", "shell"):
            print(f"{path}: no independent proof for {language}; remove these comments another way", file=sys.stderr)
            refused += 1
            continue
        result = removed(text, counted)
        if language == "python":
            problem = python_unchanged(text, result)
        else:
            problem = shell_unchanged(text, result, root / f".comments-scratch-{os.getpid()}")
        remaining = [comment for comment in comments_of(path, result, language) if comment.verdict == COUNTED]
        if problem is None and remaining:
            problem = f"{len(remaining)} comments remain"
        if problem is not None:
            print(f"{path}: not changed, {problem}", file=sys.stderr)
            refused += 1
            continue
        (root / path).write_text(result, encoding="utf-8")
        print(f"{path}: {len(counted)} comments removed")
    return 1 if refused else 0


def main(arguments: list[str]) -> int:
    commands = {"inventory": command_inventory, "check": command_check, "strip": command_strip}
    if not arguments or arguments[0] not in commands:
        print(USAGE, file=sys.stderr)
        return 2
    root = Path(
        subprocess.run(["git", "rev-parse", "--show-toplevel"], check=True, capture_output=True, text=True).stdout.strip()
    )
    return commands[arguments[0]](root, arguments[1:])


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
