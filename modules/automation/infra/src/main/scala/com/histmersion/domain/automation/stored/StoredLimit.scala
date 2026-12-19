package com.histmersion
package domain.automation.stored

import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

final case class StoredLimit(amount: StoredLimit.Amount, measure: StoredLimit.Word, window: StoredLimit.Span)
    derives KindlingsJsonValueCodec

object StoredLimit:
  type Amount = Amount.T
  object Amount extends Newtype[Double, Pure]:
    private[automation] def of(number: BigDecimal): Amount = carry(number.toDouble)
    private[automation] def finite(amount: Amount): Option[BigDecimal] =
      Option.when(!unwrap(amount).isNaN && !unwrap(amount).isInfinite)(BigDecimal(unwrap(amount)))

  type Word = Word.T
  object Word extends Newtype[String, Pure]:
    private[automation] def of(word: String): Word = carry(word)
    private[automation] def text(word: Word): String = unwrap(word)

  type Span = Span.T
  object Span extends Newtype[String, Pure]

  private def listed: KindlingsJsonValueCodec[Vector[StoredLimit]] =
    summon[KindlingsJsonValueCodec[Vector[StoredLimit]]]

  def written(limits: Vector[StoredLimit]): String = writeToString(limits)(using listed)

  def read(document: String): Either[Problems, Vector[StoredLimit]] =
    try Right(readFromString(document)(using listed))
    catch
      case _: JsonReaderException =>
        Left(NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("agent_allowances"), Schema.Column("limits"))))
