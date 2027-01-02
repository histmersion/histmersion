package com.histmersion
package domain.research.articles

import domain.kernel.paging.Paging
import domain.library.Citekey
import util.database.Sql.rows

import com.augustnagro.magnum.{sql, Frag}
import munit.FunSuite

final class ArticleSqlSuite extends FunSuite:
  private def query(
      kind: Option[Article.Kind] = None,
      text: Option[Listing.Text] = None,
      title: Option[Listing.TitlePart] = None,
      citing: Option[Set[Citekey]] = None
  ): Listing.Query =
    Listing.Query(kind = kind, text = text, title = title, citing = citing, page = Paging.first(Paging.Size(20)))

  private def where(asked: Listing.Query): Frag = PostgresArticleRepository.where(asked)

  private def written(frag: Frag): Vector[String] = frag.params.toVector.map(_.toString)

  private def pattern: String = "('%' || replace(replace(replace(?, '#', '##'), '%', '#%'), '_', '#_') || '%')"

  test("no criteria selects everything"):
    assertEquals(where(query()).sqlString, "TRUE")
    assertEquals(written(where(query())), Vector.empty)

  test("a kind is an exact, case-insensitive match on one bound parameter"):
    val selected = where(query(kind = Listing.kind(Article.Kind.Word("Concept"))))
    assertEquals(selected.sqlString, "(lower(a.kind) = ?)")
    assertEquals(written(selected), Vector("concept"))

  test("the cited sources select the articles CITING one of them, bound as one array"):
    val selected = where(query(citing = Some(Set(Citekey("zrbeta2001_harbour"), Citekey("zralpha1990_walls")))))
    assert(selected.sqlString.startsWith("(EXISTS (SELECT 1 FROM article_links al WHERE al.src_slug = a.slug"))
    assert(selected.sqlString.contains("al.target = ANY(?::text[])"), selected.sqlString)
    assertEquals(written(selected).size, 2)
    assertEquals(written(selected).headOption, Some("source"))
    assertEquals(written(selected).lift(1).map(_.contains("zralpha1990_walls")), Some(true))

  test("the title is the ARTICLE's title, with its pattern characters escaped in SQL"):
    val selected = where(query(title = Some(Listing.TitlePart("50%_sea"))))
    assertEquals(selected.sqlString, s"(a.title ILIKE $pattern ESCAPE '#')")
    assertEquals(written(selected), Vector("50%_sea"))

  test("text is full text over the article's vector OR a title substring"):
    val selected = where(query(text = Some(Listing.Text("100%_sea"))))
    assertEquals(
      selected.sqlString,
      s"((a.tsv @@ websearch_to_tsquery('english', ?) OR a.title ILIKE $pattern ESCAPE '#'))"
    )
    assertEquals(written(selected), Vector("100%_sea", "100%_sea"))

  test("parameters stay in textual order when the parts are combined"):
    val selected = where(
      query(
        kind = Listing.kind(Article.Kind.Word("report")),
        text = Some(Listing.Text("gods")),
        title = Some(Listing.TitlePart("pie")),
        citing = Some(Set(Citekey("zrgamma1975_kings")))
      )
    )
    assertEquals(written(selected).take(4), Vector("report", "pie", "gods", "gods"))
    assertEquals(selected.sqlString.count(_ == '?'), 6)

  test("both orders end with the slug, the articles' key, in the twin's code point order"):
    Vector(query(), query(text = Some(Listing.Text("walls")))).foreach { asked =>
      val order = PostgresArticleRepository.ordered(asked).sqlString
      assert(order.endsWith("a.title COLLATE \"C\", a.slug COLLATE \"C\""), order)
    }
    assert(PostgresArticleRepository.ordered(query()).sqlString.startsWith("ORDER BY a.kind COLLATE \"C\""))
    assert(
      PostgresArticleRepository
        .ordered(query(text = Some(Listing.Text("walls"))))
        .sqlString
        .startsWith("ORDER BY ts_rank_cd(a.tsv, websearch_to_tsquery('english', ?)) DESC")
    )

  test("every listing statement is planned by Postgres on the migrated schema"):
    val full = query(
      kind = Listing.kind(Article.Kind.Word("report")),
      text = Some(Listing.Text("\"sea peoples\" -tin or gods")),
      title = Some(Listing.TitlePart("50%_sea")),
      citing = Some(Set(Citekey("zrgamma1975_kings")))
    )
    ResearchFixture.database("research_r2_sql") { database =>
      val refused = Vector(query(), full).flatMap { asked =>
        val statement =
          sql"SELECT a.slug FROM articles a WHERE ${where(asked)} ${PostgresArticleRepository.ordered(asked)}"
        val planned = database.transactor.read(sql"EXPLAIN $statement".query[String].rows)
        Option.when(planned.fold(_ => true, _.isEmpty))(planned.toString)
      }
      assertEquals(refused, Vector.empty)
    }
