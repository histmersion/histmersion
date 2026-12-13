package com.histmersion
package util.database

import munit.FunSuite

import java.time.Duration

final class DatabaseMaintenanceSuite extends FunSuite:
  test("real vacuum is autocommit, confines registration and existence, and takes the write gate"):
    TestDatabase.scratch("m8_vacuum") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m8-vacuum")) { database =>
        assert(database.migrate().isRight)
        val sources = Schema.Table("sources")
        val registered = Set(sources, Schema.Table("absent_table"))
        assertEquals(database.maintenance.vacuum(sources, registered, Schema.Analyze.Refresh), Right(()))
        assertEquals(
          database.maintenance.vacuum(sources, Set.empty, Schema.Analyze.Keep).left.toOption.map(_.head),
          Some(DatabaseProblem.UnregisteredMaintenanceTable(sources))
        )
        assertEquals(
          database.maintenance
            .vacuum(Schema.Table("absent_table"), registered, Schema.Analyze.Keep)
            .left
            .toOption
            .map(_.head),
          Some(DatabaseProblem.MissingMaintenanceTable(Schema.Table("absent_table")))
        )
        assertEquals(
          database.quiesce(Duration.ZERO) { _ =>
            database.maintenance.vacuum(sources, registered, Schema.Analyze.Keep).left.toOption.map(_.head)
          },
          Right(Some(DatabaseProblem.Quiescing))
        )
        assertEquals(database.maintenance.vacuum(sources, registered, Schema.Analyze.Keep), Right(()))
      }
    }
