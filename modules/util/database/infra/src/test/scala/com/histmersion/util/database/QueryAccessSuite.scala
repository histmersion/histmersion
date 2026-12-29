package com.histmersion
package util.database

import domain.kernel.problem.Problem
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql
import munit.FunSuite

final class QueryAccessSuite extends FunSuite:
  private def application: Instance.Holder = Instance.Holder("query-access-suite")

  private def within[A](query: DatabaseSettings.Query)(use: QueryAccess => A): A =
    TestDatabase.scratch("queryaccess", query) { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        database.queryAccess(use)
      }
    }

  private def asked(access: QueryAccess, text: String): Either[Vector[Problem], Statement.Result] =
    Statement.single(Statement.Asked.of(text)).flatMap(access.run).left.map(_.toVector)

  private def single(answer: Either[Vector[Problem], Statement.Result]): Option[Statement.Cell] = answer match
    case Right(Statement.Result(_, Vector(Vector(cell)), _)) => cell
    case other                                               => fail("expected one cell", clues(other))

  test("the configured role is provisioned and answers, and reads the personal and the log's tables but writes none"):
    within(TestDatabase.queryRole) { access =>
      access.role match
        case QueryAccess.Role.Dedicated(provisioning) => assertEquals(provisioning, None)
        case other @ QueryAccess.Role.Application(_)  => fail("expected the dedicated role", clues(other))
      assertEquals(single(asked(access, "SELECT current_user")), Some(Statement.Cell("histmersion_query")))
      readable.foreach(table => assert(asked(access, s"SELECT count(*) FROM $table").isRight, table))
      assert(asked(access, "DELETE FROM notes").isLeft)
    }

  private def readable: Vector[String] =
    Vector("bookmarks", "notes", "read_marks", "log_events", "log_writes", "log_counts")

  test("the schema lists the tables the role may read, with their columns in order, and nothing else"):
    within(TestDatabase.queryRole) { access =>
      val relations: Vector[Schema.Relation] = access.relations() match
        case Right(found) => found
        case Left(_)      => fail("the schema is unreadable")
      val names = relations.map(_.name)
      assertEquals(names, names.sorted)
      assert(names.contains(Schema.Table("jobs")), names)
      assert(!names.contains(Schema.Table("flyway_schema_history")), names)
      readable.foreach(table => assert(names.contains(Schema.Table.written(table)), table))
      val jobs = relations.find(_.name == Schema.Table("jobs")).getOrElse(fail("no jobs table"))
      assertEquals(jobs.kind, Schema.Kind.Table)
      assertEquals(
        jobs.fields.headOption.map(field => (field.name, field.nullability)),
        Some((Schema.Column("id"), Schema.Nullability.Required))
      )
    }

  test("a role that cannot be provisioned or reached refuses queries and schema reads"):
    val unprovisionable = DatabaseSettings.Query(
      login = DatabaseSettings.Login("pg_nobody"),
      password = TestDatabase.queryRole.password,
      limits = TestDatabase.queryRole.limits
    )
    within(unprovisionable) { access =>
      access.role match
        case QueryAccess.Role.Application(problems) =>
          problems.toVector match
            case Vector(DatabaseProblem.QueryRoleUnavailable(login, _)) => assertEquals(login, unprovisionable.login)
            case other => fail("expected the query-role problem", clues(other))
        case other @ QueryAccess.Role.Dedicated(_) => fail("expected the fallback", clues(other))
      assert(asked(access, "SELECT current_user").isLeft)
      assert(access.relations().isLeft)
    }

  test("startup provisions a previously absent configured role after migration"):
    TestDatabase.scratchQuery("queryfresh") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        assertEquals(
          database.transactor.read(
            sql"SELECT count(*) FROM pg_roles WHERE rolname = ${settings.query.login}".query[Long].rows
          ),
          Right(Vector(0L))
        )
        database.queryAccess { access =>
          access.role match
            case QueryAccess.Role.Dedicated(provisioning) => assertEquals(provisioning, None)
            case other @ QueryAccess.Role.Application(_)  => fail("expected a provisioned dedicated role", clues(other))
          assertEquals(
            single(asked(access, "SELECT current_user")),
            Some(Statement.Cell.lift.carried(settings.query.login))
          )
          assertEquals(
            single(asked(access, "SELECT current_setting('default_transaction_read_only')")),
            Some(Statement.Cell("on"))
          )
          assertEquals(single(asked(access, "SELECT current_setting('statement_timeout')")), Some(Statement.Cell("2s")))
          assert(access.relations().isRight)
          assert(asked(access, "SELECT count(*) FROM log_events").isRight)
        }
      }
    }

  test("a role an older start closed the personal and log tables to reads them again after the next start"):
    TestDatabase.scratchQuery("queryreopened") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        database.queryAccess(access => assert(access.relations().isRight))
        val tables = readable.map(table => s"public.$table").mkString(", ")
        TestDatabase.scripted(
          suite = "queryreopened",
          script = s"""DO $$$$ DECLARE r text; BEGIN
                        FOR r IN SELECT rolname FROM pg_roles WHERE rolname LIKE 'histmersion_query%' LOOP
                          EXECUTE format('REVOKE ALL ON $tables FROM %I', r);
                        END LOOP; END $$$$"""
        )
        database.queryAccess { access =>
          readable.foreach(table => assert(asked(access, s"SELECT count(*) FROM $table").isRight, table))
        }
      }
    }

  test("a reachable role whose provisioning fails refuses both queries and schema reads"):
    TestDatabase.scratchQuery("querypartial") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor
          .write(Right(sql"ALTER SCHEMA public RENAME TO public_moved".update.written))
          .getOrElse(fail("the fixture did not apply"))
        database.queryAccess { access =>
          val refused = access.role match
            case QueryAccess.Role.Dedicated(Some(problems)) => problems
            case other @ QueryAccess.Role.Dedicated(None)   => fail("expected incomplete provisioning", clues(other))
            case other @ QueryAccess.Role.Application(_)    => fail("expected incomplete provisioning", clues(other))
          refused.toVector match
            case Vector(DatabaseProblem.QueryRoleUnavailable(login, _)) => assertEquals(login, settings.query.login)
            case other => fail("expected the query-role problem", clues(other))
          assertEquals(asked(access, "SELECT current_user"), Left(refused.toVector))
          assertEquals(access.relations(), Left(refused))
        }
      }
    }
