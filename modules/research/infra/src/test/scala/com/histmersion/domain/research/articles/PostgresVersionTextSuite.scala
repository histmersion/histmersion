package com.histmersion.domain.research.articles

import com.augustnagro.magnum.sql
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Sql.rows
import munit.FunSuite

final class PostgresVersionTextSuite extends FunSuite:
  private def bodies: Vector[Article.Body] = Vector(
    Article.Body(
      "## The story\n\nThe harbour was founded by a hero [[zrbeta2001_harbour]]. See [[zr_walls]] for the walls.\n"
    ),
    Article.Body(""),
    Article.Body("   "),
    Article.Body("  two words  "),
    Article.Body("\nframed\n"),
    Article.Body("tab\tand\r\nbreak\fhere"),
    Article.Body("non breaking"),
    Article.Body("em space and　ideographic")
  )

  private def summaries: Vector[Article.Summary] = Vector(
    Article.Summary("A founding myth [[zrbeta2001_harbour]]."),
    repeated(Article.Summary("a"), 300),
    joined(Vector(repeated(Article.Summary("x"), 199), Article.Summary("😀"), Article.Summary("tail"))),
    repeated(Article.Summary("é"), 250)
  )

  private def joined(parts: Vector[Article.Summary]): Article.Summary =
    Article.Summary.lift.carried(Article.Body.joined(parts.map(Article.Body.lift.carried(_))))

  private def repeated(part: Article.Summary, times: Int): Article.Summary = joined(Vector.fill(times)(part))

  test("a version's word count is what master's SQL counted: spaces trimmed, any whitespace run splits"):
    ResearchFixture.database("research_r8_words") { database =>
      bodies.foreach { body =>
        val counted = database.transactor.read(
          sql"""SELECT array_length(regexp_split_to_array(trim($body), '\\s+'), 1)"""
            .query[Option[Article.Version.WordCount]]
            .rows
        )
        assertEquals(counted, Right(Vector(Some(body.wordCount))), body.toString)
      }
    }

  test("a version's summary preview is what master's SQL kept: the first 200 characters"):
    ResearchFixture.database("research_r8_preview") { database =>
      summaries.foreach { summary =>
        val kept = database.transactor.read(sql"SELECT left($summary, 200)".query[Article.Summary].rows)
        assertEquals(kept, Right(Vector(summary.preview)), summary.toString)
      }
    }
