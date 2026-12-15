package com.histmersion
package util.database

import munit.FunSuite

final class PgTargetSuite extends FunSuite:
  test("excluded rows leave the table schema in the archive"):
    assertEquals(
      Schema.Table.excludedRows(Schema.Table("log_events")),
      PgTarget.Argument.of("--exclude-table-data=public.log_events")
    )

  test("tool targets retain explicit host, port and database and never prompt"):
    assertEquals(
      PgTarget
        .from(DatabaseSettings.Url("jdbc:postgresql://127.0.0.1:55473/backup_test?sslmode=disable"))
        .map(_.arguments),
      Right(Vector("-h", "127.0.0.1", "-p", "55473", "-d", "backup_test", "-w").map(PgTarget.Argument.of))
    )
    assertEquals(
      PgTarget.from(DatabaseSettings.Url("jdbc:postgresql:backup_test")).map(_.arguments),
      Right(Vector("-d", "backup_test", "-w").map(PgTarget.Argument.of))
    )
    assertEquals(
      PgTarget.from(DatabaseSettings.Url("jdbc:postgresql://[::1]:55473/backup_test")).map(_.arguments),
      Right(Vector("-h", "::1", "-p", "55473", "-d", "backup_test", "-w").map(PgTarget.Argument.of))
    )

  test("malformed targets are refused before launching a tool"):
    Vector(
      "jdbc:mysql:backup_test",
      "jdbc:postgresql://host/",
      "jdbc:postgresql://host:0/backup_test",
      "jdbc:postgresql://host:65536/backup_test",
      "jdbc:postgresql://host:-1/backup_test",
      "jdbc:postgresql://user:password@host/backup_test",
      "jdbc:postgresql://one,two/backup_test"
    ).foreach { text =>
      assert(PgTarget.from(DatabaseSettings.Url.written(text)).isLeft, text)
    }

  test("the first and last positive network ports are accepted without resolving the host"):
    Vector("1", "65535").foreach { port =>
      assertEquals(
        PgTarget
          .from(DatabaseSettings.Url.written(s"jdbc:postgresql://unresolved.invalid:$port/backup_test"))
          .map(_.arguments),
        Right(Vector("-h", "unresolved.invalid", "-p", port, "-d", "backup_test", "-w").map(PgTarget.Argument.of))
      )
    }
