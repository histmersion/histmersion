package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.time.Year
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class ArticlePutSuite extends FunSuite:
  test("a lede is the first paragraph after a title and a summary heading, its outer emphasis taken off"):
    assertEquals(
      Article.Body("\n# Title\n\n## Summary\n\n**The walls\nrose.**\n\nMore.").lede,
      Some(Article.Summary("The walls rose."))
    )
    assertEquals(
      Article.Body("- [[zr_walls]]\n- [[zr_harbour]]\n").lede,
      Some(Article.Summary("- [[zr_walls]] - [[zr_harbour]]"))
    )
    assertEquals(Article.Body("## Report\n\nThe report is lost.\n").lede, None)
    assertEquals(Article.Body("![figure](a.png)\n").lede, None)
    assertEquals(Article.Body("").lede, None)

  test("generated sections are dropped with their markers; text after them is kept"):
    assertEquals(
      Article
        .Body(
          "Body.  \n\n<!-- generated from the article's filter: edits here are not kept -->\n\n## Not used\n\n" +
            "<!-- end of generated sections -->\n\n\n## After\n\nMore.\n"
        )
        .withoutGenerated,
      Article.Body("Body.\n\n## After\n\nMore.")
    )
    assertEquals(
      Article
        .Body("Body.\n\n<!-- generated from the article's filter: edits here are not kept -->\n\n## Not used\n")
        .withoutGenerated,
      Article.Body("Body.")
    )
    assertEquals(Article.Body("Body.\n").withoutGenerated, Article.Body("Body.\n"))

  test("a summary is trimmed, an empty one is none, a stand-in is refused"):
    assertEquals(Article.Summary.stated(Article.Summary("  A lede. ")), Right(Some(Article.Summary("A lede."))))
    assertEquals(Article.Summary.stated(Article.Summary("   ")), Right(None))
    Vector(Article.Summary("TBD"), Article.Summary("N/A"), Article.Summary("Lorem ipsum dolor")).foreach { stand =>
      assertEquals(
        Article.Summary.stated(stand).left.map(_.toVector),
        Left(Vector(Article.Problem.StandIn(stand))),
        stand.toString
      )
    }

  test("a written kind is trimmed and lower-cased: a known one is its case, another shaped word is kept"):
    assertEquals(Article.Kind.written(Article.Kind.Word(" Culture ")), Right(Article.Kind.Culture))
    assertEquals(
      Article.Kind.written(Article.Kind.Word("myths")),
      Right(Article.Kind.Other(Article.Kind.Word("myths")))
    )
    Vector(Article.Kind.Word("Not A Kind!"), Article.Kind.Word(""), Article.Kind.Word("1st")).foreach { word =>
      assertEquals(Article.Kind.written(word).left.map(_.toVector), Left(Vector(Article.Problem.Unkind(word))))
    }

  test("a filter's lists are split at commas, trimmed and distinct; statuses lower case; empty is none"):
    val asked = Article.Filter(
      query = Some(Article.Filter.Query("  ")),
      topics = Vector(Article.Filter.Topic("trade, mining"), Article.Filter.Topic("trade")),
      tags = Vector(Article.Tag(" zr-oracle ,")),
      status = Vector(Article.Filter.Status("Current,CURRENT")),
      places = Vector.empty,
      authors = Vector(Article.Filter.Author("Zrauthor")),
      from = Some(Year(-2000L)),
      to = Some(Year(-2000L)),
      extraQueries =
        Vector(Article.Filter.Query(" harbour "), Article.Filter.Query("harbour"), Article.Filter.Query(""))
    )
    assertEquals(
      Article.Filter.normalised(asked),
      Right(
        Some(
          Article.Filter(
            query = None,
            topics = Vector(Article.Filter.Topic("trade"), Article.Filter.Topic("mining")),
            tags = Vector(Article.Tag("zr-oracle")),
            status = Vector(Article.Filter.Status("current")),
            places = Vector.empty,
            authors = Vector(Article.Filter.Author("Zrauthor")),
            from = Some(Year(-2000L)),
            to = Some(Year(-2000L)),
            extraQueries = Vector(Article.Filter.Query("harbour"))
          )
        )
      )
    )
    val empty = Article.Filter(
      query = None,
      topics = Vector.empty,
      tags = Vector.empty,
      status = Vector.empty,
      places = Vector.empty,
      authors = Vector.empty,
      from = None,
      to = None,
      extraQueries = Vector.empty
    )
    assertEquals(Article.Filter.normalised(empty), Right(None))
    assertEquals(
      Article.Filter
        .normalised(empty.modify(_.status).setTo(Vector(Article.Filter.Status("gone"))))
        .left
        .map(_.toVector),
      Left(Vector(Article.Problem.UnknownStatus(NonEmptyVector.one(Article.Filter.Status("gone")))))
    )

  test("a written article over a stored one keeps its identity and creation and versions the replaced text"):
    val at = Article.Time.of(Clock.fixed(Instant.parse("2026-12-09T10:00:00Z"), ZoneOffset.UTC))
    val before = Article.Time.of(Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC))
    def article(uid: Id[Record], creator: Creator, updated: Article.Time, body: Article.Body): Article =
      Article(
        slug = Slug("zr_walls"),
        uid = uid,
        title = Article.Title("Walls"),
        kind = Article.Kind.Concept,
        body = body,
        summary = None,
        tags = Vector.empty,
        regions = Vector.empty,
        period = None,
        filter = None,
        reasons = Map.empty,
        creator = creator,
        origin = Id.v7[Origin](Instant.parse("2026-12-01T00:00:00Z"), Id.Random(high = 1L, low = 1L)),
        created = Some(updated),
        updated = updated
      )
    val stored = article(
      Id.v7[Record](Instant.parse("2026-12-01T00:00:00Z"), Id.Random(high = 2L, low = 2L)),
      Creator.Unknown(job = None),
      before,
      Article.Body("Old.")
    )
    val written = Article.Written(
      article(
        Id.v7[Record](Instant.parse("2026-12-09T00:00:00Z"), Id.Random(high = 3L, low = 3L)),
        Creator.Manual(Creator.Part.Unrecorded),
        at,
        Article.Body("New.")
      ),
      Set.empty
    )
    val (kept, version) = written.over(Some(stored), Creator.Manual(Creator.Part.Unrecorded))
    assertEquals(
      (kept.uid, kept.creator, kept.created, kept.body, kept.updated),
      (stored.uid, stored.creator, stored.created, Article.Body("New."), at)
    )
    assertEquals(
      version.map(found => (found.body, found.updated, found.replaced)),
      Some((Article.Body("Old."), before, at))
    )
    assertEquals(written.over(None, Creator.Manual(Creator.Part.Unrecorded)), (written.article, None))
