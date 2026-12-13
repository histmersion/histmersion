package com.histmersion
package domain.research.articles.stored

import domain.kernel.time.Year
import domain.research.articles.{Article, ResearchFixture, Slug}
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

  private def read(text: Article.Note.Text): Article.Note.Read =
    Yaml()
      .read(text, Slug.Asked("fallback"), Article.Kind.Word("myth"))
      .getOrElse(fail("invalid note"))
      .getOrElse(fail("no note"))

  test("BOM and CRLF, frontmatter precedence, legacy dimensions, scalar lists and inverted periods"):
    val parsed = read(
      Article.Note.Text(
        "﻿---\r\nslug: Front\r\ntype: report\r\nkind: concept\r\nquestion: Why?\r\ntopics: [tin, walls]\r\ntags: tin, gates\r\ncultures: bronze\r\nregions: north, south\r\nperiod_start: -100\r\nperiod_end: -200\r\n---\r\n\r\n# Heading\r\n\r\nProse.\r\n"
      )
    )
    assertEquals(
      Slug.parsed(parsed.slug).toOption,
      Some(Slug("front"))
    )
    val put = Article.Put.of(parsed.put, Article.Rationale.Chars(500)).getOrElse(fail("invalid put"))
    assertEquals(put.title, Article.Title("Heading"))
    assertEquals(put.kind, Article.Kind.Report)
    assertEquals(put.summary, Some(Article.Summary("Why?")))
    assertEquals(put.tags, Vector("tin", "gates", "walls", "bronze").map(Written.tag))
    assertEquals(put.regions, Vector(Article.Region("north"), Article.Region("south")))
    assertEquals(put.period.map(p => (p.start, p.end)), Some((Year(-200L), Year(-100L))))

  test("fallbacks, inferred title and summary, malformed filters and generated blocks follow master"):
    val parsed = read(
      Article.Note.Text(
        "---\nfilter: {status: [invented]}\n---\n\n# Heading\n\nProse.\n\n<!-- generated from the article's filter: edits here are not kept -->\n\nGenerated.\n<!-- end of generated sections -->\n"
      )
    )
    assertEquals(parsed.slug, Slug.Asked("fallback"))
    assertEquals(parsed.put.kind, Article.Kind.Word("myth"))
    assertEquals(parsed.put.title, Article.Title("Heading"))
    assertEquals(parsed.put.summary, Some(Article.Summary("Prose.")))
    assertEquals(parsed.put.body, Article.Body("# Heading\n\nProse."))
    assertEquals(parsed.put.filter, None)
    assertEquals(Yaml().read(Article.Note.Text("# No frontmatter"), parsed.slug, parsed.put.kind), Right(None))

  test("export and parse preserve the whole note including nested filters and reasons"):
    val parsed = read(Yaml().written(Article.Note(article, None)))
    assertEquals(parsed.put.title, article.title)
    assertEquals(parsed.put.body, article.body)
    assertEquals(parsed.put.summary, article.summary)
    assertEquals(parsed.put.tags, article.tags)
    assertEquals(parsed.put.regions, article.regions)
    assertEquals(parsed.put.filter, article.filter.flatMap(value => Article.Filter.normalised(value).toOption.flatten))
    assertEquals(parsed.put.reasons.map(_.text).toSet, article.reasons.values.toSet)

  test("an invalid historical note year is refused rather than silently dropping the period"):
    val parsed = Yaml().read(
      Article.Note.Text("---\nperiod_start: 0\nperiod_end: 200\n---\n"),
      Slug.Asked("zero"),
      Article.Kind.Word("concept")
    )
    assertEquals(parsed.left.map(_.toVector), Left(Vector(Article.Problem.InvalidNoteYear)))

  test("scalar and list frontmatter keep the heading and fallback fields as master does"):
    Vector(
      Article.Note.Text("---\na scalar\n---\n\n# T\n\nProse."),
      Article.Note.Text("---\n- a\n- b\n---\n\n# T\n\nProse.")
    ).foreach { text =>
      val parsed = read(text)
      assertEquals(parsed.slug, Slug.Asked("fallback"))
      assertEquals(parsed.put.kind, Article.Kind.Word("myth"))
      assertEquals(parsed.put.title, Article.Title("T"))
      assertEquals(parsed.put.summary, Some(Article.Summary("Prose.")))
    }

  test("numeric dimensions are not scalar lists and an invalid filter year drops the whole filter"):
    val parsed =
      read(Article.Note.Text("---\ntags: 123\nregions: false\nfilter: {query: walls, from: 0}\n---\n\nProse."))
    assertEquals(parsed.put.tags, Vector.empty)
    assertEquals(parsed.put.regions, Vector.empty)
    assertEquals(parsed.put.filter, None)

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
    def tag(text: String): Article.Tag = Article.Tag.lift.carried(carry(text))
