package com.histmersion
package server.data

import api.data.checks.DataCheckReport
import kernel.Secret
import kernel.boundary.db.NewtypeDb.given
import server.ServerExit
import util.database.{Database, DatabaseSettings, Instance, Sql, TestDatabase}
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql
import munit.FunSuite

final class DataCheckDbSuite extends FunSuite:
  private val application = Instance.Holder("data-check-suite")

  private def checked(database: Database): DataCheckReport =
    DataCheck(database.transactor, Contributions.all, Sql.FetchSize(7))
      .report(DataCheck.Label.of("scratch"))
      .fold(problems => fail(s"the data check did not finish: ${problems.toString}"), report => report)

  private def problems(report: DataCheckReport): Vector[(Int, Option[DataCheckReport.Name])] =
    report.problems.map(problem => problem.kind.ordinal -> problem.table)

  test("a SELECT-only role reads every table: a fresh migrate is clean, bad spans and refused rows are listed"):
    TestDatabase.scratch("data-check") { settings =>
      TestDatabase.opened(settings, application) { admin =>
        assert(admin.migrate().isRight)
        val reader = admin.transactor
          .read(sql"SELECT 'data_check_' || substr(md5(current_database()), 1, 12)".query[DatabaseSettings.Login].rows)
          .toOption
          .flatMap(_.headOption)
          .getOrElse(fail("no role name"))
        val created = admin.transactor.write(
          Right(sql"""DO $$$$ BEGIN
                        EXECUTE format('CREATE ROLE %I LOGIN PASSWORD %L',
                                       'data_check_' || substr(md5(current_database()), 1, 12), 'data-check');
                      END $$$$""".update.written)
        )
        assert(created.isRight, created.toString)
        def granted(): Unit =
          val _ = admin.transactor.write(
            Right(sql"""DO $$$$ BEGIN
                          EXECUTE format('GRANT USAGE ON SCHEMA public TO %I',
                                         'data_check_' || substr(md5(current_database()), 1, 12));
                          EXECUTE format('GRANT SELECT ON ALL TABLES IN SCHEMA public TO %I',
                                         'data_check_' || substr(md5(current_database()), 1, 12));
                        END $$$$""".update.written)
          )
        try
          granted()
          val readerSettings = DatabaseSettings(
            url = settings.url,
            login = reader,
            password = Secret(DatabaseSettings.Password("data-check")),
            poolSize = settings.poolSize,
            instance = settings.instance,
            lockCheck = settings.lockCheck,
            query = settings.query
          )
          val clean = TestDatabase.opened(readerSettings, application)(checked)
          assertEquals(problems(clean), Vector.empty)
          assertEquals(DataCheck.exit(clean), ServerExit.Stopped)
          assertEquals(clean.role.access.ordinal, DataCheckReport.Access.SelectOnly.ordinal)
          assert(clean.schema.contains(DataCheckReport.Name("116")), clean.schema.toString)
          assert(clean.tables.exists(table => table.name == DataCheckReport.Name("sources")))
          assert(clean.tables.forall(_.owner.isDefined))
          val seeded = admin.transactor.write(
            Right(
              sql"CREATE TABLE spans_probe (id text PRIMARY KEY, period int8range)".update.written +
                sql"INSERT INTO spans_probe VALUES ('a', '[0,5)'), ('b', '[0,1)'), ('c', '[3,9)')".update.written +
                sql"""INSERT INTO bookmarks (target_kind, period_start, creator)
                      VALUES ('period', -1200, '{"kind": "manual"}'::jsonb)""".update.written
            )
          )
          assertEquals(seeded, Right(4))
          granted()
          val found = TestDatabase.opened(readerSettings, application)(checked)
          assertEquals(
            problems(found),
            Vector(
              DataCheckReport.Kind.Unowned.ordinal -> Some(DataCheckReport.Name("spans_probe")),
              DataCheckReport.Kind.Refused.ordinal -> Some(DataCheckReport.Name("bookmarks")),
              DataCheckReport.Kind.CorrectableSpan.ordinal -> Some(DataCheckReport.Name("spans_probe")),
              DataCheckReport.Kind.UncorrectableSpan.ordinal -> Some(DataCheckReport.Name("spans_probe"))
            )
          )
          assertEquals(
            found.problems.drop(2).map(problem => (problem.key, problem.before, problem.after)),
            Vector(
              (
                Some(DataCheckReport.Text("a")),
                Some(DataCheckReport.Text("[0,5)")),
                Some(DataCheckReport.Text("[1,5)"))
              ),
              (Some(DataCheckReport.Text("b")), Some(DataCheckReport.Text("[0,1)")), None)
            )
          )
          assertEquals(
            found.tables
              .find(_.name == DataCheckReport.Name("spans_probe"))
              .map(table => (table.rows, table.reader.ordinal)),
            Some((Some(DataCheckReport.Count(3L)), DataCheckReport.Reader.CountOnly.ordinal))
          )
          assertEquals(DataCheck.exit(found), ServerExit.Found)
          val writer = checked(admin)
          assertEquals(writer.role.access.ordinal, DataCheckReport.Access.Writes.ordinal)
          assertEquals(writer.tables.size, 0)
          assertEquals(DataCheck.exit(writer), ServerExit.Failed)
        finally
          val _ = admin.transactor.write(
            Right(sql"""DO $$$$ BEGIN
                          EXECUTE format('DROP OWNED BY %I', 'data_check_' || substr(md5(current_database()), 1, 12));
                          EXECUTE format('DROP ROLE %I', 'data_check_' || substr(md5(current_database()), 1, 12));
                        END $$$$""".update.written)
          )
      }
    }
