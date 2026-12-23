//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

package com.histmersion
package tools.refactor

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.meta.*

object UsePromptRole:
  private val owners = Map(
    "domain.automation.goals" -> "GoalPlanner",
    "domain.library.workflows.enrich" -> "Planner",
    "domain.library.workflows.acquire" -> "AcquisitionPlanner"
  )

  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val edits = tree.collect {
      case pkg: Pkg if owners.contains(pkg.ref.syntax) =>
        pkg.stats.collect {
          case owner: Defn.Class if owner.name.value == owners(pkg.ref.syntax) =>
            owner.collect {
              case application: Term.Apply if application.args.size == 9 =>
                application.fun match
                  case Term.Select(Term.Name("models"), method @ Term.Name("checked")) =>
                    Vector(
                      (method.pos.start, method.pos.end, "checkedFor"),
                      (application.args.head.pos.end, application.args.head.pos.end, ", definition.role")
                    )
                  case _ => Vector.empty
            }.flatten
        }.flatten
    }.flatten
    edits.sortBy(_._1).reverse.foldLeft(source) { case (text, (start, end, replacement)) =>
      text.patch(start, replacement, end - start)
    }

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/prompt-role-fixture")
      val before = Files.readString(root.resolve("input.scala.txt"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala.txt"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      println("prompt role: three planners, foreign owners, other receivers and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"used prompt role in $file")
      }
