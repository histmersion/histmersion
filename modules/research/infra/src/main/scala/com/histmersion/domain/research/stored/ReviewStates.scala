package com.histmersion
package domain.research.stored

import domain.automation.managers.Manager
import domain.kernel.problem.Problems
import domain.research.workflows.ReviewManagerKind
import domain.research.workflows.ReviewManagerPolicy.{Churn, Count, Marks, RunMark}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import io.github.iltotore.iron.constraint.any.Pure

object ReviewStates extends ReviewManagerKind.States:
  def marks(state: Manager.Item.State): Either[Problems, Marks] =
    try
      Option(readFromString[ReviewStates.Row](Text.of(state)))
        .map(_.marks)
        .toRight(ReviewStates.unreadable)
    catch case _: JsonReaderException => Left(ReviewStates.unreadable)

  def written(marks: Marks, state: Manager.Item.State): Manager.Item.State =
    val replaced = members(writeToString(Row.of(marks)))
    val kept = members(Text.of(state)).filterNot((key, _) => Row.keys.contains(key))
    Text.state(writeToString(Json.Obj(JsonObject(kept ++ replaced)))(using JsonCodec.jsonValueCodec))

  private def members(document: String): Vector[(String, Json)] =
    try
      readFromString(document)(using JsonCodec.jsonValueCodec) match
        case Json.Obj(fields) =>
          fields.fields.toVector.filter {
            case (_, Json.Null) => false
            case _              => true
          }
        case _ => Vector.empty
    catch case _: JsonReaderException => Vector.empty

  private def unreadable: Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("manager_items"), Schema.Column("state")))

  final private case class MarkRow(
      run: RunMark.Run,
      before: Option[Count],
      after: Count,
      maxReopened: Count,
      escalated: Count,
      churn: Boolean,
      pairsBefore: Option[Count],
      pairsAfter: Option[Count]
  ) derives KindlingsJsonValueCodec:
    def mark: RunMark = RunMark(
      run = run,
      before = before,
      after = after,
      maxReopened = maxReopened,
      escalated = escalated,
      churn = if churn then Churn.Churn else Churn.Progress,
      pairsBefore = pairsBefore,
      pairsAfter = pairsAfter
    )

  private object MarkRow:
    def of(mark: RunMark): MarkRow = MarkRow(
      run = mark.run,
      before = mark.before,
      after = mark.after,
      maxReopened = mark.maxReopened,
      escalated = mark.escalated,
      churn = mark.churn == Churn.Churn,
      pairsBefore = mark.pairsBefore,
      pairsAfter = mark.pairsAfter
    )

  final private case class Row(
      history: Option[Vector[MarkRow]],
      before: Option[Count],
      reopened: Option[Count],
      pairsBefore: Option[Count],
      filterHits: Option[Count]
  ) derives KindlingsJsonValueCodec:
    def marks: Marks = Marks(
      history = history.getOrElse(Vector.empty).map(_.mark),
      before = before,
      reopened = reopened.getOrElse(Count.none),
      pairsBefore = pairsBefore,
      filterHits = filterHits
    )

  private object Row:
    def keys: Set[String] = Set("history", "before", "reopened", "pairsBefore", "filterHits")
    def of(marks: Marks): Row = Row(
      history = Some(marks.history.map(MarkRow.of)),
      before = marks.before,
      reopened = Some(marks.reopened),
      pairsBefore = marks.pairsBefore,
      filterHits = marks.filterHits
    )

  private object Text extends Newtype[String, Pure]:
    private[ReviewStates] def of(state: Manager.Item.State): String = unwrap(lift.carried(state))
    private[ReviewStates] def state(document: String): Manager.Item.State =
      Manager.Item.State.lift.carried(carry(document))
