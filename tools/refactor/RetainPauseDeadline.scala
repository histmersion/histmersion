//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

package com.histmersion
package tools.refactor

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.meta.*

object RetainPauseDeadline:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    def insideRunSteps(node: Tree): Boolean = node.parent.exists {
      case owner: Defn.Class if owner.name.value == "RunSteps"  => true
      case owner: Defn.Object if owner.name.value == "RunSteps" => true
      case parent                                               => insideRunSteps(parent)
    }
    val edits = tree.collect {
      case pattern: Pat.Extract
          if pattern.args.size == 1 && (pattern.fun.syntax == "RunSteps.Halt.Pause" ||
            pattern.fun.syntax == "Halt.Pause" && insideRunSteps(pattern)) =>
        pattern.args.last.pos.end
    }
    edits.sorted.reverse.foldLeft(source)((text, at) => text.patch(at, ", _", 0))

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/pause-deadline-fixture")
      val before = Files.readString(root.resolve("input.scala.txt"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala.txt"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      println("pause deadline: owned patterns, calls, foreign pauses and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"retained pause deadline in $file")
      }
