# Working on these docs

The site uses the pinned [Zensical](https://zensical.org) in `docs/requirements.txt` and reads
`docs/mkdocs.yml`. Pages live in `docs/user-guide/`; build output is ignored under `docs/site/`.

## Build and preview

From the repository root:

```bash
just -f docs/Justfile venv
just -f docs/Justfile check
just -f docs/Justfile serve
```

`check` runs `zensical build --strict --clean`, checks rendered links and anchors, then runs the
checker's negative fixtures. `build` runs the same build and link check without the fixture suite.
Preview uses port 8001 (`HISTMERSION_DOCS_PORT`), separate from the application.
`just -f docs/Justfile docker-serve` provides the container preview.

CI and Read the Docs install `docs/requirements.txt` and run:

```bash
python scripts/docs/check.py
python -m unittest discover -s scripts/docs/tests -v
```

The check is deterministic and needs no running application or database. It covers every built
HTML page, raw HTML links and images, cross-page anchors, URL-escaped names, repository file
links and the Markdown links in `llms.txt`. Relative links must stay inside the site. Links
to repository files use GitHub; next targets are checked against this checkout and historical
master targets against `origin/master`. External services are not probed over the network.
CI checks out history; Read the Docs fetches `origin/master` before checking historical links.

The check never rewrites sources. S8 owns registry generation and its stale-output check; after
regenerating reference pages, run this check and require a clean diff when checking freshness.

## Generated pages

Reference generation belongs to M11 S8. Do not edit between `BEGIN` and `END` generated markers
in CLI and REST pages, or add a second hand-maintained command/tool/configuration inventory.
The inherited references are labelled pending regeneration until S8 lands. This site's passing
link check is not a claim that those inventories describe next.

## Screenshots

Screenshots await M10's finished pages and capture harness. The inherited PNGs illustrate master;
they are not next acceptance evidence. The page-by-page replacement list, including phone,
tablet and desktop views, is in {{ repo_file("rewrite/m11/acceptance.md") }}.

Do not run the retained `scripts/docs/screenshots.sh`: it targets master's server, uses a separate
database port and refers to a browser script absent from next. The replacement must use an
isolated `*_test` database on port 55473, scratch settings/data/home, an unused HTTP port and
fake providers. It must not reach an installed server or model account.

When M10 supplies captures, keep alt text and captions, map attribution, fixed viewport and clock,
and deterministic demo data. Commit the PNGs with the pages they illustrate. Light/dark fragments
such as `#only-light` on image files are theme selectors, not HTML anchors.

## Rules for pages

- Write user pages for people who are not programmers. Define terms and use short sentences.
  Technical depth belongs in Reference or Contributing. Follow {{ repo_file("docs/writing-guide.md") }}.
- Verify commands, flags, settings and defaults against next's catalogues and settings declarations.
  Never promise a command just because master provided it.
- Use normal relative links between site pages. For files elsewhere in the repository use the
  `repo_file` macro in `docs/main.py`, which makes a GitHub link to next.
- Jinja is active. Wrap literal template syntax in a Jinja raw block.
- Use Mermaid for flows. Use screenshots for the interface. Follow
  {{ repo_file("docs/visualization-guide.md") }} for maps and uncertainty.
- Keep secrets, personal details and machine-specific paths out of examples.
- Link [Responsible use](../responsible-use.md) from instructions for fetching or publishing content.

The full master-to-next page and ADR accounting is in
{{ repo_file("rewrite/m11/docs-audit.md") }}. Do not drop a section silently.
