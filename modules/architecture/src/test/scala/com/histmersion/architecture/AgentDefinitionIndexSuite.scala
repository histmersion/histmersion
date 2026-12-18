package com.histmersion
package architecture

import munit.FunSuite

import java.nio.file.{Files, Path}

import scala.io.Source
import scala.jdk.CollectionConverters.*

final class AgentDefinitionIndexSuite extends FunSuite:
  private def resource(name: String): String =
    val source = Source.fromResource(name)
    try source.mkString
    finally source.close()

  private def root: Path =
    resource("histmersion/tasty-products.tsv").linesIterator
      .map(_.split("\t").toVector)
      .collectFirst { case Vector("histmersion", "root", directory) => Path.of(directory) }
      .getOrElse(fail("the build wrote no checkout root"))

  private def listed(directory: Path): Vector[Path] =
    if !Files.isDirectory(directory) then Vector.empty
    else
      val stream = Files.list(directory)
      try stream.iterator.asScala.toVector
      finally stream.close()

  private def markdown(directory: Path): Vector[Path] =
    listed(directory).filter(path => Files.isRegularFile(path) && path.getFileName.toString.endsWith(".md"))

  test("the agents index lists exactly the definitions, shared fragments, writing guide and skills, with their bytes"):
    val checkout = root
    val agents = markdown(checkout.resolve("agents")).map(file => file -> file.getFileName.toString)
    val shared =
      markdown(checkout.resolve("agents/_shared")).map(file => file -> s"_shared/${file.getFileName.toString}")
    val guide = Vector(checkout.resolve("docs/writing-guide.md") -> "_shared/writing-guide.md")
    val skills = listed(checkout.resolve("skills"))
      .map(directory => directory.resolve("SKILL.md") -> s"skills/${directory.getFileName.toString}/SKILL.md")
      .filter((file, _) => Files.isRegularFile(file))
    val expected = (agents ++ shared ++ guide ++ skills).sortBy((_, path) => path)
    val actual = resource("agents/index.txt").linesIterator.filter(_.nonEmpty).toVector
    assert(agents.nonEmpty && skills.nonEmpty)
    assertEquals(actual, expected.map((_, path) => path))
    expected.foreach { (file, path) =>
      assertEquals(resource(s"agents/$path"), Files.readString(file), file.toString)
    }
