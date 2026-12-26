package com.histmersion
package util.database

import munit.FunSuite

import scala.io.Source

final class MigrationStampSuite extends FunSuite:
  private val indexStatement =
    """(?is)\s*(CREATE\s+(UNIQUE\s+)?INDEX|DROP\s+INDEX|ALTER\s+INDEX|COMMENT\s+ON\s+INDEX|ANALYZE)\b.*""".r

  private def text(name: String): String =
    val file = Source.fromResource(s"db/migration/$name", getClass.getClassLoader)
    try file.mkString
    finally file.close()

  private def statements(sql: String): Vector[String] =
    sql
      .replaceAll("(?s)/\\*.*?\\*/", " ")
      .linesIterator
      .map(line => line.replaceAll("--.*$", ""))
      .mkString("\n")
      .split(";")
      .toVector
      .map(_.trim)
      .filter(_.nonEmpty)

  private def changesOnlyIndexes(name: String): Boolean =
    val found = statements(text(name))
    found.nonEmpty && found.forall(statement => indexStatement.matches(statement))

  private val versions: Vector[(String, Boolean)] =
    Migrator.names.toVector.map(name => Migrator.number(name) -> changesOnlyIndexes(name))

  test("the declared index-only migrations are exactly those whose every statement is an index statement"):
    assertEquals(
      versions.collect { case (version, true) => version }.toSet,
      Migrator.indexOnly,
      "a migration that changes only indexes is declared in Migrator.indexOnly, and only such a migration"
    )

  test("a bundle is stamped with the last migration that changes tables or rows"):
    val latest = Schema.Version.written(versions.last._1)
    val lastDataChange = versions.collect { case (version, false) => version }.last
    assertEquals(Migrator.lastDataChange(latest), Schema.Version.written(lastDataChange))
    assertEquals(Migrator.lastDataChange(latest), Schema.Version("119"))

  test("a database below an index-only migration is stamped with its own last data change"):
    assertEquals(Migrator.lastDataChange(Schema.Version("116")), Schema.Version("116"))
    assertEquals(Migrator.lastDataChange(Schema.Version("117")), Schema.Version("116"))
    assertEquals(Migrator.lastDataChange(Schema.Version("113")), Schema.Version("113"))
