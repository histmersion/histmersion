package com.histmersion.domain.research.articles

import com.histmersion.domain.research.stored.{ArticleRow, CoverageStored}
import com.histmersion.kernel.boundary.db.PeriodDb
import com.histmersion.util.database.stored.StoredCreator
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class ResearchStoreSuite extends FunSuite:
  private def row: ArticleRow =
    val a = ResearchFixture.article
    ArticleRow(
      a.slug,
      a.uid,
      a.title,
      kind = ArticleRow.word(a.kind),
      a.body,
      a.summary,
      a.tags,
      a.regions,
      period = a.period.map(PeriodDb.text),
      filter = a.filter.map(CoverageStored.written),
      reasons = CoverageStored.written(a.reasons),
      creator = StoredCreator.written(a.creator),
      a.origin,
      a.created,
      a.updated
    )

  test("the stored row decodes every record field and nullable creation provenance"):
    assertEquals(row.article, Right(ResearchFixture.article))
    val created = row.modify(_.created).setTo(Some(ResearchFixture.article.updated))
    assertEquals(created.article.map(_.created), Right(Some(ResearchFixture.article.updated)))

  test("the filter and reason codecs preserve commas, escapes and newlines"):
    val filter = ResearchFixture.article.filter.getOrElse(fail("fixture filter"))
    assertEquals(CoverageStored.filter(CoverageStored.written(filter)), Some(filter))
    val reasons = Map(Article.Target("source2000_a") -> Article.Rationale("A comma, a quote \" and a newline\n"))
    assertEquals(CoverageStored.reasons(CoverageStored.written(reasons)), Some(reasons))
    assertEquals(CoverageStored.reasons("{}"), Some(Map.empty))
    assertEquals(
      CoverageStored.filter("{}"),
      Some(
        Article.Filter(
          None,
          Vector.empty,
          Vector.empty,
          Vector.empty,
          Vector.empty,
          Vector.empty,
          from = None,
          to = None,
          extraQueries = Vector.empty
        )
      )
    )

  test("missing optional shapes stay absent and corrupt shapes never become an empty value"):
    assertEquals(row.modify(_.filter).setTo(None).article.map(_.filter), Right(None))
    assertEquals(row.modify(_.period).setTo(None).article.map(_.period), Right(None))
    Vector("null", "[]", "false", "{", "{\"from\":0}", "{\"topics\":4}").foreach(value =>
      assertEquals(row.modify(_.filter).setTo(Some(value)).article, Left(ArticleRow.Malformed.Filter))
    )
    Vector("null", "[]", "false", "{", "{\"a\":null}", "{\"a\":4}").foreach(value =>
      assertEquals(row.modify(_.reasons).setTo(value).article, Left(ArticleRow.Malformed.Reasons))
    )
    Vector("empty", "(,)", "[-1100,-1200)").foreach(value =>
      assertEquals(row.modify(_.period).setTo(Some(value)).article, Left(ArticleRow.Malformed.Period))
    )
    Vector("[0,2)", "[-14000001,-5)", "[-9,1)").foreach(value =>
      assertEquals(row.modify(_.period).setTo(Some(value)).article, Left(ArticleRow.Malformed.UncorrectedPeriod))
    )
    assertEquals(row.modify(_.kind).setTo(Article.Kind.Word(" ")).article, Left(ArticleRow.Malformed.Kind))
    assertEquals(row.modify(_.creator).setTo("{}").article, Left(ArticleRow.Malformed.Creator))

  test("a stored kind outside the seven named ones is kept as written, as master's open vocabulary stores it"):
    val other = row.modify(_.kind).setTo(Article.Kind.Word("myths")).article.map(_.kind)
    assertEquals(other, Right(Article.Kind.Other(Article.Kind.Word("myths"))))
    assertEquals(other.map(ArticleRow.word), Right(Article.Kind.Word("myths")))
    assertEquals(row.modify(_.kind).setTo(Article.Kind.Word("index")).article.map(_.kind), Right(Article.Kind.Index))
    assertEquals(Article.Kind.known.map(ArticleRow.word).flatMap(Article.Kind.of), Article.Kind.known)

  test("slug requests normalize while stored slugs refuse noncanonical values"):
    assertEquals(Slug.parsed(Slug.Asked("  WALLS  ")), Right(Slug("walls")))
    assert(Slug.parsed(Slug.Asked("bad/slug")).isLeft)
    assert(Slug.lift.parsed(Slug.Asked("WALLS")).isLeft)
