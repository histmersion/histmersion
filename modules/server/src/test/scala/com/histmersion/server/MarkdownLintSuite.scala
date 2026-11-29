package com.histmersion
package server

import com.histmersion.server.MarkdownLint.Context
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.RawJson
import com.histmersion.util.problem.{Legacy, Problem}

import com.histmersion.testsupport.ComparedByValue.given

import hearth.kindlings.optics.syntax.*

import com.histmersion.config.*
import com.histmersion.domain.*
import MarkdownLint.Scan
import com.histmersion.api.checks.{FormatField, FormatIssue, FormatRule, FormatSeverity}
import com.histmersion.domain.research.workflows.ResearchTransformers.given
import com.histmersion.domain.research.workflows.ResearchTransformers.coverageView
import io.scalaland.chimney.dsl.*
import com.histmersion.api.library.Source
import com.histmersion.api.research.Article
import com.histmersion.api.research.Coverage
import com.histmersion.api.library.Citekey
import com.histmersion.api.catalogue.Year
import com.histmersion.api.library.Filter
import com.histmersion.lint.{tolerated, LintRule}

/** The formatting lint, pure: real-looking article and note Markdown in, findings out — and, for each problem the lint
  * calls an error, the rendered HTML to prove the page really does get it wrong (the lint parses with the page's own
  * flexmark configuration, so the two must agree).
  */
@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
class MarkdownLintSuite extends munit.FunSuite:

  private val article = Context(article = Context.Article(true))
  private def body(md: Scan.Text, ctx: Context = article) = MarkdownLint.issues(md, FormatField.Body, ctx)
  private def rules(md: Scan.Text, ctx: Context = article): List[FormatRule] = body(md, ctx).map(_.rule)
  private def fixed(md: Scan.Text, ctx: Context = article): Scan.Text = MarkdownLint.fix(md, FormatField.Body, ctx)._1
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def html(md: Scan.Text): String = MarkdownHtml.render(FullText.Shown.Markdown(md.value)).markup

  /** A clean article in the corpus's own conventions: `# Title`, sections, `[[citekey]]` citations (with labels, in
    * bold, in a Glossary TABLE with a `|label`), a `_Method_` line with snake_case citekeys, starred reconstructions
    * written as literals, a numbered list, a quote.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val clean = Scan.Text("""# Sea Peoples
      |
      |## Summary
      |
      |The Sea Peoples attacked Egypt around 1177 BCE [[cline2014_year]]. Drews argues for a military
      |explanation [[drews1993_end|Drews 1993]] (contested; challenged by [[cline2014]] in 2014).
      |
      |## What the sources say
      |
      |1. **Medinet Habu.** The reliefs show ships [[cline2014_year]].
      |2. **Ugarit.** The letters ask for help [[yon1989_ugarit]].
      |
      |The reconstructed sky god \*Dyēus and the form \*deiwos are cited as literals [[west2007_indo]].
      |Italic forms like *a/e/o*RC and single-*l* stems are fine [[nikolaev2007_achilles]].
      |
      |> "The year civilization collapsed" — the book's title [[cline2014_year]].
      |
      |## Not used
      |
      |- **[[frazer1922_goldenbough]]**: superseded method.
      |
      |## Glossary
      |
      || Term | Meaning |
      ||---|---|
      || **Wanax** | the Mycenaean king's title [[palaima1995_nature|Palaima]] |
      || *Tephra* | volcanic ash; dated layers link sites |
      |
      |_Method: search {place:"Aegean"} → frazer1922_goldenbough, harrison1912_themis; statuses checked._
      |""".stripMargin)

  test("an article in the corpus's own conventions has no formatting problem"):
    assertEquals(body(clean), Nil)
    // and the Glossary table really renders as a table, wikilink label and all
    assert(html(Scan.Text(Pages.linkProse(FullText.Shown.Markdown(clean.value), _ => None).value)).contains("<table>"))

  test("[[citekey]] and [[slug]] links are the corpus's link syntax, never a problem"):
    val md =
      Scan.Text("Text [[haak2015_massive]], [[bronze_age_collapse]], [[knapp2016]] and [[haak2015_massive|Haak]].\n")
    assertEquals(body(md), Nil)
    assertEquals(MarkdownLint.issues(md, FormatField.Notes), Nil)

  // ── the user's four examples ───────────────────────────────────────────────────────────────

  test("example 1: a table right under a paragraph does not render — and --fix adds the blank line"):
    val md = Scan.Text("""## Festivals
        |The four festivals mark the quarters [[koch2006_celtic]]:
        || Festival | Date |
        ||---|---|
        || Samain | 1 November |
        |""".stripMargin)
    assert(!html(md).contains("<table>"), "the page shows pipes, which is what the lint reports")
    val is = body(md)
    assertEquals(is.map(_.rule), List(FormatRule.TableNotRendered))
    assertEquals(is.head.severity, FormatSeverity.Error)
    assertEquals((is.head.line, is.head.column), (3, 1))
    assert(is.head.message.value.contains("no blank line"), is.head.message)
    val f = fixed(md)
    assert(html(f).contains("<table>"), f.value)
    assertEquals(body(f), Nil)

  test("example 1: a table with no delimiter row, or a delimiter row of the wrong width, is shown as text"):
    val noDelim = Scan.Text("| Term | Meaning |\n| Wanax | king |\n| Lawagetas | leader |\n")
    assert(!html(noDelim).contains("<table>"))
    assertEquals(rules(noDelim), List(FormatRule.TableNotRendered))
    assert(body(noDelim).head.message.value.contains("delimiter row"))
    val narrow = Scan.Text("| Term | Meaning | Source |\n|---|---|\n| Wanax | king | Linear B |\n")
    assert(!html(narrow).contains("<table>"))
    val m = body(narrow).head
    assertEquals(m.rule, FormatRule.TableNotRendered)
    assert(m.message.value.contains("3 cells") && m.message.value.contains("2"), m.message)

  test("a table row with extra cells (an unescaped pipe) or split across lines"):
    val md = Scan.Text("""| Site | Date |
        ||---|---|
        || Ugarit | 1185 BCE | burnt |
        || Pylos |
        |destroyed about 1180 BCE
        |""".stripMargin)
    val is = body(md)
    assertEquals(is.map(_.rule), List(FormatRule.TableColumns, FormatRule.TableColumns, FormatRule.TableColumns))
    assert(is.head.message.value.contains("dropped"), is.head.message)
    assertEquals(is(2).severity, FormatSeverity.Error) // the continuation line lands under the table
    // a `[[x|label]]` inside a cell is NOT an extra cell: the page rewrites the link before parsing
    assertEquals(body(Scan.Text("| A | B |\n|---|---|\n| [[cline2014_year|Cline]] | x |\n")), Nil)

  test("example 2: bold that does not pair — a space inside, an odd count — shows literally"):
    val md = Scan.Text("The ** Medinet Habu** reliefs and **Ugarit letters are primary [[cline2014_year]].\n")
    assert(html(md).contains("**"), html(md))
    val is = body(md)
    assertEquals(is.map(_.rule), List(FormatRule.Emphasis))
    assertEquals(is.head.severity, FormatSeverity.Error)
    val spaced = Scan.Text("The ** Medinet Habu** reliefs are primary [[cline2014_year]].\n")
    assertEquals(fixed(spaced), "The **Medinet Habu** reliefs are primary [[cline2014_year]].\n")
    assert(html(fixed(spaced)).contains("<strong>Medinet Habu</strong>"))

  test("example 2: starred reconstructions inside bold or between forms turn into italics"):
    // all four are live corpus lines; the page renders `*<em>…<em>…</em></em>`
    val lines = List(
      "- **Why no Greek *Yemo?** The PIE creation-by-sacrifice [[lincoln1975_creation]].",
      "- **pe-re-*82** — a Pylos goddess on tablets Tn 316 [[chadwick1976_mycenaean]].",
      "*An inheritance supplies the cosmogonic sacrifice (*Manu/*Yemo) and the kingship motif [[lincoln1975_creation]].*",
      "- ***Trito**: the \"Third\" — a PIE warrior-hero [[lincoln1975_creation]]."
    )
    lines.foreach { l =>
      val t = Scan.Text(l + "\n")
      assert(html(t).contains("<em>") || html(t).contains("*<strong>"), html(Scan.Text(l)))
      assertEquals(rules(t), List(FormatRule.Emphasis), l)
    }

  test("an underscore that opens italics with no partner, but never snake_case or a citekey"):
    assertEquals(rules(Scan.Text("A _Method line that never closes [[cline2014_year]].\n")), List(FormatRule.Emphasis))
    assertEquals(rules(Scan.Text("snake_case words and frazer1922_goldenbough are fine [[cline2014_year]].\n")), Nil)

  test("example 3: links the renderer cannot read"):
    val md = Scan.Text("""See [the reliefs] (https://example.org/habu) and [the letters](https://example.org/ugarit and
        |<https://example.org/open and [](https://example.org/x) and [text]() [[cline2014_year]].
        |""".stripMargin)
    val is = body(md)
    assertEquals(is.map(_.rule).distinct.sortBy(_.ordinal), List(FormatRule.LinkSyntax, FormatRule.LinkEmpty))
    assertEquals(is.count(_.rule == FormatRule.LinkSyntax), 3)
    assertEquals(is.count(_.rule == FormatRule.LinkEmpty), 2)
    val f = fixed(md)
    assert(f.value.contains("[the reliefs](https://example.org/habu)"), f.value)
    assert(f.value.contains("<https://example.org/open>"), f.value)

  test("example 3: malformed wikilinks — short a bracket, escaped, padded, not a slug, an embed"):
    val md = Scan.Text("""A [[cline2014_year] and [drews1993_end]] and \[\[haak2015_massive\]\] and [[ cline2014_year ]]
        |and [[Bronze Age Collapse]] and ![[map.png]] and [[md/haak2015/paper.md]].
        |""".stripMargin)
    val is = body(md)
    assert(is.forall(_.rule == FormatRule.Wikilink), is.mkString("\n"))
    assertEquals(is.size, 7)
    assertEquals(is.filter(_.severity == FormatSeverity.Warning).size, 2) // escaped and padded render on the page
    val f = fixed(md)
    assert(
      f.value.contains("A [[cline2014_year]] and [[drews1993_end]] and [[haak2015_massive]] and [[cline2014_year]]"),
      f.value
    )
    assert(f.value.contains("[[Bronze Age Collapse]]"), "never rewritten — that would be guessing a slug")

  test("a Markdown link to a wiki page should be a [[wikilink]] — fixed with its label"):
    val md = Scan.Text("See [the collapse](../concepts/bronze_age_collapse.md) and [Cline](/source/cline2014_year).\n")
    assertEquals(rules(md), List(FormatRule.WikiPathLink, FormatRule.WikiPathLink))
    assertEquals(fixed(md), "See [[bronze_age_collapse|the collapse]] and [[cline2014_year|Cline]].\n")

  test("unresolved wikilinks and bare citekeys, only when the caller can resolve them"):
    val md = Scan.Text("Cline [[cline2014_year]] and [[no_such_page]]; see drews1993_end too.\n")
    assertEquals(rules(md), Nil)
    val ctx =
      article
        .modify(_.resolves)
        .setTo(Some(Set("cline2014_year")))
        .modify(_.isCitekey)
        .setTo(Some(Set("drews1993_end", "cline2014_year")))
    assertEquals(rules(md, ctx), List(FormatRule.WikilinkUnresolved, FormatRule.BareCitekey))

  test("example 4: a YAML frontmatter block pasted into the body renders as a rule and a heading"):
    val md = Scan.Text("""---
        |title: Sea Peoples
        |slug: sea_peoples
        |tags: [bronze_age_collapse]
        |---
        |
        |# Sea Peoples
        |
        |Text [[cline2014_year]].
        |""".stripMargin)
    assert(html(md).contains("<hr />") && html(md).contains("<h2>"), html(md))
    val is = body(md)
    assertEquals(is.map(_.rule), List(FormatRule.Frontmatter))
    assertEquals(fixed(md), "# Sea Peoples\n\nText [[cline2014_year]].\n")

  test("example 4: bare key: value header lines at the top, and a ```markdown wrapper"):
    val keys = Scan.Text("title: Sea Peoples\nkind: concept\n\n# Sea Peoples\n\nText [[cline2014_year]].\n")
    assertEquals(rules(keys), List(FormatRule.Frontmatter))
    assertEquals(fixed(keys), "# Sea Peoples\n\nText [[cline2014_year]].\n")
    val wrapped = Scan.Text("```markdown\n# Sea Peoples\n\nText [[cline2014_year]].\n```\n")
    assert(html(wrapped).contains("<pre>"))
    assertEquals(rules(wrapped), List(FormatRule.WrappedInFence))
    assertEquals(fixed(wrapped), "# Sea Peoples\n\nText [[cline2014_year]].\n")
    // a frontmatter block with keys that are not metadata is reported but never stripped
    val odd = Scan.Text("---\nfoo: bar\nbaz: qux\n---\n\nText [[cline2014_year]].\n")
    assertEquals(rules(odd), List(FormatRule.Frontmatter))
    assertEquals(fixed(odd), odd)

  // ── structure ──────────────────────────────────────────────────────────────────────────────

  test("headings: no space, a stuck #, a skipped level, a second title, duplicates, Sources cited"):
    val md = Scan.Text("""# Title
        |
        |##Summary
        |
        |## Evidence#
        |
        |#### Deep detail
        |
        |# Second title
        |
        |## Disagreements
        |
        |## Disagreements
        |
        |## Sources cited
        |
        |- [[cline2014_year]]
        |""".stripMargin)
    val is = body(md)
    assertEquals(
      is.map(_.rule),
      List(
        FormatRule.HeadingSyntax,
        FormatRule.HeadingSyntax,
        FormatRule.HeadingLevel,
        FormatRule.HeadingLevel,
        FormatRule.DuplicateHeading,
        FormatRule.SourcesCitedSection
      )
    )
    val f = fixed(md)
    assert(f.value.contains("## Summary\n") && f.value.contains("## Evidence\n"), f.value)

  test("a --- right under a paragraph makes it a heading"):
    val md = Scan.Text("The reliefs date to Ramesses III [[cline2014_year]].\n---\n\nNext [[cline2014_year]].\n")
    assert(html(md).contains("<h2>"))
    assertEquals(rules(md), List(FormatRule.SetextHeading))
    assert(!html(fixed(md)).contains("<h2>"))

  test("list items glued to a paragraph, mixed bullets, numbers that jump"):
    val glued = Scan.Text("The destruction layers:\n2. Ugarit\n3. Pylos\n")
    assert(!html(glued).contains("<ol"))
    assertEquals(rules(glued), List(FormatRule.ListGlued))
    assert(html(fixed(glued)).contains("<ol"))
    // a wrapped line that starts with a year is NOT a list
    assertEquals(rules(Scan.Text("It was destroyed around\n1200. Later layers [[cline2014_year]].\n")), Nil)
    assertEquals(rules(Scan.Text("- Ugarit\n- Pylos\n* Mycenae\n")), List(FormatRule.ListMarkers))
    assertEquals(rules(Scan.Text("1. Ugarit\n2. Pylos\n5. Mycenae\n")), List(FormatRule.ListMarkers))
    assertEquals(rules(Scan.Text("1. Ugarit\n1. Pylos\n1. Mycenae\n")), Nil) // lazy numbering is fine

  test("an unclosed fence, a fence closed by a shorter one, indented prose"):
    assertEquals(rules(Scan.Text("Text [[cline2014_year]].\n\n```\ncode\n")), List(FormatRule.UnclosedFence))
    val shorter = body(Scan.Text("Text [[cline2014_year]].\n\n````\ncode\n```\n\nMore.\n"))
    assertEquals(shorter.map(_.rule), List(FormatRule.UnclosedFence))
    assert(shorter.head.message.value.contains("shorter"))
    val indented = Scan.Text("Text [[cline2014_year]].\n\n    An indented paragraph [[cline2014_year]].\n")
    assertEquals(rules(indented), List(FormatRule.IndentedCode))
    assert(!html(fixed(indented)).contains("<pre>"))
    // a continuation paragraph inside a numbered list item is NOT code
    assertEquals(
      rules(Scan.Text("1. **The name.** Text [[cline2014_year]].\n\n    More of item one [[cline2014_year]].\n")),
      Nil
    )

  test("code spans: an unpaired backtick; a curly quote closing one"):
    assertEquals(rules(Scan.Text("Run `histmersion get and stop [[cline2014_year]].\n")), List(FormatRule.CodeSpan))
    assert(body(Scan.Text("Run `histmersion get’ now [[cline2014_year]].\n")).head.message.value.contains("curly"))
    assertEquals(rules(Scan.Text("Run `histmersion get` now [[cline2014_year]].\n")), Nil)

  test("escapes, entities, HTML, footnotes, math, strikethrough"):
    assertEquals(
      rules(Scan.Text("Line one\\n\\nLine two [[cline2014_year]].\n")),
      List(FormatRule.LiteralEscape, FormatRule.LiteralEscape)
    )
    assertEquals(fixed(Scan.Text("One\\n\\nTwo [[cline2014_year]].\n")), "One\n\nTwo [[cline2014_year]].\n")
    assertEquals(rules(Scan.Text("Ecology &amp;amp; Evolution [[cline2014_year]].\n")), List(FormatRule.HtmlEntity))
    assertEquals(fixed(Scan.Text("Ecology &amp;amp; Evolution.\n")), "Ecology &amp; Evolution.\n")
    assertEquals(rules(Scan.Text("Ecology &amp; Evolution [[cline2014_year]].\n")), Nil) // renders "&" — fine
    val tags = body(Scan.Text("The <etal>et al</etal> and <div>open [[cline2014_year]].\n"))
    assertEquals(tags.map(_.rule), List(FormatRule.HtmlTag, FormatRule.HtmlTag))
    assertEquals(tags.find(_.message.value.contains("never closed")).map(_.severity), Some(FormatSeverity.Error))
    assertEquals(rules(Scan.Text("The 12<sup>th</sup> century <i>c</i>. [[cline2014_year]]\n")), Nil)
    val fn = body(Scan.Text("Claim[^1] here [[cline2014_year]].\n\n[^2]: Smith 2000.\n"))
    assertEquals(fn.map(_.rule), List(FormatRule.Footnote, FormatRule.Footnote))
    assertEquals(rules(Scan.Text("Energy $$E=mc^2$$ [[cline2014_year]].\n")), List(FormatRule.Math))
    assertEquals(rules(Scan.Text("It cost $5 and $6 [[cline2014_year]].\n")), Nil)
    assertEquals(rules(Scan.Text("~~old claim~~ [[cline2014_year]].\n")), List(FormatRule.Strikethrough))

  test("chatter and placeholders left in the text"):
    val md = Scan.Text("""Here is the revised article with the changes you asked for.
        |
        |# Sea Peoples
        |
        |The date is TODO [citation needed] and <insert map here> [[cline2014_year]].
        |
        |Let me know if you want more detail.
        |""".stripMargin)
    val is = body(md)
    assertEquals(is.count(_.rule == FormatRule.AgentChatter), 2)
    assertEquals(is.count(_.rule == FormatRule.Placeholder), 3)
    assert(is.forall(_.severity == FormatSeverity.Warning))
    assertEquals(fixed(md), md, "wording is never changed")
    // the words in ordinary prose are not chatter
    assertEquals(rules(Scan.Text("Sure enough, the layer is burnt; of the four sites [[cline2014_year]].\n")), Nil)

  test("images: no source, a local path; a figures/ link in a source's notes is the page's to rewrite"):
    assertEquals(
      rules(Scan.Text("![map]() and ![map](/Users/me/map.png) [[cline2014_year]].\n")),
      List(FormatRule.Image, FormatRule.Image)
    )
    assertEquals(MarkdownLint.issues(Scan.Text("![Fig. 1](figures/fig1.png)\n"), FormatField.Notes), Nil)

  test("bare URLs are not clickable — wrapped by --fix; autolinks and links are fine"):
    val md = Scan.Text("Data at https://doi.org/10.1038/nature14317. and <https://example.org> [x](https://e.org).\n")
    assertEquals(rules(md), List(FormatRule.BareUrl))
    assertEquals(
      fixed(md).value.linesIterator.next(),
      "Data at <https://doi.org/10.1038/nature14317>. and <https://example.org> [x](https://e.org)."
    )

  test("nothing inside code is checked"):
    val md = Scan.Text("Use:\n\n```\n**not bold | a | b |\n[x] (http://y)\n```\n\nand `**x` [[cline2014_year]].\n")
    assertEquals(rules(md), Nil)

  test("positions are 1-based lines and columns of the stored text, with a short excerpt"):
    val is = body(Scan.Text("# T\n\nFirst [[cline2014_year]] then ** x** here.\n"))
    assertEquals((is.head.line, is.head.column), (3, 31))
    assert(is.head.excerpt.value.contains("** x**"), is.head.excerpt)
    assert(is.head.fix.nonEmpty)

  test("fix applies only wording-safe repairs and reports each one"):
    val md = Scan.Text("Text\n| A | B |\n|---|---|\n| 1 | 2 |\n\nSee \\[\\[cline2014_year\\]\\] and https://e.org/x.\n")
    val (out, done) = MarkdownLint.fix(md, FormatField.Body, article)
    assertEquals(out, "Text\n\n| A | B |\n|---|---|\n| 1 | 2 |\n\nSee [[cline2014_year]] and <https://e.org/x>.\n")
    assertEquals(done.size, 3)
    assert(done.head.value.startsWith("table-not-rendered at line 2"), done.head)
    assertEquals(MarkdownLint.fix(out, FormatField.Body, article), (out, Nil))

  test("the summary and notes fields are checked the same way and say so"):
    val is = MarkdownLint.issues(Scan.Text("A ** bad** summary."), FormatField.Summary)
    assertEquals(is.map(i => (i.rule, i.field)), List((FormatRule.Emphasis, FormatField.Summary)))
    // a source's notes have no generated Sources cited footer: the heading is fine there
    assertEquals(MarkdownLint.issues(Scan.Text("## Sources cited\n\n- x\n"), FormatField.Notes), Nil)

  test("the wire spellings round-trip and every rule is documented"):
    FormatRule.values.foreach { r =>
      assertEquals(FormatRule.fromWire(r.wire), Some(r))
      assert(r.description.value.nonEmpty && !r.wire.value.contains("_"), r.wire)
    }
    val i =
      FormatIssue(
        FormatRule.TableNotRendered,
        FormatSeverity.Error,
        FormatField.Body,
        FormatIssue.Line(3),
        FormatIssue.Column(1),
        FormatIssue.Excerpt("| a |"),
        FormatIssue.Message("m"),
        Some(FormatIssue.Fix("f"))
      )
    val j = RawJson.decode[FormatIssue]((i).asJson.noSpaces)
    assertEquals(j, Right(i))
    assert((i).asJson.noSpaces.contains("\"rule\":\"table-not-rendered\""))

  // ── the page notice ─────────────────────────────────────────────────────────────────────────

  test("the page notice: folded, counted, one line per problem, escaped; nothing when clean"):
    val is =
      body(Scan.Text("Intro [[cline2014_year]]:\n| A | B |\n|---|---|\n| 1 | 2 |\n\nThe ** x** <b>bold</b> here.\n"))
    val html = Pages.formatNotice(is, "This article", Some(Article.Slug("sea_peoples"))).markup
    assert(
      html.startsWith(
        """<details class="format-notice has-errors"><summary>This article may not display correctly: 2 formatting problems</summary>"""
      ),
      html
    )
    assert(
      html.contains(
        """<li class="fi fi-error"><span class="fi-where">line 2</span> <span class="fi-rule">table not rendered</span>"""
      ),
      html
    )
    assert(!html.contains("<b>") && html.contains("&lt;b&gt;bold"), "excerpts are data: escaped")
    assert(html.contains("<code>histmersion article lint sea_peoples --fix</code> repairs all of them"), html)
    assertEquals(Pages.formatNotice(Nil, "This article", None).markup, "")
    // on the article page it sits under the meta line, above the prose
    val row = Article.Row(
      Article.Slug("sea_peoples"),
      Article.Title("Sea Peoples"),
      Article.Kind.Wire("concept"),
      Article.Body("# Sea Peoples\n\nThe ** x** here."),
      None,
      Nil,
      Nil,
      None,
      None
    )
    val page =
      Pages
        .article(
          ArticlePage(row, Nil, Nil, MarkdownLint.issues(Scan.Text(row.body.value), FormatField.Body, article)),
          _ => None
        )
        .markup
    assert(
      page.indexOf("format-notice") > page.indexOf("</h1>") && page.indexOf("format-notice") < page.indexOf("<p>The"),
      page
    )

  test(
    "#958: the generated coverage sections have no formatting problem, and the page renders them as a list and one note"
  ):
    val src = (ck: Citekey, st: Source.Status) => Coverage.Source(ck, api.library.Title(ck.value), Some(Year(2000)), st)
    val filter = Article.Filter(query = Some(Filter.Q("tin_trade *x*")), topics = List(Filter.Topics("bronze_age")))
    val c = coverageView.transform(
      research.Coverage.compute(
        research.Slug("tin"),
        filter.transformInto[research.Coverage.Filter],
        research.Coverage.Line.stored(filter.shownLine),
        RowCount(812),
        List(
          src(Citekey("knapp2016_tin"), Source.Status.Current),
          src(Citekey("egypt2001_old"), Source.Status.Contested),
          src(Citekey("iso2024_new"), Source.Status.Current)
        ).transformInto[List[research.Coverage.Source]],
        Set(library.Citekey("knapp2016_tin")),
        List(library.Citekey("knapp2016_tin"), library.Citekey("other2020_x")),
        Map(library.Citekey("egypt2001_old") -> research.Coverage.Rationale("About Egypt, not the Aegean")),
        List(
          research.Coverage.Edge(
            library.Citekey("crit2022_x"),
            research.Coverage.Edge.Kind("superseded_by"),
            library.Citekey("knapp2016_tin")
          )
        ),
        List(
          research.Coverage.Search(research.Coverage.Search.Text("synoikism"), research.Coverage.Search.Total(3), Nil)
        )
      )
    )
    val md = Scan.Text("# Tin\n\nTin moved [[knapp2016_tin]].\n\n" + c.sections)
    assertEquals(body(md), Nil)
    val page = Pages
      .article(
        ArticlePage(
          Article.Row(
            Article.Slug("tin"),
            Article.Title("Tin"),
            Article.Kind.Wire("concept"),
            Article.Body("# Tin\n\nTin moved [[knapp2016_tin]]."),
            None,
            Nil,
            Nil,
            None,
            None
          ),
          Nil,
          Nil,
          Nil,
          Some(c)
        ),
        _ => None
      )
      .markup
    assert(page.contains("<h2>Not used</h2>") && page.contains("<ul>") && page.contains("<em>Method: "), page)
    assert(!page.contains("_Method"), "the emphasis renders")
