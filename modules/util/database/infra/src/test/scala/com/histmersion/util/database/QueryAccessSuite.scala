package com.histmersion
package util.database

import domain.kernel.problem.Problem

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

  test("the configured role is provisioned and answers, and the log's tables are closed to it"):
    within(TestDatabase.queryRole) { access =>
      access.role match
        case QueryAccess.Role.Dedicated(provisioning) => assertEquals(provisioning, None)
        case other                                    => fail("expected the dedicated role", clues(other))
      assertEquals(single(asked(access, "SELECT current_user")), Some(Statement.Cell("histmersion_query")))
      asked(access, "SELECT count(*) FROM log_events") match
        case Left(Vector(Statement.Problem.Failed(_))) => ()
        case other                                     => fail("the log was readable", clues(other))
      Vector("bookmarks", "notes", "read_marks").foreach { table =>
        assert(asked(access, s"SELECT count(*) FROM $table").isLeft)
      }
    }

  test("the schema lists the tables the role may read, with their columns in order, and nothing else"):
    within(TestDatabase.queryRole) { access =>
      val relations: Vector[Schema.Relation] = access.relations() match
        case Right(found) => found
        case Left(_)      => fail("the schema is unreadable")
      val names = relations.map(_.name)
      assertEquals(names, names.sorted)
      assert(names.contains(Schema.Table("jobs")), names)
      assert(!names.contains(Schema.Table("flyway_schema_history")), names)
      assert(!names.contains(Schema.Table("log_events")), names)
      assert(!names.contains(Schema.Table("bookmarks")), names)
      assert(!names.contains(Schema.Table("notes")), names)
      assert(!names.contains(Schema.Table("read_marks")), names)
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
        case QueryAccess.Role.Application(_) => ()
        case other                           => fail("expected the fallback", clues(other))
      assert(asked(access, "SELECT current_user").isLeft)
      assert(access.relations().isLeft)
    }
