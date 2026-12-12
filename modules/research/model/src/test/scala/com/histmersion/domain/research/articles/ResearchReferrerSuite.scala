package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.library.Citekey
import domain.library.sources.{Deletion, Rename, Source}
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class ResearchReferrerSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-12T10:00:00Z"), ZoneOffset.UTC)

  private def alpha: Citekey = Citekey("zqalpha1990_walls")
  private def moved: Citekey = Citekey("zqalpha1991_walls")
  private def beta: Citekey = Citekey("zqbeta2001_harbour")
  private def short: Citekey = Citekey("zqalpha1990")

  private def rename: Rename = Rename.of(from = alpha, to = moved).getOrElse(fail("rename"))

  private def target(citekey: Citekey): Article.Target = Article.Target.lift.carried(citekey)

  private def article(slug: Slug, body: Article.Body, reasons: Map[Article.Target, Article.Rationale]): Article =
    Article(
      slug = slug,
      uid = Id.v7[Record](Instant.parse("2026-12-01T10:00:00Z"), Id.Random(high = 5L, low = 1L)),
      title = Article.Title("The walls"),
      kind = Article.Kind.Concept,
      body = body,
      summary = Some(Article.Summary("On [[zqalpha1990_walls]].")),
      tags = Vector.empty,
      regions = Vector.empty,
      period = None,
      filter = None,
      reasons = reasons,
      creator = Creator.Manual(Creator.Part.Unrecorded),
      origin = Id.v7[Origin](Instant.parse("2026-12-01T10:00:00Z"), Id.Random(high = 5L, low = 2L)),
      created = None,
      updated = Article.Time.of(Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC))
    )

  private def walls: Article = article(
    slug = Slug("zq_walls"),
    body =
      Article.Body("[[zqalpha1990_walls]], [[zqalpha1990|the walls]], ![[zqalpha1990_walls]], [[zqbeta2001_harbour]]"),
    reasons = Map(target(alpha) -> Article.Rationale("The source."), target(beta) -> Article.Rationale("Other."))
  )

  private def links: Set[Article.Link] = Set(
    Article.Link(from = Slug("zq_walls"), kind = Article.Link.Kind.Source, target = target(moved)),
    Article.Link(from = Slug("zq_walls"), kind = Article.Link.Kind.Article, target = target(short)),
    Article.Link(from = Slug("zq_walls"), kind = Article.Link.Kind.Source, target = target(beta)),
    Article.Link(from = Slug("zq_other"), kind = Article.Link.Kind.Source, target = target(moved))
  )

  test("a renamed source's links, short forms and reason key move in an article's text, embeds stay; one count"):
    val found = ResearchReferrer.retexted(Vector(walls), links, rename, Set(short), clock)
    assertEquals(found.map(_._2), Vector(Rename.Count(4)))
    val retext = found.map(_._1).headOption.getOrElse(fail("no retext"))
    assertEquals(
      retext.text.body,
      Article.Body(
        "[[zqalpha1991_walls]], [[zqalpha1991_walls|the walls]], ![[zqalpha1990_walls]], [[zqbeta2001_harbour]]"
      )
    )
    assertEquals(retext.text.summary, Some(Article.Summary("On [[zqalpha1991_walls]].")))
    assertEquals(retext.text.reasons.keySet, Set(target(moved), target(beta)))
    assertEquals(
      retext.links,
      Set(
        Article.Link(from = Slug("zq_walls"), kind = Article.Link.Kind.Source, target = target(moved)),
        Article.Link(from = Slug("zq_walls"), kind = Article.Link.Kind.Source, target = target(beta))
      )
    )
    assertEquals(retext.expected, walls.updated)
    assertNotEquals(retext.at, walls.updated)

  test("an article that names neither the source nor a short form of it is not rewritten"):
    val other = article(slug = Slug("zq_other"), body = Article.Body("[[zqbeta2001_harbour]]"), reasons = Map.empty)
      .modify(_.summary)
      .setTo(Some(Article.Summary("On the harbour.")))
    assertEquals(ResearchReferrer.retexted(Vector(other), links, rename, Set(short), clock), Vector.empty)

  test("the rename's report: the link rows moved as a column, each rewritten article with its links"):
    val retexts = ResearchReferrer.retexted(Vector(walls), links, rename, Set(short), clock)
    assertEquals(
      ResearchReferrer.referred(Article.Rows.of(2), retexts),
      Source.Referrer.Renamed(
        columns = Vector(
          Source.Referrer.Column(table = Source.Referrer.Table("article_links.target"), rows = Rename.Count(2))
        ),
        texts = Vector(Source.Referrer.Text(owner = Source.Referrer.Owner("zq_walls"), links = Rename.Count(4)))
      )
    )
    assertEquals(ResearchReferrer.referred(Article.Rows.of(0), Vector.empty), Source.Referrer.Renamed.none)

  test("a delete's report: articles citing the source by link row, key, alias or short form, and its coverage"):
    val lost = article(slug = Slug("zq_lost"), body = Article.Body("Seen in [[zqeps1999]]."), reasons = Map.empty)
    val covering = article(
      slug = Slug("zq_cover"),
      body = Article.Body("Nothing cited."),
      reasons = Map(target(Citekey("zqeps1999_lost")) -> Article.Rationale("Lost."))
    )
    val keys = Vector(Citekey("zqeps1999_lost"))
    val report = ResearchReferrer.reported(
      keys = keys,
      shorts = Set(Citekey("zqeps1999")),
      linking = Vector(Article.Backlink(Slug("zq_linked"), Article.Title("Linked"))),
      found = Vector(lost, covering, walls)
    )
    assertEquals(
      report.blockers.map(_.id),
      Vector(Deletion.Id("zq_linked"), Deletion.Id("zq_lost"))
    )
    assertEquals(report.coverage, Vector(Deletion.Coverage("zq_cover")))
    assertEquals(report.counts, Vector(Deletion.Count(Deletion.Part.CoverageReasons, Deletion.Rows(1))))
    assertEquals(ResearchReferrer.reported(keys, Set.empty, Vector.empty, Vector(lost)), Deletion.Report.none)

  test("a deleted source's keys leave the coverage reasons of the articles naming them, and only theirs"):
    val changed = ResearchReferrer.uncovered(Vector(walls), Set(alpha), clock)
    assertEquals(changed.map(_.reasons), Vector(Map(target(beta) -> Article.Rationale("Other."))))
    assertEquals(changed.map(_.expected), Vector(walls.updated))
    assertEquals(ResearchReferrer.uncovered(Vector(walls), Set(Citekey("zqeps1999_lost")), clock), Vector.empty)

  test("needles are the keys' leading words, once each"):
    assertEquals(
      ResearchReferrer.needles(Vector(alpha, moved, Citekey("zqalpha1990_old"))),
      Vector(Rename.Needle.of(alpha), Rename.Needle.of(moved))
    )
