package com.histmersion
package server

import domain.kernel.database.Transactor
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.database.SpanCorrection
import util.database.SpanCorrection.change
import util.log.{LogInbox, LogWriter, Trace}
import util.log.LogService.Event
import util.nonempty.NonEmptyVector

import scribe.Logger

object SpanCorrecting:
  enum Start derives CanEqual:
    case Serve, CorrectSpans

  enum Ended extends Problem derives CanEqual:
    case Corrected

    def outcome: Outcome = Outcome.Usage

  def ahead(
      start: Start,
      transactor: Transactor,
      inbox: LogInbox,
      writer: LogWriter,
      trace: Trace
  ): Either[Problems, Unit] =
    start match
      case Start.Serve        => Right(())
      case Start.CorrectSpans =>
        transactor.write(SpanCorrection.corrected()).flatMap { rows =>
          rows.foreach(row => inbox.record(trace, Event.Actor.Server, Vector.empty, written(row)))
          writer.round()
          Logger.root.info(
            s"corrected ${rows.size.toString} stored spans; each is a Written event of the structured log"
          )
          Left(NonEmptyVector.one(Ended.Corrected))
        }

  def ended(problems: Problems): Boolean = problems.toVector match
    case Vector(Ended.Corrected) => true
    case _                       => false

  private def written(row: SpanCorrection.Row): Event.What =
    Event.What.Written(
      table = Event.Table.lift.carried(row.table),
      change = Event.Change.Update,
      rows = Some(Event.Count.one),
      keys = Vector(Event.Key.lift.carried(row.key), Event.Key.lift.carried(row.change))
    )
