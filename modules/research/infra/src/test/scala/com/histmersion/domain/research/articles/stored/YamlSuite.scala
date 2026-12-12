package com.histmersion
package domain.research.articles.stored

import domain.kernel.time.Year
import domain.research.articles.{Article, ResearchFixture}
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class YamlSuite extends FunSuite:
  import YamlSuite.*

  private def article: Article = ResearchFixture.article
    .modify(_.title)
    .setTo(Article.Title("The walls: yes"))
    .modify(_.summary)
    .setTo(Some(Article.Summary("true")))
    .modify(_.filter)
    .setTo(Some(filter))
    .modify(_.reasons)
    .setTo(
      Map(
        Article.Target("z2000_last") -> Article.Rationale("No: walls."),
        Article.Target("a2000_first") -> Article.Rationale("false")
      )
    )

  private def filter: Article.Filter = Article.Filter(
    query = Some(Article.Filter.Query("walls: gates")),
    topics = Vector(Article.Filter.Topic("bronze_age")),
    tags = Vector(Article.Tag("walls")),
    status = Vector(Article.Filter.Status("current")),
    places = Vector(Article.Filter.Place("Zrland")),
    authors = Vector(Article.Filter.Author("Zrauthor, Ann")),
    from = Some(Year(-1600L)),
    to = Some(Year(-1400L)),
    extraQueries = Vector(Article.Filter.Query("harbour"), Article.Filter.Query("kings of zrland"))
  )

  private def text(note: Article.Note): String = Written.of(Written.lift.carried(Yaml().written(note)))

  test("the note preserves master's field order, YAML quoting, all filter fields and sorted reasons"):
    assertNoDiff(
      text(Article.Note(article, None)),
      """---
        |type: concept
        |slug: walls
        |title: 'The walls: yes'
        |summary: 'true'
        |regions:
        |- north, east
        |- west
        |tags:
        |- walls, gates
        |- stone
        |period_start: -1200
        |period_end: -1100
        |filter:
        |  query: 'walls: gates'
        |  topics:
        |  - bronze_age
        |  tags:
        |  - walls
        |  status:
        |  - current
        |  places:
        |  - Zrland
        |  authors:
        |  - Zrauthor, Ann
        |  from: -1600
        |  to: -1400
        |  extra_queries:
        |  - harbour
        |  - kings of zrland
        |reasons:
        |  a2000_first: 'false'
        |  z2000_last: 'No: walls.'
        |---
        |
        |A reading of [[alpha1990_walls]].
        |""".stripMargin
    )

  test("absent summary and period are null; empty lists remain; absent filter and reasons are omitted"):
    val bare = article
      .modify(_.summary)
      .setTo(None)
      .modify(_.period)
      .setTo(None)
      .modify(_.tags)
      .setTo(Vector.empty)
      .modify(_.regions)
      .setTo(Vector.empty)
      .modify(_.filter)
      .setTo(None)
      .modify(_.reasons)
      .setTo(Map.empty)
      .modify(_.body)
      .setTo(Article.Body(" \n"))
    assertNoDiff(
      text(Article.Note(bare, None)),
      """---
        |type: concept
        |slug: walls
        |title: 'The walls: yes'
        |summary: null
        |regions: []
        |tags: []
        |period_start: null
        |period_end: null
        |---
        |""".stripMargin
    )

  test("extra queries alone remain a filter and an open kind is rendered verbatim"):
    val only = filter
      .modify(_.query)
      .setTo(None)
      .modify(_.topics)
      .setTo(Vector.empty)
      .modify(_.tags)
      .setTo(Vector.empty)
      .modify(_.status)
      .setTo(Vector.empty)
      .modify(_.places)
      .setTo(Vector.empty)
      .modify(_.authors)
      .setTo(Vector.empty)
      .modify(_.from)
      .setTo(None)
      .modify(_.to)
      .setTo(None)
    val report = article
      .modify(_.kind)
      .setTo(Article.Kind.Other(Article.Kind.Word("gazetteer")))
      .modify(_.filter)
      .setTo(Some(only))
      .modify(_.reasons)
      .setTo(Map.empty)
    val rendered = text(Article.Note(report, None))
    assert(rendered.startsWith("---\ntype: gazetteer\n"), rendered)
    assert(rendered.contains("filter:\n  extra_queries:\n  - harbour\n  - kings of zrland\n---\n"), rendered)

  test("generated sections follow the trimmed body; changes in metadata do not change a note"):
    val generated = Some(Article.Body("\n<!-- generated -->\n\n## Not used\n\nReason.\n<!-- end -->\n"))
    val note = Article.Note(article.modify(_.body).setTo(Article.Body(" \n# T\n\nWords.\n")), generated)
    val rendered = text(note)
    assert(
      rendered.endsWith("---\n\n# T\n\nWords.\n\n<!-- generated -->\n\n## Not used\n\nReason.\n<!-- end -->\n"),
      rendered
    )
    assertEquals(text(note), rendered)
    val later = Article.Time.of(Clock.fixed(Instant.parse("2026-12-12T10:00:00Z"), ZoneOffset.UTC))
    assertEquals(text(note.modify(_.article.updated).setTo(later)), rendered)

object YamlSuite:
  private object Written extends Newtype[String, Pure]:
    def of(text: T): String = unwrap(text)
