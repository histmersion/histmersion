package com.histmersion
package util.text

import com.histmersion.util.text.ArticleText.{Body, Line}

class ArticleTextSuite extends munit.FunSuite:

  test("the generated block is dropped, what follows it kept; a body without one is read as written"):
    assertEquals(
      ArticleText.GeneratedStart,
      "<!-- generated from the article's filter: edits here are not kept -->"
    )
    assertEquals(ArticleText.GeneratedEnd, "<!-- end of generated sections -->")
    assertEquals(Body("# T\n\nText.").withoutGenerated, Body("# T\n\nText."))
    assertEquals(
      Body(
        "# T\n\nText.\n\n<!-- generated from the article's filter: edits here are not kept -->\n- x\n<!-- end of generated sections -->\n"
      ).withoutGenerated,
      Body("# T\n\nText.")
    )
    assertEquals(
      Body(
        "# T\n\nText.\n\n<!-- generated from the article's filter: edits here are not kept -->\n- x\n<!-- end of generated sections -->\n\n## After\n\nMore."
      ).withoutGenerated,
      Body("# T\n\nText.\n\n## After\n\nMore.")
    )
    assertEquals(
      Body(
        "# T\n\nText.\n\n<!-- generated from the article's filter: edits here are not kept -->\n## Not used\n"
      ).withoutGenerated,
      Body("# T\n\nText.")
    )

  test("the heading is the first line's `# ` text; a deeper heading, an empty one or plain text is none"):
    assertEquals(Body("\n\n# The Sea Peoples \n\nText.").heading, Some(Line("The Sea Peoples")))
    assertEquals(Body("## Overview\n\nText.").heading, None)
    assertEquals(Body("# \n\nText.").heading, None)
    assertEquals(Body("Text.\n# Later").heading, None)

  test("the lede is the first paragraph after the heading and a Summary heading, its wrapping emphasis dropped"):
    assertEquals(Body("# T\n\n*A loose\nlabel.*\n\nMore.").lede, Some(Line("A loose label.")))
    assertEquals(Body("# T\n\n## Summary\n\n**A lede.**\n").lede, Some(Line("A lede.")))
    assertEquals(Body("# T\n\nsome *emphasis* inside\n").lede, Some(Line("some *emphasis* inside")))
    assertEquals(Body("# T\n\n![[map.png]]\n").lede, None)
    assertEquals(Body("# T\n\n## Overview\n").lede, None)
    assertEquals(Body("# T\n\n").lede, None)

  test("a summary that only stands in for one is told apart from a real one"):
    List(Line("TODO"), Line("placeholder"), Line("TBD."), Line("n/a"), Line("Lorem ipsum dolor sit amet"))
      .foreach(s => assert(s.isStandIn, s))
    List(Line("The walls of Troy VI."), Line("To do: nothing")).foreach(s => assert(!s.isStandIn, s))

  test("a link target reads as a citekey with a four-digit year or an underscore in it, in lower case"):
    assert(LinkSyntax.isCitekeyShaped("page1959_history"))
    assert(LinkSyntax.isCitekeyShaped("anthony2007"))
    assert(LinkSyntax.isCitekeyShaped("page_history"))
    assert(!LinkSyntax.isCitekeyShaped("troy"))
    assert(!LinkSyntax.isCitekeyShaped("Page_history"))

  test("the kinds are the seven a note directory is named after"):
    assertEquals(ArticleText.Kinds, List("concept", "myth", "culture", "region", "timeline", "report", "index"))
