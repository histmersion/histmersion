import argparse
import re
import subprocess
import sys
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import unquote, urlsplit

import markdown

sys.path.insert(0, str(Path(__file__).resolve().parent))
import numbering


class Links(HTMLParser):
    def __init__(self, source):
        super().__init__(convert_charrefs=True)
        self.ids = set()
        self.targets = []
        self.feed(source)

    def handle_starttag(self, tag, attributes):
        attributes = dict(attributes)
        for key in ("id", "name") if tag == "a" else ("id",):
            if attributes.get(key):
                self.ids.add(attributes[key])
        for key in ("href", "src", "poster"):
            if attributes.get(key):
                self.targets.append(attributes[key])


class GithubHeadings(HTMLParser):
    def __init__(self, source):
        super().__init__(convert_charrefs=True)
        self.ids = set()
        self.heading = None
        self.feed(markdown.markdown(source, extensions=["fenced_code", "tables"]))

    def handle_starttag(self, tag, attributes):
        if tag in ("h1", "h2", "h3", "h4", "h5", "h6"):
            self.heading = []
        identifier = dict(attributes).get("id")
        if identifier:
            self.ids.add(identifier)

    def handle_data(self, data):
        if self.heading is not None:
            self.heading.append(data)

    def handle_endtag(self, tag):
        if tag in ("h1", "h2", "h3", "h4", "h5", "h6") and self.heading is not None:
            slug = re.sub(r"[^\w\- ]", "", "".join(self.heading).lower()).replace(" ", "-")
            identifier = slug
            count = 0
            while identifier in self.ids:
                count += 1
                identifier = f"{slug}-{count}"
            self.ids.add(identifier)
            self.heading = None


def repository_target(root, url):
    parsed = urlsplit(url)
    if parsed.netloc != "github.com":
        return None
    parts = unquote(parsed.path).strip("/").split("/", 4)
    if parts[:2] != ["histmersion", "histmersion"] or len(parts) != 5:
        return None
    kind, branch, path = parts[2:]
    if kind not in ("blob", "tree") or branch not in ("next", "master"):
        return None
    if branch == "next":
        target = (root / path).resolve()
        if not target.is_relative_to(root) or not target.exists():
            return f"repository target does not exist: {url}"
        text = target.read_text(encoding="utf-8") if target.suffix == ".md" else None
    else:
        found = subprocess.run(
            ["git", "show", f"origin/master:{path}"],
            cwd=root,
            capture_output=True,
        )
        if found.returncode:
            return f"master repository target does not exist: {url}"
        text = found.stdout.decode("utf-8") if path.endswith(".md") else None
    anchor = unquote(parsed.fragment).removeprefix("user-content-")
    if anchor and text is not None and anchor not in GithubHeadings(text).ids:
        return f"repository anchor does not exist: {url}"
    return None


def check_site(root, site):
    root = root.resolve()
    site = site.resolve()
    pages = {
        path: Links(path.read_text(encoding="utf-8"))
        for path in sorted(site.rglob("*.html"))
    }
    llms = site / "llms.txt"
    if llms.exists():
        pages[llms] = Links(markdown.markdown(llms.read_text(encoding="utf-8")))
    errors = []
    if not pages:
        errors.append("site has no pages")
    for source, links in pages.items():
        for url in links.targets:
            parsed = urlsplit(url)
            if parsed.scheme or parsed.netloc:
                problem = repository_target(root, url)
                if problem:
                    errors.append(f"{source.relative_to(site)}: {problem}")
                continue
            path = unquote(parsed.path)
            target = ((site / path.lstrip("/")) if path.startswith("/") else source.parent / path).resolve()
            if not path:
                target = source
            if not target.is_relative_to(site):
                errors.append(f"{source.relative_to(site)}: link leaves the site: {url}")
                continue
            if target.is_dir():
                target /= "index.html"
            if not target.is_file():
                errors.append(f"{source.relative_to(site)}: target does not exist: {url}")
                continue
            anchor = unquote(parsed.fragment)
            if anchor and target.suffix == ".html" and anchor not in pages[target].ids:
                errors.append(f"{source.relative_to(site)}: anchor does not exist: {url}")
    return sorted(set(errors))


def main():
    parser = argparse.ArgumentParser(description="Build the docs strictly and check rendered links, images and llms.txt")
    parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    clashes = numbering.check_records(root)
    for clash in clashes:
        print(clash, file=sys.stderr)
    if clashes:
        return 1
    built = subprocess.run(
        [sys.executable, "-m", "zensical", "build", "--strict", "--clean", "-f", "docs/mkdocs.yml"],
        cwd=root,
    )
    if built.returncode:
        return built.returncode
    errors = check_site(root, root / "docs" / "site")
    for error in errors:
        print(error, file=sys.stderr)
    if errors:
        print(f"{len(errors)} broken documentation targets", file=sys.stderr)
        return 1
    print("Rendered links, anchors, images, repository files and llms.txt passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
