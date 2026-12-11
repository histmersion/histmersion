package com.histmersion
package domain.research.articles

import domain.library.Citekey

import munit.FunSuite

final class ArticleBodySuite extends FunSuite:
  test("a body's link targets are lower case, without label or anchor, distinct, in order; embeds are no links"):
    assertEquals(
      Article
        .Body("See [[Alpha1990_Walls|the walls]], [[beta2001#Dating]], ![[gamma.png]] and [[alpha1990_walls]] again.")
        .targets,
      Vector(Article.Target("alpha1990_walls"), Article.Target("beta2001"))
    )

  test("a body's stored links: a source by its citekey or a former one, any other name an article, no self link"):
    assertEquals(
      Article.Link.of(
        Slug("zr_walls"),
        Article.Body(
          "[[alpha1990_walls]], [[old1980_walls]], [[alpha1990]], [[zr_index]], [[zr_walls]], \\[\\[beta\\]\\]"
        ),
        Map(
          Citekey("alpha1990_walls") -> Citekey("alpha1990_walls"),
          Citekey("old1980_walls") -> Citekey("alpha1990_walls")
        )
      ),
      Set(
        Article.Link(Slug("zr_walls"), Article.Link.Kind.Source, Article.Target("alpha1990_walls")),
        Article.Link(Slug("zr_walls"), Article.Link.Kind.Article, Article.Target("alpha1990")),
        Article.Link(Slug("zr_walls"), Article.Link.Kind.Article, Article.Target("zr_index")),
        Article.Link(Slug("zr_walls"), Article.Link.Kind.Article, Article.Target("beta"))
      )
    )

  test("an escaped link still names its target; a name that is no slug or citekey names nothing"):
    assertEquals(
      Article.Body("\\[\\[zr_walls\\]\\] and [[#Heading]] and [[Two Words]] and [[a/b]]").targets,
      Vector(Article.Target("zr_walls"))
    )

  test("a hand-written Not used section is cut up to the next heading of its level or above"):
    assertEquals(
      Article
        .Body(
          "# Walls\n\nIntro [[a1990_x]].\n\n## Not used\n\n- [[b2000_y]] — off topic\n### Detail\n\n[[c2001_z]]\n\n## Sources\n\nEnd."
        )
        .withoutNotUsed,
      Article.Body("# Walls\n\nIntro [[a1990_x]].\n\n## Sources\n\nEnd.")
    )
    assertEquals(Article.Body("No section.").withoutNotUsed, Article.Body("No section."))
    assertEquals(Article.Body("## not used yet\n\n[[b2000_y]]").withoutNotUsed, Article.Body(""))

  test(
    "prose units: paragraphs joined, list items and table rows each their own, fences, headings and Not used skipped"
  ):
    assertEquals(
      Article
        .Body(
          "# Title\r\n\r\nOne line\r\ncontinues [[a1990_x]].\r\n\r\n- first [[b2000_y]]\r\n- second\r\nwrapped\r\n\r\n| a | b |\r\n| c | d |\r\n\r\n```\r\n[[fenced2000_q]]\r\n```\r\n## Not used\r\n\r\n[[c2001_z]]\r\n## After\r\nLast."
        )
        .paragraphs,
      Vector(
        paragraph(first = 2, last = 3, text = Article.Body("One line continues [[a1990_x]].")),
        paragraph(first = 5, last = 5, text = Article.Body("- first [[b2000_y]]")),
        paragraph(first = 6, last = 7, text = Article.Body("- second wrapped")),
        paragraph(first = 9, last = 9, text = Article.Body("| a | b |")),
        paragraph(first = 10, last = 10, text = Article.Body("| c | d |")),
        paragraph(first = 19, last = 19, text = Article.Body("Last."))
      )
    )

  test("each paragraph keeps the body lines it was read from: a continued list item, a row, after Not used"):
    assertEquals(
      Article
        .Body(
          "# T\n\nOne [[a]] and\ntwo [[b]].\n\n- item [[a]]\n  more [[c]]\n| x [[a]] |\n\n## Not used\n\n- [[a]] — off\n\n## After\n\nLast [[b]]."
        )
        .paragraphs,
      Vector(
        paragraph(first = 2, last = 3, text = Article.Body("One [[a]] and two [[b]].")),
        paragraph(first = 5, last = 6, text = Article.Body("- item [[a]] more [[c]]")),
        paragraph(first = 7, last = 7, text = Article.Body("| x [[a]] |")),
        paragraph(first = 15, last = 15, text = Article.Body("Last [[b]]."))
      )
    )

  test("citing appends citekeys after the paragraph's last link, keeping CRLF and every other line"):
    val body = Article.Body("Intro.\r\n\r\nFirst [[a2000_x]] and\r\nmore [[b2001_y]] here.\r\nNo link.\r\n\r\nEnd.")
    val found = body.paragraphs.headOption.getOrElse(fail("no paragraph"))
    assertEquals(found, paragraph(first = 0, last = 0, text = Article.Body("Intro.")))
    val cited = body.paragraphs.lift(1).getOrElse(fail("no second paragraph"))
    assertEquals(
      body.citing(cited, Vector(Citekey("c2002_z"), Citekey("d2003_w"))),
      Some(
        Article.Body(
          "Intro.\r\n\r\nFirst [[a2000_x]] and\r\nmore [[b2001_y]] [[c2002_z]] [[d2003_w]] here.\r\nNo link.\r\n\r\nEnd."
        )
      )
    )
    assertEquals(body.citing(found, Vector(Citekey("c2002_z"))), None)

  private def paragraph(first: Int, last: Int, text: Article.Body): Article.Paragraph =
    Article.Paragraph(first = Article.Paragraph.Line.at(first), last = Article.Paragraph.Line.at(last), text = text)
