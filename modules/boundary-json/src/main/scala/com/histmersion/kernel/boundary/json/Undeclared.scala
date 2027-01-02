package com.histmersion.kernel.boundary.json

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReader, JsonValueCodec, JsonWriter}
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import scala.annotation.tailrec
import scala.util.Try
import sttp.tapir.{Schema, SchemaType}

final case class Undeclared(
    at: Vector[Undeclared.Name],
    keys: Vector[Undeclared.Key],
    declared: Vector[Undeclared.Name]
):
  def placement: Undeclared.Placement =
    if keys.forall(_.belongs.isDefined) then Undeclared.Placement.Misplaced else Undeclared.Placement.Unknown

  def parted: Vector[Undeclared] =
    val (placed, unknown) = keys.partition(_.belongs.isDefined)
    Vector(unknown, placed).filter(_.nonEmpty).map(part => Undeclared(at = at, keys = part, declared = declared))

  def paths: Vector[Vector[Undeclared.Name]] = keys.map(key => at :+ key.name)

object Undeclared:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    private[Undeclared] def of(raw: String): Name = carry(raw)

  final case class Key(name: Name, belongs: Option[Vector[Name]])

  enum Placement derives CanEqual:
    case Misplaced, Unknown

  def in(body: String, schema: Schema[?]): Option[Undeclared] =
    Try(readFromString(body)(using walker(schema))).toOption.flatten

  private def walker(schema: Schema[?]): JsonValueCodec[Option[Undeclared]] = new:
    def decodeValue(in: JsonReader, default: Option[Undeclared]): Option[Undeclared] = walk(in, schema, Vector.empty)
    def encodeValue(found: Option[Undeclared], out: JsonWriter): Unit = out.writeNull()
    def nullValue: Option[Undeclared] = None

  private def walk(in: JsonReader, schema: Schema[?], at: Vector[Name]): Option[Undeclared] =
    if in.isNextToken('{'.toByte) then entries(in, unwrapped(schema), at)
    else
      in.rollbackToken()
      if in.isNextToken('['.toByte) then elements(in, unwrapped(schema), at)
      else
        in.rollbackToken()
        in.skip()
        None

  private def entries(in: JsonReader, schema: Schema[?], at: Vector[Name]): Option[Undeclared] =
    val declared = fields(schema)
    @tailrec def loop(unknown: Vector[Name], nested: Option[Undeclared]): Option[Undeclared] =
      val name = Name.of(in.readKeyAsString())
      val (unknownNow, nestedNow) = declared.find(_._1 == name) match
        case Some((_, field)) => (unknown, nested.orElse(walk(in, field, at :+ name)))
        case None             =>
          in.skip()
          (if declared.isEmpty then unknown else unknown :+ name, nested)
      if in.isNextToken(','.toByte) then loop(unknownNow, nestedNow)
      else if in.isCurrentToken('}'.toByte) then
        if unknownNow.isEmpty then nestedNow
        else Some(Undeclared(at = at, keys = unknownNow.distinct.map(key(schema, _)), declared = declared.map(_._1)))
      else in.objectEndOrCommaError()
    if in.isNextToken('}'.toByte) then None
    else
      in.rollbackToken()
      loop(Vector.empty, None)

  private def elements(in: JsonReader, element: Schema[?], at: Vector[Name]): Option[Undeclared] =
    @tailrec def loop(index: Int, found: Option[Undeclared]): Option[Undeclared] =
      val now = found.orElse(walk(in, element, at :+ Name.of(index.toString)))
      if in.isNextToken(','.toByte) then loop(index + 1, now)
      else if in.isCurrentToken(']'.toByte) then now
      else in.arrayEndOrCommaError()
    if in.isNextToken(']'.toByte) then None
    else
      in.rollbackToken()
      loop(0, None)

  private def key(schema: Schema[?], name: Name): Key =
    Key(name, placements(schema).collectFirst { case (path, field) if field == name => path })

  private def placements(schema: Schema[?]): Vector[(Vector[Name], Name)] =
    val first = children(Vector.empty, schema)
    val second = first.flatMap((path: Vector[Name], inner: Schema[?]) => children(path, inner))
    (first ++ second).flatMap((path: Vector[Name], inner: Schema[?]) =>
      fields(unwrapped(inner)).map((field: Name, _: Schema[?]) => path -> field)
    )

  private def children(path: Vector[Name], schema: Schema[?]): Vector[(Vector[Name], Schema[?])] =
    fields(unwrapped(schema)).map((name, inner) => (path :+ name, inner))

  private def fields(schema: Schema[?]): Vector[(Name, Schema[?])] = schema.schemaType match
    case product: SchemaType.SProduct[?] =>
      product.fields.toVector.map(field => Name.of(field.name.encodedName) -> field.schema)
    case _ => Vector.empty

  @tailrec private def unwrapped(schema: Schema[?]): Schema[?] = schema.schemaType match
    case SchemaType.SOption(inner) => unwrapped(inner)
    case SchemaType.SArray(inner)  => unwrapped(inner)
    case _                         => schema
