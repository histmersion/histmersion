//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

package com.histmersion
package tools.refactor

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.meta.*

object RepairCarriedSqlOutcomes:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    def sqlWritten(term: Term): Boolean = term match
      case Term.Select(Term.Select(value: Term.Interpolate, Term.Name("update")), Term.Name("written")) =>
        value.prefix.value == "sql"
      case _ => false
    val changes = source
      .parse[Source]
      .get
      .collect {
        case owner: Pkg if owner.ref.syntax.startsWith("domain.catalogue.") =>
          owner.collect {
            case method: Defn.Def if method.name.value == "imported" =>
              method.collect {
                case term: Term.Apply if term.args.map(_.syntax) == List("_ => ()") =>
                  term.fun match
                    case Term.Select(written, Term.Name("map")) if sqlWritten(written) =>
                      Vector(term.pos -> s"{ val _ = ${written.syntax}; Right(()) }")
                    case _ => Vector.empty
                case generator: Enumerator.Generator if sqlWritten(generator.rhs) =>
                  Vector(generator.rhs.pos -> s"{ val _ = ${generator.rhs.syntax}; Right(()) }")
                case Term.Select(Term.Name("StoredCreator"), name @ Term.Name("write")) =>
                  Vector(name.pos -> "written")
              }.flatten
          }.flatten
      }
      .flatten
      .distinct
    changes.sortBy(_._1.start).reverse.foldLeft(source) { case (text, (position, replacement)) =>
      text.patch(position.start, replacement, position.end - position.start)
    }

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/carried-sql-outcomes-fixture")
      val before = Files.readString(root.resolve("input.scala.txt"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala.txt"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      println("carried SQL outcomes: maps, generators, creator serialization, scope and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"repaired carried SQL outcomes in $file")
      }
