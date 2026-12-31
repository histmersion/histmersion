package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import scala.annotation.tailrec

final case class OpenApiComparison(master: Json, next: Json):
  def differences(paths: Vector[String]): Vector[String] =
    val operations = paths.map { path =>
      (OpenApiComparison.at(master, "paths", path), OpenApiComparison.at(next, "paths", path)) match
        case (None, None)                => OpenApiComparison.Found.line(s"$path: served by neither")
        case (Some(_), None)             => OpenApiComparison.Found.line(s"$path: only master serves it")
        case (None, Some(_))             => OpenApiComparison.Found.line(s"$path: only next serves it")
        case (Some(before), Some(after)) => OpenApiComparison.diff(path, before = before, after = after)
    }
    schemas(operations.flatMap(_.schemas).toList, Set.empty, operations.flatMap(_.lines))

  @tailrec private def schemas(
      pending: List[(String, String)],
      seen: Set[(String, String)],
      lines: Vector[String]
  ): Vector[String] =
    pending match
      case Nil                                 => lines
      case pair :: rest if seen.contains(pair) => schemas(rest, seen, lines)
      case (before, after) :: rest             =>
        val label = OpenApiComparison.label(before = before, after = after)
        val found = (
          OpenApiComparison.at(master, "components", "schemas", before),
          OpenApiComparison.at(next, "components", "schemas", after)
        ) match
          case (Some(left), Some(right)) => OpenApiComparison.diff(label, before = left, after = right)
          case _                         => OpenApiComparison.Found.line(s"$label: a schema is missing")
        schemas(rest ++ found.schemas, seen + (before -> after), lines ++ found.lines)

object OpenApiComparison:
  final case class Found(lines: Vector[String], schemas: Vector[(String, String)])

  object Found:
    def none: Found = Found(Vector.empty, Vector.empty)
    def line(text: String): Found = Found(Vector(text), Vector.empty)
    def all(found: Vector[Found]): Found = Found(found.flatMap(_.lines), found.flatMap(_.schemas))

  private def reference = "#/components/schemas/"

  def at(document: Json, keys: String*): Option[Json] =
    keys.foldLeft(Option(document))((found, key) => found.flatMap(_.asObject).flatMap(_(key)))

  def label(before: String, after: String): String =
    if before == after then s"schema $before" else s"schema $before (next: $after)"

  private def named(json: Json): Option[String] =
    json.asObject.flatMap(_("$ref")).flatMap(_.asString).filter(_.startsWith(reference)).map(_.stripPrefix(reference))

  def diff(path: String, before: Json, after: Json): Found =
    (named(before), named(after)) match
      case (Some(left), Some(right)) => Found(Vector.empty, Vector(left -> right))
      case (Some(left), None)        => Found.line(s"$path: master refers to schema $left, next states ${shown(after)}")
      case (None, Some(right))       => Found.line(s"$path: master states ${shown(before)}, next refers to $right")
      case (None, None)              =>
        (before.asObject, after.asObject, before.asArray, after.asArray) match
          case (Some(left), Some(right), _, _)    => objects(path, before = left, after = right)
          case (_, _, Some(left), Some(right))    => arrays(path, before = left, after = right)
          case _ if shown(before) == shown(after) => Found.none
          case _                                  => Found.line(s"$path: master ${shown(before)}, next ${shown(after)}")

  private def objects(path: String, before: JsonObject, after: JsonObject): Found =
    Found.all((before.keys ++ after.keys).distinct.map { key =>
      (before(key).filterNot(_.isNull), after(key).filterNot(_.isNull)) match
        case (Some(left), Some(right)) => diff(s"$path.$key", before = left, after = right)
        case (Some(left), None)        => Found.line(s"$path: only master has $key = ${shown(left)}")
        case (None, Some(right))       => Found.line(s"$path: only next has $key = ${shown(right)}")
        case (None, None)              => Found.none
    })

  private def arrays(path: String, before: Vector[Json], after: Vector[Json]): Found =
    if (before ++ after).forall(_.isString) then
      val removed = before.map(shown).filterNot(after.map(shown).contains)
      val added = after.map(shown).filterNot(before.map(shown).contains)
      Found(
        Vector(
          Option.when(removed.nonEmpty)(s"$path: only master lists ${removed.mkString(", ")}"),
          Option.when(added.nonEmpty)(s"$path: only next lists ${added.mkString(", ")}")
        ).flatten,
        Vector.empty
      )
    else if before.size != after.size then
      Found.line(s"$path: master has ${before.size.toString} items, next ${after.size.toString}")
    else
      Found.all(before.zip(after).zipWithIndex.map { case ((left, right), index) =>
        diff(s"$path[${index.toString}]", before = left, after = right)
      })

  private def shown(json: Json): String =
    json.asString.getOrElse(writeToString(json)(using JsonCodec.jsonValueCodec))
