package com.histmersion
package server

import api.kernel.problem.{Error, Outcome, Problem}
import util.database.{Database, DatabaseSettings, Instance, TestDatabase}
import util.database.Sql.written
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite
import sttp.client4.basicRequest
import sttp.model.{Method, Uri}

final class QueryRoleSuite extends FunSuite:
  private def application: Instance.Holder = Instance.Holder("query-role-http-suite")

  private def refused(database: Database): Unit =
    LibraryOracleServer.served(database) { (client, port) =>
      Vector(Method.POST -> "/api/query", Method.GET -> "/api/schema/tables").foreach { (method, path) =>
        val answer = basicRequest
          .method(method, Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
          .header("Content-Type", "application/json")
          .body("""{"sql":"SELECT current_user"}""")
          .send(client)
        assertEquals(answer.code.code, 503)
        assertEquals(
          readFromString[Error](answer.body.merge),
          Error(
            Outcome.Unavailable,
            NonEmptyVector.one(
              Problem(
                Problem.Group("query"),
                Problem.Case("RoleUnavailable"),
                Problem.Text("the read-only query role is unavailable or incompletely provisioned")
              )
            )
          )
        )
      }
    }

  test("an unavailable query role answers query and schema with a classified 503"):
    val query = DatabaseSettings.Query(
      login = DatabaseSettings.Login("pg_nobody"),
      password = TestDatabase.queryRole.password,
      limits = TestDatabase.queryRole.limits
    )
    TestDatabase.scratch("queryrefusal", query) { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        refused(database)
      }
    }

  test("incomplete provisioning answers query and schema with a classified 503"):
    TestDatabase.scratchQuery("httpquerypartial") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor
          .write(Right(sql"ALTER SCHEMA public RENAME TO public_moved".update.written))
          .getOrElse(fail("the fixture did not apply"))
        refused(database)
      }
    }
