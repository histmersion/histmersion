package com.histmersion.util.log.stored

import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.util.log.{Event, Trace}

final case class EventRow(
    id: Id[Event],
    at: Event.At,
    trace: Id[Trace],
    label: Option[Trace.Label],
    kind: String,
    problem: Boolean,
    subjects: Vector[Event.Ref],
    event: String
):
  def unreadable: Vector[EventRow.Column] =
    StoredEvent.read(event) match
      case None        => Vector(EventRow.Column.Document)
      case Some(found) =>
        Vector(
          Option.when(found.id != id || found.at != at || found.trace != Trace(id = trace, label = label))(
            EventRow.Column.Identity
          ),
          Option.when(!StoredKind.read(kind).map(_.kind).contains(found.kind))(EventRow.Column.Kind),
          Option.when(problem != (found.keeping == Event.Keeping.Problem))(EventRow.Column.Problem),
          Option.when(subjects != found.subjects.map(_.ref))(EventRow.Column.Subjects)
        ).flatten

object EventRow:
  enum Column derives CanEqual:
    case Document, Identity, Kind, Problem, Subjects

  type Tuple = (
      (Id[Event], Event.At, Id[Trace], Option[Trace.Label]),
      (String, Boolean, Vector[Event.Ref], String)
  )

  def fromTuple(tuple: Tuple): EventRow =
    EventRow(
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
