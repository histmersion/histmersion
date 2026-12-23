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

  test("a restore retargets the tool and the URL at the scratch database and keeps every other part"):
    val url = DatabaseSettings.Url("jdbc:postgresql://127.0.0.1:55473/backup_test?sslmode=disable")
    val live = Replacement.Name.of(url).fold(problems => fail(problems.toString), identity)
    val names = Replacement.Names.of(live)
    assertEquals(names.scratch, Replacement.Name("backup_restoring_test"))
    assertEquals(names.replaced, Replacement.Name("backup_replaced_test"))
    assertEquals(
      PgTarget.from(url).map(_.on(names.scratch).arguments),
      Right(Vector("-h", "127.0.0.1", "-p", "55473", "-d", "backup_restoring_test", "-w").map(PgTarget.Argument.of))
    )
    assertEquals(
      PgTarget.on(url, names.scratch),
      Right(DatabaseSettings.Url("jdbc:postgresql://127.0.0.1:55473/backup_restoring_test?sslmode=disable"))
    )
    assertEquals(
      PgTarget.administering(DatabaseSettings.Url("jdbc:postgresql:histmersion")),
      Right(DatabaseSettings.Url("jdbc:postgresql:postgres"))
    )
    assertEquals(
      Replacement.Names.of(Replacement.Name("histmersion")).scratch,
      Replacement.Name("histmersion_restoring")
    )

  test("derived database names fit Postgres' 63 bytes, keep a _test suffix and never equal the live name"):
    val long = Replacement.Name("util_database_m8_restore_copy_0123456789abcdef_test")
    val names = Replacement.Names.of(long)
    Vector(names.scratch, names.replaced).foreach { name =>
      val text = Replacement.Name.text(name)
      assert(text.length <= 63 && text.endsWith("_test") && name != long, text)
    }
    assertNotEquals(names.scratch, names.replaced)
    assertEquals(
      Replacement.Name.of(DatabaseSettings.Url("jdbc:postgresql://host/has-dash")).left.toOption.map(_.head),
      Some(Replacement.Refused.UnsupportedName)
    )

  test("an archive's table of contents lists its tables, indexes and constraints, not its data or other schemas"):
    val objects = Replacement.Objects.listed(
      Replacement.Toc(
        """;
; Archive created at 2026-12-23 10:00:00 UTC
215; 1259 16390 TABLE public sources histmersion
216; 1259 16391 TABLE topology layer histmersion
4012; 0 16390 TABLE DATA public sources histmersion
3456; 2606 16500 CONSTRAINT public sources sources_pkey histmersion
3457; 1259 16501 INDEX public sources_title_idx histmersion
3458; 2606 16502 FK CONSTRAINT public findings findings_source_fkey histmersion
3459; 0 0 SEQUENCE SET public sources_id_seq histmersion
"""
      )
    )
    assertEquals(objects.tables.map(Replacement.Entry.text), Vector("sources"))
    assertEquals(objects.indexes.map(Replacement.Entry.text), Vector("sources_title_idx"))
    assertEquals(
      objects.constraints.map(Replacement.Entry.text),
      Vector("sources.sources_pkey", "findings.findings_source_fkey")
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
