package com.histmersion
package kernel.boundary.yaml

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import org.yaml.snakeyaml.{LoaderOptions, Yaml as Snake}
import org.yaml.snakeyaml.constructor.SafeConstructor

import java.nio.charset.StandardCharsets
import java.util.{List as JavaList, Map as JavaMap}

import scala.compiletime.asMatchable
import scala.jdk.CollectionConverters.*
import scala.util.Try

final class Document private (fields: Map[String, Matchable]):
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
  trait From[A]:
    def read(value: Matchable): Option[A]

  final case class Note[B](front: Document, body: Option[B])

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
      Option(loaded).flatMap(found => of(found.asMatchable)).orElse(Some(Document(Map.empty)))
    )

  private def of(value: Any): Option[Document] =
    Option(value).map(_.asMatchable) match
      case Some(map: JavaMap[?, ?]) =>
        Some(
          Document(
            map.asScala.toMap.flatMap((key, value) =>
              Option(value).map(present => String.valueOf(key) -> present.asMatchable)
            )
          )
        )
      case _ => None

  given text: From[String] = value =>
    value match
      case written: String          => Some(written).filter(_.nonEmpty)
      case number: java.lang.Number => Some(number.toString)
      case truth: java.lang.Boolean => Some(truth.toString)
      case binary: Array[Byte]      => Some(String(binary, StandardCharsets.UTF_8)).filter(_.nonEmpty)
      case _                        => None

  given long: From[Long] = value =>
    value match
      case number: java.lang.Number => Some(number.longValue)
      case written: String          => written.trim.toLongOption
      case _                        => None

  given int: From[Int] = value =>
    value match
      case number: java.lang.Number => Some(number.intValue)
      case written: String          => written.trim.toIntOption
      case _                        => None

  given double: From[Double] = value =>
    value match
      case number: java.lang.Number => Some(number.doubleValue)
      case written: String          => written.trim.toDoubleOption
      case _                        => None

  given listed: [A] => (element: From[A]) => From[Vector[A]] = value =>
    value match
      case list: JavaList[?] =>
        Some(
          list.asScala.toVector.flatMap(found => Option(found).flatMap(present => element.read(present.asMatchable)))
        )
      case _ => None

  given lifted: [T, A] => (lift: Newtype.Lift[T, A, Pure], base: From[A]) => From[T] =
    value => base.read(value).map(lift.carry)
