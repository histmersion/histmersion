package com.histmersion
package domain.research

import com.histmersion.testsupport.ComparedByValue.given
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.problem.Problem
import com.histmersion.util.problem.Text.sentence
import hearth.kindlings.optics.syntax.*
import io.scalaland.chimney.dsl.*

import com.histmersion.api.research.{Article as WireArticle, Coverage as WireCoverage}
import com.histmersion.api.ListPatch
import com.histmersion.api.library.{Citekey as WireCitekey, Source as WireSource}
import com.histmersion.api.Write
import com.histmersion.domain.Title
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.Source.Status
import com.histmersion.domain.research.workflows.ResearchTransformers.given

class ArticleSuite extends munit.FunSuite:

  private val existing = Article(
    slug = Slug("sea_peoples"),
    title = Title("The Sea Peoples"),
    kind = Article.Kind("concept"),
    body = Article.Body("# The Sea Peoples\n\nMedinet Habu [[cline2014_year]]."),
    summary = Some(Article.SummaryText("A loose label.")),
    tags = List(Article.Tags("collapse"), Article.Tags("levant")),
    regions = List(Article.Regions("Levant")),
    period = Period.from(Year(-1220), Year(-1100)).toOption,
    updatedAt = Some(Article.UpdatedAt("2026-08-25T10:00:00.000000Z"))
  )

  private def put(p: Article.Put) = Article.applyPut(Slug("x"), p)
  private val plain = Article.Put(Title("T"), Article.Kind("concept"), Article.Body("b"))

  test("a slug that does not read is refused by the put as the wire's put refused it"):
    assertEquals(
      Article.applyPut(Slug.assume("Not A Slug"), plain).left.toOption.map(_.sentence),
      Some("slug: 'Not A Slug' is not an article slug (e.g. sea_peoples)")
    )
    assertEquals(
      Article.Slug.read(Slug.assume("Not A Slug")).left.toOption.map(_.sentence),
      Some("slug: 'Not A Slug' is not an article slug (e.g. sea_peoples)")
    )
    assertEquals(Article.Slug.read(Slug.assume(" Sea_Peoples ")).toOption, Some(Slug("sea_peoples")))
    assertEquals(Article.applyPut(Slug("sea_peoples"), plain).map(_.slug), Right(Slug("sea_peoples")))

  test("put trims, lower-cases the kind and derives the summary from the lede when none is given"):
    val a = Article
      .applyPut(
        Slug("sea_peoples"),
        Article.Put(
          Title(" The Sea Peoples "),
          Article.Kind("Concept"),
          Article.Body("# The Sea Peoples\n\n*A loose label.*")
        )
      )
      .toOption
      .get
    assertEquals(a.kind, "concept")
    assertEquals(a.title, "The Sea Peoples")
    assertEquals(a.summary, Some(Article.SummaryText("A loose label.")))

  test("put rejects an empty title and an inverted period; a slug that is not a filename never reads"):
    assert(Slug.parse("Sea Peoples!").isLeft)
    assertEquals(Slug.parse(" Sea_Peoples ").toOption, Some(Slug("sea_peoples")))
    assert(put(plain.modify(_.title).setTo(Title("  "))).isLeft)
    assertEquals(
      put(
        plain.modify(_.periodStart).setTo(Some(Year(-100))).modify(_.periodEnd).setTo(Some(Year(-900)))
      ).left.toOption,
      Some(
        Problem.Invalid.Inconsistent.here(
          NonEmptyVector.of(Problem.Field("periodStart"), Problem.Field("periodEnd")),
          Problem.Invalid.Exclusion.Ordered
        )
      )
    )

  test("put needs both period bounds or neither"):
    assert(put(plain.modify(_.periodStart).setTo(Some(Year(-100)))).isLeft)
    assertEquals(put(plain).toOption.flatMap(_.period), None)

  test("a refused kind reads as it did on the wire"):
    val refused = Article.Kind.read(Article.Kind("not a kind")).left.toOption.get
    val wire = Problem.Invalid.Unreadable(
      Problem.TypeName.of(WireArticle.Kind.Wire),
      Problem.Raw("not a kind"),
      Vector(
        Problem.Raw("concept"),
        Problem.Raw("myth"),
        Problem.Raw("culture"),
        Problem.Raw("region"),
        Problem.Raw("timeline"),
        Problem.Raw("report"),
        Problem.Raw("index")
      ),
      Vector(Problem.Field("kind"))
    )
    assertEquals(refused.sentence, wire.sentence)

  test("an empty patch changes nothing"):
    assertEquals(existing.applyPatch(Article.Patch()), Right(existing))

  test("tags add/remove/replace leave the body and everything else alone"):
    val a = existing
      .applyPatch(
        Article.Patch(tags =
          Some(Article.Patch.TagEdit(add = List(Article.Tags("sea-peoples")), remove = List(Article.Tags("levant"))))
        )
      )
      .toOption
      .get
    assertEquals(a.tags, List(Article.Tags("collapse"), Article.Tags("sea-peoples")))
    assertEquals(a.copy(tags = existing.tags), existing)

  test("a wire tag patch becomes the same tag edit"):
    val wire = WireArticle.Patch(tags =
      Some(ListPatch(add = List(Write.ListItem("sea-peoples")), remove = List(Write.ListItem("levant"))))
    )
    assertEquals(
      existing.applyPatch(wire.transformInto[Article.Patch]).map(_.tags),
      Right(List(Article.Tags("collapse"), Article.Tags("sea-peoples")))
    )

  test("append extends the article instead of re-uploading it"):
    val a = existing
      .applyPatch(Article.Patch(append = Some(Article.Patch.Append("## New evidence\n\n[[haak2015_massive]]"))))
      .map(_.body)
    assertEquals(
      a,
      Right(
        Article.Body("# The Sea Peoples\n\nMedinet Habu [[cline2014_year]].\n\n## New evidence\n\n[[haak2015_massive]]")
      )
    )

  test("body replaces, and body + append apply in that order"):
    val a = existing
      .applyPatch(Article.Patch(body = Some(Article.Body("# New")), append = Some(Article.Patch.Append("tail"))))
      .map(_.body)
    assertEquals(a, Right(Article.Body("# New\n\ntail")))

  test("period and kind are validated on the way in"):
    assert(existing.applyPatch(Article.Patch(period = Some(Article.Span(Year(-100), Year(-900))))).isLeft)
    assert(existing.applyPatch(Article.Patch(kind = Some(Article.Kind("not a kind")))).isLeft)
    assertEquals(
      existing.applyPatch(Article.Patch(period = Some(Article.Span(Year(-1300), Year(-1100))))).map(_.period),
      Right(Period.from(Year(-1300), Year(-1100)).toOption)
    )

  test("ifUpdatedAt: matching passes, stale fails as it did on the wire"):
    assertEquals(existing.precondition(Article.Patch(ifUpdatedAt = existing.updatedAt)), Right(()))
    val stale = existing.precondition(Article.Patch(ifUpdatedAt = Some(Article.UpdatedAt("older")))).left.toOption.get
    val wire = Problem.Conflict.Stale(
      Problem.TypeName.of(WireArticle.Slug),
      Problem.Raw("sea_peoples"),
      Problem.Conflict.Stamp("older"),
      Problem.Conflict.Stamp("2026-08-25T10:00:00.000000Z")
    )
    assertEquals(stale.sentence, wire.sentence)

  test("Put.of round-trips a stored article back into writer form"):
    assertEquals(
      Article.applyPut(existing.slug, Article.Put.of(existing)).map(_.copy(updatedAt = None)),
      Right(existing.copy(updatedAt = None))
    )

  test("an append under a section lands at the end of that section"):
    val body = Article.Body(
      "# Title\n\n## Sources\n\nSource A.\n\n## Disagreements\n\nOld disagreement.\n\n## Conclusion\n\nDone."
    )
    assertEquals(
      Article.Body.under(body, Article.Section("## Disagreements"), Article.Body("New disagreement content.")),
      Right(
        Article.Body(
          "# Title\n\n## Sources\n\nSource A.\n\n## Disagreements\n\nOld disagreement.\n\nNew disagreement content.\n\n## Conclusion\n\nDone."
        )
      )
    )

  test("the section matches case-insensitively and without its leading #"):
    val body = Article.Body("# Title\n\n## Disagreements\n\nOld.\n\n## End")
    assert(Article.Body.under(body, Article.Section("disagreements"), Article.Body("New.")).isRight)
    assert(Article.Body.under(body, Article.Section("## DISAGREEMENTS"), Article.Body("New.")).isRight)

  test("a missing section is refused as it was on the wire"):
    val refused = Article.Body
      .under(Article.Body("# Title\n\n## Sources\n\nData."), Article.Section("## Missing"), Article.Body("New."))
      .left
      .toOption
      .get
    val wire = Problem.NotFound.Entity(Problem.TypeName.of(WireArticle.Section), Problem.Raw("## Missing"))
    assertEquals(refused.sentence, wire.sentence)

  test("the last section takes the text at the end; a patch with a section targets it"):
    assertEquals(
      Article.Body.under(
        Article.Body("# Title\n\n## Last Section\n\nSome content."),
        Article.Section("## Last Section"),
        Article.Body("Added text.")
      ),
      Right(Article.Body("# Title\n\n## Last Section\n\nSome content.\n\nAdded text."))
    )
    val ex =
      existing.modify(_.body).setTo(Article.Body("# Sea Peoples\n\n## Evidence\n\nData.\n\n## Disagreements\n\nOld."))
    assertEquals(
      ex.applyPatch(
        Article.Patch(
          append = Some(Article.Patch.Append("Fresh dispute.")),
          section = Some(Article.Section("## Disagreements"))
        )
      ).map(_.body),
      Right(Article.Body("# Sea Peoples\n\n## Evidence\n\nData.\n\n## Disagreements\n\nOld.\n\nFresh dispute."))
    )

  test("a stand-in summary is refused on put and on patch, with what to do instead"):
    for s <- List(
        Article.SummaryText("placeholder"),
        Article.SummaryText("TODO"),
        Article.SummaryText(" tbd "),
        Article.SummaryText("FIXME."),
        Article.SummaryText("Lorem ipsum dolor sit amet"),
        Article.SummaryText("[placeholder]")
      )
    do
      val p = put(plain.modify(_.summary).setTo(Some(s)))
      assert(p.left.exists(_.sentence.contains("stand-in")), ("put accepted", s, p))
      assert(existing.applyPatch(Article.Patch(summary = Some(s))).isLeft, ("patch accepted", s))

  test("a real summary that merely mentions a stand-in word is kept"):
    val s = Article.SummaryText("The placeholder names in Linear B are discussed; TODO lists are not.")
    assertEquals(put(plain.modify(_.summary).setTo(Some(s))).map(_.summary), Right(Some(s)))

  test("without a summary, a body that opens with `## Summary` supplies it"):
    val body = Article.Body("## Summary\n\n*Hephaestus is the divine craftsman.*\n\n## Evidence\n\nMore.")
    assertEquals(
      put(plain.modify(_.body).setTo(body)).map(_.summary),
      Right(Some(Article.SummaryText("Hephaestus is the divine craftsman.")))
    )

  private val statuses = Status.values.toList

  final private val Hundred =
    "xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx"
  final private val Essay = Hundred + Hundred + Hundred + Hundred + Hundred + "x"

  test("filter: normalised, statuses checked, an empty one clears, extra queries need a filter"):
    assertEquals(
      Coverage.Filter.normalise(
        Coverage.Filter(
          query = Some(Coverage.Filter.Q(" tin ")),
          topics = List(Coverage.Filter.Topics("a, b"), Coverage.Filter.Topics(" "), Coverage.Filter.Topics("a")),
          status = List(Coverage.Filter.Status("Current"))
        ),
        statuses
      ),
      Right(
        Some(
          Coverage.Filter(
            query = Some(Coverage.Filter.Q("tin")),
            topics = List(Coverage.Filter.Topics("a"), Coverage.Filter.Topics("b")),
            status = List(Coverage.Filter.Status("current"))
          )
        )
      )
    )
    val tagged = Coverage.Filter(tags = List(Coverage.Filter.Tags("x")))
    assert(
      Coverage.Filter
        .normalise(tagged.copy(status = List(Coverage.Filter.Status("famous"))), statuses)
        .left
        .exists(_.sentence.contains("'famous'"))
    )
    assert(Coverage.Filter.normalise(tagged.copy(from = Some(Year(-100)), to = Some(Year(-200))), statuses).isLeft)
    assertEquals(
      Coverage.Filter.normalise(Coverage.Filter(query = Some(Coverage.Filter.Q("  "))), statuses),
      Right(None)
    )
    assert(
      Coverage.Filter
        .normalise(Coverage.Filter(extraQueries = List(Coverage.Filter.ExtraQueries("synoikism"))), statuses)
        .isLeft
    )

  test("an unknown status is refused as it was on the wire"):
    val refused = Coverage.Filter
      .normalise(
        Coverage.Filter(status = List(Coverage.Filter.Status("famous"), Coverage.Filter.Status("odd"))),
        statuses
      )
      .left
      .toOption
      .get
    val wire = Problem.Invalid.Unknown(
      Problem.TypeName.named[WireSource.Status],
      Problem.Raw("famous, odd"),
      WireSource.Status.values.toVector.map(v => Problem.Raw.of(v.wire)),
      Vector(Problem.Field("filter"), Problem.Field("status"))
    )
    assertEquals(refused.sentence, wire.sentence)

  test("reasons: set, replaced, removed by an empty one, folded onto one line; a non-citekey or an essay refused"):
    val m = Coverage.Reason
      .merge(
        Map(Citekey("a2019_tin") -> Coverage.Rationale("old")),
        List(
          WireCoverage.Reason(WireCitekey("[[A2019_tin]]"), WireCoverage.Rationale("new\n  reason")),
          WireCoverage.Reason(WireCitekey("b2020_iso"), WireCoverage.Rationale("about Egypt"))
        ).transformInto[List[Coverage.Reason]]
      )
      .toOption
      .get
    assertEquals(
      m,
      Map(
        Citekey("a2019_tin") -> Coverage.Rationale("new reason"),
        Citekey("b2020_iso") -> Coverage.Rationale("about Egypt")
      )
    )
    assertEquals(
      Coverage.Reason.merge(m, List(Coverage.Reason(Citekey("b2020_iso"), Coverage.Rationale(" ")))),
      Right(Map(Citekey("a2019_tin") -> Coverage.Rationale("new reason")))
    )
    val notAKey = WireCoverage.Reason(WireCitekey("Not A Key"), WireCoverage.Rationale("x"))
    assert(Coverage.Reason.merge(m, List(notAKey.transformInto[Coverage.Reason])).isLeft)
    val essay = Coverage.Reason(Citekey("a2019_tin"), Coverage.Rationale(Essay))
    assertEquals(
      Coverage.Reason.merge(m, List(essay)).left.toOption.map(_.sentence),
      Some(
        Problem.Invalid
          .OutOfRange(
            Problem.TypeName.of(WireCoverage.Rationale),
            Problem.Raw.of(501L),
            Problem.Invalid.Bounds(None, Some(Problem.Raw.of(500L))),
            Vector(Problem.Field("reasons"), Problem.Field("a2019_tin"))
          )
          .sentence
      )
    )
    assertEquals(Coverage.Reason.list(m).map(_.citekey), List(Citekey("a2019_tin"), Citekey("b2020_iso")))

  test("put and patch carry the filter and reasons; an empty filter clears it"):
    val tin = Coverage.Filter(tags = List(Coverage.Filter.Tags("tin")))
    val p = Article
      .applyPut(
        Slug("tin"),
        Article.Put(
          Title("Tin"),
          Article.Kind("concept"),
          Article.Body("Body [[a2019_tin]]."),
          filter = Some(tin),
          reasons = List(Coverage.Reason(Citekey("b2020_iso"), Coverage.Rationale("about Egypt")))
        )
      )
      .toOption
      .get
    assertEquals((p.filter, p.reasons), (Some(tin), Map(Citekey("b2020_iso") -> Coverage.Rationale("about Egypt"))))
    val kept = p
      .applyPatch(
        Article.Patch(summary =
          Some(Article.SummaryText("A summary of where the tin of the Aegean came from, by sea."))
        )
      )
      .toOption
      .get
    assertEquals((kept.filter, kept.reasons), (p.filter, p.reasons), "a patch that names neither leaves them")
    val more = p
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
    assertEquals(more.reasons, Map(Citekey("c2001_old") -> Coverage.Rationale("older")))
    assertEquals(p.applyPatch(Article.Patch(filter = Some(Coverage.Filter()))).map(_.filter), Right(None))
    assert(
      p.applyPatch(Article.Patch(filter = Some(Coverage.Filter(status = List(Coverage.Filter.Status("nope")))))).isLeft
    )
    assertEquals(Article.Put.of(more).reasons, List(Coverage.Reason(Citekey("c2001_old"), Coverage.Rationale("older"))))

  test("a patch of critique reasons alone"):
    val reason = CritiqueReason(Citekey("a2000_x"), Citekey("b2001_y"), Coverage.Rationale("x"))
    assert(Article.Patch(critiqueReasons = List(reason), ifUpdatedAt = Some(Article.UpdatedAt("t"))).onlyCritiques)
    assert(!Article.Patch(body = Some(Article.Body("b")), critiqueReasons = List(reason)).onlyCritiques)
    assert(!Article.Patch().onlyCritiques)

  test("the wire article converts both ways"):
    assertEquals(existing.transformInto[WireArticle].transformInto[Article], existing)
