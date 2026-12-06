package com.histmersion.api.library

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.api.library.citations.{Contradictions, Graph, Neighbor}
import com.histmersion.api.library.sources.{Passages, Source, View}
import com.histmersion.kernel.boundary.text.Show.shown
import munit.FunSuite

final class LibraryMarkdownSuite extends FunSuite:
  private def rest: String =
    """{"kind":"unattributed","surface":"rest","plugin":null,"workflow":null,"agent":null,"job":null}"""

  private def neighbor(row: Vector[String]): String = row match
    case Vector(direction, kind, citekey, title, target) =>
      s"""{"direction":"$direction","kind":"$kind","citekey":"$citekey","title":"$title","status":"current",""" +
        s""""target":"$target","creator":$rest,"createdAt":"2026-01-02T03:04:05Z"}"""
    case _ => fail(s"a neighbor row has five fields: ${row.mkString(", ")}")

  private def neighbors(rows: Vector[Neighbor]): String =
    LibraryOperations.markdown(LibraryOperations.Neighbors, rows).shown

  private def source(json: String): String =
    LibraryOperations.markdown(LibraryOperations.ShowSource, readFromString[Source.Shown](json)).shown

  private def passages(json: String): String =
    LibraryOperations.markdown(LibraryOperations.ShowPassages, readFromString[Passages](json)).shown

  test("neighbors list outgoing, incoming, articles and names not in the corpus, as master's tool did"):
    val rows = Vector(
      neighbor(Vector("out", "challenges", "zqgamma1975_kings", "Kings of Zqland", "source")),
      neighbor(Vector("in", "refutes", "zqbeta2001_cove", "The Harbour at Zqcove", "source")),
      neighbor(Vector("out", "references", "zq_article", "Zq walls", "article")),
      neighbor(Vector("out", "references", "zq_lost", "", "unresolved"))
    ).map(json => readFromString[Neighbor](json))
    assertEquals(
      neighbors(rows),
      "### Sources\n\n**Outgoing (this → other)**\n- _challenges_ → [[zqgamma1975_kings]] — Kings of Zqland " +
        "_(current)_ · _Created by an unnamed caller via the REST API at 2026-01-02T03:04:05Z_\n\n" +
        "**Incoming (other → this)**\n- _refutes_ → [[zqbeta2001_cove]] — The Harbour at Zqcove _(current)_ · " +
        "_Created by an unnamed caller via the REST API at 2026-01-02T03:04:05Z_\n\n**Articles**\n" +
        "- _references_ → [Zq walls](/article/zq_article)\n\n**Not in the corpus yet**\n- _references_ → **zq_lost**"
    )
    assert(neighbors(Vector.empty).startsWith("_No references recorded._"))

  test("a graph lists its nodes by depth then citekey, the root marked, and its links"):
    val graph = readFromString[Graph](
      """{"root":"zqbeta2001_cove","depth":2,"nodes":[""" +
        """{"id":"zqgamma1975_kings","title":"Kings of Zqland","year":1975,"status":"superseded","depth":2},""" +
        """{"id":"zqbeta2001_cove","title":"The Harbour at Zqcove","year":2001,"status":"contested","depth":0},""" +
        """{"id":"zqalpha1990_tell","title":"The Walls of Zqtell","year":1990,"status":"current","depth":1}],""" +
        """"links":[{"source":"zqbeta2001_cove","target":"zqalpha1990_tell","kind":"refutes"}]}"""
    )
    assertEquals(
      LibraryOperations.markdown(LibraryOperations.ShowGraph, graph).shown,
      "### Source graph · zqbeta2001_cove (depth 2, 3 nodes, 1 link)\n\n**Nodes**\n" +
        "- [[zqbeta2001_cove]] (2001) _[contested]_ **root** — The Harbour at Zqcove\n" +
        "- [[zqalpha1990_tell]] (1990) _[current]_ d=1 — The Walls of Zqtell\n" +
        "- [[zqgamma1975_kings]] (1975) _[superseded]_ d=2 — Kings of Zqland\n\n**Links**\n" +
        "- `zqbeta2001_cove` →_refutes_ `zqalpha1990_tell`"
    )

  test("contradictions show each edge with the other side, or a disputed status"):
    val found = readFromString[Contradictions](
      """{"rows":[{"citekey":"zqbeta2001_cove","title":"The Harbour at Zqcove","year":2001,"status":"contested",""" +
        """"direction":"out","kind":"refutes","otherCitekey":"zqalpha1990_tell","otherTitle":"The Walls of Zqtell",""" +
        """"otherYear":1990,"otherStatus":"current"},{"citekey":"zqomega_x","title":"X","status":"debunked"}],""" +
        """"total":2}"""
    )
    assertEquals(
      LibraryOperations.markdown(LibraryOperations.ShowContradictions, found).shown,
      "### 2 contradiction(s)\n\n- **zqbeta2001_cove** (2001 · contested) — refutes → **zqalpha1990_tell** " +
        "(The Walls of Zqtell · 1990 · current)\n- **zqomega_x** (n.d. · debunked) — status: debunked\n\n" +
        "_Edge kinds: references, challenges, refutes, updates, superseded_by. An empty result is not evidence of " +
        "agreement._"
    )

  test("passages bold their matches and say how many more there are"):
    assertEquals(
      passages(
        """{"citekey":"zqalpha1990_tell","query":"Zqcove","regex":false,"matches":1,"capped":false,"total":2,""" +
          """"passages":[{"offset":0,"heading":"Zqtell > The harbour","text":"The harbour of Zqcove sent tin.",""" +
          """"matches":[{"start":15,"end":21}]}],"bodyChars":400}"""
      ),
      "## Passages: \"Zqcove\" in `zqalpha1990_tell`\n\n_1 match in 2 passages · showing 1 · matches in **bold** · " +
        "`get_source` with a passage's `offset` reads on from it_\n\n### 1 · offset 0 · § Zqtell > The harbour\n\n" +
        "The harbour of **Zqcove** sent tin.\n\n_1 more — raise limit or narrow the query._"
    )
    assertEquals(
      passages(
        """{"citekey":"zqalpha1990_tell","query":"z+","regex":true,"matches":0,"capped":false,"total":0,""" +
          """"passages":[],"bodyChars":400}"""
      ),
      "_No match for /z+/ in `zqalpha1990_tell` (400 chars searched)._"
    )

  private def detail(topics: String, regions: String): String =
    """{"source":{"citekey":"zqalpha1990_tell","uid":"0190a2b4-0000-7000-8000-000000000001",""" +
      """"title":"The Walls of Zqtell","authors":["Zqauthor, Ann"],"year":1990,"venue":"Journal of Zq Studies",""" +
      s""""status":"current","topics":$topics,"regions":$regions,"tags":["zq-walls"],""" +
      """"periodStart":-1700,"periodEnd":-1100,"summary":"A study. ","notes":" Notes. ","creator":""" + rest +
      ""","createdAt":"2026-01-02","updatedAt":"2026-01-02T00:00:00Z",""" +
      """"origin":"0190a2b4-0000-7000-8000-000000000002"},"findings":[{"uid":""" +
      """"0190a2b4-0000-7000-8000-000000000003","claim":"the walls were raised","regionName":"Zqtell",""" +
      """"lat":40.0,"lon":34.6,"periodStart":-1520,"periodEnd":-1480,"tags":[],"confidence":"high",""" +
      """"creator":""" + rest + ""","createdAt":"2026-01-02T03:04:05Z"}]}"""

  test("a source reads as master's view: header, chips, uid, creation, summary, notes and findings"):
    assertEquals(
      source(detail(topics = """["bronze age"]""", regions = """["Zqland"]""")),
      "# The Walls of Zqtell\n\n_[Zqauthor, Ann](/#author=Zqauthor%2C%20Ann) · 1990 · Journal of Zq Studies · " +
        "current · 1700 BCE–1100 BCE_\n\n**Topics:** [bronze age](/#topic=bronze%20age)  \n" +
        "**Regions:** [Zqland](/#place=Zqland)  \n**Tags:** [zq-walls](/#tag=zq-walls)  \n" +
        "**Uid:** 0190a2b4-0000-7000-8000-000000000001  \n" +
        "_Created by an unnamed caller via the REST API at 2026-01-02_\n\nA study.\n\n## Notes\n\nNotes.\n\n" +
        "## Findings (1)\n- the walls were raised  \n  _@ Zqtell (40.0, 34.6) · 1520 BCE–1480 BCE · (high) · " +
        "Created by an unnamed caller via the REST API at 2026-01-02T03:04:05Z_"
    )

  private def shown: Source.Shown = readFromString[Source.Shown](detail(topics = "[]", regions = "[]"))

  private def view(page: View): String = LibraryMarkdown.view(page).shown

  test("the view's record ends with the body as asked and the articles that mention the source"):
    val record = view(View.Whole(shown, View.Tail.Bare, Vector.empty))
    val sliced = View.Slice(View.Text("walls"), next = View.Offset(9), more = Some(View.Length(5)))
    assertEquals(
      view(
        View.Whole(
          shown,
          View.Tail.Sliced(sliced),
          Vector(
            View.Mention(View.Slug("zq_article"), Some(View.Title("Zq walls"))),
            View.Mention(View.Slug("zq_draft"), None)
          )
        )
      ),
      record + "\n\n---\n\nwalls\n\n_…5 more chars — pass offset=9_\n\n## Mentioned in articles (2)\n" +
        "- [Zq walls](/article/zq_article)\n- [zq_draft](/article/zq_draft)"
    )
    assertEquals(
      view(View.Whole(shown, View.Tail.Scan(Some(View.Text("# Zqtell"))), Vector.empty)),
      record + "\n\n---\n\n# Zqtell"
    )
    assertEquals(view(View.Whole(shown, View.Tail.Scan(None), Vector.empty)), record + "\n\n_(no full text stored)_")

  test("the view's sections: the summary, the findings without their creation, the notes, the contents, a slice"):
    assertEquals(
      view(View.Summary(shown.source)),
      "# The Walls of Zqtell\n\n_[Zqauthor, Ann](/#author=Zqauthor%2C%20Ann) · 1700 BCE–1100 BCE_\n\nA study."
    )
    assertEquals(
      view(View.Findings(shown.findings)),
      "## Findings (1)\n- the walls were raised  \n  _@ Zqtell (40.0, 34.6) · 1520 BCE–1480 BCE · (high)_"
    )
    assertEquals(view(View.Findings(Vector.empty)), "_(no findings)_")
    assertEquals(view(View.Notes(shown.source.notes)), "## Notes\n\nNotes.")
    assertEquals(view(View.Notes(None)), "_(no notes)_")
    assertEquals(
      view(
        View.Contents(
          Vector(View.Entry(View.Heading("Zqtell > The walls"), ord = View.Count(0), chars = View.Count(165)))
        )
      ),
      "### Table of Contents (1 heading(s))\n\n- **Zqtell > The walls** — ord 0, 165 chars"
    )
    assertEquals(view(View.Contents(Vector.empty)), "_(no headings in body)_")
    assertEquals(view(View.Excerpt(View.Slice(View.Text("fell."), View.Offset(40), None))), "fell.")

  test("a chip's link encodes its value as master's URLEncoder did; its label shows underscores as spaces"):
    val shown = source(detail(topics = """["Ḫattuša, 2"]""", regions = """["zq_land","a[b]"]"""))
    assert(shown.contains("**Topics:** [Ḫattuša, 2](/#topic=%E1%B8%AAattu%C5%A1a%2C%202)"), shown)
    assert(shown.contains("**Regions:** [zq land](/#place=zq_land), [a\\[b\\]](/#place=a%5Bb%5D)"), shown)
