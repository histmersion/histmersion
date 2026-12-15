package com.histmersion
package architecture

import munit.FunSuite

import java.nio.file.{Files, Path}

import scala.io.Source
import scala.jdk.CollectionConverters.*

final class MigrationIndexSuite extends FunSuite:
  private def resource(name: String): String =
    val source = Source.fromResource(name)
    try source.mkString
    finally source.close()

  private def migrations(directory: Path): Vector[Path] =
    if !Files.isDirectory(directory) then Vector.empty
    else
      val stream = Files.walk(directory)
      try stream.iterator.asScala.filter(path => Files.isRegularFile(path) && path.toString.endsWith(".sql")).toVector
      finally stream.close()

  test("the runtime index contains every infra migration in version order with its owning bytes"):
    val files = resource("histmersion/source-layout.tsv").linesIterator.toVector
      .map(_.split("\t").toVector)
      .collect { case _ +: "infra" +: roots =>
        roots.map(root => Path.of(root).getParent.resolve("resources/db/migration"))
      }
      .flatten
      .distinct
      .flatMap(migrations)
    val expected = files.map(_.getFileName.toString).sortBy(name => BigInt(name.drop(1).takeWhile(_.isDigit)))
    val actual = resource("db/migration/index.txt").linesIterator.filter(_.nonEmpty).toVector
    assert(expected.nonEmpty)
    assertEquals(actual, expected)
    files.foreach { file =>
      assertEquals(resource(s"db/migration/${file.getFileName.toString}"), Files.readString(file), file.toString)
    }
