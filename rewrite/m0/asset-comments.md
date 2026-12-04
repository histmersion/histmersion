# M0: the comments of the reused assets (2026-12-04)

The assets `next` keeps from `master` (the converter, runtimes, bundle scripts, skills and agents, `style.css`, map
styles, vendored fonts, docs) were inventoried against the non-Scala comment scan of `rewrite/enforcement.md` §5.7
(SQL, CSS, JavaScript, HTML, shell, Python). Coordinator's call, the owner may veto: no exemption for the assets; what
a comment carried moves to an ADR (a decision), an issue (a workaround) or nowhere (a restatement).

The tool is `scripts/comments/comments.py` (tests: `python3 -I scripts/comments/tests/test_comments.py`):

```
python3 scripts/comments/comments.py inventory   # one row per comment: path, language, lines, verdict, text, kept directive
python3 scripts/comments/comments.py check       # exit 1 while a counted comment remains (0 on this branch)
python3 scripts/comments/comments.py strip       # remove them, a file written only when proved unchanged as code
```

The proof per changed file: Python, the AST with docstrings set aside is equal; shell, `bash -n` passes and
`declare -f` of the file read as a function body prints the same code (bash's own parser; heredoc bodies included).
For SQL, CSS, JavaScript and HTML the tool refuses to strip (there was nothing to strip).

## What the scan exempts

| verdict | what | source |
|---|---|---|
| vendored | any file under a `vendor/` directory (maplibre-gl, maplibre-contour, lucide, fonts) | enforcement.md §5.7, the brief |
| shebang | `#!` on line 1 | enforcement.md §5.7 |
| pep723-header | `# /// script` … `# ///` | enforcement.md §5.7 |
| using-directive | `//> using` | enforcement.md §5.7 |
| directive | `# noqa[: CODES]`, `# type: ignore[…]`, `# shellcheck key=value…`, alone or chained; prose after them is counted and removed, the directive stays | the brief (`# noqa`, `# shellcheck`); `# type: ignore` is the same kind (mypy) |
| help-text | a shell header inside a `sed -n 'A,B p' "$0"` range (B a line or a `/regex/`); a Python module docstring of a file that reads `__doc__` | the brief |

A heredoc body is data to the scan, as it is to bash: a comment inside a script or config a heredoc writes is not
seen. Three such comments were found by a line grep and removed by hand (below).

## Counted comments, classified (all removed)

| file | lines | kind | class | where it went |
|---|---|---|---|---|
| `scripts/bundle/relink.sh` | 11–45 | header: the relink's eleven steps and exit codes (outside the `sed -n '2,10p'` help) | restatement | the plugins guide (`docs/user-guide/plugins/installing.md`, *Relinking*), `docs/research-plugins.md`, ADR 0001 (build record), ADR 0003 (signing); the guide's memory default corrected from 12 to 16 GB, which the code uses |
| `scripts/bundle/relink.sh` | 208, 224, 232 | section rulers (`── 3. the toolchain ──`) | restatement | the `step` lines name them |
| `scripts/bundle/kit-common.sh` | 194, 203 | argument lists after `hk_write_build_record() {`, `hk_record_value() {` | restatement | — |
| `scripts/bundle/kit-common.sh` | 207 | a sentence cut off mid-way over `hk_build_current` | stale | ADR 0001 (*Nothing is linked twice*) |
| `scripts/bundle/server.sh` | 31 | "the stock binary's plugin-set record: first-party plugins only" | restatement | — |
| `scripts/agents/claude-overhead.sh` | 28 | the help's last line, cut off by `sed -n '2,27p'` | help text (range bug) | the range fixed to `2,28p`; now exempt |
| `scripts/agents/claude-overhead.sh` | 114 | "one arm per --from tree: …" over `run_from` | restatement | the help (`--from`) says it |
| `.claude/skills/scalafix/scripts/lib.sh` | 47 | prose after `# shellcheck disable=SC2086` ("$sources is a list of file names") | restatement | directive kept |
| `converter/app.py` | 31, 75, 97, 112, 163, 273 | prose after `# noqa: BLE001` (why each library failure is caught) | decision | ADR 0013, *A library's failure is an answer, never a crash*; directives kept |
| `db/gazetteer/build.py` | 610 | prose after `# noqa: BLE001` ("informational only": the name-index stat) | restatement | directive kept |
| `scripts/bundle/tests/relink-test.sh` | 23–25 (heredoc) | how the fake `java` tells its callers apart | restatement | the `case` arms say it; removed by hand |
| `scripts/bundle/tests/relink-test.sh` | 83 (heredoc) | "JVM mode: the launcher reports the plugin set it built at start" | restatement | removed by hand |
| `scripts/docs/screenshots.sh` | 73–74 (heredoc, HOCON) | why the demo server has agents on and no provider | decision | ADR 0012, *The documentation's screenshots*; removed by hand |

Totals: 51 comment lines removed by the tool from 7 files (shell 44, Python 7), 6 by hand from 2 files; 0 workarounds,
so no issue drafts.

## Exempt comments kept (per area)

| area | files | kept |
|---|---|---|
| bundle scripts (`scripts/bundle/`, its `tests/`) | 22 | 21 shebangs, 20 `shellcheck` directives, 97 help lines (install-linux 23, install-macos 32, tcc-check 33, relink 9) |
| agents tooling (`scripts/agents/`) | 3 | 1 shebang, 27 help lines, the module docstring `claude_overhead.py` prints, 1 `noqa` |
| docs tooling (`scripts/docs/`) | 1 | 1 shebang, 17 help lines |
| converter (`converter/`) | 1 | 17 `type: ignore` / `noqa` directives |
| seed data builders (`db/`) | 8 | 8 shebangs, 5 `noqa`, 3 module docstrings the builders print as usage |
| scalafix skill scripts (`.claude/skills/scalafix/scripts/`) | 4 | 3 shebangs, 24 help lines, 2 `shellcheck` |
| enforcement (`scripts/enforcement/`, `.claude/hooks/`) | 5 | 5 shebangs |
| this tool (`scripts/comments/`) | 2 | 1 shebang, 1 `noqa` |
| web (`modules/server/src/main/resources/web/`) | `style.css`, `boot.js`, `theme.js`, `index.html`, map styles | none: already clean |
| vendored (`web/vendor/`) | 4 scripts | 151 comment spans, untouched |
| docs code (`docs/main.py`, `docs/demo/*.mjs`, `extras.sql`) | 4 | none |

## Not scanned: config, data and prose

Outside the scan's languages, so untouched (no workaround or "for now" among them): `.gitignore` (17 lines),
`converter/pyproject.toml` (15), `runtime/postgres/pixi.toml` (9), `scripts/bundle/histmersion.conf.template` (30, the
user's settings file: its comments are the user's documentation), `.env.example` (27), `scripts/bundle/graalvm-pins.txt`
(18), `.readthedocs.yaml` (4), `docs/mkdocs.yml` (4), `docs/Justfile` (6), `docs/Dockerfile` (2),
`.git-blame-ignore-revs` (3); JSON has none. Markdown's `<!-- … -->` are functional markers (`only:interactive`,
`only:writer`, the generated sections' bounds) and prose.

## The build's scan (M-CHECK) — not implemented here

Left for the lane that owns `project/enforcement` (lane "M0 integration"), because it touches the build rules'
registries it is changing (`BuildRules.ids`, `Canary.scala`, `HistmersionBuild.scala`):

1. A build rule over every tracked file of the six languages, run before `test` (and so in CI's `testOnly *`), with
   the exemptions above. The tree passes today (`comments.py check` exits 0), so it can cover the whole tree at once.
2. Its id is a build rule's (E-COMMENT is the compiler plugin's), with a canary under
   `modules/enforcement-canaries/canaries/builds/<id>/` whose `-Dhistmersion.canary=<id>` adds one commented file.
3. Python docstrings count (as on `master`); a tokenizer alone does not see them. Either the build calls
   `scripts/comments/comments.py check` (then `scripts/comments/` joins `.github/enforcement/paths`), or the lexers
   are ported to the build's Scala, the docstring as the first string statement of a module, `class` or `def` body.
4. For the owner: §5.7 names only the shebang, `//> using` and the PEP 723 header; the scan also needs the `noqa`,
   `type: ignore` and `shellcheck` directives and the printed help text, and says that heredoc bodies are data.
