package com.histmersion
package architecture

import munit.FunSuite

import java.nio.file.{Files, Path}
import scala.io.Source
import scala.jdk.CollectionConverters.*

final class ServerPartsSuite extends FunSuite:
  private val chain: Vector[String] = Vector(
    "server-util",
    "server-personal",
    "server-automation-runs",
    "server-automation-agents",
    "server-catalogue",
    "server-media",
    "server-library",
    "server-research",
    "server-data"
  )

  private val root: String = "server"

  private val databaseFixtures: Set[String] = Set("util-database-infra", "library-infra")

  private val sourceCeiling: Long = 700L * 1024L

  private val personalReaders: Set[String] = Set("server-personal", "server-data", root)

  private val separationFlag: String = "-language:experimental.separationChecking"

  private def rows(resource: String): Vector[Vector[String]] =
    val source = Source.fromResource(resource)
    try source.getLines().filter(_.nonEmpty).toVector.map(_.split("\t").toVector)
    finally source.close()

  private def edges(configuration: String): Vector[(String, String)] =
    rows("histmersion/project-edges.tsv").collect { case Vector(part, _, `configuration`, target) => part -> target }

  private def roots(resource: String): Map[String, Vector[Path]] =
    rows(resource).collect { case part +: _ +: paths => part -> paths.map(Path.of(_)) }.toMap

  private def scalaFiles(directory: Path): Vector[Path] =
    if !Files.isDirectory(directory) then Vector.empty
    else
      val stream = Files.walk(directory)
      try stream.iterator.asScala.filter(_.toString.endsWith(".scala")).toVector
      finally stream.close()

  private def partDirectory(mainRoot: Path): Path = mainRoot.getParent.getParent.getParent

  test("each server part depends on the part before it, and the root on server-data"):
    val serverParts = (chain :+ root).toSet
    val compile = edges("compile").filter((part, target) => serverParts(part) && serverParts(target)).toSet
    val expected = chain.zip(chain.drop(1)).map((below, above) => above -> below).toSet + (root -> chain.last)
    assertEquals(compile, expected)

  test("only the root holds a main-scope @main or native-image metadata"):
    val main = roots("histmersion/source-layout.tsv")
    val found = chain.flatMap { part =>
      val sources = main.getOrElse(part, Vector.empty)
      val programs = sources
        .flatMap(scalaFiles)
        .filter(file => Files.readString(file).linesIterator.exists(_.trim.startsWith("@main")))
        .map(file => s"$part: ${file.toString}")
      val metadata = sources.headOption
        .map(partDirectory(_).resolve("src/main/resources/META-INF/native-image"))
        .filter(Files.exists(_))
        .map(directory => s"$part: ${directory.toString}")
      programs ++ metadata
    }
    assertEquals(found, Vector.empty[String])

  test("each server part's main and test sources stay within the compile ceiling"):
    val layouts = Vector(roots("histmersion/source-layout.tsv"), roots("histmersion/test-layout.tsv"))
    val over = for
      layout <- layouts
      part <- chain
      directory <- layout.getOrElse(part, Vector.empty)
      bytes = scalaFiles(directory).map(Files.size(_)).sum
      if bytes > sourceCeiling
    yield s"$part: ${directory.toString} holds $bytes bytes, above $sourceCeiling"
    assertEquals(over, Vector.empty[String])

  test("each server part's tests read the compiled tests of every part before it and the database fixtures"):
    val support = edges("test-support").groupMap(_._1)(_._2).view.mapValues(_.toSet).toMap
    (chain :+ root).zipWithIndex.foreach { (part, index) =>
      assertEquals(support.getOrElse(part, Set.empty), chain.take(index).toSet ++ databaseFixtures, part)
    }
    assertEquals(support.keySet -- chain.toSet - root, Set.empty[String])

  test("every server part but the root is separation-checked in its main and test sources"):
    val flags = rows("histmersion/parts.tsv").collect { case part +: options => part -> options.toSet }.toMap
    val unchecked =
      chain.flatMap(part => Vector(part, s"$part-test")).filterNot(flags.getOrElse(_, Set.empty)(separationFlag))
    assertEquals(unchecked, Vector.empty[String])

  test("a domain part's main code reaches personal only through the bookmark-target port"):
    val main = roots("histmersion/source-layout.tsv")
    val personal = "\\b(domain|api|config)\\.personal\\b".r
    val found = for
      part <- chain.filterNot(personalReaders)
      directory <- main.getOrElse(part, Vector.empty)
      file <- scalaFiles(directory)
      if personal.findFirstIn(Files.readString(file)).isDefined
    yield s"$part: ${file.toString}"
    assertEquals(found, Vector.empty[String])
