//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

package com.histmersion
package tools.refactor

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.meta.*

object RenameImportBindings:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val renames = Map(
      "util.data.exchange" -> Map(
        "ImportService" -> "ImportedBundles",
        "ImportServiceContractSuite" -> "ImportedBundlesContractSuite"
      ),
      "domain.library.exchange" -> Map("Imports" -> "LibraryImports"),
      "domain.research.data" -> Map("Imports" -> "ResearchImports"),
      "domain.automation.data" -> Map("Imports" -> "AutomationImports"),
      "domain.media.data" -> Map("Imports" -> "MediaImports")
    )
    val changes = source
      .parse[Source]
      .get
      .collect {
        case owner: Pkg if renames.contains(owner.ref.syntax) =>
          val selected = renames(owner.ref.syntax)
          owner.collect { case name: Name if selected.contains(name.value) => name.pos -> selected(name.value) }
      }
      .flatten
      .distinct
    changes.sortBy(_._1.start).reverse.foldLeft(source) { case (text, (position, name)) =>
      text.patch(position.start, name, position.end - position.start)
    }

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/import-bindings-fixture")
      val before = Files.readString(root.resolve("input.scala.txt"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala.txt"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      println("import binding names: owned namespaces, unrelated names, literals and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"renamed import bindings in $file")
      }
