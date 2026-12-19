package com.histmersion
package plugins.aihttp

import plugin.api.Json

import scala.annotation.tailrec
import scala.language.experimental.captureChecking

final case class AnswerNode(json: Option[Json], path: String):
  def field(name: String): AnswerNode =
    AnswerNode(json.flatMap(_.asObject).flatMap(_(name)), if path.isEmpty then name else s"$path.$name")

  def present: Option[Json] = json.filterNot(_.isNull)

  def anObject: Either[String, Unit] =
    json match
      case None        => Left(missing)
      case Some(value) => value.asObject.map(_ => ()).toRight(expected("an object"))

  def rendered: Either[String, String] =
    json match
      case None        => Left(missing)
      case Some(value) =>
        value.asObject.map(fields => Json.obj(fields.fields.toMap.toVector).render).toRight(expected("an object"))

  def string: Either[String, String] =
    json match
      case None        => Left(missing)
      case Some(value) => value.asString.toRight(expected("a string"))

  def optionalString: Either[String, Option[String]] =
    present.fold(Right(None))(value => value.asString.map(Some(_)).toRight(expected("a string")))

  def long: Either[String, Long] =
    json match
      case None        => Left(missing)
      case Some(value) => value.asLong.toRight(expected("an integer"))

  def optionalLong: Either[String, Option[Long]] =
    present.fold(Right(None))(value => value.asLong.map(Some(_)).toRight(expected("an integer")))

  def elements: Either[String, Vector[AnswerNode]] =
    json match
      case None        => Left(missing)
      case Some(value) =>
        value.asArray
          .map(_.zipWithIndex.map((element, index) => AnswerNode(Some(element), s"$path[$index]")))
          .toRight(expected("an array"))

  def each[A](read: (AnswerNode, Int) => Either[String, A]): Either[String, Vector[A]] =
    elements.flatMap { nodes =>
      @tailrec def next(rest: List[AnswerNode], found: Vector[A]): Either[String, Vector[A]] = rest match
        case Nil          => Right(found)
        case node :: tail =>
          read(node, found.size) match
            case Left(reason) => Left(reason)
            case Right(value) => next(tail, found :+ value)
      next(nodes.toList, Vector.empty)
    }

  private def missing: String = s"${shown}missing required field"

  private def expected(kind: String): String = s"${shown}expected $kind"

  private def shown: String = if path.isEmpty then "" else s"$path: "

object AnswerNode:
  def root(json: Json): AnswerNode = AnswerNode(Some(json), "")
