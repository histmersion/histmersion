package com.histmersion.architecture

import java.nio.file.{Files, Path}
import munit.FunSuite
import scala.concurrent.duration.Duration
import scala.io.Source
import scala.jdk.CollectionConverters.*

final class ConceptSuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  private def layout: List[(String, String, List[Path])] =
    val source = Source.fromResource("histmersion/source-layout.tsv")
    try
      source.getLines().filter(_.nonEmpty).toList.map(_.split("\t").toList).collect { case part :: kind :: roots =>
        (part, kind, roots.map(Path.of(_)))
      }
    finally source.close()

  private def scalaFiles(root: Path): List[Path] =
    if !Files.isDirectory(root) then Nil
    else
      val stream = Files.walk(root)
      try stream.iterator.asScala.filter(_.toString.endsWith(".scala")).toList
      finally stream.close()

  test("the top-level names of a source are its classes, traits, objects, enums and types, once each"):
    val source =
      "package x\n\ntype Year = Year.T\nobject Year extends Newtype[Long, Pure]\n" +
        "final case class Period private (start: Year)\nobject Period:\n  final class Nested\n" +
        "sealed trait Problem\nenum Outcome:\n  case Usage\nopaque type Name = String\n"
    assertEquals(TopLevel.names(source), List("Year", "Period", "Problem", "Outcome", "Name"))

  test("E-CONCEPT canary: a name defined in two parts of one kind is a conflict, in two kinds it is not"):
    val title = "package x\n\nfinal class Title\n"
    val definitions =
      TopLevel.in(source = title, part = "library-model", kind = "model", file = Path.of("a/Title.scala")) ++
        TopLevel.in(source = title, part = "research-model", kind = "model", file = Path.of("b/Title.scala")) ++
        TopLevel.in(source = title, part = "library-wire", kind = "wire", file = Path.of("c/Title.scala"))
    val conflicts = TopLevel.conflicts(definitions)
    assertEquals(conflicts.map(_.map(_.part)), List(List("library-model", "research-model")))
    assert(TopLevel.report(conflicts.flatten).startsWith("[E-CONCEPT] Title"), TopLevel.report(conflicts.flatten))

  test("the JVM and JS rows of one project share their sources: one definition, not two"):
    val title = "package x\n\nfinal class Title\n"
    val shared = Path.of("modules/nonempty/src/main/scala/Title.scala")
    val definitions =
      TopLevel.in(source = title, part = "nonempty", kind = "kernel", file = shared) ++
        TopLevel.in(source = title, part = "nonempty-js", kind = "kernel", file = shared)
    assertEquals(TopLevel.conflicts(definitions), Nil)

  test("the domain kernel is of the model layer and the wire kernel of the wire layer: a client copy keeps its name"):
    val layers = layout.map((part, kind, _) => part -> kind).toMap
    assertEquals(layers.get("domain-kernel"), Some("model"))
    assertEquals(layers.get("wire-kernel"), Some("wire"))
    assertEquals(layers.get("wire-kernel-js"), Some("wire"))
    assertEquals(layers.get("newtype"), Some("kernel"))

  test("E-CONCEPT: no top-level name is defined twice among the parts of one kind"):
    val definitions =
      for
        (part, kind, roots) <- layout
        root <- roots
        file <- scalaFiles(root)
        definition <- TopLevel.in(source = Files.readString(file), part = part, kind = kind, file = file)
      yield definition
    assert(layout.nonEmpty, "the build wrote no source layout")
    assertEquals(TopLevel.conflicts(definitions).map(TopLevel.report), Nil)
