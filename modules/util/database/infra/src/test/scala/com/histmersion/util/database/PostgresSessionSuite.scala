package com.histmersion
package util.database

import Sql.rows
import com.augustnagro.magnum.sql
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.sql.Connection

import scala.util.Using

final class PostgresSessionSuite extends FunSuite:
  private def pid(connection: Connection): Int = Using.resource(connection.createStatement()) { statement =>
    Using.resource(statement.executeQuery("SELECT pg_backend_pid()")) { result =>
      assert(result.next())
      result.getInt(1)
    }
  }

  test("an empty database opens and migration replaces bootstrap sessions with geometry-ready sessions"):
    TestDatabase.scratch("session_bootstrap", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, Instance.Holder("session-bootstrap")) { database =>
        val before = database.transactor
          .read(sql"SELECT pg_backend_pid()".query[Int].rows)
          .fold(problems => fail(problems.toString), identity)
        val _ = database.migrate().fold(problems => fail(problems.toString), identity)
        val after = database.transactor
          .read(sql"SELECT pg_backend_pid()".query[Int].rows)
          .fold(problems => fail(problems.toString), identity)
        assert(before.toSet.intersect(after.toSet).isEmpty)
        assertEquals(
          database.transactor.read(
            sql"SELECT ST_AsText(ST_PointOnSurface(ST_GeomFromText('POINT(1 2)',4326)))".query[String].rows
          ),
          Right(Vector("POINT(1 2)"))
        )
      }
    }

  test("every pool session plans each statement for its own values, whatever the database itself says"):
    TestDatabase.scratch("session_planner") { settings =>
      TestDatabase.scripted(
        suite = "session_planner",
        script = """DO $$ BEGIN
            EXECUTE format('ALTER DATABASE %I SET plan_cache_mode = force_generic_plan', current_database());
            EXECUTE format('ALTER DATABASE %I SET random_page_cost = 4', current_database());
          END $$;"""
      )
      TestDatabase.opened(settings, Instance.Holder("session-planner")) { database =>
        assertEquals(
          database.transactor.read(
            sql"SELECT current_setting('plan_cache_mode'), current_setting('random_page_cost')"
              .query[(String, String)]
              .rows
          ),
          Right(Vector(("force_custom_plan", "1.1")))
        )
      }
    }

  test("every new physical pool session initializes its visible geometry library"):
    TestDatabase.scratch("session_created", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.scripted(
        suite = "session_created",
        script = """CREATE TABLE session_calls(pid int PRIMARY KEY);
          CREATE FUNCTION postgis_lib_version() RETURNS text LANGUAGE plpgsql AS $$
          BEGIN
            INSERT INTO session_calls VALUES(pg_backend_pid());
            RETURN 'fixture';
          END $$;"""
      )
      TestDatabase.opened(
        settings.modify(_.poolSize).setTo(DatabaseSettings.PoolSize(2)),
        Instance.Holder("session-created")
      ) { database =>
        Using.Manager { resources =>
          val connections = Vector.fill(2)(resources(database.dataSource.getConnection()))
          val pids = connections.map(pid)
          assertEquals(pids.distinct.size, 2)
          val statement = resources(
            connections.headOption
              .getOrElse(fail("no session"))
              .prepareStatement(
                "SELECT count(*) FROM session_calls WHERE pid=? OR pid=?"
              )
          )
          statement.setInt(1, pids.headOption.getOrElse(fail("no first backend")))
          statement.setInt(2, pids.lastOption.getOrElse(fail("no second backend")))
          val result = resources(statement.executeQuery())
          assert(result.next())
          assertEquals(result.getInt(1), 2)
        }.get
      }
    }
