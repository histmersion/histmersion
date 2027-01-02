package com.histmersion
package util.log.stored

import domain.kernel.entity.Id
import kernel.boundary.json.NewtypeJson.given
import util.log.Trace
import util.log.LogService.Event

import com.augustnagro.magnum.{sql, Frag}
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

final case class StoredEvent(
    id: Id[Event],
    at: Event.At,
    trace: Id[Trace],
    label: Option[Trace.Label],
    actor: String,
    subjects: Vector[Json],
    what: Json
) derives KindlingsJsonValueCodec:
  def event: Option[Event] =
    for
      acted <- StoredActor.read(actor)
      named <- StoredEvent.all(subjects.map(StoredEvent.subjectOf))
      happened <- StoredEvent.whatOf(what)
    yield Event(
      id = id,
      at = at,
      trace = Trace(id = trace, label = label),
      actor = acted.actor,
      subjects = named,
      what = happened
    )

object StoredEvent:
  final case class Row(
      id: Id[Event],
      at: Event.At,
      trace: Id[Trace],
      label: Option[Trace.Label],
      kind: String,
      problem: Boolean,
      subjects: Vector[Event.Ref],
      event: String
  ):
    def unreadable: Vector[Row.Column] =
      StoredEvent.read(event) match
        case None        => Vector(Row.Column.Document)
        case Some(found) =>
          Vector(
            Option.when(found.id != id || found.at != at || found.trace != Trace(id = trace, label = label))(
              Row.Column.Identity
            ),
            Option.when(!StoredKind.read(kind).map(_.kind).contains(found.kind))(Row.Column.Kind),
            Option.when(problem != (found.keeping == Event.Keeping.Problem))(Row.Column.Problem),
            Option.when(subjects != found.subjects.map(_.ref))(Row.Column.Subjects)
          ).flatten

  object Row:
    enum Column derives CanEqual:
      case Document, Identity, Kind, Problem, Subjects

    type Tuple = (
        (Id[Event], Event.At, Id[Trace], Option[Trace.Label]),
        (String, Boolean, Vector[Event.Ref], String)
    )

    def fromTuple(tuple: Tuple): Row =
      Row(
        id = tuple._1._1,
        at = tuple._1._2,
        trace = tuple._1._3,
        label = tuple._1._4,
        kind = tuple._2._1,
        problem = tuple._2._2,
        subjects = tuple._2._3,
        event = tuple._2._4
      )

    def selected: Frag = sql"SELECT id, at, trace, label, kind, problem, subjects, event::text FROM log_events"

  final case class Keyed(key: Event.Key) derives KindlingsJsonValueCodec
  final case class Raised(key: Event.ProblemId) derives KindlingsJsonValueCodec
  final case class Requested(key: Id[Trace]) derives KindlingsJsonValueCodec

  final case class Answered(
      operation: Event.Operation,
      method: Event.Method,
      status: Event.Status,
      ms: Event.Millis,
      client: Option[Event.Client],
      search: Option[Event.Search]
  ) derives KindlingsJsonValueCodec

  final case class Abandoned(operation: Event.Operation, method: Event.Method, ms: Event.Millis)
      derives KindlingsJsonValueCodec

  final case class Counted(operation: Event.Operation, count: Event.Count, failed: Event.Count)
      derives KindlingsJsonValueCodec

  final case class Called(upstream: Event.Upstream, host: Event.Host, status: Option[Event.Status], ms: Event.Millis)
      derives KindlingsJsonValueCodec

  final case class Wrote(table: Event.Table, change: String, rows: Option[Event.Count], keys: Vector[Event.Key])
      derives KindlingsJsonValueCodec

  final case class Problem(id: Option[Event.ProblemId], problem: Event.ProblemCase) derives KindlingsJsonValueCodec

  final case class Dropped(count: Event.Count, loss: String) derives KindlingsJsonValueCodec

  final case class Tool(tool: Event.Tool) derives KindlingsJsonValueCodec

  final case class Tallied(table: Event.Table, change: String, count: Event.Count) derives KindlingsJsonValueCodec

  def read(document: String): Option[Event] =
    try readFromString[StoredEvent](document).event
    catch case _: JsonReaderException => None

  def written(event: Event): String =
    writeToString(
      StoredEvent(
        id = event.id,
        at = event.at,
        trace = event.trace.id,
        label = event.trace.label,
        actor = StoredActor.of(event.actor).word,
        subjects = event.subjects.map(subjectJson),
        what = whatJson(event.what)
      )
    )

  private def all[A](found: Vector[Option[A]]): Option[Vector[A]] =
    val read = found.flatten
    Option.when(read.size == found.size)(read)

  private def tagged[A](name: String, body: A)(using codec: KindlingsJsonValueCodec[A]): Json =
    Json.obj(name -> readFromString[Json](writeToString(body)(using codec)))

  private def untagged[A](body: Json)(using codec: KindlingsJsonValueCodec[A]): Option[A] =
    try Some(readFromString[A](writeToString(body))(using codec))
    catch case _: JsonReaderException => None

  private def single(json: Json): Option[(String, Json)] =
    json.asObject.map(_.toMap.toVector).flatMap(fields => Option.when(fields.size == 1)(fields).flatMap(_.headOption))

  private def subjectJson(subject: Event.Subject): Json = subject match
    case Event.Subject.Source(key)   => tagged("Source", Keyed(key))
    case Event.Subject.Job(key)      => tagged("Job", Keyed(key))
    case Event.Subject.AgentRun(key) => tagged("AgentRun", Keyed(key))
    case Event.Subject.Problem(id)   => tagged("Problem", Raised(id))
    case Event.Subject.Request(id)   => tagged("Request", Requested(id))

  private def subjectOf(json: Json): Option[Event.Subject] =
    single(json).flatMap { (name, body) =>
      name match
        case "Source"   => untagged[Keyed](body).map(found => Event.Subject.Source(found.key))
        case "Job"      => untagged[Keyed](body).map(found => Event.Subject.Job(found.key))
        case "AgentRun" => untagged[Keyed](body).map(found => Event.Subject.AgentRun(found.key))
        case "Problem"  => untagged[Raised](body).map(found => Event.Subject.Problem(found.key))
        case "Request"  => untagged[Requested](body).map(found => Event.Subject.Request(found.key))
        case _          => None
    }

  private def whatJson(what: Event.What): Json = what match
    case Event.What.RequestAnswered(operation, method, status, ms, client, search) =>
      tagged("RequestAnswered", Answered(operation, method, status, ms, client, search))
    case Event.What.RequestAbandoned(operation, method, ms) =>
      tagged("RequestAbandoned", Abandoned(operation = operation, method = method, ms = ms))
    case Event.What.RequestsCounted(operation, count, failed) =>
      tagged("RequestsCounted", Counted(operation = operation, count = count, failed = failed))
    case Event.What.ProviderCalled(upstream, host, status, ms) =>
      tagged("ProviderCalled", Called(upstream, host, status, ms))
    case Event.What.Written(table, change, rows, keys) =>
      tagged("Written", Wrote(table, StoredChange.of(change).word, rows, keys))
    case Event.What.ProblemRaised(id, problem)          => tagged("ProblemRaised", Problem(id, problem))
    case Event.What.Lost(count, loss)                   => tagged("Lost", Dropped(count, StoredLoss.of(loss).word))
    case Event.What.ToolCalled(tool)                    => tagged("ToolCalled", Tool(tool))
    case Event.What.WritesCounted(table, change, count) =>
      tagged("WritesCounted", Tallied(table, StoredChange.of(change).word, count))

  private def whatOf(json: Json): Option[Event.What] =
    single(json).flatMap { (name, body) =>
      name match
        case "RequestAnswered" =>
          untagged[Answered](body).map(found =>
            Event.What
              .RequestAnswered(found.operation, found.method, found.status, found.ms, found.client, found.search)
          )
        case "RequestAbandoned" =>
          untagged[Abandoned](body).map(found =>
            Event.What.RequestAbandoned(operation = found.operation, method = found.method, ms = found.ms)
          )
        case "RequestsCounted" =>
          untagged[Counted](body).map(found =>
            Event.What.RequestsCounted(operation = found.operation, count = found.count, failed = found.failed)
          )
        case "ProviderCalled" =>
          untagged[Called](body).map(found =>
            Event.What.ProviderCalled(found.upstream, found.host, found.status, found.ms)
          )
        case "Written" =>
          untagged[Wrote](body).flatMap(found =>
            StoredChange
              .read(found.change)
              .map(change => Event.What.Written(found.table, change.change, found.rows, found.keys))
          )
        case "ProblemRaised" => untagged[Problem](body).map(found => Event.What.ProblemRaised(found.id, found.problem))
        case "Lost"          =>
          untagged[Dropped](body).flatMap(found =>
            StoredLoss.read(found.loss).map(loss => Event.What.Lost(found.count, loss.loss))
          )
        case "ToolCalled"    => untagged[Tool](body).map(found => Event.What.ToolCalled(found.tool))
        case "WritesCounted" =>
          untagged[Tallied](body).flatMap(found =>
            StoredChange
              .read(found.change)
              .map(change => Event.What.WritesCounted(found.table, change.change, found.count))
          )
        case _ => None
    }
