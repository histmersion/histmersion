package com.histmersion
package api.log

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class LogEvent(
    id: LogEvent.Id,
    at: LogEvent.At,
    trace: LogEvent.Trace,
    label: Option[LogEvent.Label],
    actor: LogEvent.Actor,
    subjects: Vector[LogEvent.Subject],
    what: LogEvent.What
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual

object LogEvent:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type At = At.T
  object At extends Newtype[String, Pure]

  type Trace = Trace.T
  object Trace extends Newtype[String, Pure]

  type Label = Label.T
  object Label extends Newtype[String, Pure]

  type Operation = Operation.T
  object Operation extends Newtype[String, Pure]

  type Method = Method.T
  object Method extends Newtype[String, Pure]

  type Status = Status.T
  object Status extends Newtype[Int, Pure]

  type Millis = Millis.T
  object Millis extends Newtype[Long, Pure]

  type Count = Count.T
  object Count extends Newtype[Long, Pure]

  type Client = Client.T
  object Client extends Newtype[String, Pure]

  type Search = Search.T
  object Search extends Newtype[String, Pure]

  type Upstream = Upstream.T
  object Upstream extends Newtype[String, Pure]

  type Host = Host.T
  object Host extends Newtype[String, Pure]

  type Table = Table.T
  object Table extends Newtype[String, Pure]

  type Key = Key.T
  object Key extends Newtype[String, Pure]

  type Tool = Tool.T
  object Tool extends Newtype[String, Pure]

  type ProblemId = ProblemId.T
  object ProblemId extends Newtype[String, Pure]

  type ProblemCase = ProblemCase.T
  object ProblemCase extends Newtype[String, Pure]

  enum Actor derives KindlingsJsonValueCodec, KindlingsSchema, CanEqual:
    case Client, Worker, Server, Database

  enum Change derives KindlingsJsonValueCodec, KindlingsSchema, CanEqual:
    case Insert, Update, Delete, Truncate

  enum Loss derives KindlingsJsonValueCodec, KindlingsSchema, CanEqual:
    case QueueFull, DatabaseBacklog

  enum Subject derives KindlingsJsonValueCodec, KindlingsSchema, CanEqual:
    case Source(key: Key)
    case Job(key: Key)
    case AgentRun(key: Key)
    case Problem(key: ProblemId)
    case Request(key: Trace)

  enum What derives KindlingsJsonValueCodec, KindlingsSchema, CanEqual:
    case RequestAnswered(
        operation: Operation,
        method: Method,
        status: Status,
        ms: Millis,
        client: Option[Client],
        search: Option[Search]
    )
    case RequestAbandoned(operation: Operation, method: Method, ms: Millis)
    case RequestsCounted(operation: Operation, count: Count, failed: Count)
    case ProviderCalled(upstream: Upstream, host: Host, status: Option[Status], ms: Millis)
    case Written(table: Table, change: Change, rows: Option[Count], keys: Vector[Key])
    case ProblemRaised(id: Option[ProblemId], problem: ProblemCase)
    case Lost(count: Count, loss: Loss)
    case ToolCalled(tool: Tool)
    case WritesCounted(table: Table, change: Change, count: Count)
