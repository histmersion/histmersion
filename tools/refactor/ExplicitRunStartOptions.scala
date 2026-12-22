//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

package com.histmersion
package tools.refactor

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.meta.*

object ExplicitRunStartOptions:
  private val fields = Vector("fix", "rounds", "title", "kind", "query", "topics", "tags", "modelFor")

  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val edits = tree.collect {
      case application: Term.Apply if application.fun match
            case Term.Select(Term.Name(owner), Term.Name("Start")) =>
              Set("RunInfo", "WireRunInfo")(owner) && application.args.size == 12
            case _ => false
          =>
        val last = application.args.last.pos.end
        (last, ", " + fields.map(_ + " = None").mkString(", "))
    }
    edits.sortBy(_._1).reverse.foldLeft(source) { case (text, (at, added)) => text.patch(at, added, 0) }

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/explicit-run-start-fixture")
      val before = Files.readString(root.resolve("input.scala.txt"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala.txt"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      println("explicit run start: both aliases, unrelated constructors and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"made run start options explicit in $file")
      }
