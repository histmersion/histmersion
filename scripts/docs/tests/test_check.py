import importlib.util
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


spec = importlib.util.spec_from_file_location("docs_check", Path(__file__).parents[1] / "check.py")
docs_check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(docs_check)


class LinkCheckSuite(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name).resolve()
        self.site = self.root / "site"
        self.site.mkdir()

    def write(self, name, text):
        path = self.site / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def check(self):
        return docs_check.check_site(self.root, self.site)

    def test_existing_pages_anchors_images_and_encoded_paths(self):
        self.write("index.html", '<a href="page/#a%20b">page</a><img src="some%20image.svg#only-light">')
        self.write("page/index.html", '<h1 id="a b">Heading</h1><a href="../">home</a>')
        self.write("some image.svg", "<svg></svg>")
        self.assertEqual(self.check(), [])

    def test_missing_page_fails(self):
        self.write("index.html", '<a href="missing/">broken</a>')
        self.assertIn("target does not exist: missing/", self.check()[0])

    def test_missing_anchor_fails(self):
        self.write("index.html", '<a href="#missing">broken</a>')
        self.assertIn("anchor does not exist: #missing", self.check()[0])

    def test_cross_page_anchor_fails(self):
        self.write("index.html", '<a href="other.html#missing">broken</a>')
        self.write("other.html", '<h1 id="present">Present</h1>')
        self.assertIn("anchor does not exist: other.html#missing", self.check()[0])

    def test_missing_image_fails(self):
        self.write("index.html", '<img src="missing.png">')
        self.assertIn("target does not exist: missing.png", self.check()[0])

    def test_link_outside_site_fails_even_when_file_exists(self):
        (self.root / "README.md").write_text("# Read me", encoding="utf-8")
        self.write("index.html", '<a href="../README.md">outside</a>')
        self.assertIn("link leaves the site", self.check()[0])

    def test_llms_links_and_anchors_are_checked(self):
        self.write("index.html", '<h1 id="welcome">Welcome</h1>')
        self.write("llms.txt", "[Welcome](./#welcome)\n\n[Broken](./#missing)")
        self.assertEqual(len(self.check()), 1)
        self.assertIn("llms.txt: anchor does not exist", self.check()[0])

    def test_repository_file_from_macro_is_checked(self):
        self.write("index.html", '<a href="https://github.com/histmersion/histmersion/blob/next/README.md">code</a>')
        self.assertIn("repository target does not exist", self.check()[0])
        (self.root / "README.md").write_text("# Read me", encoding="utf-8")
        self.assertEqual(self.check(), [])

    def test_repository_heading_and_duplicate_heading_are_checked(self):
        (self.root / "README.md").write_text("# A `heading`\n\n## A heading\n", encoding="utf-8")
        self.write("index.html", '<a href="https://github.com/histmersion/histmersion/blob/next/README.md#a-heading-1">code</a>')
        self.assertEqual(self.check(), [])
        self.write("index.html", '<a href="https://github.com/histmersion/histmersion/blob/next/README.md#missing">code</a>')
        self.assertIn("repository anchor does not exist", self.check()[0])

    def test_absolute_site_paths_and_query_strings(self):
        self.write("index.html", '<a href="/other/?q=value#section">other</a>')
        self.write("other/index.html", '<h1 id="section">Section</h1>')
        self.assertEqual(self.check(), [])

    def test_external_services_do_not_need_network_access(self):
        self.write("index.html", '<a href="https://example.org/page#section">external</a>')
        self.assertEqual(self.check(), [])

    def test_empty_site_fails(self):
        self.assertEqual(self.check(), ["site has no pages"])

    def build(self, text):
        source = self.root / "docs"
        source.mkdir()
        (source / "index.md").write_text(text, encoding="utf-8")
        config = self.root / "mkdocs.yml"
        config.write_text(
            "site_name: Link fixtures\ndocs_dir: docs\nsite_dir: site\nvalidation:\n"
            "  links:\n    not_found: warn\n    anchors: warn\n",
            encoding="utf-8",
        )
        return subprocess.run(
            [sys.executable, "-m", "zensical", "build", "--strict", "--clean", "-f", str(config)],
            capture_output=True,
            text=True,
        )

    def test_strict_build_accepts_a_valid_anchor(self):
        result = self.build("# Present\n\n[Good](#present)\n")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_strict_build_refuses_a_broken_anchor(self):
        result = self.build("# Present\n\n[Broken](#missing)\n")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("anchor does not exist", result.stdout + result.stderr)

    def test_strict_build_refuses_a_broken_page(self):
        result = self.build("# Present\n\n[Broken](missing.md)\n")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("page does not exist", result.stdout + result.stderr)

    def test_every_user_guide_text_file_has_an_audit_row(self):
        root = Path(__file__).resolve().parents[3]
        audit = (root / "rewrite/m11/docs-audit.md").read_text(encoding="utf-8")
        recorded = set(re.findall(r"^\| `([^`]+)` \|", audit, re.MULTILINE))
        guide = root / "docs/user-guide"
        pages = {str(path.relative_to(guide)) for path in guide.rglob("*.md")} | {"llms.txt"}
        self.assertEqual(recorded, pages)


if __name__ == "__main__":
    unittest.main()
