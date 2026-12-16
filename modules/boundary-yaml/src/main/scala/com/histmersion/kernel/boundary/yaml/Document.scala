package com.histmersion
package kernel.boundary.yaml

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import org.yaml.snakeyaml.{LoaderOptions, Yaml as Snake}
import org.yaml.snakeyaml.constructor.SafeConstructor

import java.lang.{Boolean as JavaBoolean, Number as JavaNumber}
import java.nio.charset.StandardCharsets
import java.util.{List as JavaList, Map as JavaMap}

import scala.compiletime.asMatchable
import scala.jdk.CollectionConverters.*
import scala.util.Try

final class Document private (fields: Map[String, Matchable], val keys: Vector[Yaml.Key]):
  def present(key: Yaml.Key): Boolean = fields.contains(Yaml.Key.lift.raw(key))

  def get[A](key: Yaml.Key)(using from: Document.From[A]): Option[A] =
    fields.get(Yaml.Key.lift.raw(key)).flatMap(from.read)

  def mapping(key: Yaml.Key): Option[Document] =
    fields.get(Yaml.Key.lift.raw(key)).flatMap(Document.of)

  def entries[A](using from: Document.From[A]): Vector[(Yaml.Key, A)] =
    fields.toVector.sortBy(_._1).flatMap((key, value) => from.read(value).map(Yaml.Key.read(key) -> _))

  def documents(key: Yaml.Key): Vector[Document] =
    fields.get(Yaml.Key.lift.raw(key)) match
      case Some(list: JavaList[?]) => list.asScala.toVector.flatMap(element => Document.of(element))
      case _                       => Vector.empty

object Document:
  enum Refused derives CanEqual:
    case Syntax, Mapping

  type Scalar = Scalar.T
  object Scalar extends Newtype[String, Pure]:
    private[yaml] def read(value: Matchable): Option[Scalar] = value match
      case written: String     => Some(carry(written))
      case number: JavaNumber  => Some(carry(number.toString))
      case truth: JavaBoolean  => Some(carry(truth.toString))
      case binary: Array[Byte] => Some(carry(String(binary, StandardCharsets.UTF_8)))
      case _                   => None

  trait From[A]:
    def read(value: Matchable): Option[A]

  final case class Note[B](front: Document, body: Option[B])

  def read[N](text: N)(using lift: Newtype.Lift[N, String, ?]): Either[Refused, Document] =
    Try(Snake(SafeConstructor(LoaderOptions())).load[AnyRef | Null](lift.raw(text))).toEither.left
      .map(_ => Refused.Syntax)
      .flatMap(loaded =>
        Option(loaded).fold[Either[Refused, Document]](Right(Document(Map.empty, Vector.empty)))(value =>
          of(value).toRight(Refused.Mapping)
        )
      )

  def note[N, B](
      text: N
  )(using note: Newtype.Lift[N, String, ?], body: Newtype.Lift[B, String, Pure]): Option[Note[B]] =
    split(note.raw(text)).flatMap((front, rest) =>
      parsed(front).map(document =>
        Note(document, Some(rest.trim).filter(_.nonEmpty).map(written => body.carry(written)))
      )
    )

  private def split(text: String): Option[(String, String)] =
    val unmarked = text.stripPrefix("﻿")
    if !unmarked.startsWith("---") then None
    else
      val rest = unmarked.drop(3)
      val end = rest.indexOf("\n---")
      if end < 0 then None
      else
        val after = rest.substring(end + 4)
        val newline = after.indexOf('\n')
        Some((rest.substring(0, end), if newline < 0 then "" else after.substring(newline + 1)))

  private def parsed(front: String): Option[Document] =
    Try(Snake(SafeConstructor(LoaderOptions())).load[AnyRef | Null](front)).toOption.flatMap(loaded =>
      Option(loaded).flatMap(found => of(found.asMatchable)).orElse(Some(Document(Map.empty, Vector.empty)))
    )

  private def of(value: Any): Option[Document] =
    Option(value).map(_.asMatchable) match
      case Some(map: JavaMap[?, ?]) =>
        Some(
          Document(
            map.asScala.toMap.flatMap((key, value) =>
              Option(value).map(present => String.valueOf(key) -> present.asMatchable)
            ),
            map.asScala.keysIterator.map(key => Yaml.Key.read(String.valueOf(key))).toVector.sorted
          )
        )
      case _ => None

  given scalar: From[Scalar] = value => Scalar.read(value)

  given text: From[String] = value => Scalar.read(value).map(Scalar.lift.raw(_)).filter(_.nonEmpty)

  given long: From[Long] = value =>
    value match
      case number: JavaNumber => Some(number.longValue)
      case written: String    => written.trim.toLongOption
      case _                  => None

  given int: From[Int] = value =>
    value match
      case number: JavaNumber => Some(number.intValue)
      case written: String    => written.trim.toIntOption
      case _                  => None

  given double: From[Double] = value =>
    value match
      case number: JavaNumber => Some(number.doubleValue)
      case written: String    => written.trim.toDoubleOption
      case _                  => None

  given listed: [A] => (element: From[A]) => From[Vector[A]] = value =>
    value match
      case list: JavaList[?] =>
        Some(
          list.asScala.toVector.flatMap(found => Option(found).flatMap(present => element.read(present.asMatchable)))
        )
      case _ => None

  given lifted: [T, A] => (lift: Newtype.Lift[T, A, Pure], base: From[A]) => From[T] =
    value => base.read(value).map(lift.carry)
