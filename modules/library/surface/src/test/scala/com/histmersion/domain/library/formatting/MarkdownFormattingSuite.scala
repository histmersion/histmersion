package com.histmersion.domain.library.formatting

import com.histmersion.domain.library.formatting.Format.{Context, Field, Rule, Severity, Text}
import com.histmersion.kernel.boundary.markdown.MarkdownHtml
import com.histmersion.kernel.boundary.text.Show.shown
import munit.FunSuite

final class MarkdownFormattingSuite extends FunSuite:
  private val parser = MarkdownParser.tables
  private val renderer = MarkdownHtml.tables

  private def issues(text: Text, field: Field = Field.Body, context: Context = Context.article): Vector[Format.Issue] =
    Text.checked(text, field, parser, context)

  private def rules(text: Text): Vector[Rule] = issues(text).map(_.rule)
  private def fixed(text: Text): Format.Fixed = Text.fixed(text, Field.Body, parser, Context.article)
  private def html(text: Text): String = renderer.html(text).markup

  test("clean prose, linked citations, labelled citations in a table, italics and literal starred forms"):
    val text = Text.of("""# Sea Peoples
      |
      |## Evidence
      |
      |The letters mention ships [[cline2014_year|Cline]]. The form \*deiwos is reconstructed.
      |Italic *a/e/o*RC and single-*l* stems are ordinary text.
      |
      |1. **Ugarit.** The letters [[yon1989_ugarit]].
      |2. **Pylos.** The tablets.
      |
      || Term | Meaning |
      ||---|---|
      || *Wanax* | title [[palaima1995_nature|Palaima]] |
      |
      |_Method: search {place:"Aegean"} → frazer1922_goldenbough._
      |""".stripMargin)
    assertEquals(issues(text), Vector.empty)
    assertEquals(issues(Text("Text [[haak2015_massive]], [[bronze_age_collapse]] and [[haak2015]].")), Vector.empty)

  test("a table glued to prose is literal, inserting a blank line repairs its rendering"):
    val text = Text("The festivals:\n| Festival | Date |\n|---|---|\n| Samain | November |\n")
    assertEquals(rules(text), Vector(Rule.TableNotRendered))
    assertEquals(issues(text).map(i => (i.line, i.column)), Vector((Format.Number(2), Format.Number(1))))
    assert(!html(text).contains("<table>"))
    assert(html(fixed(text).text).contains("<table>"))
    assertEquals(issues(fixed(text).text), Vector.empty)

  test("a table missing its delimiter or with a different delimiter width cannot be safely repaired"):
    Vector(Text("| A | B |\n| one | two |"), Text("| A | B | C |\n|---|---|\n| 1 | 2 | 3 |")).foreach { text =>
      assertEquals(rules(text), Vector(Rule.TableNotRendered))
      assertEquals(fixed(text).text, text)
      assert(!html(text).contains("<table>"))
    }

  test("extra table cells are dropped, short rows are filled and a split continuation is an error"):
    val text = Text("| Site | Date |\n|---|---|\n| Ugarit | 1185 | burnt |\n| Pylos |\ndestroyed around 1180\n")
    assertEquals(rules(text), Vector.fill(3)(Rule.TableColumns))
    assertEquals(issues(text).map(_.severity), Vector(Severity.Warning, Severity.Warning, Severity.Error))
    assertEquals(issues(Text("| A | B |\n|---|---|\n| [[cline2014_year|Cline]] | x |\n")), Vector.empty)
    assert(html(text).contains("<td>Ugarit</td><td>1185</td>"))

  test("spaced bold markers, unpaired bold, stray stars and unpaired underscores are reported"):
    val spaced = Text("The ** Medinet Habu** reliefs [[cline2014_year]].")
    assertEquals(rules(spaced), Vector(Rule.Emphasis))
    assert(html(spaced).contains("**"))
    assertEquals(fixed(spaced).text, Text("The **Medinet Habu** reliefs [[cline2014_year]]."))
    Vector(
      Text("The **Ugarit letters are primary."),
      Text("A _Method line without its closing marker."),
      Text("- ***Trito**: the Third."),
      Text("- **pe-re-*82** on a tablet."),
      Text("- **Why no Greek *Yemo?** A question."),
      Text("*The sacrifice (*Manu/*Yemo) and kingship motif.*")
    ).foreach(text => assertEquals(rules(text), Vector(Rule.Emphasis), text.shown))
    assertEquals(rules(Text("snake_case and frazer1922_goldenbough")), Vector.empty)

  test("malformed Markdown links, missing autolink closers and empty links"):
    val text = Text(
      "See [reliefs] (https://example.org/habu) and [letters](https://example.org/ugarit and\n<https://example.org/open and [](https://example.org/x) and [text]()."
    )
    val found = issues(text)
    assertEquals(found.count(_.rule == Rule.LinkSyntax), 3)
    assertEquals(found.count(_.rule == Rule.LinkEmpty), 2)
    assert(fixed(text).text.shown.contains("[reliefs](https://example.org/habu)"))
    assert(fixed(text).text.shown.contains("<https://example.org/open>"))

  test("short, escaped, padded, invalid, embedded and file-path wikilinks"):
    val text = Text(
      "A [[cline2014_year] and [drews1993_end]] and \\[\\[haak2015_massive\\]\\] and [[ cline2014_year ]]\nand [[Bronze Age Collapse]] and ![[map.png]] and [[md/haak2015/paper.md]]."
    )
    val found = issues(text)
    assertEquals(found.map(_.rule), Vector.fill(7)(Rule.Wikilink))
    assertEquals(found.count(_.severity == Severity.Warning), 2)
    assert(
      fixed(text).text.shown
        .contains("[[cline2014_year]] and [[drews1993_end]] and [[haak2015_massive]] and [[cline2014_year]]")
    )
    assert(fixed(text).text.shown.contains("[[Bronze Age Collapse]]"))

  test("Markdown paths to wiki pages become labelled wikilinks"):
    val text = Text("See [collapse](../concepts/bronze_age_collapse.md) and [Cline](/source/cline2014_year).")
    assertEquals(rules(text), Vector(Rule.WikiPathLink, Rule.WikiPathLink))
    assertEquals(fixed(text).text, Text("See [[bronze_age_collapse|collapse]] and [[cline2014_year|Cline]]."))

  test("resolution is optional; supplied sources and pages identify unresolved links and bare citekeys"):
    val text = Text("Cline [[cline2014_year]] and [[no_such_page]]; see drews1993_end too.")
    assertEquals(issues(text), Vector.empty)
    val context = Context(
      purpose = Format.Purpose.Article,
      resolved = Some(Set(Text("cline2014_year"))),
      citekeys = Some(Set(Text("drews1993_end"), Text("cline2014_year")))
    )
    assertEquals(issues(text, context = context).map(_.rule), Vector(Rule.WikilinkUnresolved, Rule.BareCitekey))

  test("pasted frontmatter, bare metadata and whole-text Markdown fences are safely removed"):
    val body = Text("# Sea Peoples\n\nText [[cline2014_year]].\n")
    val framed = Text(
      "---\ntitle: Sea Peoples\nslug: sea_peoples\ntags: [collapse]\n---\n\n# Sea Peoples\n\nText [[cline2014_year]].\n"
    )
    assertEquals(rules(framed), Vector(Rule.Frontmatter))
    assertEquals(fixed(framed).text, body)
    assert(html(framed).contains("<hr />"))
    val header = Text("title: Sea Peoples\nkind: concept\n\n# Sea Peoples\n\nText [[cline2014_year]].\n")
    assertEquals(rules(header), Vector(Rule.Frontmatter))
    assertEquals(fixed(header).text, body)
    val wrapped = Text("```markdown\n# Sea Peoples\n\nText [[cline2014_year]].\n```\n")
    assertEquals(rules(wrapped), Vector(Rule.WrappedInFence))
    assertEquals(fixed(wrapped).text, body)
    assert(html(wrapped).contains("<pre>"))
    val unknown = Text("---\nfoo: bar\nbaz: qux\n---\n\nText.")
    assertEquals(rules(unknown), Vector(Rule.Frontmatter))
    assertEquals(fixed(unknown).text, unknown)

  test("heading syntax, levels, duplicate titles and generated Sources cited sections"):
    val text = Text(
      "# Title\n\n##Summary\n\n## Evidence#\n\n#### Deep detail\n\n# Second title\n\n## Disagreements\n\n## Disagreements\n\n## Sources cited\n\n- [[cline2014_year]]\n"
    )
    assertEquals(
      rules(text),
      Vector(
        Rule.HeadingSyntax,
        Rule.HeadingSyntax,
        Rule.HeadingLevel,
        Rule.HeadingLevel,
        Rule.DuplicateHeading,
        Rule.SourcesCitedSection
      )
    )
    assert(fixed(text).text.shown.contains("## Summary\n"))
    assert(fixed(text).text.shown.contains("## Evidence\n"))
    assertEquals(issues(Text("## Sources cited\n\n- x\n"), field = Field.Notes), Vector.empty)

  test("a setext rule under prose becomes a heading until separated by a blank line"):
    val text = Text("The reliefs date to Ramesses III.\n---\n\nNext.")
    assertEquals(rules(text), Vector(Rule.SetextHeading))
    assert(html(text).contains("<h2>"))
    assert(!html(fixed(text).text).contains("<h2>"))

  test("glued lists, changes of bullet, jumps of number and lazy numbering"):
    val glued = Text("The destruction layers:\n2. Ugarit\n3. Pylos\n")
    assertEquals(rules(glued), Vector(Rule.ListGlued))
    assert(!html(glued).contains("<ol"))
    assert(html(fixed(glued).text).contains("<ol"))
    assertEquals(rules(Text("Destroyed around\n1200. Later layers.")), Vector.empty)
    assertEquals(rules(Text("- Ugarit\n- Pylos\n* Mycenae\n")), Vector(Rule.ListMarkers))
    assertEquals(rules(Text("1. Ugarit\n2. Pylos\n5. Mycenae\n")), Vector(Rule.ListMarkers))
    assertEquals(rules(Text("1. Ugarit\n1. Pylos\n1. Mycenae\n")), Vector.empty)

  test("unclosed and shorter fences; top-level indentation; a list continuation stays prose"):
    assertEquals(rules(Text("Text.\n\n```\ncode\n")), Vector(Rule.UnclosedFence))
    val shorter = Text("Text.\n\n````\ncode\n```\n\nMore.")
    assertEquals(rules(shorter), Vector(Rule.UnclosedFence))
    assertEquals(issues(shorter)(0).detail, Format.Detail.Fence(Text("````"), Format.Closing.Shorter))
    val indented = Text("Text.\n\n    An indented paragraph.\n")
    assertEquals(rules(indented), Vector(Rule.IndentedCode))
    assert(!html(fixed(indented).text).contains("<pre>"))
    assertEquals(rules(Text("1. **The name.** Text.\n\n    More of item one.\n")), Vector.empty)

  test("unpaired backticks and curly closing quotes; correctly paired code stays literal"):
    assertEquals(rules(Text("Run `histmersion get and stop.")), Vector(Rule.CodeSpan))
    val curly = issues(Text("Run `histmersion get’ now."))
    assertEquals(curly.map(_.rule), Vector(Rule.CodeSpan))
    assertEquals(curly(0).detail, Format.Detail.CurlyBacktick)
    assertEquals(rules(Text("Run `histmersion get` now.")), Vector.empty)

  test("literal JSON escapes, double entities, HTML tags, unsupported footnotes, math and strikeout"):
    assertEquals(rules(Text("One\\n\\nTwo.")), Vector(Rule.LiteralEscape, Rule.LiteralEscape))
    assertEquals(fixed(Text("One\\n\\nTwo.")).text, Text("One\n\nTwo."))
    assertEquals(rules(Text("Ecology &amp;amp; Evolution.")), Vector(Rule.HtmlEntity))
    assertEquals(fixed(Text("Ecology &amp;amp; Evolution.")).text, Text("Ecology &amp; Evolution."))
    assertEquals(rules(Text("Ecology &amp; Evolution.")), Vector.empty)
    val tags = issues(Text("The <etal>et al</etal> and <div>open."))
    assertEquals(tags.map(_.rule), Vector(Rule.HtmlTag, Rule.HtmlTag))
    assertEquals(tags.map(_.severity), Vector(Severity.Warning, Severity.Error))
    assertEquals(rules(Text("The 12<sup>th</sup> century <i>c</i>.")), Vector.empty)
    assertEquals(rules(Text("Claim[^1] here.\n\n[^2]: Smith 2000.")), Vector(Rule.Footnote, Rule.Footnote))
    assertEquals(rules(Text("Energy $$E=mc^2$$.")), Vector(Rule.Math))
    assertEquals(rules(Text("It cost $5 and $6.")), Vector.empty)
    assertEquals(rules(Text("~~old claim~~")), Vector(Rule.Strikethrough))

  test("chatter and placeholders are warnings that never change wording"):
    val text = Text(
      "Here is the revised article.\n\n# Sea Peoples\n\nThe date is TODO [citation needed] and <insert map here>.\n\nLet me know if you want more detail."
    )
    assertEquals(issues(text).count(_.rule == Rule.AgentChatter), 2)
    assertEquals(issues(text).count(_.rule == Rule.Placeholder), 3)
    assert(issues(text).forall(_.severity == Severity.Warning))
    assertEquals(fixed(text).text, text)
    assertEquals(rules(Text("Sure enough, the layer is burnt; of the four sites.")), Vector.empty)

  test("images need a source accessible to the server; figures in notes are rewritten by the page"):
    assertEquals(rules(Text("![map]() and ![map](/home/me/map.png).")), Vector(Rule.Image, Rule.Image))
    assertEquals(issues(Text("![Fig. 1](figures/fig1.png)"), field = Field.Notes), Vector.empty)

  test("bare URLs are wrapped; autolinks, link targets and code are excluded"):
    val text = Text("Data at https://doi.org/10.1038/nature14317. and <https://example.org> [x](https://e.org).")
    assertEquals(rules(text), Vector(Rule.BareUrl))
    assertEquals(
      fixed(text).text,
      Text("Data at <https://doi.org/10.1038/nature14317>. and <https://example.org> [x](https://e.org).")
    )
    assertEquals(rules(Text("Use:\n\n```\n**not bold | a | b |\n[x] (http://y)\n```\n\nand `**x`.")), Vector.empty)

  test("stored offsets, excerpts, fields, repair reports and repeated repairs"):
    val issue = issues(Text("# T\n\nFirst [[cline2014_year]] then ** x** here."))(0)
    assertEquals((issue.line, issue.column), (Format.Number(3), Format.Number(31)))
    assert(issue.excerpt.shown.contains("** x**"))
    assertEquals(issues(Text("A ** bad** summary."), field = Field.Summary)(0).field, Field.Summary)
    val text = Text("Text\n| A | B |\n|---|---|\n| 1 | 2 |\n\nSee \\[\\[cline2014_year\\]\\] and https://e.org/x.")
    val repaired = fixed(text)
    assertEquals(
      repaired.text,
      Text("Text\n\n| A | B |\n|---|---|\n| 1 | 2 |\n\nSee [[cline2014_year]] and <https://e.org/x>.")
    )
    assertEquals(repaired.applied.size, 3)
    assertEquals(fixed(repaired.text).applied, Vector.empty)
    assertEquals(repaired.applied(0), Format.Applied(Rule.TableNotRendered, Format.Number(2), Format.Repair.TableBlank))

  test("the source check's line and repair wording match master's report"):
    val issue = issues(Text("<div> never closed"), field = Field.Notes)(0)
    assertEquals(
      FormatWording.line(issue).shown,
      "notes L1:1 error html-tag — `<div>` is never closed — everything after it is inside it · `<div> never closed`"
    )
    val escaped = fixed(Text("See \\[\\[cline2014_year\\]\\]."))
    assertEquals(escaped.applied.size, 1)
    assertEquals(FormatWording.applied(escaped.applied(0)).shown, "wikilink at line 1: remove the backslashes")

  test("unwrapping exposes further repairs, and escaped padded links preserve anchors and labels"):
    val wrapped = Text(
      "```markdown\n---\ntitle: Festivals\n---\n\n# Festivals\n\nThe dates:\n| Name | Date |\n|---|---|\n| Samain | November |\n```\n"
    )
    val repaired = fixed(wrapped)
    assertEquals(
      repaired.text,
      Text("# Festivals\n\nThe dates:\n\n| Name | Date |\n|---|---|\n| Samain | November |\n")
    )
    assertEquals(repaired.applied.map(_.rule), Vector(Rule.WrappedInFence, Rule.Frontmatter, Rule.TableNotRendered))
    assertEquals(fixed(repaired.text), Format.Fixed(repaired.text, Vector.empty))
    val padded = fixed(Text("See \\[\\[ cline2014_year #p|Cline\\]\\]."))
    assertEquals(padded.text, Text("See [[cline2014_year#p|Cline]]."))
    assertEquals(padded.applied.size, 2)

  test("wiki path normalization keeps readable labels implicit and sanitizes explicit labels"):
    val text = Text("[Bronze Age](Bronze_Age.md) and [A|B](/article/bronze_age).")
    assertEquals(rules(text), Vector(Rule.WikiPathLink, Rule.WikiPathLink))
    assertEquals(fixed(text).text, Text("[[bronze_age]] and [[bronze_age|A-B]]."))

  test("nested list parentage does not mix up ordered numbers or top-level headings"):
    val text = Text("1. first\n   - nested\n2. second\n\n   ## Heading\n")
    assertEquals(rules(text), Vector(Rule.HeadingLevel))
    assertEquals(issues(text)(0).detail, Format.Detail.NestedHeading)
