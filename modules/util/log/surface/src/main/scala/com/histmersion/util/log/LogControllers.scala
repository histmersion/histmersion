package com.histmersion
package util.log

import api.log.{LogEvent, LogPage}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Problem, Problems}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.log.LogService.Event
import util.log.LogService.Event.Page
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

import scala.caps.SharedCapability

final class LogControllers(log: LogService, clock: Clock, limits: Query.Limits) extends SharedCapability:
  def events(asked: LogPage.Asked)(using granted: Granted.SettingsRead): Either[Problems, LogPage] =
    val _ = granted
    LogControllers.problemAlone(asked) match
      case Some(problem) => around(problem)
      case None          =>
        LogControllers.query(asked, Event.At.of(clock), limits).flatMap(log.page).map(LogControllers.page)

  def problem(id: LogEvent.ProblemId)(using granted: Granted.SettingsRead): Either[Problems, LogPage] =
    val _ = granted
    around(id)

  private def around(id: LogEvent.ProblemId): Either[Problems, LogPage] =
    val problem = Event.ProblemId.lift.carried(id)
    problem.present
      .toRight(NonEmptyVector.one(LogProblem.Unrecorded(problem)))
      .flatMap(found => log.around(found, limits.most))
      .map(LogControllers.page)

object LogControllers:
  def problemAlone(asked: LogPage.Asked): Option[LogEvent.ProblemId] =
    val others = Vector(
      asked.trace.isDefined,
      asked.label.isDefined,
      asked.job.isDefined,
      asked.run.isDefined,
      asked.source.isDefined,
      asked.kind.isDefined,
      asked.since.isDefined,
      asked.until.isDefined,
      asked.before.isDefined
    )
    asked.problem.filter(_ => !others.contains(true))

  def query(asked: LogPage.Asked, now: Event.At, limits: Query.Limits): Either[Problems, Query] =
    for
      trace <- parsed(asked.trace)(wire =>
        val text = Query.TraceText.lift.carried(wire)
        text.present.fold[Either[Problem, Option[Id[Trace]]]](Right(None))(present =>
          present.read.map(Some(_)).toRight(LogProblem.UnreadableTrace(present))
        )
      )
      kind <- parsed(asked.kind)(wire =>
        Query.KindName.lift
          .carried(wire)
          .present
          .fold[Either[Problem, Option[Event.Kind]]](Right(None))(present =>
            present.kind.map(Some(_)).toRight(LogProblem.UnknownKind(present))
          )
      )
      since <- bound(asked.since, now, Query.Edge.Start)
      until <- bound(asked.until, now, Query.Edge.End)
      before <- parsed(asked.before)(wire =>
        Query.CursorText.lift
          .carried(wire)
          .present
          .fold[Either[Problem, Option[Query.Cursor]]](Right(None))(present =>
            present.read.map(Some(_)).toRight(LogProblem.UnreadableCursor(present))
          )
      )
      store <- parsed(asked.from)(wire =>
        Query.StoreName.lift
          .carried(wire)
          .present
          .fold[Either[Problem, Option[Query.Store]]](Right(None))(present =>
            present.store.map(Some(_)).toRight(LogProblem.UnknownStore(present))
          )
      )
    yield Query(
      trace = trace,
      label = asked.label.flatMap(wire => Trace.Label.lift.carried(wire).present),
      subjects = Vector(
        asked.job.flatMap(wire => Event.Key.lift.carried(wire).present).map(Event.Subject.Job(_)),
        asked.run.flatMap(wire => Event.Key.lift.carried(wire).present).map(Event.Subject.AgentRun(_)),
        asked.source.flatMap(wire => Event.Key.lift.carried(wire).present).map(Event.Subject.Source(_)),
        asked.problem.flatMap(wire => Event.ProblemId.lift.carried(wire).present).map(_.subject)
      ).flatten,
      kind = kind,
      since = since,
      until = until,
      limit = limits.clamped(asked.limit.map(wire => Query.Limit.lift.carried(wire))),
      before = before,
      store = store.getOrElse(Query.Store.Database)
    )

  def page(found: Page): LogPage =
    LogPage(
      events = found.events.map(event),
      next = found.next.map(cursor),
      origin = found.origin match
        case Page.Origin.Database => LogPage.Origin.Database
        case Page.Origin.File     => LogPage.Origin.File
    )

  def cursor(position: Query.Cursor): LogPage.Cursor =
    LogPage.Cursor.lift.carried(Wire.lifted(s"${position.at.stamp.shown}~${position.id.shown}"))

  def event(found: Event): LogEvent =
    LogEvent(
      id = LogEvent.Id.lift.carried(Wire.lifted(found.id.shown)),
      at = LogEvent.At.lift.carried(found.at.stamp),
      trace = LogEvent.Trace.lift.carried(Wire.lifted(found.trace.id.shown)),
      label = found.trace.label.map(label => LogEvent.Label.lift.carried(label)),
      actor = found.actor match
        case Event.Actor.Client   => LogEvent.Actor.Client
        case Event.Actor.Worker   => LogEvent.Actor.Worker
        case Event.Actor.Server   => LogEvent.Actor.Server
        case Event.Actor.Database => LogEvent.Actor.Database
      ,
      subjects = found.subjects.map(subject),
      what = what(found.what)
    )

  private def subject(found: Event.Subject): LogEvent.Subject = found match
    case Event.Subject.Source(key)   => LogEvent.Subject.Source(LogEvent.Key.lift.carried(key))
    case Event.Subject.Job(key)      => LogEvent.Subject.Job(LogEvent.Key.lift.carried(key))
    case Event.Subject.AgentRun(key) => LogEvent.Subject.AgentRun(LogEvent.Key.lift.carried(key))
    case Event.Subject.Problem(id)   => LogEvent.Subject.Problem(LogEvent.ProblemId.lift.carried(id))
    case Event.Subject.Request(id)   => LogEvent.Subject.Request(LogEvent.Trace.lift.carried(Wire.lifted(id.shown)))

  private def change(found: Event.Change): LogEvent.Change = found match
    case Event.Change.Insert   => LogEvent.Change.Insert
    case Event.Change.Update   => LogEvent.Change.Update
    case Event.Change.Delete   => LogEvent.Change.Delete
    case Event.Change.Truncate => LogEvent.Change.Truncate

  private def what(found: Event.What): LogEvent.What = found match
    case Event.What.RequestAnswered(operation, method, status, ms, client, search) =>
      LogEvent.What.RequestAnswered(
        operation = LogEvent.Operation.lift.carried(operation),
        method = LogEvent.Method.lift.carried(method),
        status = LogEvent.Status.lift.carried(status),
        ms = LogEvent.Millis.lift.carried(ms),
        client = client.map(address => LogEvent.Client.lift.carried(address)),
        search = search.map(text => LogEvent.Search.lift.carried(text))
      )
    case Event.What.RequestAbandoned(operation, method, ms) =>
      LogEvent.What.RequestAbandoned(
        operation = LogEvent.Operation.lift.carried(operation),
        method = LogEvent.Method.lift.carried(method),
        ms = LogEvent.Millis.lift.carried(ms)
      )
    case Event.What.RequestsCounted(operation, count, failed) =>
      LogEvent.What.RequestsCounted(
        operation = LogEvent.Operation.lift.carried(operation),
        count = LogEvent.Count.lift.carried(count),
        failed = LogEvent.Count.lift.carried(failed)
      )
    case Event.What.ProviderCalled(upstream, host, status, ms) =>
      LogEvent.What.ProviderCalled(
        upstream = LogEvent.Upstream.lift.carried(upstream),
        host = LogEvent.Host.lift.carried(host),
        status = status.map(code => LogEvent.Status.lift.carried(code)),
        ms = LogEvent.Millis.lift.carried(ms)
      )
    case Event.What.Written(table, written, rows, keys) =>
      LogEvent.What.Written(
        table = LogEvent.Table.lift.carried(table),
        change = change(written),
        rows = rows.map(count => LogEvent.Count.lift.carried(count)),
        keys = keys.map(key => LogEvent.Key.lift.carried(key))
      )
    case Event.What.ProblemRaised(id, problem) =>
      LogEvent.What.ProblemRaised(
        id = id.map(found => LogEvent.ProblemId.lift.carried(found)),
        problem = LogEvent.ProblemCase.lift.carried(problem)
      )
    case Event.What.Lost(count, loss) =>
      LogEvent.What.Lost(
        count = LogEvent.Count.lift.carried(count),
        loss = loss match
          case Event.Loss.QueueFull       => LogEvent.Loss.QueueFull
          case Event.Loss.DatabaseBacklog => LogEvent.Loss.DatabaseBacklog
      )
    case Event.What.ToolCalled(tool)                     => LogEvent.What.ToolCalled(LogEvent.Tool.lift.carried(tool))
    case Event.What.WritesCounted(table, written, count) =>
      LogEvent.What.WritesCounted(
        table = LogEvent.Table.lift.carried(table),
        change = change(written),
        count = LogEvent.Count.lift.carried(count)
      )

  private def bound(
      asked: Option[LogPage.Bound],
      now: Event.At,
      edge: Query.Edge
  ): Either[Problems, Option[Event.At]] =
    parsed(asked)(wire =>
      Query.Bound.lift
        .carried(wire)
        .present
        .fold[Either[Problem, Option[Event.At]]](Right(None))(present =>
          present.read(now, edge).map(Some(_)).toRight(LogProblem.UnreadableBound(present))
        )
    )

  private def parsed[A, B](asked: Option[A])(read: A -> Either[Problem, Option[B]]): Either[Problems, Option[B]] =
    asked match
      case None       => Right(None)
      case Some(wire) => read(wire).left.map(NonEmptyVector.one)

  private type Wire = Wire.T
  private object Wire extends Newtype[String, Pure]:
    private[LogControllers] def lifted(raw: String): Wire = carry(raw)
