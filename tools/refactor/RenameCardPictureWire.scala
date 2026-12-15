package com.histmersion
package tools.refactor

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.meta.*

object RenameCardPictureWire:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val owned = tree.collect { case pkg: Pkg if pkg.ref.syntax == "api.catalogue.pictures" => pkg }.nonEmpty
    val declarations = tree.collect { case declaration: Import => declaration }
    val importers = declarations.flatMap(_.importers)
    val plain = importers.exists(importer =>
      importer.ref.syntax == "api.catalogue.pictures" && importer.importees.exists {
        case Importee.Name(Name("Picture")) => true
        case _                              => false
      }
    )
    val qualified = importers.flatMap { importer =>
      if importer.ref.syntax == "api.catalogue.pictures" then
        importer.importees.collect {
          case Importee.Name(name) if name.value == "Picture"      => name.pos
          case Importee.Rename(name, _) if name.value == "Picture" => name.pos
        }
      else if importer.ref.syntax == "api.catalogue.pictures.Picture" || importer.ref.syntax.startsWith(
          "api.catalogue.pictures.Picture."
        )
      then importer.ref.collect { case name: Name if name.value == "Picture" => name.pos }
      else Nil
    }
    val local = tree.collect {
      case name: Name
          if name.value == "Picture" && (owned || plain && !declarations
            .exists(declaration => name.pos.start >= declaration.pos.start && name.pos.end <= declaration.pos.end)) =>
        name.pos
    }
    (qualified ++ local).distinct
      .sortBy(_.start)
      .reverse
      .foldLeft(source)((text, position) => text.patch(position.start, "CardPicture", position.end - position.start))

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/card-picture-wire-fixture")
      Vector("owner", "consumer", "aliased", "role", "unrelated").foreach { fixture =>
        val before = Files.readString(root.resolve(s"$fixture.before.scala.txt"), UTF_8)
        val expected = Files.readString(root.resolve(s"$fixture.after.scala.txt"), UTF_8)
        require(rewritten(before) == expected, s"card picture fixture differs: $fixture")
        require(rewritten(expected) == expected, s"card picture rewrite is not idempotent: $fixture")
      }
      println("card picture wire rename: five fixtures and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"renamed card picture wire in $file")
      }
