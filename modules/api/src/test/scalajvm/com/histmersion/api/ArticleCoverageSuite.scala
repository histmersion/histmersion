package com.histmersion
package api
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.RawJson

import com.histmersion.util.problem.Text.sentence
import com.histmersion.testsupport.ComparedByValue.given

import com.histmersion.api.catalogue.Period
import com.histmersion.api.checks.Lint
import com.histmersion.api.research.CritiqueReason
import com.histmersion.api.checks.lint.{LintItem, Rule}
import com.histmersion.api.library.Citekey
import com.histmersion.api.research.Article
import com.histmersion.api.research.Coverage
import com.histmersion.api.catalogue.Year
import com.histmersion.api.library.Filter
import com.histmersion.lint.{tolerated, LintRule}

/** #958 — an article's coverage on the wire: the filter it is compiled from (normalised, strict), the reasons the
  * article gives for the sources it leaves out, and how a put or a patch carries both. The coverage itself is computed
  * and rendered by the domain (`domain.research.Coverage`).
  */
@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
class ArticleCoverageSuite extends munit.FunSuite:

  test("filter: the search it stands for keeps the window"):
    assertEquals(
      Article
        .Filter(topics = List(Filter.Topics("tin")), from = Some(Year(-1300)), to = Some(Year(-1100)))
        .toFilter
        .period,
      Some(Period(Year(-1300), Year(-1100)))
    )

  test("JSON: a filter with an unknown key is refused (strict, #813)"):
    assert(RawJson.decode[Article.Filter]("""{"topic":["x"]}""").isLeft)
    assertEquals(
      RawJson.decode[Article.Filter]("""{"topics":["x"]}"""),
      Right(Article.Filter(topics = List(Filter.Topics("x"))))
    )
    assert(
      RawJson
        .decode[Article.Patch]("""{"filter":{"query":"tin"},"reasons":[{"citekey":"a2019_tin","reason":"x"}]}""")
        .isRight
    )

  test("a critique reason as the CLI writes it"):
    assertEquals(
      CritiqueReason.parse(CritiqueReason.Spec("a2000_x>b2001_y=Not the point.  ")),
      Right(CritiqueReason(Citekey("a2000_x"), Citekey("b2001_y"), Coverage.Rationale("Not the point.")))
    )
    assertEquals(
      CritiqueReason.parse(CritiqueReason.Spec("a2000_x>b2001_y=")).map(_.reason),
      Right(Coverage.Rationale(""))
    )
    assert(CritiqueReason.parse(CritiqueReason.Spec("a2000_x>b2001_y")).isLeft)

  test("the critique pairing lint rule: one item per line, per article, by slug"):
    val items = Article.Lint.articleCritiquePairing(
      List(
        Article.Slug("clean") -> Nil,
        Article.Slug("achilles_origins") -> List("one (fixable)", "two (fixable)", "three (fixable)").map(
          LintItem.Detail(_)
        )
      )
    )
    assertEquals(items.map(_.citekey).distinct, List("achilles_origins"))
    assertEquals(items.size, 3)
    assert(items.forall(_.detail.value.contains("(fixable)")), items)
    assert(Rule.rule(Rule.Name(Lint.ArticleCritiquePairing)).isDefined)
