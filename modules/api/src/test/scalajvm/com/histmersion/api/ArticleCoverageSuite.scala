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

  test("filter: normalised, statuses checked, an empty one clears, extra queries need a filter"):
    assertEquals(
      Article.Filter.normalise(
        Article.Filter(
          query = Some(Filter.Q(" tin ")),
          topics = List(Filter.Topics("a, b"), Filter.Topics(" "), Filter.Topics("a")),
          status = List(Filter.Status("Current"))
        )
      ),
      Right(
        Some(
          Article.Filter(
            query = Some(Filter.Q("tin")),
            topics = List(Filter.Topics("a"), Filter.Topics("b")),
            status = List(Filter.Status("current"))
          )
        )
      )
    )
    assert(
      Article.Filter
        .normalise(Article.Filter(tags = List(Filter.Tags("x")), status = List(Filter.Status("famous"))))
        .left
        .exists(_.sentence.contains("'famous'"))
    )
    assert(
      Article.Filter
        .normalise(Article.Filter(tags = List(Filter.Tags("x")), from = Some(Year(-100)), to = Some(Year(-200))))
        .isLeft
    )
    assertEquals(Article.Filter.normalise(Article.Filter(query = Some(Filter.Q("  ")))), Right(None))
    assert(
      Article.Filter.normalise(Article.Filter(extraQueries = List(Article.Filter.ExtraQueries("synoikism")))).isLeft
    )
    assertEquals(
      Article
        .Filter(topics = List(Filter.Topics("tin")), from = Some(Year(-1300)), to = Some(Year(-1100)))
        .toFilter
        .period,
      Some(Period(Year(-1300), Year(-1100)))
    )

  test("reasons: set, replaced, removed by an empty one, folded onto one line; a non-citekey or an essay refused"):
    val m = Coverage.Reason
      .merge(
        Map(Citekey("a2019_tin") -> Coverage.Rationale("old")),
        List(
          Coverage.Reason(Citekey("[[A2019_tin]]"), Coverage.Rationale("new\n  reason")),
          Coverage.Reason(Citekey("b2020_iso"), Coverage.Rationale("about Egypt"))
        )
      )
      .toOption
      .get
    assertEquals(m.view.mapValues(w => s"$w").toMap, Map("a2019_tin" -> "new reason", "b2020_iso" -> "about Egypt"))
    assertEquals(
      Coverage.Reason
        .merge(m, List(Coverage.Reason(Citekey("b2020_iso"), Coverage.Rationale(" "))))
        .map(_.view.mapValues(w => s"$w").toMap),
      Right(Map("a2019_tin" -> "new reason"))
    )
    assert(
      Coverage.Reason
        .merge(m, List(Coverage.Reason(Citekey("Not A Key"), Coverage.Rationale("x"))))
        .isLeft
    )
    assert(
      Coverage.Reason
        .merge(m, List(Coverage.Reason(Citekey("a2019_tin"), Coverage.Rationale(("x" * 501)))))
        .isLeft
    )
    assertEquals(Coverage.Reason.list(m).map(_.citekey), List("a2019_tin", "b2020_iso"))

  test("the article model: put and patch carry the filter and reasons; an empty filter clears it"):
    val put = Article
      .applyPut(
        Article.Slug("tin"),
        Article.Put(
          Article.Title("Tin"),
          Article.Kind.Wire("concept"),
          Article.Body("Body [[a2019_tin]]."),
          filter = Some(Article.Filter(tags = List(Filter.Tags("tin")))),
          reasons = List(Coverage.Reason(Citekey("b2020_iso"), Coverage.Rationale("about Egypt")))
        )
      )
      .toOption
      .get
    assertEquals(put.filter, Some(Article.Filter(tags = List(Filter.Tags("tin")))))
    assertEquals(put.reasons.view.mapValues(w => s"$w").toMap, Map("b2020_iso" -> "about Egypt"))
    val kept = put
      .applyPatch(
        Article.Patch(summary =
          Some(Article.SummaryText("A summary of where the tin of the Aegean came from, by sea."))
        )
      )
      .toOption
      .get
    assertEquals((kept.filter, kept.reasons), (put.filter, put.reasons), "a patch that names neither leaves them")
    val more = put
      .applyPatch(
        Article.Patch(reasons =
          List(
            Coverage.Reason(Citekey("c2001_old"), Coverage.Rationale("older")),
            Coverage.Reason(Citekey("b2020_iso"), Coverage.Rationale(""))
          )
        )
      )
      .toOption
      .get
    assertEquals(more.reasons.view.mapValues(w => s"$w").toMap, Map("c2001_old" -> "older"))
    assertEquals(put.applyPatch(Article.Patch(filter = Some(Article.Filter()))).toOption.get.filter, None)
    assert(
      put.applyPatch(Article.Patch(filter = Some(Article.Filter(status = List(Filter.Status("nope")))))).isLeft
    )
    assertEquals(
      Article.Put.of(more).reasons,
      List(Coverage.Reason(Citekey("c2001_old"), Coverage.Rationale("older")))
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

  test("a critique reason as the CLI writes it; a patch of critique reasons alone"):
    assertEquals(
      CritiqueReason.parse(CritiqueReason.Spec("a2000_x>b2001_y=Not the point.  ")),
      Right(CritiqueReason(Citekey("a2000_x"), Citekey("b2001_y"), Coverage.Rationale("Not the point.")))
    )
    assertEquals(
      CritiqueReason.parse(CritiqueReason.Spec("a2000_x>b2001_y=")).map(_.reason),
      Right(Coverage.Rationale(""))
    )
    assert(CritiqueReason.parse(CritiqueReason.Spec("a2000_x>b2001_y")).isLeft)
    assert(
      Article
        .Patch(
          critiqueReasons = List(CritiqueReason(Citekey("a"), Citekey("b"), Coverage.Rationale("x"))),
          ifUpdatedAt = Some(Article.UpdatedAt("t"))
        )
        .onlyCritiques
    )
    assert(
      !Article
        .Patch(
          body = Some(Article.Body("b")),
          critiqueReasons = List(CritiqueReason(Citekey("a"), Citekey("b"), Coverage.Rationale("x")))
        )
        .onlyCritiques
    )
    assert(!Article.Patch().onlyCritiques)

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
