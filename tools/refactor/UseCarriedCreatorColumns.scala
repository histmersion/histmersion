//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

package com.histmersion
package tools.refactor

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.meta.*

object UseCarriedCreatorColumns:
  final private case class Edit(start: Int, end: Int, text: String)

  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    def creator(term: Term): Boolean = term match
      case Term.Apply(Term.Select(Term.Name("StoredCreator"), Term.Name("written")), _) => true
      case Term.Block(List(value: Term))                                                => creator(value)
      case _                                                                            => false
    val edits = source
      .parse[Source]
      .get
      .collect {
        case method: Defn.Def
            if Set(
              "imported",
              "write",
              "retain",
              "store",
              "carriedFinding",
              "rewire",
              "insert",
              "put",
              "rewrite",
              "retexted",
              "replace",
              "saveCandidates",
              "create",
              "insertPlace",
              "applyEdit",
              "writeImportedPlaces",
              "upsertTextPlaces",
              "loop"
            )(method.name.value) =>
          val names = method.collect {
            case Defn.Val(_, List(Pat.Var(name)), _, value) if creator(value) => name.value
            case Enumerator.Val(Pat.Var(name), value) if creator(value)       => name.value
          }.toSet
          val calls = method.collect { case Term.Select(Term.Name("StoredCreator"), name @ Term.Name("written")) =>
            Edit(name.pos.start, name.pos.end, "column")
          }
          val casts = method.collect {
            case interpolation: Term.Interpolate if interpolation.prefix.value == "sql" =>
              interpolation.args.zip(interpolation.parts.drop(1)).flatMap { (argument, part) =>
                val selected = creator(argument) || (argument match
                  case Term.Name(name) => names(name)
                  case _               => false)
                val cast = part match
                  case Lit.String(value) => value.startsWith("::jsonb")
                  case _                 => false
                Option.when(selected && cast) {
                  val start = source.indexOf("::jsonb", argument.pos.end)
                  require(start >= argument.pos.end && start < part.pos.end)
                  Edit(start, start + "::jsonb".length, "")
                }
              }
          }.flatten
          calls ++ casts
      }
      .flatten
      .distinct
    edits.sortBy(-_.start).foldLeft(source)((text, edit) => text.patch(edit.start, edit.text, edit.end - edit.start))

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/carried-creator-columns-fixture")
      val before = Files.readString(root.resolve("input.scala.txt"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala.txt"), UTF_8)
      val actual = rewritten(before)
      require(actual == expected, actual)
      require(rewritten(expected) == expected)
      println("carried creator columns: bindings, interpolation casts, scope and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"used carried creator columns in $file")
      }
