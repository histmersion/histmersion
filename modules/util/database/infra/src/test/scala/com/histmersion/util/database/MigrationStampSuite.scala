package com.histmersion
package util.database

import munit.FunSuite

import java.util.Locale

import scala.annotation.tailrec
import scala.io.Source

final class MigrationStampSuite extends FunSuite:
  private val indexStatement =
    """(?is)\s*(CREATE\s+(UNIQUE\s+)?INDEX|DROP\s+INDEX|ALTER\s+INDEX|COMMENT\s+ON\s+INDEX|ANALYZE)\b.*""".r

  private val createdTable = """(?is)\s*CREATE\s+TABLE\s+(public\.)?(\w+)\s*\(.*""".r
  private val indexedTable =
    """(?is)\s*CREATE\s+(UNIQUE\s+)?INDEX\s+\w+\s+ON\s+(public\.)?(\w+)\s*(USING\s+\w+\s*)?\(.*""".r
  private val filledTable = """(?is)\s*INSERT\s+INTO\s+(public\.)?(\w+)\s*\(.*""".r
  private val analysedTable = """(?is)\s*ANALYZE\s+(public\.)?(\w+)\s*""".r
  private val function = """(?is)\s*CREATE\s+FUNCTION\s+(public\.)?histmersion_\w+\s*\(.*""".r
  private val trigger =
    """(?is)\s*CREATE\s+TRIGGER\s+\w+\s+AFTER\s+.*EXECUTE\s+FUNCTION\s+(public\.)?histmersion_\w+\s*\(\s*\)\s*""".r
  private val bodyWrite = """(?is)(INSERT\s+INTO|(?<!DO\s)UPDATE|DELETE\s+FROM|TRUNCATE)\s+(public\.)?(\w+)""".r

  private def text(name: String): String =
    val file = Source.fromResource(s"db/migration/$name", getClass.getClassLoader)
    try file.mkString
    finally file.close()

  private def uncommented(sql: String): String =
    sql
      .replaceAll("(?s)/\\*.*?\\*/", " ")
      .linesIterator
      .map(line => line.replaceAll("--.*$", ""))
      .mkString("\n")

  private def statements(sql: String): Vector[String] =
    @tailrec def loop(parts: List[String], inside: Boolean, current: String, done: Vector[String]): Vector[String] =
      parts match
        case Nil                    => (done :+ current).map(_.trim).filter(_.nonEmpty)
        case part :: rest if inside => loop(rest, inside = false, current = current + "$$" + part + "$$", done = done)
        case part :: rest           =>
          val pieces = part.split(";", -1).toVector
          val closed = (current + pieces.head) +: pieces.drop(1).dropRight(1)
          if pieces.sizeIs == 1 then loop(rest, inside = true, current = current + part, done = done)
          else loop(rest, inside = true, current = pieces.last, done = done ++ closed)
    loop(uncommented(sql).split("\\$\\$", -1).toList, inside = false, current = "", done = Vector.empty)

  private def bodies(sql: String): Vector[String] =
    uncommented(sql).split("\\$\\$", -1).toVector.zipWithIndex.collect { case (body, index) if index % 2 == 1 => body }

  private def changesOnlyIndexes(name: String): Boolean =
    val found = statements(text(name))
    found.nonEmpty && found.forall(statement => indexStatement.matches(statement))

  private def lowered(table: String): Schema.Table = Schema.Table.written(table.toLowerCase(Locale.ROOT))

  private def derivedTables(name: String): Option[Set[Schema.Table]] =
    val found = statements(text(name))
    val created = found.collect { case createdTable(_, table) => lowered(table) }.toSet
    def owned(table: String): Boolean = created.contains(lowered(table))
    val shaped = found.forall {
      case createdTable(_, _)           => true
      case indexedTable(_, _, table, _) => owned(table)
      case filledTable(_, table)        => owned(table)
      case analysedTable(_, table)      => owned(table)
      case function(_) | trigger(_)     => true
      case _                            => false
    }
    val bodiesWriteOnlyCreated =
      bodies(text(name)).forall(body => bodyWrite.findAllMatchIn(body).forall(found => owned(found.group(3))))
    Option.when(created.nonEmpty && shaped && bodiesWriteOnlyCreated)(created)

  private val versions: Vector[(String, Boolean)] =
    Migrator.names.toVector.map(name => Migrator.number(name) -> changesOnlyIndexes(name))

  private val shapedDerivedOnly: Map[String, Set[Schema.Table]] =
    Migrator.names.flatMap(name => derivedTables(name).map(Migrator.number(name) -> _)).toMap

  test("the declared index-only migrations are exactly those whose every statement is an index statement"):
    assertEquals(
      versions.collect { case (version, true) => version }.toSet,
      Migrator.indexOnly,
      "a migration that changes only indexes is declared in Migrator.indexOnly, and only such a migration"
    )

  test("the declared derived-only migrations are exactly those that create tables and fill nothing else"):
    assertEquals(
      shapedDerivedOnly,
      Migrator.derivedOnly.view.mapValues(_.toSet).toMap,
      "a migration whose statements create tables, their indexes, functions and triggers, and fill and analyse only " +
        "those tables, is declared in Migrator.derivedOnly with exactly the tables it creates, and only such a migration"
    )

  test("a statement inside a function body is kept whole, so a body's semicolons split nothing"):
    val split = statements(
      "CREATE TABLE public.t (a int);\nCREATE FUNCTION public.histmersion_f() RETURNS void LANGUAGE sql AS $$\n" +
        "  DELETE FROM public.t; INSERT INTO public.t VALUES (1);\n$$;\nANALYZE public.t;"
    )
    assertEquals(split.size, 3, split.toString)
    assert(split(1).contains("INSERT INTO public.t VALUES (1);"), split(1))
    assertEquals(derivedTables("V120__library_source_places.sql").map(_.size), Some(2))

  test("a function that writes a table its migration does not create keeps the migration a data change"):
    val body = bodies(
      "CREATE FUNCTION public.histmersion_f() RETURNS void LANGUAGE sql AS $$ UPDATE public.sources SET x = 1; $$;"
    )
    assertEquals(body.flatMap(found => bodyWrite.findAllMatchIn(found).map(_.group(3))), Vector("sources"))
    val upsert = bodies("AS $$ INSERT INTO public.t (a) VALUES (1) ON CONFLICT (a) DO UPDATE SET a = 2; $$")
    assertEquals(upsert.flatMap(found => bodyWrite.findAllMatchIn(found).map(_.group(3))), Vector("t"))

  test("a bundle is stamped with the last migration that changes tables or rows"):
    val latest = Schema.Version.written(versions.last._1)
    val lastDataChange =
      versions.collect { case (version, false) if !Migrator.derivedOnly.contains(version) => version }.last
    assertEquals(Migrator.lastDataChange(latest), Schema.Version.written(lastDataChange))
    assertEquals(Migrator.lastDataChange(latest), Schema.Version("119"))

  test("a database below an index-only or derived-only migration is stamped with its own last data change"):
    assertEquals(Migrator.lastDataChange(Schema.Version("120")), Schema.Version("119"))
    assertEquals(Migrator.lastDataChange(Schema.Version("119")), Schema.Version("119"))
    assertEquals(Migrator.lastDataChange(Schema.Version("117")), Schema.Version("116"))
    assertEquals(Migrator.lastDataChange(Schema.Version("116")), Schema.Version("116"))
    assertEquals(Migrator.lastDataChange(Schema.Version("117")), Schema.Version("116"))
    assertEquals(Migrator.lastDataChange(Schema.Version("113")), Schema.Version("113"))
