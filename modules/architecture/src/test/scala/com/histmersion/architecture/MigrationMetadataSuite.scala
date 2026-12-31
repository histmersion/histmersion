package com.histmersion
package architecture

import plugin.api.Json

import munit.FunSuite

import java.nio.file.{Files, FileSystems, Path}

import scala.io.Source
import scala.jdk.CollectionConverters.*

final class MigrationMetadataSuite extends FunSuite:
  private val serverMetadata: String =
    "resources/META-INF/native-image/com.histmersion/server/reachability-metadata.json"

  private def resource(name: String): String =
    val source = Source.fromResource(name)
    try source.mkString
    finally source.close()

  private def layout: Vector[(String, Vector[Path])] =
    resource("histmersion/source-layout.tsv").linesIterator.toVector
      .map(_.split("\t").toVector)
      .collect { case part +: _ +: roots => part -> roots.map(root => Path.of(root).getParent) }

  private def migrations(directory: Path): Vector[String] =
    if !Files.isDirectory(directory) then Vector.empty
    else
      val stream = Files.list(directory)
      try
        stream.iterator.asScala
          .filter(Files.isRegularFile(_))
          .map(_.getFileName.toString)
          .filter(name => name.startsWith("V") && name.endsWith(".sql"))
          .map(name => s"db/migration/$name")
          .toVector
      finally stream.close()

  private def resourceGlobs(metadata: String): Vector[String] =
    Json
      .parse(metadata)
      .fold(_ => fail("the server's reachability metadata is no JSON"), identity)
      .asObject
      .flatMap(_("resources"))
      .flatMap(_.asArray)
      .getOrElse(Vector.empty)
      .flatMap(_.asObject)
      .filter(_("module").isEmpty)
      .flatMap(_("glob").flatMap(_.asString))

  private def unlisted(resources: Vector[String], globs: Vector[String]): Vector[String] =
    val matchers = globs.map(glob => FileSystems.getDefault.getPathMatcher(s"glob:$glob"))
    resources.filterNot(name => matchers.exists(_.matches(Path.of(name))))

  test("a resource is listed by its own glob or by a wildcard, and only then"):
    assertEquals(
      unlisted(
        resources = Vector("db/migration/V1__one.sql", "db/migration/V2__two.sql", "db/other/V3__three.sql"),
        globs = Vector("db/migration/V1__one.sql", "db/other/*.sql")
      ),
      Vector("db/migration/V2__two.sql")
    )

  test("module-qualified and non-glob resource entries do not count as listed"):
    val metadata =
      """{"resources":[{"module":"java.base","glob":"db/migration/V1__one.sql"},{"bundle":"x"},{"glob":"index.txt"}]}"""
    assertEquals(resourceGlobs(metadata), Vector("index.txt"))

  test("every db/migration/V*.sql of any module is a resource in the server's reachability metadata"):
    val parts = layout
    val found = parts.flatMap((_, roots) => roots.map(_.resolve("resources/db/migration"))).distinct.flatMap(migrations)
    val server = parts
      .collectFirst { case ("server", root +: _) => root.resolve(serverMetadata) }
      .getOrElse(fail("the build wrote no source layout for the server"))
    assert(found.nonEmpty)
    assertEquals(
      unlisted(resources = found.distinct.sorted, globs = resourceGlobs(Files.readString(server))),
      Vector.empty,
      s"add these migrations to ${server.toString} as resources (trace the self-check: docs/user-guide/contributing/native-image.md)"
    )
