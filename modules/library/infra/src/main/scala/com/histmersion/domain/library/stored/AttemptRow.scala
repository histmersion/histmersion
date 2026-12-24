package com.histmersion.domain.library.stored

import com.augustnagro.magnum.{sql, Frag}
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.acquisition.{AcquisitionIssue, Attempt, Worklist}
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

final case class AttemptRow(
    item: Worklist.Id,
    at: Worklist.Time,
    trigger: Attempt.Trigger.Wire,
    generation: Attempt.Generation,
    outcome: AttemptRow.Outcome.Wire,
    citekey: Option[Attempt.Citekey],
    source: Option[Attempt.Provider],
    answers: String,
    failure: Option[String],
    oa: Option[String],
    note: Option[Attempt.LegacyNote],
    checks: Option[Attempt.Tries]
):
  def attempt: Attempt =
    val triggered = Attempt.Trigger.values.find(_.wire == trigger)
    val read =
      for
        trigger <- triggered.toRight(AttemptRow.unreadable(Schema.Column("trigger")))
        outcome <- AttemptRow.outcome(this)
        answers <- AttemptRow.answers(answers)
        oa <- AttemptRow.oa(oa)
        _ <- Either.cond(
          (trigger == Attempt.Trigger.Legacy) == (outcome match
            case Attempt.Outcome.Legacy(_, _) => true
            case Attempt.Outcome.Closed(_) | Attempt.Outcome.Fetched(_) | Attempt.Outcome.NoCopy |
                Attempt.Outcome.Failed(_) | Attempt.Outcome.Unreadable(_, _, _) =>
              false),
          (),
          AttemptRow.unreadable(Schema.Column("trigger"))
        )
      yield Attempt(at, trigger, generation, outcome, answers, oa)
    read.fold(
      problems =>
        Attempt(
          at,
          triggered.getOrElse(Attempt.Trigger.Unread),
          generation,
          Attempt.Outcome.Unreadable(
            Attempt.Word.lift.carried(trigger),
            Attempt.Word.lift.carried(outcome),
            problems.map(AcquisitionIssue.of)
          ),
          Vector.empty,
          None
        ),
      identity
    )

object AttemptRow:
  type Tuple = (
      (Worklist.Id, Worklist.Time, Attempt.Trigger.Wire, Attempt.Generation),
      (AttemptRow.Outcome.Wire, Option[Attempt.Citekey], Option[Attempt.Provider], String),
      (Option[String], Option[String], Option[Attempt.LegacyNote], Option[Attempt.Tries])
  )
  def fromTuple(tuple: Tuple): AttemptRow =
    AttemptRow(
      item = tuple._1._1,
      at = tuple._1._2,
      trigger = tuple._1._3,
      generation = tuple._1._4,
      outcome = tuple._2._1,
      citekey = tuple._2._2,
      source = tuple._2._3,
      answers = tuple._2._4,
      failure = tuple._3._1,
      oa = tuple._3._2,
      note = tuple._3._3,
      checks = tuple._3._4
    )

  enum Outcome(val wire: Outcome.Wire) derives CanEqual:
    case Closed extends Outcome(Outcome.Wire("closed"))
    case Fetched extends Outcome(Outcome.Wire("fetched"))
    case NoCopy extends Outcome(Outcome.Wire("no-copy"))
    case Failed extends Outcome(Outcome.Wire("failed"))
    case Legacy extends Outcome(Outcome.Wire("legacy"))
  object Outcome:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

  final case class Answer(fetcher: Attempt.Provider, said: Attempt.Said.Wire, why: IssueRow)
      derives KindlingsJsonValueCodec
  final case class Oa(
      status: Option[Attempt.Status],
      url: Option[Attempt.Url],
      licence: Option[Attempt.Licence],
      scripts: Attempt.Scripts.Wire
  ) derives KindlingsJsonValueCodec

  def columns: Frag = sql"""item_id, at, trigger, generation, outcome, citekey, source, answers::text,
    failure::text, oa::text, legacy_reason, legacy_checks"""

  def unreadable(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(table = Schema.Table("acquire_attempts"), column = column))

  def outcome(row: AttemptRow): Either[Problems, Attempt.Outcome] =
    Outcome.values.find(_.wire == row.outcome) match
      case Some(Outcome.Closed) =>
        row.citekey.map(Attempt.Outcome.Closed(_)).toRight(unreadable(Schema.Column("citekey")))
      case Some(Outcome.Fetched) =>
        row.source.map(Attempt.Outcome.Fetched(_)).toRight(unreadable(Schema.Column("source")))
      case Some(Outcome.NoCopy) => Right(Attempt.Outcome.NoCopy)
      case Some(Outcome.Failed) =>
        row.failure.toRight(unreadable(Schema.Column("failure"))).flatMap { document =>
          try
            NonEmptyVector
              .from(
                readFromString[Vector[IssueRow]](document)(using summon[KindlingsJsonValueCodec[Vector[IssueRow]]])
                  .map(_.issue)
              )
              .toRight(unreadable(Schema.Column("failure")))
              .map(Attempt.Outcome.Failed(_))
          catch case _: JsonReaderException => Left(unreadable(Schema.Column("failure")))
        }
      case Some(Outcome.Legacy) =>
        row.checks.map(Attempt.Outcome.Legacy(row.note, _)).toRight(unreadable(Schema.Column("legacy_checks")))
      case None => Left(unreadable(Schema.Column("outcome")))

  def answers(document: String): Either[Problems, Vector[Attempt.Answer]] =
    try
      val read =
        readFromString[Vector[Answer]](document)(using summon[KindlingsJsonValueCodec[Vector[Answer]]]).map { answer =>
          Attempt.Said.values
            .find(_.wire == answer.said)
            .map(said => Attempt.Answer(answer.fetcher, said, answer.why.issue))
        }
      Either.cond(read.forall(_.isDefined), read.flatten, unreadable(Schema.Column("answers")))
    catch case _: JsonReaderException => Left(unreadable(Schema.Column("answers")))

  def oa(document: Option[String]): Either[Problems, Option[Attempt.Oa]] =
    document.fold[Either[Problems, Option[Attempt.Oa]]](Right(None)) { written =>
      try
        val read = readFromString[Oa](written)
        Attempt.Scripts.values
          .find(_.wire == read.scripts)
          .map(scripts => Some(Attempt.Oa(read.status, read.url, read.licence, scripts)))
          .toRight(unreadable(Schema.Column("oa")))
      catch case _: JsonReaderException => Left(unreadable(Schema.Column("oa")))
    }

  def of(item: Worklist.Id, attempt: Attempt): AttemptRow =
    val (outcome, citekey, source, failure, note, checks) = attempt.outcome match
      case Attempt.Outcome.Closed(citekey) => (Outcome.Closed.wire, Some(citekey), None, None, None, None)
      case Attempt.Outcome.Fetched(source) => (Outcome.Fetched.wire, None, Some(source), None, None, None)
      case Attempt.Outcome.NoCopy          => (Outcome.NoCopy.wire, None, None, None, None, None)
      case Attempt.Outcome.Failed(why)     =>
        (
          Outcome.Failed.wire,
          None,
          None,
          Some(writeToString(why.toVector.map(IssueRow.of))(using summon[KindlingsJsonValueCodec[Vector[IssueRow]]])),
          None,
          None
        )
      case Attempt.Outcome.Legacy(note, checks)   => (Outcome.Legacy.wire, None, None, None, note, Some(checks))
      case Attempt.Outcome.Unreadable(_, word, _) =>
        (Outcome.Wire.lift.carried(word), None, None, None, None, None)
    AttemptRow(
      item,
      attempt.attemptedAt,
      attempt.trigger.wire,
      attempt.generation,
      outcome,
      citekey,
      source,
      writeToString(attempt.answers.map(a => Answer(a.fetcher, a.said.wire, IssueRow.of(a.why))))(using
        summon[KindlingsJsonValueCodec[Vector[Answer]]]
      ),
      failure = failure,
      oa = attempt.oa.map(o => writeToString(Oa(o.status, o.url, o.licence, o.scripts.wire))),
      note = note,
      checks = checks
    )

  def decoded(rows: Vector[AttemptRow]): Map[Worklist.Id, Vector[Attempt]] =
    rows.groupMap(_.item)(_.attempt)
