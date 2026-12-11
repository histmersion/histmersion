package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.citations.{Cited, Edge}
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class ArticlePatchSuite extends FunSuite:
  private def at(text: String): Article.Time = Article.Time.of(Clock.fixed(Instant.parse(text), ZoneOffset.UTC))

  private def existing: Article = Article(
    slug = Slug("zr_sea"),
    uid = Id.v7[Record](Instant.parse("2026-12-01T00:00:00Z"), Id.Random(high = 2L, low = 2L)),
    title = Article.Title("The Sea Peoples"),
    kind = Article.Kind.Concept,
    body = Article.Body("# The Sea Peoples\n\nMedinet Habu [[zralpha1990_walls]].\n"),
    summary = Some(Article.Summary("Who they were.")),
    tags = Vector(Article.Tag("collapse"), Article.Tag("levant")),
    regions = Vector(Article.Region("Levant")),
    period = Period.from(start = Year(-1200L), end = Year(-1150L)).toOption,
    filter = None,
    reasons = Map(Article.Target("zrdelta2010_survey") -> Article.Rationale("Region-wide.")),
    creator = Creator.Unknown(job = None),
    origin = Id.v7[Origin](Instant.parse("2026-12-01T00:00:00Z"), Id.Random(high = 1L, low = 1L)),
    created = Some(at("2026-12-01T10:00:00Z")),
    updated = at("2026-12-02T10:00:00Z")
  )

  private def nothing: Article.Patch.Asked = Article.Patch.Asked(
    title = None,
    summary = None,
    body = None,
    append = None,
    section = None,
    tags = None,
    regions = None,
    period = None,
    kind = None,
    expected = None,
    filter = None,
    reasons = Vector.empty,
    critiques = Vector.empty
  )

  private def most: Article.Rationale.Chars = Article.Rationale.Chars(40)

  private def merged(
      asked: Article.Patch.Asked,
      canonical: Map[Citekey, Citekey] = Map.empty
  ): Either[Problems, Article] =
    for
      patch <- Article.Patch.of(asked, most)
      body <- patch.bodyOver(existing)
    yield patch.over(existing, body, canonical)

  test("an empty patch changes nothing and still reaches the article"):
    assertEquals(merged(nothing), Right(existing))
    assertEquals(nothing.reach, Article.Patch.Reach.Article)

  test("tags add and remove leave everything else alone; replace starts from the given list"):
    val added = nothing
      .modify(_.tags)
      .setTo(
        Some(
          Article.Patch.Tags(
            add = Vector(Article.Tag("sea-peoples")),
            remove = Vector(Article.Tag("levant")),
            replace = None
          )
        )
      )
    assertEquals(
      merged(added).map(article => (article.tags, article.body, article.summary, article.period)),
      Right(
        (Vector(Article.Tag("collapse"), Article.Tag("sea-peoples")), existing.body, existing.summary, existing.period)
      )
    )
    val replaced = nothing
      .modify(_.tags)
      .setTo(
        Some(
          Article.Patch.Tags(
            add = Vector(Article.Tag("harbour"), Article.Tag("zr-art")),
            remove = Vector(Article.Tag("founding")),
            replace = Some(Vector(Article.Tag("zr-art"), Article.Tag("founding")))
          )
        )
      )
    assertEquals(merged(replaced).map(_.tags), Right(Vector(Article.Tag("zr-art"), Article.Tag("harbour"))))

  test("append adds at the end; body replaces, then append follows it; generated sections are dropped"):
    val appended = nothing.modify(_.append).setTo(Some(Article.Body("\n## New evidence\n\n[[zrbeta2001_harbour]]\n")))
    assertEquals(
      merged(appended).map(_.body),
      Right(
        Article.Body(
          "# The Sea Peoples\n\nMedinet Habu [[zralpha1990_walls]].\n\n## New evidence\n\n[[zrbeta2001_harbour]]"
        )
      )
    )
    val both =
      appended.modify(_.body).setTo(Some(Article.Body("# New"))).modify(_.append).setTo(Some(Article.Body("tail")))
    assertEquals(merged(both).map(_.body), Right(Article.Body("# New\n\ntail")))
    val generated = nothing
      .modify(_.append)
      .setTo(
        Some(Article.Body("<!-- generated from the article's filter: edits here are not kept -->\n\n## Not used\n"))
      )
    assertEquals(merged(generated).map(_.body), Right(existing.body))
    assertEquals(merged(nothing.modify(_.append).setTo(Some(Article.Body("  ")))).map(_.body), Right(existing.body))

  test("append under a section lands before the next heading of its level, matched case-insensitively"):
    val body =
      Article.Body("# Title\n\n## Sources\n\nSource A.\n\n## Disagreements\n\nOld.\n\n### Detail\n\nX.\n\n## End")
    def under(section: Article.Patch.Section): Either[Problems, Article.Body] =
      body.appended(Article.Body(" New. "), Article.Patch.Section.stated(section))
    assertEquals(
      under(Article.Patch.Section("disagreements")),
      Right(
        Article.Body(
          "# Title\n\n## Sources\n\nSource A.\n\n## Disagreements\n\nOld.\n\n### Detail\n\nX.\n\nNew.\n\n## End"
        )
      )
    )
    assertEquals(under(Article.Patch.Section("## DISAGREEMENTS")), under(Article.Patch.Section("disagreements")))
    val atTheEnd = Right(
      Article.Body(
        "# Title\n\n## Sources\n\nSource A.\n\n## Disagreements\n\nOld.\n\n### Detail\n\nX.\n\n## End\n\nNew."
      )
    )
    assertEquals(under(Article.Patch.Section("End")), atTheEnd)
    assertEquals(
      under(Article.Patch.Section(" ## Missing ")).left.map(_.toVector),
      Left(Vector(Article.Problem.Sectionless(Article.Patch.Section("## Missing"))))
    )
    assertEquals(under(Article.Patch.Section("   ")), atTheEnd)

  test("a blank title or summary keeps the stored one; a stand-in summary and a bad kind or period are refused"):
    val blank =
      nothing.modify(_.title).setTo(Some(Article.Title("  "))).modify(_.summary).setTo(Some(Article.Summary(" ")))
    assertEquals(
      merged(blank).map(article => (article.title, article.summary)),
      Right((existing.title, existing.summary))
    )
    assertEquals(
      merged(nothing.modify(_.title).setTo(Some(Article.Title(" Harbour ")))).map(_.title),
      Right(Article.Title("Harbour"))
    )
    assertEquals(
      merged(nothing.modify(_.summary).setTo(Some(Article.Summary("TODO")))).left.map(_.toVector),
      Left(Vector(Article.Problem.StandIn(Article.Summary("TODO"))))
    )
    assertEquals(
      merged(nothing.modify(_.kind).setTo(Some(Article.Kind.Word("Not A Kind!")))).left.map(_.toVector),
      Left(Vector(Article.Problem.Unkind(Article.Kind.Word("Not A Kind!"))))
    )
    assertEquals(
      merged(nothing.modify(_.kind).setTo(Some(Article.Kind.Word("myths")))).map(_.kind),
      Right(Article.Kind.Other(Article.Kind.Word("myths")))
    )
    assertEquals(
      merged(nothing.modify(_.period).setTo(Some(Article.Patch.Span(start = Year(-100L), end = Year(-900L))))).left
        .map(_.toVector),
      Left(Vector(Period.Problem.EndsBeforeStart(start = Year(-100L), end = Year(-900L))))
    )
    assertEquals(
      merged(nothing.modify(_.period).setTo(Some(Article.Patch.Span(start = Year(-1300L), end = Year(-1100L)))))
        .map(_.period),
      Right(Period.from(start = Year(-1300L), end = Year(-1100L)).toOption)
    )

  test("regions replace the stored ones, trimmed; a filter is set, and an empty one clears it"):
    val regions = nothing.modify(_.regions).setTo(Some(Vector(Article.Region(" Zrland"), Article.Region(""))))
    assertEquals(merged(regions).map(_.regions), Right(Vector(Article.Region("Zrland"))))
    val filter = Article.Filter(
      query = None,
      topics = Vector.empty,
      tags = Vector(Article.Tag("zr-trade")),
      status = Vector.empty,
      places = Vector.empty,
      authors = Vector.empty,
      from = Some(Year(-1500L)),
      to = Some(Year(-1000L)),
      extraQueries = Vector.empty
    )
    val set = merged(nothing.modify(_.filter).setTo(Some(filter)))
    assertEquals(set.map(_.filter), Right(Some(filter)))
    val cleared = set.flatMap(article =>
      Article.Patch
        .of(
          nothing
            .modify(_.filter)
            .setTo(Some(filter.modify(_.tags).setTo(Vector.empty).modify(_.from).setTo(None).modify(_.to).setTo(None))),
          most
        )
        .flatMap(patch => patch.bodyOver(article).map(patch.over(article, _, Map.empty)))
    )
    assertEquals(cleared.map(_.filter), Right(None))

  test("reasons merge into the stored ones under each source's current citekey; an empty one removes it"):
    val asked = nothing
      .modify(_.reasons)
      .setTo(
        Vector(
          Article.Put.Reason(Article.Put.Reason.Name("[[ZROLD1980_KINGS]]"), Article.Rationale("Renamed;\n since.")),
          Article.Put.Reason(Article.Put.Reason.Name("zrdelta2010_survey"), Article.Rationale(" "))
        )
      )
    assertEquals(
      merged(asked, Map(Citekey("zrold1980_kings") -> Citekey("zrgamma1975_kings"))).map(_.reasons),
      Right(Map(Article.Target("zrgamma1975_kings") -> Article.Rationale("Renamed; since.")))
    )
    assertEquals(
      merged(
        nothing
          .modify(_.reasons)
          .setTo(Vector(Article.Put.Reason(Article.Put.Reason.Name("Not a key!"), Article.Rationale("x"))))
      ).left.map(_.toVector),
      Left(Vector(Article.Problem.Unnamed(Article.Put.Reason.Name("Not a key!"))))
    )

  test("a patch of critique reasons alone reaches only the reasons; with anything else, the article too"):
    val critique =
      Critique.Asked(
        Critique.Name("zrgamma1975_kings"),
        Critique.Name("zrbeta2001_harbour"),
        Article.Rationale("x"),
        None
      )
    val only = nothing.modify(_.critiques).setTo(Vector(critique))
    assertEquals(only.reach, Article.Patch.Reach.Critiques)
    assertEquals(only.modify(_.expected).setTo(Some(existing.updated)).reach, Article.Patch.Reach.Critiques)
    assertEquals(only.modify(_.title).setTo(Some(Article.Title(""))).reach, Article.Patch.Reach.Article)
    assertEquals(
      only.modify(_.tags).setTo(Some(Article.Patch.Tags(Vector.empty, Vector.empty, None))).reach,
      Article.Patch.Reach.Article
    )

  test("the precondition is the stored time: equal passes, any other is stale, none is the time read"):
    assertEquals(Article.Patch.precondition(existing, None), Right(existing.updated))
    assertEquals(Article.Patch.precondition(existing, Some(existing.updated)), Right(existing.updated))
    val older = at("2000-01-01T00:00:00Z")
    assertEquals(
      Article.Patch.precondition(existing, Some(older)).left.map(_.toVector),
      Left(Vector(Article.Problem.Stale(existing.slug, older)))
    )

  test("a patch's time follows the replaced one, a microsecond later when the clock has not moved on"):
    val clock = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC)
    assertEquals(Article.Time.following(at("2026-12-01T10:00:00Z"), clock), at("2026-12-02T10:00:00Z"))
    assertEquals(Article.Time.following(at("2026-12-02T10:00:00Z"), clock), at("2026-12-02T10:00:00.000001Z"))
    assertEquals(Article.Time.following(at("2026-12-03T10:00:00Z"), clock), at("2026-12-03T10:00:00.000001Z"))

  test("critique reasons: text collapsed and bounded, names lower-cased and parsed, empty text clears"):
    def asked(src: Critique.Name, dst: Critique.Name, text: Article.Rationale): Critique.Asked =
      Critique.Asked(src = src, dst = dst, text = text, by = None)
    val a = Critique.Name("zra2000_x")
    val b = Critique.Name("zrb2001_y")
    assertEquals(
      Critique.named(
        Vector(
          asked(
            Critique.Name(" ZRGAMMA1975_KINGS "),
            Critique.Name("zrbeta2001_harbour"),
            Article.Rationale(" About\n trade. ")
          )
        ),
        most
      ),
      Right(
        Vector(
          Critique.Named(
            src = Citekey("zrgamma1975_kings"),
            dst = Citekey("zrbeta2001_harbour"),
            text = Some(Article.Rationale("About trade.")),
            by = None
          )
        )
      )
    )
    assertEquals(
      Critique.named(Vector(asked(src = a, dst = b, text = Article.Rationale(" "))), most).map(_.map(_.text)),
      Right(Vector(None))
    )
    assertEquals(
      Critique
        .named(Vector(asked(src = Critique.Name("[[a]]"), dst = b, text = Article.Rationale("x"))), most)
        .left
        .map(_.toVector),
      Left(Vector(Article.Problem.Unsourced(Critique.Name("[[a]]"))))
    )
    val long = Article.Rationale("wwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwww")
    assertEquals(
      Critique.named(Vector(asked(src = a, dst = b, text = long)), most).left.map(_.toVector),
      Left(
        Vector(Article.Problem.OverlongCritique(src = a, dst = b, length = Article.Rationale.Chars(41), most = most))
      )
    )

  test("critique reasons are stored under the disagreement's direction, by a known source's current citekey"):
    val gamma = Citekey("zrgamma1975_kings")
    val beta = Citekey("zrbeta2001_harbour")
    val alpha = Citekey("zralpha1990_walls")
    val canonical = Map(gamma -> gamma, beta -> beta, alpha -> alpha, Citekey("zrold1980_kings") -> gamma)
    val edges = Vector(
      Cited.Graph.Link(from = gamma, to = beta, kind = Edge.Kind.Refutes),
      Cited.Graph.Link(from = alpha, to = beta, kind = Edge.Kind.Cites)
    )
    def named(src: Citekey, dst: Citekey, text: Option[Article.Rationale]): Critique.Named =
      Critique.Named(src = src, dst = dst, text = text, by = None)
    val person = Critique.Setter.person
    val trade = Some(Article.Rationale("Trade."))
    assertEquals(
      Critique.changes(
        Vector(named(src = beta, dst = Citekey("zrold1980_kings"), text = trade)),
        canonical,
        edges,
        person
      ),
      Right(Vector(Critique.Change.Stated(src = gamma, dst = beta, text = Article.Rationale("Trade."), by = person)))
    )
    assertEquals(
      Critique
        .changes(
          Vector(named(src = gamma, dst = beta, text = trade).modify(_.by).setTo(Some(Critique.Setter("  agent  ")))),
          canonical,
          edges,
          person
        )
        .map(_.collect { case Critique.Change.Stated(_, _, _, by) => by }),
      Right(Vector(Critique.Setter("agent")))
    )
    assertEquals(
      Critique.changes(Vector(named(src = beta, dst = gamma, text = None)), canonical, edges, person),
      Right(Vector(Critique.Change.Cleared(one = beta, other = gamma)))
    )
    assertEquals(
      Critique
        .changes(Vector(named(src = alpha, dst = beta, text = trade)), canonical, edges, person)
        .left
        .map(_.toVector),
      Left(Vector(Article.Problem.Undisputed(one = alpha, other = beta)))
    )
    assertEquals(
      Critique
        .changes(Vector(named(src = Citekey("zrnone2000_x"), dst = beta, text = None)), canonical, edges, person)
        .left
        .map(_.toVector),
      Left(Vector(Article.Problem.Unsourced(Critique.Name("zrnone2000_x"))))
    )

  test("critique changes replace a pair's reason in either direction and clear it in either"):
    val slug = Slug("zr_walls")
    val other = Slug("zr_other")
    val gamma = Citekey("zrgamma1975_kings")
    val beta = Citekey("zrbeta2001_harbour")
    def reason(on: Slug, src: Citekey, dst: Citekey, text: Article.Rationale): Critique.Reason =
      Critique.Reason(slug = on, src = src, dst = dst, text = text, by = Critique.Setter.person)
    val kept = reason(other, src = beta, dst = gamma, text = Article.Rationale("kept"))
    val stored = Vector(reason(slug, src = beta, dst = gamma, text = Article.Rationale("old")), kept)
    val fresh = Article.Rationale("new")
    val stated = Critique.Change.Stated(src = gamma, dst = beta, text = fresh, by = Critique.Setter.person)
    assertEquals(
      Critique.changed(stored, slug, Vector(stated)),
      Vector(kept, reason(slug, src = gamma, dst = beta, text = fresh))
    )
    assertEquals(
      Critique.changed(stored, slug, Vector(Critique.Change.Cleared(one = gamma, other = beta))),
      Vector(kept)
    )
