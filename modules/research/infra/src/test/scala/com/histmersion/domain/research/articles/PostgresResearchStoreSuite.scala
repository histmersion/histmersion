package com.histmersion.domain.research.articles

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.Sql.written
import munit.FunSuite

final class PostgresResearchStoreSuite extends FunSuite:
  test("corrupt stored JSON and ranges are faults, SQL NULL is absence and an absent row stays absent"):
    ResearchFixture.database("research_r1_shapes") { database =>
      val _ = database.transactor.write(ResearchFixture.kept.insert).getOrElse(fail("fixture insert"))
      val service = ArticleService(database.transactor, PostgresArticleRepository())
      def fault(column: Schema.Column): Vector[DatabaseProblem] =
        Vector(DatabaseProblem.Unreadable(Schema.Table("articles"), column))
      def problems(result: Either[Problems, Option[Article]]): Vector[DatabaseProblem] =
        result.left.toOption.toVector.flatMap(_.toVector).collect { case problem: DatabaseProblem => problem }
      Vector("null", "[]", "false", "{\"from\":0}").foreach { value =>
        val _ = database.transactor
          .write {
            val _ = sql"UPDATE articles SET coverage_filter = $value::jsonb WHERE slug = 'walls'".update.written
            Right(())
          }
          .getOrElse(fail("store corrupt filter"))
        assertEquals(problems(service.load(Slug("walls"))), fault(Schema.Column("coverage_filter")))
      }
      val _ = database.transactor
        .write {
          val _ = sql"UPDATE articles SET coverage_filter = NULL WHERE slug = 'walls'".update.written
          Right(())
        }
        .getOrElse(fail("clear filter"))
      assertEquals(service.load(Slug("walls")).map(_.flatMap(_.filter)), Right(None))
      Vector("null", "[]", "{\"bad\":4}").foreach { value =>
        val _ = database.transactor
          .write {
            val _ = sql"UPDATE articles SET coverage_reasons = $value::jsonb WHERE slug = 'walls'".update.written
            Right(())
          }
          .getOrElse(fail("store corrupt reasons"))
        assertEquals(problems(service.load(Slug("walls"))), fault(Schema.Column("coverage_reasons")))
      }
      val _ = database.transactor
        .write {
          val _ =
            sql"UPDATE articles SET coverage_reasons = '{}'::jsonb, period = 'empty'::int8range WHERE slug = 'walls'".update.written
          Right(())
        }
        .getOrElse(fail("store corrupt period"))
      assertEquals(problems(service.load(Slug("walls"))), fault(Schema.Column("period")))
      assertEquals(service.load(Slug("absent")), Right(None))
    }
