package com.histmersion
package domain.research.articles

import munit.FunSuite

final class ArticleBodySuite extends FunSuite:
  test("a body's link targets are lower case, without label or anchor, distinct, in order; embeds are no links"):
    assertEquals(
      Article
        .Body("See [[Alpha1990_Walls|the walls]], [[beta2001#Dating]], ![[gamma.png]] and [[alpha1990_walls]] again.")
        .targets,
      Vector(Article.Target("alpha1990_walls"), Article.Target("beta2001"))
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
        .units,
      Vector(
        Article.Body("One line continues [[a1990_x]]."),
        Article.Body("- first [[b2000_y]]"),
        Article.Body("- second wrapped"),
        Article.Body("| a | b |"),
        Article.Body("| c | d |"),
        Article.Body("Last.")
      )
    )
