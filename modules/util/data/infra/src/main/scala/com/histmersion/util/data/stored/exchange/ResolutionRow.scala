package com.histmersion
package util.data.stored.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given
import util.data.exchange.{Bundle, Diff3, PlanQuestions, Resolution}
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import scala.util.Try

final private[data] case class ResolutionRow(
    resolve: Option[Vector[ResolutionRow.Answer]],
    policy: Option[ResolutionRow.Policy],
    bundle: Option[Id[Bundle]]
) derives KindlingsJsonValueCodec:
  def model: Either[Problems, Resolution] =
    val invalid =
      NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("merge_sessions"), Schema.Column("resolutions")))
    val answers =
      resolve.toVector.flatten.foldLeft[Either[Problems, Vector[PlanQuestions.Answer]]](Right(Vector.empty)) {
        (done, row) =>
          for
            previous <- done
            choice <- PlanQuestions.Choice.read(row.decision).left.map(_ => invalid)
          yield previous :+ row.into[PlanQuestions.Answer].withFieldConst(_.choice, choice).transform
      }
    val editions = policy.flatMap(_.editions) match
      case None                                                   => Right(None)
      case Some(value) if value == PlanQuestions.Text("merge")    => Right(Some(PlanQuestions.Editions.Merge))
      case Some(value) if value == PlanQuestions.Text("separate") => Right(Some(PlanQuestions.Editions.Separate))
      case Some(_)                                                => Left(invalid)
    for
      parsed <- answers
      edition <- editions
    yield this.into[Resolution].withFieldConst(_.resolve, parsed).withFieldConst(_.editions, edition).transform

private[data] object ResolutionRow:
  final case class Answer(issue: PlanQuestions.Id, decision: PlanQuestions.Text, text: Option[Diff3.Text])
      derives KindlingsJsonValueCodec
  final case class Policy(editions: Option[PlanQuestions.Text]) derives KindlingsJsonValueCodec

  def of(value: Resolution): ResolutionRow = value
    .into[ResolutionRow]
    .withFieldComputed(
      _.resolve,
      value =>
        Some(value.resolve.map(answer => answer.into[Answer].withFieldComputed(_.decision, _.choice.wire).transform))
    )
    .withFieldComputed(
      _.policy,
      value =>
        Some(Policy(value.editions.map {
          case PlanQuestions.Editions.Merge    => PlanQuestions.Text("merge")
          case PlanQuestions.Editions.Separate => PlanQuestions.Text("separate")
        }))
    )
    .transform

  type Json = Json.T
  object Json extends Newtype[String, Pure]:
    def of(value: Resolution): Json = carry(writeToString(ResolutionRow.of(value)))
    def parsed(value: Json): Either[Problems, Resolution] =
      Try(readFromString[ResolutionRow](unwrap(value)).model).toEither.left
        .map(_ =>
          NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("merge_sessions"), Schema.Column("resolutions")))
        )
        .flatten
