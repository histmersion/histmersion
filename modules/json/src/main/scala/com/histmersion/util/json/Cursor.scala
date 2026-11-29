package com.histmersion
package util.json

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import com.histmersion.lint.{atBoundary, BoundaryKind}

@atBoundary(BoundaryKind.Json, "walks JSON no record describes and finds where a text broke off")
final case class Cursor(focus: Option[Json], at: Vector[Either[String, Int]] = Vector.empty):
  import Cursor.{pathText, Read, Step}

  def downField(key: String): Cursor = Cursor(focus.flatMap(_.asObject).flatMap(_(key)), at :+ Left(key))

  def downArray: Cursor = downN(0)

  def downN(n: Int): Cursor = Cursor(focus.flatMap(_.asArray).flatMap(_.lift(n)), at :+ Right(n))

  def as[A](using JsonValueCodec[A]): Either[String, A] =
    RawJson.decodeAt[A](focus.fold("null")(RawJson.noSpaces)).left.map { (inner, why) =>
      if focus.isEmpty then where(Nil, "missing required field") else where(inner, why)
    }

  def fail(why: String): Left[String, Nothing] = Left(where(Nil, why))

  def anObject: Either[String, Unit] = focus match
    case Some(j) if j.isObject => Right(())
    case Some(_)               => fail("expected an object")
    case None                  => fail("missing required field")

  private def where(inner: List[Step], why: String): String =
    val steps = at.toList ++ inner
    if steps.isEmpty then why else s"${pathText(steps)}: $why"

  def get[A](key: String)(using JsonValueCodec[A]): Either[String, A] = downField(key).as[A]

  def down(keys: String*): Cursor = keys.foldLeft(this)(_.downField(_))

  def text: Option[String] = focus.flatMap(_.asString)

  def filled: Option[String] = text.map(_.trim).filter(_.nonEmpty)

  def literal: Option[String] =
    focus.flatMap(j => j.asString.orElse(j.asNumber.map(_.toString))).map(_.trim).filter(_.nonEmpty)

  def strings: List[String] =
    focus.toList
      .flatMap(j => j.asArray.map(_.toList.flatMap(_.asString)).getOrElse(j.asString.toList))
      .map(_.trim)
      .filter(_.nonEmpty)

  def integer: Option[Long] =
    focus.flatMap(j => j.asNumber.flatMap(_.toLong).orElse(j.asString.flatMap(_.trim.toLongOption)))

  def whole: Option[Int] = integer.filter(_.isValidInt).map(_.toInt)

  def double: Option[Double] =
    focus.flatMap(j => j.asNumber.flatMap(_.toDouble).orElse(j.asString.flatMap(_.trim.toDoubleOption)))

  def boolean: Option[Boolean] = focus.flatMap(j => j.asBoolean.orElse(j.asString.map(_.trim.equalsIgnoreCase("true"))))

  def elements: List[Json] = values.toList.flatten

  def read[A](r: Read[A]): Either[String, A] = r.at(this)

  def succeeded: Boolean = focus.isDefined

  def values: Option[Vector[Json]] = focus.flatMap(_.asArray)

  def keys: Option[Vector[String]] = focus.flatMap(_.asObject).map(_.keys)

object Cursor:
  type Step = Either[String, Int]

  def pathText(steps: List[Step]): String =
    steps.zipWithIndex.map {
      case (Left(key), 0) => key
      case (Left(key), _) => s".$key"
      case (Right(i), _)  => s"[$i]"
    }.mkString

  def path(text: String, offset: Int): List[Step] =
    @scala.annotation.tailrec
    def go(i: Int, open: List[Either[Option[String], Int]], key: Boolean): List[Either[Option[String], Int]] =
      if i > offset || i >= text.length || (i == offset && (text(i) == '{' || text(i) == '[')) then open
      else
        text(i) match
          case '{'       => go(i + 1, Left(None) :: open, true)
          case '['       => go(i + 1, Right(0) :: open, false)
          case '}' | ']' => go(i + 1, open.drop(1), false)
          case ','       =>
            open match
              case Right(n) :: rest => go(i + 1, Right(n + 1) :: rest, false)
              case _                => go(i + 1, open, true)
          case ':' => go(i + 1, open, false)
          case '"' =>
            val end = stringEnd(text, i + 1)
            open match
              case Left(_) :: rest if key => go(end + 1, Left(Some(text.substring(i + 1, end))) :: rest, false)
              case _                      => go(end + 1, open, key)
          case _ => go(i + 1, open, key)
    go(0, Nil, false).reverse.flatMap {
      case Left(Some(k)) => List(Left(k))
      case Left(None)    => Nil
      case Right(n)      => List(Right(n))
    }

  @scala.annotation.tailrec
  private def stringEnd(text: String, i: Int): Int =
    if i >= text.length then text.length
    else if text(i) == '\\' then stringEnd(text, i + 2)
    else if text(i) == '"' then i
    else stringEnd(text, i + 1)

  final class Read[A](val at: Cursor => Either[String, A]):
    def apply(json: Json): Either[String, A] = at(Cursor(Some(json)))

  object Read:
    def list[A](each: Read[A]): Read[List[A]] = Read { c =>
      c.focus.flatMap(_.asArray) match
        case None         => c.fail("expected an array")
        case Some(values) =>
          values.indices
            .foldLeft[Either[String, List[A]]](Right(Nil))((acc, i) =>
              acc.flatMap(as => each.at(c.downN(i)).map(_ :: as))
            )
            .map(_.reverse)
    }

    def option[A](each: Read[A]): Read[Option[A]] =
      Read(c => if c.focus.forall(_.isNull) then Right(None) else each.at(c).map(Some(_)))
