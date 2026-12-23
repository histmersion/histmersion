//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

package com.histmersion
package tools.refactor

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.meta.*

object EnrichmentPlacements:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val edits = tree.collect {
      case application: Term.Apply
          if application.fun.syntax == "EnrichmentWiring" &&
            application.args.headOption.exists(_.syntax == "world.sources") &&
            !application.args.exists {
              case Term.Assign(Term.Name("placements"), _) => true
              case _                                       => false
            } =>
        application.args.last.pos.end -> ", placements = world.placements"
    }
    edits.sortBy(_._1).reverse.foldLeft(source) { case (text, (start, replacement)) =>
      text.patch(start, replacement, 0)
    }

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/enrichment-placements-fixture")
      val before = Files.readString(root.resolve("input.scala.txt"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala.txt"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      println("enrichment placements: matching, unrelated and idempotence passed")
    else
      arguments.foreach { file =>
        require(file.contains("/src/test/"), "only workflow test worlds have this owner field")
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"wired enrichment placement owner in $file")
      }
