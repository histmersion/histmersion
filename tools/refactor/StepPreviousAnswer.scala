//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

package com.histmersion
package tools.refactor

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.meta.*

object StepPreviousAnswer:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val edits = tree.collect {
      case application: Term.Apply if application.args.size == 4 =>
        application.fun match
          case Term.Select(Term.Name("ModelStep"), Term.Name("Limits")) =>
            Vector(
              (application.args.last.pos.end, ", retry = ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))")
            )
          case _ => Vector.empty
    }.flatten
    edits.sortBy(_._1).reverse.foldLeft(source) { case (text, (start, replacement)) =>
      text.patch(start, replacement, 0)
    }

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/step-previous-answer-fixture")
      val before = Files.readString(root.resolve("input.scala.txt"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala.txt"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      println("step previous answer: positional, named, unrelated and idempotence passed")
    else
      arguments.foreach { file =>
        require(file.contains("/src/test/"), "only test settings receive the former default")
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"added previous-answer limit in $file")
      }
